
package com.winlator.xenvironment;

import android.content.Context;
import android.util.Log;

import androidx.appcompat.app.AppCompatActivity;

import com.winlator.MainActivity;
import com.winlator.R;
import com.winlator.SettingsFragment;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.core.AppUtils;
import com.winlator.core.DownloadProgressDialog;
import com.winlator.core.FileUtils;
import com.winlator.core.PreloaderDialog;
import com.winlator.core.TarCompressorUtils;
import com.winlator.core.WineInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;

public abstract class ImageFsInstaller {
    private static final String TAG = "ImageFsInstaller";

    public static final byte LATEST_VERSION = 10;

    private static final String IMAGE_FS_ASSET = "imagefs.txz";
    private static final String CONTAINER_PATTERN_ASSET =
            "container_pattern.tzst";

    private static void resetContainerImgVersions(
            Context context
    ) {
        try {
            ContainerManager manager =
                    new ContainerManager(context);

            for (Container container : manager.getContainers()) {
                try {
                    String imgVersion =
                            container.getExtra("imgVersion");

                    String wineVersion =
                            container.getWineVersion();

                    if (imgVersion != null
                            && !imgVersion.isEmpty()
                            && WineInfo.isMainWineVersion(wineVersion)
                            && Short.parseShort(imgVersion) <= 5) {

                        container.putExtra(
                                "wineprefixNeedsUpdate",
                                "t"
                        );
                    }

                    container.putExtra("imgVersion", null);
                    container.saveData();
                }
                catch (Exception e) {
                    Log.e(
                            TAG,
                            "Erro ao atualizar container",
                            e
                    );
                }
            }
        }
        catch (Exception e) {
            Log.e(
                    TAG,
                    "Erro ao atualizar versões dos containers",
                    e
            );
        }
    }

    private static boolean assetExists(
            Context context,
            String assetName
    ) {
        try (InputStream input =
                     context.getAssets().open(assetName)) {

            return input.read() != -1;
        }
        catch (Exception e) {
            Log.e(
                    TAG,
                    "Asset ausente ou ilegível: " + assetName,
                    e
            );

            return false;
        }
    }

    public static void installFromAssets(
            final MainActivity activity
    ) {
        if (activity == null || activity.isFinishing()) {
            Log.e(TAG, "Activity inválida");
            return;
        }

        AppUtils.keepScreenOn(activity);

        final ImageFs imageFs =
                ImageFs.find(activity);

        final File rootDir =
                imageFs.getRootDir();

        // Verifica o arquivo antes de apagar a instalação anterior.
        if (!assetExists(activity, IMAGE_FS_ASSET)) {
            AppUtils.showToast(
                    activity,
                    R.string.unable_to_install_system_files
            );

            return;
        }

        try {
            SettingsFragment.resetBox86_64Version(activity);
        }
        catch (Exception e) {
            Log.e(
                    TAG,
                    "Erro ao resetar Box86/Box64",
                    e
            );
        }

        final DownloadProgressDialog dialog =
                new DownloadProgressDialog(activity);

        dialog.show(R.string.installing_system_files);

        new Thread(() -> {
            boolean success = false;

            try {
                // Preserva home e opt/installed-wine.
                if (!clearRootDir(rootDir)) {
                    throw new Exception(
                            "Não foi possível limpar o diretório imagefs"
                    );
                }

                // available() pode retornar zero ou uma estimativa.
                // Por isso o cálculo é apenas indicativo.
                long compressedSize =
                        FileUtils.getSize(
                                activity,
                                IMAGE_FS_ASSET
                        );

                final long estimatedUncompressedSize =
                        compressedSize > 0
                                ? compressedSize * 100L / 22L
                                : 0L;

                final long[] extractedSize = {0L};

                success = TarCompressorUtils.extract(
                        TarCompressorUtils.Type.XZ,
                        activity,
                        IMAGE_FS_ASSET,
                        rootDir,
                        (file, size) -> {
                            if (size > 0) {
                                extractedSize[0] += size;

                                if (estimatedUncompressedSize > 0) {
                                    int progress = (int) (
                                            extractedSize[0]
                                                    * 100L
                                                    / estimatedUncompressedSize
                                    );

                                    progress = Math.max(
                                            0,
                                            Math.min(progress, 99)
                                    );

                                    activity.runOnUiThread(
                                            () -> dialog.setProgress(progress)
                                    );
                                }
                            }

                            return file;
                        }
                );

                if (!success) {
                    throw new Exception(
                            "Falha ao extrair imagefs.txz. "
                                    + "Consulte TarCompressorUtils no Logcat."
                    );
                }

                imageFs.createImgVersionFile(
                        LATEST_VERSION
                );

                if (!imageFs.isValid()
                        || imageFs.getVersion() != LATEST_VERSION) {

                    throw new Exception(
                            "O arquivo de versão do imagefs não foi criado"
                    );
                }

                resetContainerImgVersions(activity);

                success = true;

                Log.i(
                        TAG,
                        "ImageFS instalado com sucesso. "
                                + "Tamanho extraído: "
                                + extractedSize[0]
                );
            }
            catch (Exception e) {
                success = false;

                Log.e(
                        TAG,
                        "Falha na instalação do ImageFS",
                        e
                );
            }
            finally {
                final boolean installationSucceeded = success;

                activity.runOnUiThread(() -> {
                    if (!installationSucceeded) {
                        AppUtils.showToast(
                                activity,
                                R.string.unable_to_install_system_files
                        );
                    }
                    else {
                        dialog.setProgress(100);
                    }

                    dialog.closeOnUiThread();
                });
            }
        }, "ImageFS-Installer").start();
    }

