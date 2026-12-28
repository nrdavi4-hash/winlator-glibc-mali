
package com.winlator.renderer;

import androidx.annotation.Keep;

import com.winlator.xserver.Drawable;

import java.nio.ByteBuffer;

public class GPUImage extends Texture {

    private long hardwareBufferPtr = 0;
    private long imageKHRPtr = 0;

    private ByteBuffer virtualData;

    private short stride = 0;

    private static volatile boolean supported = false;

    static {
        System.loadLibrary("winlator");
    }

    public GPUImage(short width, short height) {

        if (width <= 0 || height <= 0) {
            return;
        }

        hardwareBufferPtr = createHardwareBuffer(width, height);

        if (hardwareBufferPtr != 0) {
            virtualData = lockHardwareBuffer(hardwareBufferPtr);
        }
    }

    @Override
    public void allocateTexture(
            short width,
            short height,
            ByteBuffer data
    ) {

        if (isAllocated()) {
            return;
        }

        if (hardwareBufferPtr == 0) {
            return;
        }

        if (width <= 0 || height <= 0) {
            return;
        }

        if (virtualData == null) {
            return;
        }

        super.allocateTexture(width, height, null);

        if (!isAllocated()) {
            return;
        }

        imageKHRPtr = createImageKHR(
                hardwareBufferPtr,
                textureId
        );
    }

    @Override
    public void updateFromDrawable(Drawable drawable) {

        if (drawable == null) {
            return;
        }

        if (hardwareBufferPtr == 0) {
            return;
        }

        if (!isAllocated()) {
            allocateTexture(
                    drawable.width,
                    drawable.height,
                    null
            );
        }

        if (imageKHRPtr == 0) {
            return;
        }

        needsUpdate = false;
    }

    public short getStride() {
        return stride;
    }

    @Keep
    private void setStride(short stride) {
        this.stride = stride;
    }

    public ByteBuffer getVirtualData() {
        return virtualData;
    }

    public long getHardwareBufferPtr() {
        return hardwareBufferPtr;
    }

    public long getImageKHRPtr() {
        return imageKHRPtr;
    }

    @Override
    public void destroy() {

        if (imageKHRPtr != 0) {

            destroyImageKHR(imageKHRPtr);

            imageKHRPtr = 0;
        }

        if (hardwareBufferPtr != 0) {

            destroyHardwareBuffer(hardwareBufferPtr);

            hardwareBufferPtr = 0;
        }

        virtualData = null;

        stride = 0;

        super.destroy();
    }

    public static boolean isSupported() {
        return supported;
    }

    public static synchronized void checkIsSupported() {

        final short size = 8;

        GPUImage gpuImage = new GPUImage(size, size);

        try {

            gpuImage.allocateTexture(
                    size,
                    size,
                    null
            );

            supported =
                    gpuImage.hardwareBufferPtr != 0 &&
                    gpuImage.imageKHRPtr != 0 &&
                    gpuImage.virtualData != null;

        } catch (Exception e) {

            supported = false;

        } finally {

            gpuImage.destroy();
        }
    }

    private native long createHardwareBuffer(
            short width,
            short height
    );

    private native void destroyHardwareBuffer(
            long hardwareBufferPtr
    );

    private native ByteBuffer lockHardwareBuffer(
            long hardwareBufferPtr
    );

    private native long createImageKHR(
            long hardwareBufferPtr,
            int textureId
    );

    private native void destroyImageKHR(
            long imageKHRPtr
    );
}
