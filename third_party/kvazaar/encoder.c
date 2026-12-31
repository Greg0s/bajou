/* kvazaar behind one JNI function. See build.sh. */
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "kvazaar.h"

/* A picture cut in tiles of the same size, as HEIC wants them. The last ones may go past its edges. */
struct layout { int width, height, stride, columns, rows, tile_width, tile_height; };
/* The numbers of H.265 for colors, written in the stream as they are: 2 when not said. Only the matrix changes the conversion. */
struct colors { int primaries, transfer, matrix; };
struct bytes { uint8_t *data; size_t size, room; };

static int add(struct bytes *b, const void *data, size_t size) {
    if (b->size + size > b->room) {
        size_t room = (b->size + size) * 2;
        uint8_t *bigger = realloc(b->data, room);
        if (!bigger) return 0;
        b->data = bigger;
        b->room = room;
    }
    memcpy(b->data + b->size, data, size);
    b->size += size;
    return 1;
}

static int least(int a, int b) { return a < b ? a : b; }
static uint8_t clamp(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }

/* BT.709 or BT.601, full range, on 16 bits: what phones write in HEIC. */
struct matrix { int yr, yg, yb, ur, ug, vg, vb, r, gu, gv, b; };
static const struct matrix BT709 = {13933, 46871, 4732, -7509, -25259, -29763, -3005, 103206, -12276, -30679, 121609};
static const struct matrix BT601 = {19595, 38470, 7471, -11058, -21710, -27439, -5329, 91881, -22553, -46802, 116130};

/* RGBA to YUV 4:2:0. Past the edges, the last pixels are repeated. */
static void read_tile(const uint8_t *rgba, const struct matrix *m, const struct layout *l, int index, kvz_picture *tile) {
    int left = index % l->columns * l->tile_width, top = index / l->columns * l->tile_height;
    for (int y = 0; y < l->tile_height; y += 2) for (int x = 0; x < l->tile_width; x += 2) {
        int red = 0, green = 0, blue = 0;
        for (int k = 0; k < 4; k++) {
            int dx = x + k % 2, dy = y + k / 2;
            const uint8_t *p = rgba + (size_t)least(top + dy, l->height - 1) * l->stride + (size_t)least(left + dx, l->width - 1) * 4;
            tile->y[dy * tile->stride + dx] = (m->yr * p[0] + m->yg * p[1] + m->yb * p[2] + 32768) >> 16;
            red += p[0]; green += p[1]; blue += p[2];
        }
        int at = y / 2 * (tile->stride / 2) + x / 2;
        tile->u[at] = clamp((m->ur * red + m->ug * green + 32768 * blue + (128 << 18) + (1 << 17)) >> 18);
        tile->v[at] = clamp((32768 * red + m->vg * green + m->vb * blue + (128 << 18) + (1 << 17)) >> 18);
    }
}

/* The way back, for the picture that a decoder will find. */
static void write_tile(uint8_t *rgba, const struct matrix *m, const struct layout *l, int index, const kvz_picture *tile) {
    int left = index % l->columns * l->tile_width, top = index / l->columns * l->tile_height;
    int width = least(l->tile_width, l->width - left), height = least(l->tile_height, l->height - top);
    for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
        uint8_t *p = rgba + (size_t)(top + y) * l->stride + (size_t)(left + x) * 4;
        int at = y / 2 * (tile->stride / 2) + x / 2;
        int c = tile->y[y * tile->stride + x] * 65536 + 32768, u = tile->u[at] - 128, v = tile->v[at] - 128;
        p[0] = clamp((c + m->r * v) >> 16);
        p[1] = clamp((c + m->gu * u + m->gv * v) >> 16);
        p[2] = clamp((c + m->b * u) >> 16);
        p[3] = 255;
    }
}

