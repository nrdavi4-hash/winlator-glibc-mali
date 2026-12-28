
package com.winlator.xserver;

import android.graphics.Bitmap;

import com.winlator.core.Callback;
import com.winlator.math.Mathf;
import com.winlator.renderer.GPUImage;
import com.winlator.renderer.Texture;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class Drawable extends XResource {

    public final short width;
    public final short height;
    public final Visual visual;

    private Texture texture = new Texture();
    private ByteBuffer data;

    private Runnable onDrawListener;
    private Callback<Drawable> onDestroyListener;

    public final Object renderLock = new Object();

    static {
        System.loadLibrary("winlator");
    }

    public Drawable(int id, int width, int height, Visual visual) {
        super(id);

        if (width <= 0 || height <= 0 ||
                width > Short.MAX_VALUE ||
                height > Short.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Invalid Drawable dimensions"
            );
        }

        long bufferSize = (long) width * height * 4L;

        if (bufferSize > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Drawable buffer too large"
            );
        }

        this.width = (short) width;
        this.height = (short) height;
        this.visual = visual;

        this.data = ByteBuffer.allocateDirect((int) bufferSize)
                .order(ByteOrder.LITTLE_ENDIAN);
    }

    public static Drawable fromBitmap(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            throw new IllegalArgumentException("Invalid Bitmap");
        }

        Drawable drawable = new Drawable(
                0,
                bitmap.getWidth(),
                bitmap.getHeight(),
                null
        );

        fromBitmap(bitmap, drawable.data);

        return drawable;
    }

    public Texture getTexture() {
        return texture;
    }

    public void setTexture(Texture texture) {
        if (texture == null) {
            throw new IllegalArgumentException("Texture cannot be null");
        }

        synchronized (renderLock) {
            if (texture instanceof GPUImage) {
                ByteBuffer virtualData =
                        ((GPUImage) texture).getVirtualData();

                if (virtualData == null) {
                    throw new IllegalStateException(
                            "GPUImage buffer is unavailable"
                    );
                }

                data = virtualData;
            }

            this.texture = texture;
        }
    }

    public ByteBuffer getData() {
        synchronized (renderLock) {
            return data;
        }
    }

    public void setData(ByteBuffer data) {
        if (data == null || !data.isDirect()) {
            throw new IllegalArgumentException(
                    "A direct ByteBuffer is required"
            );
        }

        synchronized (renderLock) {
            this.data = data;
        }
    }

    private short getStride() {
        if (texture instanceof GPUImage) {
            short stride = ((GPUImage) texture).getStride();

            if (stride > 0) {
                return stride;
            }
        }

        return width;
    }

    public Runnable getOnDrawListener() {
        return onDrawListener;
    }

    public void setOnDrawListener(Runnable onDrawListener) {
        this.onDrawListener = onDrawListener;
    }

    public Callback<Drawable> getOnDestroyListener() {
        return onDestroyListener;
    }

    public void setOnDestroyListener(
            Callback<Drawable> onDestroyListener) {
        this.onDestroyListener = onDestroyListener;
    }

    private static int clampDimension(
            int value,
            int minimum,
            int maximum) {

        return Math.max(minimum, Math.min(value, maximum));
    }

    private void finishDrawing() {
        if (data != null) {
            data.rewind();
        }

        texture.setNeedsUpdate(true);

        if (onDrawListener != null) {
            onDrawListener.run();
        }
    }

    public void drawImage(
            short srcX,
            short srcY,
            short dstX,
            short dstY,
            short imageWidth,
            short imageHeight,
            byte depth,
            ByteBuffer srcData,
            short totalWidth,
            short totalHeight) {

        if (srcData == null || imageWidth <= 0 ||
                imageHeight <= 0) {
            return;
        }

        synchronized (renderLock) {

            if (depth == 1) {

                if (srcX != 0 || srcY != 0) {
                    return;
                }

                drawBitmap(
                        imageWidth,
                        imageHeight,
                        srcData,
                        data
                );

            } else if (depth == 24 || depth == 32) {

                int dx = dstX;
                int dy = dstY;
                int sx = srcX;
                int sy = srcY;

                int w = imageWidth;
                int h = imageHeight;

                if (dx < 0) {
                    sx -= dx;
                    w += dx;
                    dx = 0;
                }

                if (dy < 0) {
                    sy -= dy;
                    h += dy;
                    dy = 0;
                }

                if (dx + w > width) {
                    w = width - dx;
                }

                if (dy + h > height) {
                    h = height - dy;
                }

                if (sx < 0 || sy < 0 ||
                        sx + w > totalWidth ||
                        sy + h > totalHeight ||
                        w <= 0 || h <= 0) {
                    return;
                }

                copyArea(
                        (short) sx,
                        (short) sy,
                        (short) dx,
                        (short) dy,
                        (short) w,
                        (short) h,
                        totalWidth,
                        getStride(),
                        srcData,
                        data
                );

            } else {
                return;
            }

            srcData.rewind();
            finishDrawing();
        }
    }

    public ByteBuffer getImage(
            short x,
            short y,
            short imageWidth,
            short imageHeight) {

        if (imageWidth <= 0 || imageHeight <= 0) {
            return ByteBuffer.allocateDirect(0);
        }

        int sx = x;
        int sy = y;
        int w = imageWidth;
        int h = imageHeight;

        if (sx < 0) {
            w += sx;
            sx = 0;
        }

        if (sy < 0) {
            h += sy;
            sy = 0;
        }

        if (sx >= width || sy >= height ||
                w <= 0 || h <= 0) {
            return ByteBuffer.allocateDirect(0);
        }

        w = Math.min(w, width - sx);
        h = Math.min(h, height - sy);

        long size = (long) w * h * 4L;

        if (size > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Image too large");
        }

        ByteBuffer dstData = ByteBuffer.allocateDirect((int) size)
                .order(ByteOrder.LITTLE_ENDIAN);

        synchronized (renderLock) {

            copyArea(
                    (short) sx,
                    (short) sy,
                    (short) 0,
                    (short) 0,
                    (short) w,
                    (short) h,
                    getStride(),
                    (short) w,
                    data,
                    dstData
            );

            data.rewind();
            dstData.rewind();
        }

        return dstData;
    }

    public void copyArea(
            short srcX,
            short srcY,
            short dstX,
            short dstY,
            short copyWidth,
            short copyHeight,
            Drawable drawable) {

        copyArea(
                srcX,
                srcY,
                dstX,
                dstY,
                copyWidth,
                copyHeight,
                drawable,
                GraphicsContext.Function.COPY
        );
    }

    public void copyArea(
            short srcX,
            short srcY,
            short dstX,
            short dstY,
            short copyWidth,
            short copyHeight,
            Drawable drawable,
            GraphicsContext.Function gcFunction) {

        if (drawable == null || gcFunction == null ||
                copyWidth <= 0 || copyHeight <= 0) {
            return;
        }

        int sx = srcX;
        int sy = srcY;
        int dx = dstX;
        int dy = dstY;
        int w = copyWidth;
        int h = copyHeight;

        if (sx < 0) {
            dx -= sx;
            w += sx;
            sx = 0;
        }

        if (sy < 0) {
            dy -= sy;
            h += sy;
            sy = 0;
        }

        if (dx < 0) {
            sx -= dx;
            w += dx;
            dx = 0;
        }

        if (dy < 0) {
            sy -= dy;
            h += dy;
            dy = 0;
        }

        if (sx >= drawable.width || sy >= drawable.height ||
                dx >= width || dy >= height) {
            return;
        }

        w = Math.min(w, drawable.width - sx);
        w = Math.min(w, width - dx);

        h = Math.min(h, drawable.height - sy);
        h = Math.min(h, height - dy);

        if (w <= 0 || h <= 0) {
            return;
        }

        synchronized (renderLock) {

            if (drawable == this) {

                if (gcFunction == GraphicsContext.Function.COPY) {
                    copyArea(
                            (short) sx, (short) sy,
                            (short) dx, (short) dy,
                            (short) w, (short) h,
                            getStride(), getStride(),
                            data, data
                    );
                } else {
                    copyAreaOp(
                            (short) sx, (short) sy,
                            (short) dx, (short) dy,
                            (short) w, (short) h,
                            getStride(), getStride(),
                            data, data,
                            gcFunction.ordinal()
                    );
                }

            } else {

                synchronized (drawable.renderLock) {

                    if (gcFunction == GraphicsContext.Function.COPY) {

                        copyArea(
                                (short) sx, (short) sy,
                                (short) dx, (short) dy,
                                (short) w, (short) h,
                                drawable.getStride(),
                                getStride(),
                                drawable.data,
                                data
                        );

                    } else {

                        copyAreaOp(
                                (short) sx, (short) sy,
                                (short) dx, (short) dy,
                                (short) w, (short) h,
                                drawable.getStride(),
                                getStride(),
                                drawable.data,
                                data,
                                gcFunction.ordinal()
                        );
                    }

                    drawable.data.rewind();
                }
            }

            finishDrawing();
        }
    }

    public void fillColor(int color) {
        fillRect(0, 0, width, height, color);
    }

    public void fillRect(
            int x,
            int y,
            int rectWidth,
            int rectHeight,
            int color) {

        if (rectWidth <= 0 || rectHeight <= 0) {
            return;
        }

        int dx = x;
        int dy = y;
        int w = rectWidth;
        int h = rectHeight;

        if (dx < 0) {
            w += dx;
            dx = 0;
        }

        if (dy < 0) {
            h += dy;
            dy = 0;
        }

        if (dx >= width || dy >= height) {
            return;
        }

        w = Math.min(w, width - dx);
        h = Math.min(h, height - dy);

        if (w <= 0 || h <= 0) {
            return;
        }

        synchronized (renderLock) {

            fillRect(
                    (short) dx,
                    (short) dy,
                    (short) w,
                    (short) h,
                    color,
                    getStride(),
                    data
            );

            finishDrawing();
        }
    }

    public void drawLines(int color, int lineWidth, short... points) {

        if (points == null || points.length < 4 ||
                lineWidth <= 0) {
            return;
        }

        for (int i = 2; i + 1 < points.length; i += 2) {

            drawLine(
                    points[i - 2],
                    points[i - 1],
                    points[i],
                    points[i + 1],
                    color,
                    lineWidth
            );
        }
    }

    public void drawLine(
            int x0,
            int y0,
            int x1,
            int y1,
            int color,
            int lineWidth) {

        if (lineWidth <= 0 || lineWidth > Short.MAX_VALUE) {
            return;
        }

        int maxX = width - lineWidth;
        int maxY = height - lineWidth;

        if (maxX < 0 || maxY < 0) {
            return;
        }

        x0 = clampDimension(x0, 0, maxX);
        y0 = clampDimension(y0, 0, maxY);
        x1 = clampDimension(x1, 0, maxX);
        y1 = clampDimension(y1, 0, maxY);

        synchronized (renderLock) {

            drawLine(
                    (short) x0,
                    (short) y0,
                    (short) x1,
                    (short) y1,
                    color,
                    (short) lineWidth,
                    getStride(),
                    data
            );

            finishDrawing();
        }
    }

    public void drawAlphaMaskedBitmap(
            byte foreRed,
            byte foreGreen,
            byte foreBlue,
            byte backRed,
            byte backGreen,
            byte backBlue,
            Drawable srcDrawable,
            Drawable maskDrawable) {

        if (srcDrawable == null || maskDrawable == null) {
            return;
        }

        if (srcDrawable.width != width ||
                srcDrawable.height != height ||
                maskDrawable.width != width ||
                maskDrawable.height != height) {
            return;
        }

        synchronized (renderLock) {

            synchronized (srcDrawable.renderLock) {

                synchronized (maskDrawable.renderLock) {

                    drawAlphaMaskedBitmap(
                            foreRed,
                            foreGreen,
                            foreBlue,
                            backRed,
                            backGreen,
                            backBlue,
                            srcDrawable.data,
                            maskDrawable.data,
                            data
                    );

                    srcDrawable.data.rewind();
                    maskDrawable.data.rewind();

                    finishDrawing();
                }
            }
        }
    }

    /* =====================================================
     * JNI METHODS
     * All native methods are static.
     * JNI second parameter is therefore jclass.
     * ===================================================== */

    private static native void drawBitmap(
            short width,
            short height,
            ByteBuffer srcData,
            ByteBuffer dstData
    );

    private static native void drawAlphaMaskedBitmap(
            byte foreRed,
            byte foreGreen,
            byte foreBlue,
            byte backRed,
            byte backGreen,
            byte backBlue,
            ByteBuffer srcData,
            ByteBuffer maskData,
            ByteBuffer dstData
    );

    private static native void copyArea(
            short srcX,
            short srcY,
            short dstX,
            short dstY,
            short width,
            short height,
            short srcStride,
            short dstStride,
            ByteBuffer srcData,
            ByteBuffer dstData
    );

    private static native void copyAreaOp(
            short srcX,
            short srcY,
            short dstX,
            short dstY,
            short width,
            short height,
            short srcStride,
            short dstStride,
            ByteBuffer srcData,
            ByteBuffer dstData,
            int gcFunction
    );

    private static native void fillRect(
            short x,
            short y,
            short width,
            short height,
            int color,
            short stride,
            ByteBuffer data
    );

    private static native void drawLine(
            short x0,
            short y0,
            short x1,
            short y1,
            int color,
            short lineWidth,
            short stride,
            ByteBuffer data
    );

    private static native void fromBitmap(
            Bitmap bitmap,
            ByteBuffer data
    );
}
