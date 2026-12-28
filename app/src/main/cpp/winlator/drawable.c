
#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <stdlib.h>
#include <stdbool.h>
#include <limits.h>

#include <android/bitmap.h>
#include <android/log.h>

#define WHITE 0x00ffffff
#define BLACK 0x00000000

#define LOG_TAG "WinlatorDrawable"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

enum GCFunction {
    GCF_CLEAR,
    GCF_AND,
    GCF_AND_REVERSE,
    GCF_COPY,
    GCF_AND_INVERTED,
    GCF_NO_OP,
    GCF_XOR,
    GCF_OR,
    GCF_NOR,
    GCF_EQUIV,
    GCF_INVERT,
    GCF_OR_REVERSE,
    GCF_COPY_INVERTED,
    GCF_OR_INVERTED,
    GCF_NAND,
    GCF_SET
};

/* =========================================================
 * BUFFER UTILITIES
 * ========================================================= */

static uint8_t *getBuffer(
        JNIEnv *env,
        jobject buffer,
        jlong *capacity) {

    if (!buffer) return NULL;

    uint8_t *address =
        (uint8_t *)(*env)->GetDirectBufferAddress(env, buffer);

    jlong length =
        (*env)->GetDirectBufferCapacity(env, buffer);

    if (!address || length < 0) return NULL;

    if (capacity) *capacity = length;

    return address;
}

static bool validRegion(
        jlong capacity,
        jlong offset,
        jlong length) {

    if (capacity < 0 || offset < 0 || length < 0)
        return false;

    if (offset > capacity)
        return false;

    return length <= capacity - offset;
}

/* =========================================================
 * COLOR UTILITIES
 * Internal pixel layout: BGRA
 * ========================================================= */

static int packColor(int8_t r, int8_t g, int8_t b) {

    return (((uint8_t)r) << 16) |
           (((uint8_t)g) << 8) |
           ((uint8_t)b);
}

static void unpackColor(int color, uint8_t *rgba) {

    rgba[0] = color & 0xff;
    rgba[1] = (color >> 8) & 0xff;
    rgba[2] = (color >> 16) & 0xff;
    rgba[3] = 255;
}

/* =========================================================
 * BITMAP UTILITIES
 * ========================================================= */

static int getBitmapBytePad(int width) {

    if (width <= 0 || width > INT_MAX - 31)
        return 0;

    return ((width + 31) >> 5) << 2;
}

static int8_t getBit(const uint8_t *line, int x) {

    uint8_t mask = (uint8_t)(1u << (x & 7));

    return (line[x >> 3] & mask) ? 1 : 0;
}

/* =========================================================
 * GRAPHICS OPERATIONS
 * ========================================================= */

static int setPixelOp(
        int srcColor,
        int dstColor,
        enum GCFunction gcFunction) {

    switch (gcFunction) {

        case GCF_CLEAR:
            return BLACK;

        case GCF_AND:
            return srcColor & dstColor;

        case GCF_AND_REVERSE:
            return srcColor & ~dstColor;

        case GCF_COPY:
            return srcColor;

        case GCF_AND_INVERTED:
            return ~srcColor & dstColor;

        case GCF_XOR:
            return srcColor ^ dstColor;

        case GCF_OR:
            return srcColor | dstColor;

        case GCF_NOR:
            return ~(srcColor | dstColor);

        case GCF_EQUIV:
            return ~(srcColor ^ dstColor);

        case GCF_INVERT:
            return ~dstColor;

        case GCF_OR_REVERSE:
            return srcColor | ~dstColor;

        case GCF_COPY_INVERTED:
            return ~srcColor;

        case GCF_OR_INVERTED:
            return ~srcColor | dstColor;

        case GCF_NAND:
            return ~(srcColor & dstColor);

        case GCF_SET:
            return WHITE;

        case GCF_NO_OP:
        default:
            return dstColor;
    }
}