/* For each tile, its size on 4 bytes, then its H.265 stream. [decoded] may be null. Returns 0 when it fails. */
static int encode(const uint8_t *rgba, const struct layout *l, struct colors colors, int qp, uint8_t *decoded, struct bytes *out) {
    const struct matrix *m = colors.matrix == 1 ? &BT709 : &BT601;
    const kvz_api *api = kvz_api_get(8);
    kvz_config *config = api->config_alloc();
    kvz_encoder *encoder = NULL;
    /* The encoder stops the whole app on other sizes. */
    if (l->tile_width % 8 || l->tile_height % 8 || l->tile_width < 64 || l->tile_height < 64) return 0;
    int tiles = l->columns * l->rows, sent = 0, received = 0, ok = 0;
    char number[12];
    if (!config || !api->config_init(config)) goto end;
    snprintf(number, sizeof number, "%d", qp);
    config->width = l->tile_width;
    config->height = l->tile_height;
    config->vui.fullrange = 1;
    config->vui.colorprim = colors.primaries;
    config->vui.transfer = colors.transfer;
    config->vui.colormatrix = colors.matrix;
    /* Slower presets save 3 % at the same quality. */
    if (!api->config_parse(config, "preset", "ultrafast") || !api->config_parse(config, "period", "1") || !api->config_parse(config, "qp", number) ||
        !api->config_parse(config, "gop", "0") || !api->config_parse(config, "threads", "auto") || !api->config_parse(config, "hash", "none") || !api->config_parse(config, "info", "0")) goto end;
    encoder = api->encoder_open(config);
    if (!encoder) goto end;
    while (received < tiles) {
        kvz_picture *in = NULL, *seen = NULL;
        kvz_data_chunk *chunks = NULL;
        uint32_t size = 0;
        if (sent < tiles) {
            in = api->picture_alloc(l->tile_width, l->tile_height);
            if (!in) goto end;
            in->pts = sent;
            read_tile(rgba, m, l, sent++, in);
        }
        int done = api->encoder_encode(encoder, in, &chunks, &size, decoded ? &seen : NULL, NULL, NULL);
        int last = !in && !chunks;
        api->picture_free(in);
        int stored = done;
        if (stored && chunks) {
            uint8_t length[4] = {size >> 24, size >> 16, size >> 8, size};
            stored = add(out, length, 4);
            for (kvz_data_chunk *c = chunks; c && stored; c = c->next) stored = add(out, c->data, c->len);
            if (stored && decoded) {
                if (seen) write_tile(decoded, m, l, received, seen); else stored = 0;
            }
            received++;
        }
        api->chunk_free(chunks);
        api->picture_free(seen);
        if (!stored || last) goto end;
    }
    ok = 1;
end:
    if (encoder) api->encoder_close(encoder);
    if (config) api->config_destroy(config);
    return ok;
}

#ifdef COMMAND_LINE
/* encoder in.rgba width height tile-width tile-height qp primaries transfer matrix out.tiles [decoded.rgba] */
int main(int count, char **a) {
    if (count < 11) return 3;
    struct layout l = {.width = atoi(a[2]), .height = atoi(a[3]), .tile_width = atoi(a[4]), .tile_height = atoi(a[5])};
    l.stride = l.width * 4;
    l.columns = (l.width + l.tile_width - 1) / l.tile_width;
    l.rows = (l.height + l.tile_height - 1) / l.tile_height;
    size_t size = (size_t)l.stride * l.height;
    uint8_t *pixels = malloc(size), *decoded = count > 11 ? malloc(size) : NULL;
    FILE *f = fopen(a[1], "rb");
    if (!pixels || !f || fread(pixels, 1, size, f) != size) return 2;
    fclose(f);
    struct bytes out = {0};
    if (!encode(pixels, &l, (struct colors){atoi(a[7]), atoi(a[8]), atoi(a[9])}, atoi(a[6]), decoded, &out) || !(f = fopen(a[10], "wb"))) return 1;
    fwrite(out.data, 1, out.size, f);
    fclose(f);
    if (decoded && (f = fopen(a[11], "wb"))) { fwrite(decoded, 1, size, f); fclose(f); }
    return 0;
}
#else
#include <android/bitmap.h>
#include <jni.h>

/* Null when the picture has another format than ARGB_8888, when the tiles do not suit or when memory runs out. */
JNIEXPORT jbyteArray JNICALL Java_fr_bajou_data_compress_Kvazaar_write(
    JNIEnv *env, jobject self, jobject bitmap, jint tile_width, jint tile_height, jint primaries, jint transfer, jint matrix, jint qp) {
    AndroidBitmapInfo info;
    void *pixels;
    (void)self;
    if (AndroidBitmap_getInfo(env, bitmap, &info) || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels)) return NULL;
    struct layout l = {info.width, info.height, info.stride, (info.width + tile_width - 1) / tile_width, (info.height + tile_height - 1) / tile_height, tile_width, tile_height};
    struct bytes out = {0};
    int ok = encode(pixels, &l, (struct colors){primaries, transfer, matrix}, qp, NULL, &out);
    AndroidBitmap_unlockPixels(env, bitmap);
    jbyteArray result = ok ? (*env)->NewByteArray(env, out.size) : NULL;
    if (result) (*env)->SetByteArrayRegion(env, result, 0, out.size, (const jbyte *)out.data);
    free(out.data);
    return result;
}
#endif
