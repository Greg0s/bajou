/* One JPEG encoder behind a small JNI door. Built once with mozjpeg and once with jpegli. */
#include <setjmp.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#ifdef JPEGLI
#include "lib/jpegli/encode.h"
#define J(name) jpegli_##name
#define NAME(x) Java_fr_magicwand_essai_Jpegli_##x
#else
#include "jpeglib.h"
#define J(name) jpeg_##name
#define NAME(x) Java_fr_magicwand_essai_Mozjpeg_##x
#endif

struct failure { struct jpeg_error_mgr base; jmp_buf back; };
static void fail(j_common_ptr c) { longjmp(((struct failure *)c->err)->back, 1); }

/* mode 0: the encoder's best. mode 1: progressive without the search for the best scans. mode 2: baseline, the quickest to open. */
unsigned long encode(const uint8_t *rgba, int width, int height, int stride, int quality, int mode, unsigned char **out) {
    struct jpeg_compress_struct c;
    struct failure error;
    unsigned long size = 0;
    *out = NULL;
    c.err = J(std_error)(&error.base);
    error.base.error_exit = fail;
    if (setjmp(error.back)) { error.base.output_message((j_common_ptr)&c); J(destroy_compress)(&c); free(*out); *out = NULL; return 0; }
    J(create_compress)(&c);
    J(mem_dest)(&c, out, &size);
    c.image_width = width;
    c.image_height = height;
#ifdef JPEGLI
    /* It does not read RGBA. */
    c.input_components = 3;
    c.in_color_space = JCS_RGB;
    uint8_t *line = malloc((size_t)width * 3);
#else
    c.input_components = 4;
    c.in_color_space = JCS_EXT_RGBA;
#endif
    J(set_defaults)(&c);
    J(set_quality)(&c, quality, TRUE);
    /* Same color resolution as Android's encoder. */
    c.comp_info[0].h_samp_factor = c.comp_info[0].v_samp_factor = 2;
    for (int i = 1; i < 3; i++) c.comp_info[i].h_samp_factor = c.comp_info[i].v_samp_factor = 1;
    c.optimize_coding = TRUE;
#ifdef JPEGLI
    jpegli_set_progressive_level(&c, mode == 2 ? 0 : 2);
#else
    if (mode >= 1) jpeg_c_set_bool_param(&c, JBOOLEAN_OPTIMIZE_SCANS, FALSE);
    if (mode == 1) jpeg_simple_progression(&c);
    if (mode == 2) { c.scan_info = NULL; c.num_scans = 0; }
#endif
    J(start_compress)(&c, TRUE);
    while (c.next_scanline < c.image_height) {
#ifdef JPEGLI
        const uint8_t *from = rgba + (size_t)c.next_scanline * stride;
        for (int x = 0; x < width; x++) { line[3 * x] = from[4 * x]; line[3 * x + 1] = from[4 * x + 1]; line[3 * x + 2] = from[4 * x + 2]; }
        jpegli_write_scanlines(&c, &line, 1);
#else
        JSAMPROW rows[16];
        int n = 0;
        for (; n < 16 && c.next_scanline + n < c.image_height; n++) rows[n] = (JSAMPROW)(rgba + (size_t)(c.next_scanline + n) * stride);
        jpeg_write_scanlines(&c, rows, n);
#endif
    }
#ifdef JPEGLI
    free(line);
#endif
    J(finish_compress)(&c);
    J(destroy_compress)(&c);
    return size;
}

#ifdef MAIN
#include <time.h>
/* encoder in.rgba width height quality mode out.jpg */
int main(int n, char **a) {
    int w = atoi(a[2]), h = atoi(a[3]);
    uint8_t *p = malloc((size_t)w * h * 4);
    FILE *f = fopen(a[1], "rb"); if (fread(p, 4, (size_t)w * h, f) != (size_t)w * h) return 2; fclose(f);
    unsigned char *o; unsigned long s = encode(p, w, h, w * 4, atoi(a[4]), atoi(a[5]), &o);
    if (!s) return 1;
    f = fopen(a[6], "wb"); fwrite(o, 1, s, f); fclose(f);
    printf("%lu bytes\n", s);
    return 0;
}
#else
#include <android/bitmap.h>
#include <jni.h>
JNIEXPORT jbyteArray JNICALL NAME(encode)(JNIEnv *env, jobject self, jobject bitmap, jint quality, jint mode) {
    AndroidBitmapInfo info;
    void *pixels;
    if (AndroidBitmap_getInfo(env, bitmap, &info) || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels)) return NULL;
    unsigned char *out;
    unsigned long size = encode(pixels, info.width, info.height, info.stride, quality, mode, &out);
    AndroidBitmap_unlockPixels(env, bitmap);
    if (!size) return NULL;
    jbyteArray result = (*env)->NewByteArray(env, size);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, size, (const jbyte *)out);
    free(out);
    return result;
}
#endif