/* =========================================================
 * DRAW BITMAP
 * ========================================================= */

JNIEXPORT void JNICALL
Java_com_winlator_xserver_Drawable_drawBitmap(
        JNIEnv *env,
        jclass obj,
        jshort width,
        jshort height,
        jobject srcData,
        jobject dstData) {

    (void)obj;

    if (width <= 0 || height <= 0)
        return;

    jlong srcCapacity, dstCapacity;

    uint8_t *src = getBuffer(env, srcData, &srcCapacity);
    uint8_t *dst = getBuffer(env, dstData, &dstCapacity);

    if (!src || !dst)
        return;

    int srcStride = getBitmapBytePad(width);

    if (srcStride <= 0)
        return;

    jlong requiredSrc = (jlong)srcStride * height;
    jlong requiredDst = (jlong)width * height * 4;

    if (!validRegion(srcCapacity, 0, requiredSrc) ||
        !validRegion(dstCapacity, 0, requiredDst))
        return;

    for (int y = 0; y < height; y++) {

        const uint8_t *srcLine =
            src + (jlong)y * srcStride;

        uint32_t *dstLine =
            (uint32_t *)(dst + (jlong)y * width * 4);

        for (int x = 0; x < width; x++) {

            dstLine[x] = getBit(srcLine, x)
                ? 0xffffffffu
                : 0xff000000u;
        }
    }
}

/* =========================================================
 * COPY AREA
 * ========================================================= */

JNIEXPORT void JNICALL
Java_com_winlator_xserver_Drawable_copyArea(
        JNIEnv *env,
        jclass obj,
        jshort srcX,
        jshort srcY,
        jshort dstX,
        jshort dstY,
        jshort width,
        jshort height,
        jshort srcStride,
        jshort dstStride,
        jobject srcData,
        jobject dstData) {

    (void)obj;

    if (width <= 0 || height <= 0 ||
        srcX < 0 || srcY < 0 ||
        dstX < 0 || dstY < 0 ||
        srcStride <= 0 || dstStride <= 0)
        return;

    if ((int)srcX + width > srcStride ||
        (int)dstX + width > dstStride)
        return;

    jlong srcCapacity, dstCapacity;

    uint8_t *src = getBuffer(env, srcData, &srcCapacity);
    uint8_t *dst = getBuffer(env, dstData, &dstCapacity);

    if (!src || !dst)
        return;

    jlong rowBytes = (jlong)width * 4;

    jlong srcStart =
        ((jlong)srcY * srcStride + srcX) * 4;

    jlong dstStart =
        ((jlong)dstY * dstStride + dstX) * 4;

    jlong srcEnd =
        srcStart + ((jlong)(height - 1) * srcStride * 4)
        + rowBytes;

    jlong dstEnd =
        dstStart + ((jlong)(height - 1) * dstStride * 4)
        + rowBytes;

    if (!validRegion(srcCapacity, srcStart, srcEnd - srcStart) ||
        !validRegion(dstCapacity, dstStart, dstEnd - dstStart))
        return;

    bool sameBuffer = src == dst;

    int start = 0;
    int end = height;
    int step = 1;

    if (sameBuffer && dstStart > srcStart) {
        start = height - 1;
        end = -1;
        step = -1;
    }

    for (int y = start; y != end; y += step) {

        uint8_t *srcRow =
            src + srcStart + (jlong)y * srcStride * 4;

        uint8_t *dstRow =
            dst + dstStart + (jlong)y * dstStride * 4;

        memmove(dstRow, srcRow, (size_t)rowBytes);
    }
}

/* =========================================================
 * COPY AREA WITH GRAPHICS OPERATION
 * ========================================================= */