    public static void installIfNeeded(
            final MainActivity activity
    ) {
        try {
            ImageFs imageFs =
                    ImageFs.find(activity);

            if (!imageFs.isValid()
                    || imageFs.getVersion() < LATEST_VERSION) {

                installFromAssets(activity);
            }
        }
        catch (Exception e) {
            Log.e(
                    TAG,
                    "Erro ao verificar ImageFS",
                    e
            );

            installFromAssets(activity);
        }
    }

    private static boolean clearOptDir(
            File optDir
    ) {
        File[] files = optDir.listFiles();

        if (files == null) {
            return true;
        }

        for (File file : files) {
            if (file.getName().equals("installed-wine")) {
                continue;
            }

            if (!FileUtils.delete(file)) {
                Log.e(
                        TAG,
                        "Não foi possível apagar: " + file
                );

                return false;
            }
        }

        return true;
    }

    private static boolean clearRootDir(
            File rootDir
    ) {
        if (!rootDir.exists()) {
            return rootDir.mkdirs();
        }

        if (!rootDir.isDirectory()) {
            Log.e(
                    TAG,
                    "ImageFS não é um diretório"
            );

            return false;
        }

        File[] files = rootDir.listFiles();

        if (files == null) {
            Log.e(
                    TAG,
                    "Não foi possível listar o ImageFS"
            );

            return false;
        }

        for (File file : files) {
            if (file.isDirectory()
                    && !FileUtils.isSymlink(file)) {

                String name = file.getName();

                if (name.equals("home")) {
                    continue;
                }

                if (name.equals("opt")) {
                    if (!clearOptDir(file)) {
                        return false;
                    }

                    continue;
                }
            }

            if (!FileUtils.delete(file)) {
                Log.e(
                        TAG,
                        "Falha ao limpar: " + file
                );

                return false;
            }
        }

        return true;
    }

