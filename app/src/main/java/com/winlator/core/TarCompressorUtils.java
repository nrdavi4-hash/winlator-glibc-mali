
package com.winlator.core;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.ArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorOutputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public abstract class TarCompressorUtils {
    private static final String TAG = "TarCompressorUtils";

    public enum Type {
        XZ,
        ZSTD
    }

    private static void addFile(
            ArchiveOutputStream tar,
            File file,
            String entryName
    ) {
        try {
            tar.putArchiveEntry(tar.createArchiveEntry(file, entryName));

            try (BufferedInputStream inStream =
                         new BufferedInputStream(
                                 new FileInputStream(file),
                                 StreamUtils.BUFFER_SIZE
                         )) {
                StreamUtils.copy(inStream, tar);
            }

            tar.closeArchiveEntry();
        }
        catch (Exception e) {
            Log.e(TAG, "Erro ao adicionar arquivo: " + file, e);
        }
    }

    private static void addLinkFile(
            ArchiveOutputStream tar,
            File file,
            String entryName
    ) {
        try {
            TarArchiveEntry entry = new TarArchiveEntry(
                    entryName,
                    TarConstants.LF_SYMLINK
            );

            entry.setLinkName(FileUtils.readSymlink(file));

            tar.putArchiveEntry(entry);
            tar.closeArchiveEntry();
        }
        catch (Exception e) {
            Log.e(TAG, "Erro ao adicionar link: " + file, e);
        }
    }

    private static void addDirectory(
            ArchiveOutputStream tar,
            File folder,
            String basePath
    ) throws IOException {

        File[] files = folder.listFiles();

        if (files == null) return;

        for (File file : files) {
            if (FileUtils.isSymlink(file)) {
                addLinkFile(
                        tar,
                        file,
                        basePath + file.getName()
                );
            }
            else if (file.isDirectory()) {
                String entryName = basePath + file.getName() + "/";

                tar.putArchiveEntry(
                        tar.createArchiveEntry(folder, entryName)
                );

                tar.closeArchiveEntry();

                addDirectory(tar, file, entryName);
            }
            else {
                addFile(
                        tar,
                        file,
                        basePath + file.getName()
                );
            }
        }
    }

    public static void compress(
            Type type,
            File file,
            File destination
    ) {
        compress(type, file, destination, 3);
    }

    public static void compress(
            Type type,
            File file,
            File destination,
            int level
    ) {
        compress(
                type,
                new File[]{file},
                destination,
                level
        );
    }

    public static void compress(
            Type type,
            File[] files,
            File destination,
            int level
    ) {
        try (
                OutputStream outStream =
                        getCompressorOutputStream(
                                type,
                                destination,
                                level
                        );

                TarArchiveOutputStream tar =
                        new TarArchiveOutputStream(outStream)
        ) {
            tar.setLongFileMode(
                    TarArchiveOutputStream.LONGFILE_GNU
            );

            for (File file : files) {
                if (file == null || !file.exists()) {
                    Log.e(TAG, "Arquivo inexistente: " + file);
                    continue;
                }

                if (FileUtils.isSymlink(file)) {
                    addLinkFile(
                            tar,
                            file,
                            file.getName()
                    );
                }
                else if (file.isDirectory()) {
                    String basePath = file.getName() + "/";

                    tar.putArchiveEntry(
                            tar.createArchiveEntry(file, basePath)
                    );

                    tar.closeArchiveEntry();

                    addDirectory(
                            tar,
                            file,
                            basePath
                    );
                }
                else {
                    addFile(
                            tar,
                            file,
                            file.getName()
                    );
                }
            }

            tar.finish();
        }
        catch (IOException e) {
            Log.e(TAG, "Erro durante compressão", e);
        }
    }

    public static boolean extract(
            Type type,
            Context context,
            String assetFile,
            File destination
    ) {
        return extract(
                type,
                context,
                assetFile,
                destination,
                null
        );
    }

    public static boolean extract(
            Type type,
            Context context,
            String assetFile,
            File destination,
            OnExtractFileListener listener
    ) {
        if (context == null || assetFile == null) {
            Log.e(TAG, "Context ou asset inválido");
            return false;
        }

        try {
            InputStream source =
                    context.getAssets().open(assetFile);

            return extract(
                    type,
                    source,
                    destination,
                    listener
            );
        }
        catch (IOException e) {
            Log.e(
                    TAG,
                    "Não foi possível abrir o asset: " + assetFile,
                    e
            );

            return false;
        }
    }

    public static boolean extract(
            Type type,
            Context context,
            Uri source,
            File destination
    ) {
        return extract(
                type,
                context,
                source,
                destination,
                null
        );
    }

    public static boolean extract(
            Type type,
            Context context,
            Uri source,
            File destination,
            OnExtractFileListener listener
    ) {
        if (context == null || source == null) {
            Log.e(TAG, "URI ou Context inválido");
            return false;
        }

        try {
            InputStream input =
                    context.getContentResolver()
                            .openInputStream(source);

            if (input == null) {
                Log.e(TAG, "InputStream da URI está vazio");
                return false;
            }

            return extract(
                    type,
                    input,
                    destination,
                    listener
            );
        }
        catch (Exception e) {
            Log.e(TAG, "Erro ao abrir URI", e);
            return false;
        }
    }

    public static boolean extract(
            Type type,
            File source,
            File destination
    ) {
        return extract(
                type,
                source,
                destination,
                null
        );
    }

    public static boolean extract(
            Type type,
            File source,
            File destination,
            OnExtractFileListener listener
    ) {
        if (source == null || !source.isFile()) {
            Log.e(TAG, "Arquivo de origem inexistente: " + source);
            return false;
        }

        try {
            InputStream input =
                    new BufferedInputStream(
                            new FileInputStream(source),
                            StreamUtils.BUFFER_SIZE
                    );

            return extract(
                    type,
                    input,
                    destination,
                    listener
            );
        }
        catch (IOException e) {
            Log.e(TAG, "Erro ao abrir arquivo de origem", e);
            return false;
        }
    }

    private static boolean isInsideDestination(
            File destination,
            File output
    ) throws IOException {

        String rootPath =
                destination.getCanonicalPath();

        String outputPath =
                output.getCanonicalPath();

        return outputPath.equals(rootPath)
                || outputPath.startsWith(
                        rootPath + File.separator
                );
    }

    private static boolean extract(
            Type type,
            InputStream source,
            File destination,
            OnExtractFileListener listener
    ) {
        if (source == null || destination == null) {
            Log.e(TAG, "Origem ou destino inválido");
            return false;
        }

        if (type == null) {
            Log.e(TAG, "Tipo de compressão inválido");
            return false;
        }

        try {
            if (!destination.exists()
                    && !destination.mkdirs()) {
                Log.e(TAG, "Não foi possível criar destino");
                return false;
            }

            if (!destination.isDirectory()) {
                Log.e(TAG, "Destino não é um diretório");
                return false;
            }

            try (
                    InputStream rawStream = source;

                    InputStream compressedStream =
                            getCompressorInputStream(
                                    type,
                                    rawStream
                            );

                    ArchiveInputStream archiveStream =
                            new TarArchiveInputStream(
                                    compressedStream
                            )
            ) {
                TarArchiveInputStream tar =
                        (TarArchiveInputStream) archiveStream;

                TarArchiveEntry entry;

                while ((entry = tar.getNextTarEntry()) != null) {

                    if (!tar.canReadEntryData(entry)) {
                        Log.e(
                                TAG,
                                "Entrada TAR ilegível: "
                                        + entry.getName()
                        );

                        return false;
                    }

                    File output =
                            new File(
                                    destination,
                                    entry.getName()
                            );

                    if (!isInsideDestination(
                            destination,
                            output
                    )) {
                        Log.e(
                                TAG,
                                "Caminho TAR inválido: "
                                        + entry.getName()
                        );

                        return false;
                    }

                    if (listener != null) {
                        output = listener.onExtractFile(
                                output,
                                entry.getSize()
                        );

                        if (output == null) {
                            continue;
                        }

                        if (!isInsideDestination(
                                destination,
                                output
                        )) {
                            Log.e(
                                    TAG,
                                    "Listener retornou caminho inválido"
                            );

                            return false;
                        }
                    }

                    if (entry.isDirectory()) {
                        if (!output.exists()
                                && !output.mkdirs()) {
                            Log.e(
                                    TAG,
                                    "Falha ao criar diretório: "
                                            + output
                            );

                            return false;
                        }
                    }
                    else {
                        File parent = output.getParentFile();

                        if (parent != null
                                && !parent.exists()
                                && !parent.mkdirs()) {
                            Log.e(
                                    TAG,
                                    "Falha ao criar diretório pai: "
                                            + parent
                            );

                            return false;
                        }

                        if (entry.isSymbolicLink()) {
                            FileUtils.symlink(
                                    entry.getLinkName(),
                                    output.getAbsolutePath()
                            );
                        }
                        else {
                            try (
                                    BufferedOutputStream outStream =
                                            new BufferedOutputStream(
                                                    new FileOutputStream(output),
                                                    StreamUtils.BUFFER_SIZE
                                            )
                            ) {
                                if (!StreamUtils.copy(
                                        tar,
                                        outStream
                                )) {
                                    Log.e(
                                            TAG,
                                            "Falha ao gravar: " + output
                                    );

                                    return false;
                                }

                                outStream.flush();
                            }
                        }
                    }

                    FileUtils.chmod(output, 0771);
                }

                return true;
            }
        }
        catch (Exception e) {
            Log.e(TAG, "Falha durante extração TAR/XZ/ZSTD", e);
            return false;
        }
    }

    private static InputStream getCompressorInputStream(
            Type type,
            InputStream source
    ) throws IOException {

        if (type == Type.XZ) {
            return new XZCompressorInputStream(source);
        }

        if (type == Type.ZSTD) {
            return new ZstdCompressorInputStream(source);
        }

        throw new IOException(
                "Tipo de compressão não suportado: " + type
        );
    }

    private static OutputStream getCompressorOutputStream(
            Type type,
            File destination,
            int level
    ) throws IOException {

        if (type == Type.XZ) {
            return new XZCompressorOutputStream(
                    new BufferedOutputStream(
                            new FileOutputStream(destination),
                            StreamUtils.BUFFER_SIZE
                    ),
                    level
            );
        }

        if (type == Type.ZSTD) {
            return new ZstdCompressorOutputStream(
                    new BufferedOutputStream(
                            new FileOutputStream(destination),
                            StreamUtils.BUFFER_SIZE
                    ),
                    level
            );
        }

        throw new IOException(
                "Tipo de compressão não suportado: " + type
        );
    }
}