JNIEXPORT void JNICALL
Java_com_winlator_xserver_Drawable_copyAreaOp(
        JNIEnv *env,
        jclass obj,
        jshort srcX,
        jshort srcY,
        jshort dstX,
        jshort dstY,
        jshort width,
        jshort height,
        jshort srcStride,
        jshort dstStride,
        jobject srcData,
        jobject dstData,
        jint gcFunction) {

    (void)obj;

    if (width <= 0 || height <= 0 ||
        srcX < 0 || srcY < 0 ||
        dstX < 0 || dstY < 0 ||
        srcStride <= 0 || dstStride <= 0)
        return;

    if ((int)srcX + width > srcStride ||
        (int)dstX + width > dstStride)
        return;

    jlong srcCapacity, dstCapacity;

    uint8_t *src = getBuffer(env, srcData, &srcCapacity);
    uint8_t *dst = getBuffer(env, dstData, &dstCapacity);

    if (!src || !dst)
        return;

    jlong srcStart =
        ((jlong)srcY * srcStride + srcX) * 4;

    jlong dstStart =
        ((jlong)dstY * dstStride + dstX) * 4;

    jlong rowBytes = (jlong)width * 4;

    jlong srcEnd =
        srcStart + ((jlong)(height - 1) * srcStride * 4)
        + rowBytes;

    jlong dstEnd =
        dstStart + ((jlong)(height - 1) * dstStride * 4)
        + rowBytes;

    if (!validRegion(srcCapacity, srcStart, srcEnd - srcStart) ||
        !validRegion(dstCapacity, dstStart, dstEnd - dstStart))
        return;

    if (gcFunction < GCF_CLEAR || gcFunction > GCF_SET)
        return;

    /*
     * If source and destination overlap, process in the
     * appropriate vertical direction.
     */
    int start = 0;
    int end = height;
    int step = 1;

    if (src == dst && dstStart > srcStart) {
        start = height - 1;
        end = -1;
        step = -1;
    }

    for (int y = start; y != end; y += step) {

        for (int x = 0; x < width; x++) {

            jlong si =
                srcStart + ((jlong)y * srcStride + x) * 4;

            jlong di =
                dstStart + ((jlong)y * dstStride + x) * 4;

            int srcColor =
                ((int)src[si + 2] << 16) |
                ((int)src[si + 1] << 8) |
                src[si];

            int dstColor =
                ((int)dst[di + 2] << 16) |
                ((int)dst[di + 1] << 8) |
                dst[di];

            int result = setPixelOp(
                srcColor,
                dstColor,
                (enum GCFunction)gcFunction
            );

            dst[di] = result & 0xff;
            dst[di + 1] = (result >> 8) & 0xff;
            dst[di + 2] = (result >> 16) & 0xff;
        }
    }
}

/* =========================================================
 * FILL RECT
 * ========================================================= */

JNIEXPORT void JNICALL
Java_com_winlator_xserver_Drawable_fillRect(
        JNIEnv *env,
        jclass obj,
        jshort x,
        jshort y,
        jshort width,
        jshort height,
        jint color,
        jshort stride,
        jobject data) {

    (void)obj;

    if (x < 0 || y < 0 ||
        width <= 0 || height <= 0 ||
        stride <= 0)
        return;

    if ((int)x + width > stride)
        return;

    jlong capacity;

    uint8_t *dst = getBuffer(env, data, &capacity);

    if (!dst)
        return;

    uint8_t rgba[4];
    unpackColor(color, rgba);

    jlong rowBytes = (jlong)width * 4;

    for (int row = 0; row < height; row++) {

        jlong offset =
            ((jlong)(y + row) * stride + x) * 4;

        if (!validRegion(capacity, offset, rowBytes))
            return;

        uint8_t *line = dst + offset;

        for (int col = 0; col < width; col++) {
            memcpy(line + (jlong)col * 4, rgba, 4);
        }
    }
}

/* =========================================================
 * DRAW LINE
 * ========================================================= */