    public static void generateCompactContainerPattern(
            final AppCompatActivity activity
    ) {
        AppUtils.keepScreenOn(activity);

        PreloaderDialog preloaderDialog =
                new PreloaderDialog(activity);

        preloaderDialog.show(R.string.loading);

        new Thread(() -> {
            File containerPatternDir = null;

            try {
                File rootDir =
                        ImageFs.find(activity).getRootDir();

                // Caminhos relativos ao rootDir.
                File wineSystem32Dir =
                        new File(
                                rootDir,
                                "opt/wine/lib/wine/x86_64-windows"
                        );

                File wineSysWoW64Dir =
                        new File(
                                rootDir,
                                "opt/wine/lib/wine/i386-windows"
                        );

                if (!wineSystem32Dir.isDirectory()
                        || !wineSysWoW64Dir.isDirectory()) {

                    throw new Exception(
                            "Diretórios Wine não encontrados"
                    );
                }

                containerPatternDir =
                        new File(
                                activity.getCacheDir(),
                                "container_pattern"
                        );

                FileUtils.delete(containerPatternDir);

                boolean extracted =
                        TarCompressorUtils.extract(
                                TarCompressorUtils.Type.ZSTD,
                                activity,
                                CONTAINER_PATTERN_ASSET,
                                containerPatternDir
                        );

                if (!extracted) {
                    throw new Exception(
                            "Falha ao extrair container_pattern.tzst"
                    );
                }

                File winePatternDir =
                        new File(
                                containerPatternDir,
                                ".wine"
                        );

                File containerSystem32Dir =
                        new File(
                                winePatternDir,
                                "drive_c/windows/system32"
                        );

                File containerSysWoW64Dir =
                        new File(
                                winePatternDir,
                                "drive_c/windows/syswow64"
                        );

                if (!containerSystem32Dir.isDirectory()
                        || !containerSysWoW64Dir.isDirectory()) {

                    throw new Exception(
                            "Estrutura do container_pattern incompleta"
                    );
                }

                File[] dstFiles =
                        containerSystem32Dir.listFiles();

                File[] srcFiles =
                        wineSystem32Dir.listFiles();

                if (dstFiles == null || srcFiles == null) {
                    throw new Exception(
                            "Não foi possível listar system32"
                    );
                }

                ArrayList<String> system32Files =
                        new ArrayList<>();

                ArrayList<String> syswow64Files =
                        new ArrayList<>();

                for (File dstFile : dstFiles) {
                    for (File srcFile : srcFiles) {
                        if (dstFile.getName().equals(
                                srcFile.getName()
                        )) {
                            if (FileUtils.contentEquals(
                                    srcFile,
                                    dstFile
                            )) {
                                system32Files.add(
                                        srcFile.getName()
                                );
                            }

                            break;
                        }
                    }
                }

                dstFiles =
                        containerSysWoW64Dir.listFiles();

                srcFiles =
                        wineSysWoW64Dir.listFiles();

                if (dstFiles == null || srcFiles == null) {
                    throw new Exception(
                            "Não foi possível listar syswow64"
                    );
                }

                for (File dstFile : dstFiles) {
                    for (File srcFile : srcFiles) {
                        if (dstFile.getName().equals(
                                srcFile.getName()
                        )) {
                            if (FileUtils.contentEquals(
                                    srcFile,
                                    dstFile
                            )) {
                                syswow64Files.add(
                                        srcFile.getName()
                                );
                            }

                            break;
                        }
                    }
                }

                JSONObject data = new JSONObject();

                JSONArray system32Array =
                        new JSONArray();

                for (String name : system32Files) {
                    FileUtils.delete(
                            new File(
                                    containerSystem32Dir,
                                    name
                            )
                    );

                    system32Array.put(name);
                }

                data.put(
                        "system32",
                        system32Array
                );

                JSONArray syswow64Array =
                        new JSONArray();

                for (String name : syswow64Files) {
                    FileUtils.delete(
                            new File(
                                    containerSysWoW64Dir,
                                    name
                            )
                    );

                    syswow64Array.put(name);
                }

                data.put(
                        "syswow64",
                        syswow64Array
                );

                File commonDllsFile =
                        new File(
                                activity.getCacheDir(),
                                "common_dlls.json"
                        );

                if (!FileUtils.writeString(
                        commonDllsFile,
                        data.toString()
                )) {
                    throw new Exception(
                            "Falha ao gravar common_dlls.json"
                    );
                }

                File outputFile =
                        new File(
                                activity.getCacheDir(),
                                "container_pattern.tzst"
                        );

                FileUtils.delete(outputFile);

                TarCompressorUtils.compress(
                        TarCompressorUtils.Type.ZSTD,
                        winePatternDir,
                        outputFile,
                        22
                );

                if (!outputFile.isFile()
                        || outputFile.length() == 0) {

                    throw new Exception(
                            "Falha ao gerar container_pattern.tzst"
                    );
                }

                Log.i(
                        TAG,
                        "Container pattern gerado com sucesso"
                );
            }
            catch (Exception e) {
                Log.e(
                        TAG,
                        "Erro ao gerar compact container pattern",
                        e
                );
            }
            finally {
                if (containerPatternDir != null) {
                    FileUtils.delete(containerPatternDir);
                }

                preloaderDialog.closeOnUiThread();
            }
        }, "Container-Pattern-Generator").start();
    }
}
