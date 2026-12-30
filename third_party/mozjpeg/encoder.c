/* mozjpeg behind one JNI function. See build.sh. */
#include <setjmp.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include "jpeglib.h"

struct failure { struct jpeg_error_mgr base; jmp_buf back; };
static void fail(j_common_ptr c) { longjmp(((struct failure *)c->err)->back, 1); }
static void say_nothing(j_common_ptr c) { (void)c; }

/* A baseline JPEG: progressive ones are 2 % lighter, but take twice as long to write and to open. Returns 0 when it fails. */
static unsigned long encode(const uint8_t *rgba, int width, int height, int stride, int quality, unsigned char **out) {
    struct jpeg_compress_struct c;
    struct failure error;
    unsigned long size = 0;
    *out = NULL;
    c.err = jpeg_std_error(&error.base);
    error.base.error_exit = fail;
    error.base.output_message = say_nothing;
    jpeg_create_compress(&c);
    if (setjmp(error.back)) {
        jpeg_destroy_compress(&c);
        free(*out);
        *out = NULL;
        return 0;
    }
    jpeg_mem_dest(&c, out, &size);
    c.image_width = width;
    c.image_height = height;
    c.input_components = 4;
    c.in_color_space = JCS_EXT_RGBA;
    jpeg_set_defaults(&c);
    jpeg_set_quality(&c, quality, TRUE);
    /* Same color resolution as Android's encoder. */
    c.comp_info[0].h_samp_factor = c.comp_info[0].v_samp_factor = 2;
    for (int i = 1; i < 3; i++) c.comp_info[i].h_samp_factor = c.comp_info[i].v_samp_factor = 1;
    c.optimize_coding = TRUE;
    jpeg_c_set_bool_param(&c, JBOOLEAN_OPTIMIZE_SCANS, FALSE);
    c.scan_info = NULL;
    c.num_scans = 0;
    jpeg_start_compress(&c, TRUE);
    while (c.next_scanline < c.image_height) {
        JSAMPROW rows[16];
        int n = 0;
        for (; n < 16 && c.next_scanline + n < c.image_height; n++) rows[n] = (JSAMPROW)(rgba + (size_t)(c.next_scanline + n) * stride);
        jpeg_write_scanlines(&c, rows, n);
    }
    jpeg_finish_compress(&c);
    jpeg_destroy_compress(&c);
    return size;
}

#ifdef COMMAND_LINE
/* encoder in.rgba width height quality out.jpg */
int main(int count, char **a) {
    if (count != 6) return 3;
    int width = atoi(a[2]), height = atoi(a[3]);
    size_t bytes = (size_t)width * height * 4;
    uint8_t *pixels = malloc(bytes);
    FILE *f = fopen(a[1], "rb");
    if (!pixels || !f || fread(pixels, 1, bytes, f) != bytes) return 2;
    fclose(f);
    unsigned char *out;
    unsigned long size = encode(pixels, width, height, width * 4, atoi(a[4]), &out);
    if (!size || !(f = fopen(a[5], "wb"))) return 1;
    fwrite(out, 1, size, f);
    fclose(f);
    free(out);
    free(pixels);
    return 0;
}
#else
#include <android/bitmap.h>
#include <jni.h>

/* Null when the picture has another format than ARGB_8888 or when memory runs out. */
JNIEXPORT jbyteArray JNICALL Java_fr_bajou_data_compress_Mozjpeg_write(JNIEnv *env, jobject self, jobject bitmap, jint quality) {
    AndroidBitmapInfo info;
    void *pixels;
    (void)self;
    if (AndroidBitmap_getInfo(env, bitmap, &info) || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels)) return NULL;
    unsigned char *out;
    unsigned long size = encode(pixels, info.width, info.height, info.stride, quality, &out);
    AndroidBitmap_unlockPixels(env, bitmap);
    if (!size) return NULL;
    jbyteArray result = (*env)->NewByteArray(env, size);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, size, (const jbyte *)out);
    free(out);
    return result;
}
#endif