JNIEXPORT void JNICALL
Java_com_winlator_xserver_Drawable_drawLine(
        JNIEnv *env,
        jclass obj,
        jshort x0,
        jshort y0,
        jshort x1,
        jshort y1,
        jint color,
        jshort lineWidth,
        jshort stride,
        jobject data) {

    (void)obj;

    if (lineWidth <= 0 || stride <= 0)
        return;

    jlong capacity;

    uint8_t *dst = getBuffer(env, data, &capacity);

    if (!dst)
        return;

    if (capacity < 4)
        return;

    int dx = abs((int)x1 - (int)x0);
    int dy = -abs((int)y1 - (int)y0);

    int sx = x0 < x1 ? 1 : -1;
    int sy = y0 < y1 ? 1 : -1;

    int error = dx + dy;

    uint8_t rgba[4];
    unpackColor(color, rgba);

    /*
     * Infer available rows from the buffer capacity.
     * Each pixel occupies four bytes.
     */
    jlong totalPixels = capacity / 4;
    int maxRows = (int)(totalPixels / stride);

    if (maxRows <= 0)
        return;

    int brushWidth = lineWidth;

    while (true) {

        for (int i = 0; i < brushWidth; i++) {

            int px = (int)x0 + i;
            int py = (int)y0;

            if (px < 0 || px >= stride ||
                py < 0 || py >= maxRows)
                continue;

            jlong offset =
                ((jlong)py * stride + px) * 4;

            if (!validRegion(capacity, offset, 4))
                continue;

            memcpy(dst + offset, rgba, 4);
        }

        if (x0 == x1 && y0 == y1)
            break;

        int e2 = error * 2;

        if (e2 >= dy) {
            error += dy;
            x0 += sx;
        }

        if (e2 <= dx) {
            error += dx;
            y0 += sy;
        }
    }
}

/* =========================================================
 * ALPHA MASKED BITMAP
 * ========================================================= */

JNIEXPORT void JNICALL
Java_com_winlator_xserver_Drawable_drawAlphaMaskedBitmap(
        JNIEnv *env,
        jclass obj,
        jbyte foreRed,
        jbyte foreGreen,
        jbyte foreBlue,
        jbyte backRed,
        jbyte backGreen,
        jbyte backBlue,
        jobject srcData,
        jobject maskData,
        jobject dstData) {

    (void)obj;

    jlong srcCapacity, maskCapacity, dstCapacity;

    uint8_t *src = getBuffer(env, srcData, &srcCapacity);
    uint8_t *mask = getBuffer(env, maskData, &maskCapacity);
    uint8_t *dst = getBuffer(env, dstData, &dstCapacity);

    if (!src || !mask || !dst)
        return;

    jlong pixels = dstCapacity / 4;

    if (srcCapacity / 4 < pixels ||
        maskCapacity / 4 < pixels)
        return;

    int foreColor = packColor(
        foreRed, foreGreen, foreBlue
    );

    int backColor = packColor(
        backRed, backGreen, backBlue
    );

    for (jlong i = 0; i < pixels; i++) {

        uint32_t srcPixel;
        uint32_t maskPixel;

        memcpy(&srcPixel, src + i * 4, 4);
        memcpy(&maskPixel, mask + i * 4, 4);

        uint32_t result = 0;

        if ((maskPixel & 0x00ffffffu) == WHITE) {

            int color =
                ((srcPixel & 0x00ffffffu) == WHITE)
                ? foreColor
                : backColor;

            result = 0xff000000u | (uint32_t)color;
        }

        memcpy(dst + i * 4, &result, 4);
    }
}

/* =========================================================
 * BITMAP TO DRAWABLE
 * ========================================================= */

JNIEXPORT void JNICALL
Java_com_winlator_xserver_Drawable_fromBitmap(
        JNIEnv *env,
        jclass obj,
        jobject bitmap,
        jobject data) {

    (void)obj;

    if (!bitmap || !data)
        return;

    jlong capacity;

    uint8_t *dst = getBuffer(env, data, &capacity);

    if (!dst)
        return;

    AndroidBitmapInfo info;

    if (AndroidBitmap_getInfo(env, bitmap, &info) !=
        ANDROID_BITMAP_RESULT_SUCCESS) {
        LOGE("AndroidBitmap_getInfo failed");
        return;
    }

    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        LOGE("Unsupported bitmap format: %u", info.format);
        return;
    }

    if (info.width == 0 || info.height == 0 ||
        info.stride < info.width * 4)
        return;

    jlong required =
        (jlong)info.width * info.height * 4;

    if (!validRegion(capacity, 0, required))
        return;

    uint8_t *pixels = NULL;

    if (AndroidBitmap_lockPixels(
            env, bitmap, (void **)&pixels) !=
        ANDROID_BITMAP_RESULT_SUCCESS) {

        LOGE("AndroidBitmap_lockPixels failed");
        return;
    }

    if (!pixels) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return;
    }

    for (uint32_t y = 0; y < info.height; y++) {

        const uint8_t *srcRow =
            pixels + (jlong)y * info.stride;

        uint8_t *dstRow =
            dst + (jlong)y * info.width * 4;

        for (uint32_t x = 0; x < info.width; x++) {

            const uint8_t *s = srcRow + x * 4;
            uint8_t *d = dstRow + x * 4;

            /* RGBA -> BGRA */
            d[0] = s[2];
            d[1] = s[1];
            d[2] = s[0];
            d[3] = s[3];
        }
    }

    AndroidBitmap_unlockPixels(env, bitmap);
}

/* =========================================================
 * PIXMAP TO BITMAP
 * ========================================================= */

JNIEXPORT void JNICALL
Java_com_winlator_xserver_Pixmap_toBitmap(
        JNIEnv *env,
        jclass obj,
        jobject colorData,
        jobject maskData,
        jobject bitmap) {

    (void)obj;

    if (!colorData || !bitmap)
        return;

    jlong colorCapacity, maskCapacity = 0;

    uint8_t *color =
        getBuffer(env, colorData, &colorCapacity);

    uint8_t *mask = maskData
        ? getBuffer(env, maskData, &maskCapacity)
        : NULL;

    if (!color || (maskData && !mask))
        return;

    AndroidBitmapInfo info;

    if (AndroidBitmap_getInfo(env, bitmap, &info) !=
        ANDROID_BITMAP_RESULT_SUCCESS) {
        LOGE("AndroidBitmap_getInfo failed");
        return;
    }

    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        LOGE("Unsupported output bitmap format: %u", info.format);
        return;
    }

    if (info.width == 0 || info.height == 0 ||
        info.stride < info.width * 4)
        return;

    jlong required =
        (jlong)info.width * info.height * 4;

    if (!validRegion(colorCapacity, 0, required))
        return;

    if (mask &&
        !validRegion(maskCapacity, 0, required))
        return;

    uint8_t *pixels = NULL;

    if (AndroidBitmap_lockPixels(
            env, bitmap, (void **)&pixels) !=
        ANDROID_BITMAP_RESULT_SUCCESS) {

        LOGE("AndroidBitmap_lockPixels failed");
        return;
    }

    if (!pixels) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return;
    }

    for (uint32_t y = 0; y < info.height; y++) {

        uint8_t *dstRow =
            pixels + (jlong)y * info.stride;

        const uint8_t *srcRow =
            color + (jlong)y * info.width * 4;

        const uint8_t *maskRow = mask
            ? mask + (jlong)y * info.width * 4
            : NULL;

        for (uint32_t x = 0; x < info.width; x++) {

            const uint8_t *s = srcRow + x * 4;
            uint8_t *d = dstRow + x * 4;

            /* BGRA -> RGBA */
            d[0] = s[2];
            d[1] = s[1];
            d[2] = s[0];

            d[3] = maskRow
                ? maskRow[x * 4]
                : s[3];
        }
    }

    AndroidBitmap_unlockPixels(env, bitmap);
}
