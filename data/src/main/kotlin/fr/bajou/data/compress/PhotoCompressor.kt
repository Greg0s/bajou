package fr.bajou.data.compress

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Rect
import fr.bajou.core.JpegContainer
import fr.bajou.core.Quality
import fr.bajou.core.compress.Compressed
import fr.bajou.core.compress.Metadata
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.compress.limitPhoto
import fr.bajou.core.compress.worthIt
import java.io.File

/**
 * Compresses a JPEG photo.
 *
 * For a quality goal, the lowest faithful quality is searched on nine areas of the picture, then the whole
 * picture is encoded only once. That keeps it fast.
 */
internal class PhotoCompressor {
    fun compress(original: ByteArray, settings: PhotoSettings, target: File): Compressed {
        val encoder = if (settings.effort == PhotoEffort.Thorough) Mozjpeg else AndroidJpeg
        val prepared = prepare(original, settings)
        val full = decode(prepared)
        val picture: Bitmap
        val expected: ByteArray
        val limit = limitPhoto(full.width, full.height, settings.maxMegapixels)
        if (limit == null) {
            picture = full
            expected = prepared
        } else {
            picture = shrink(full, limit.first, limit.second)
            expected = JpegContainer.updateExifSize(prepared, limit.first, limit.second)
        }
        val quality: Int
        val result: ByteArray
        try {
            // The color profile is copied from the original: pixels must stay in its color space.
            if (picture.colorSpace !in KNOWN_SPACES) skip(SkipReason.UnsupportedFormat, "color space ${picture.colorSpace}")
            val (used, main) = when (val goal = settings.goal) {
                is PhotoGoal.Quality -> bestQuality(picture, encoder, encoder.fidelity(goal.level)).let { it to encoder.encode(picture, it) }
                is PhotoGoal.Jpeg -> goal.value.coerceIn(1, 100).let { it to encoder.encode(picture, it) }
                is PhotoGoal.Weight -> {
                    if (original.size <= goal.bytes) skip(SkipReason.AlreadyLight, "${original.size} bytes")
                    encodeForWeight(picture, encoder, goal.bytes - (expected.size - JpegContainer.parse(expected).end))
                }
            }
            quality = used
            result = JpegContainer.replacePrimary(expected, main, resized = limit != null)
        } finally {
            picture.recycle()
        }
        if (!worthIt(original.size.toLong(), result.size.toLong())) skip(SkipReason.AlreadyLight, "${original.size} to ${result.size} bytes")

        target.writeBytes(result)
        check(prepared, expected, target)
        return Compressed(target, result.size.toLong(), limit?.first ?: full.width, limit?.second ?: full.height, "${settings.effort} JPEG $quality")
    }

    /** The same photo before and after, both upright and at most [side] pixels long. */
    fun preview(original: ByteArray, settings: PhotoSettings, target: File, side: Int): Preview {
        val done = compress(original, settings, target)
        return Preview(upright(original, side), upright(target.readBytes(), side), done.bytes)
    }

    private fun upright(jpeg: ByteArray, side: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(jpeg)) { decoder, info, _ ->
        // The HDR shine would differ from one screen to another and hide what is compared.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = side.toFloat() / maxOf(info.size.width, info.size.height)
        if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
    }

    /** Removes what the person asked to remove. */
    private fun prepare(original: ByteArray, settings: PhotoSettings): ByteArray {
        var b = original
        if (!settings.keepMotion) b = JpegContainer.removeMotion(b)
        if (!settings.keepHdr) b = JpegContainer.removeHdr(b)
        return when (settings.metadata) {
            Metadata.Keep -> b
            Metadata.NoPlace -> JpegContainer.removePlace(b)
            Metadata.None -> JpegContainer.removeMetadata(b)
        }
    }

    /** Reads the written file again: same metadata, HDR and motion, and a picture that shows the same thing. */
    private fun check(source: ByteArray, expected: ByteArray, target: File) {
        val written = target.readBytes()
        JpegContainer.findDifference(expected, written)?.let { skip(SkipReason.WouldLose, it) }
        if (Quality.ssim(thumbnail(source), thumbnail(written), THUMBNAIL, THUMBNAIL) < 0.85) skip(SkipReason.WouldLose, "picture")
    }

    private fun thumbnail(jpeg: ByteArray): IntArray {
        val bounds = JpegContainer.parse(jpeg)
        val options = BitmapFactory.Options().apply {
            inSampleSize = (minOf(bounds.width, bounds.height) / THUMBNAIL).coerceAtLeast(1).takeHighestOneBit()
        }
        val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: skip(SkipReason.Unreadable, "unreadable result")
        val small = Bitmap.createScaledBitmap(decoded, THUMBNAIL, THUMBNAIL, true)
        return Quality.luma(IntArray(THUMBNAIL * THUMBNAIL).also { small.getPixels(it, 0, THUMBNAIL, 0, 0, THUMBNAIL, THUMBNAIL) })
    }

    private fun decode(jpeg: ByteArray): Bitmap {
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: skip(SkipReason.Unreadable, "unreadable picture")
    }

    /** Halves first: a single large step would skip pixels and make edges jagged. */
    private fun shrink(source: Bitmap, width: Int, height: Int): Bitmap {
        var current = source
        while (current.width / 2 >= width && current.height / 2 >= height) current = resize(current, current.width / 2, current.height / 2)
        return if (current.width == width && current.height == height) current else resize(current, width, height)
    }

    private fun resize(b: Bitmap, width: Int, height: Int) = Bitmap.createScaledBitmap(b, width, height, true).also { b.recycle() }

    private fun bestQuality(picture: Bitmap, encoder: JpegEncoder, fidelity: Double): Int {
        val sample = sample(picture)
        return Quality.lowestQuality(40..95, fidelity) { score(sample, encoder, it) }.also { sample.bitmap.recycle() }
    }

    /**
     * The picture weighs at most [bytes], and close to it. Small areas tell how the weight follows the quality,
     * so the whole picture is encoded two or three times instead of seven.
     */
    private fun encodeForWeight(picture: Bitmap, encoder: JpegEncoder, bytes: Long): Pair<Int, ByteArray> {
        val sample = sample(picture).bitmap
        val sizes = HashMap<Int, Int>()
        fun size(quality: Int) = sizes.getOrPut(quality) { encoder.encode(sample, quality).size }
        var best: Pair<Int, ByteArray>? = null
        val tried = HashSet<Int>()
        var quality = 75
        while (true) {
            tried += quality
            val whole = encoder.encode(picture, quality)
            if (whole.size <= bytes && whole.size > (best?.second?.size ?: 0)) best = quality to whole
            if (best != null && (best.second.size >= bytes * 0.94 || tried.size >= 5)) break
            val wanted = size(quality) * (bytes * 0.98 / whole.size)
            val next = if (size(95) <= wanted) 95 else Quality.lowestQuality(LOWEST_USEFUL..95, 1.0) { if (size(it) > wanted) 1.0 else 0.0 } - 1
            quality = next.coerceAtLeast(LOWEST_USEFUL)
            if (quality !in tried) continue
            if (best != null) break
            if (LOWEST_USEFUL in tried) skip(SkipReason.WeightTooLow, "$bytes bytes for ${picture.width}x${picture.height}")
            quality = (tried.min() - 2).coerceAtLeast(LOWEST_USEFUL)
        }
        sample.recycle()
        return best!!
    }

    private class Sample(val bitmap: Bitmap, val tile: Int, val luma: List<IntArray>)

    /** Nine areas spread over the picture, side by side. */
    private fun sample(source: Bitmap): Sample {
        val tile = (minOf(source.width, source.height) / 3).coerceAtMost(256) / 16 * 16
        if (tile < 16) skip(SkipReason.AlreadyLight, "tiny picture")
        val out = Bitmap.createBitmap(tile * 3, tile * 3, Bitmap.Config.ARGB_8888, false, source.colorSpace!!)
        val canvas = Canvas(out)
        for (row in 0..2) for (col in 0..2) {
            val x = (source.width - tile) * col / 2
            val y = (source.height - tile) * row / 2
            canvas.drawBitmap(source, Rect(x, y, x + tile, y + tile), Rect(col * tile, row * tile, (col + 1) * tile, (row + 1) * tile), null)
        }
        return Sample(out, tile, tiles(out, tile))
    }

    private fun tiles(b: Bitmap, tile: Int) = (0 until 9).map {
        val px = IntArray(tile * tile)
        b.getPixels(px, 0, tile, it % 3 * tile, it / 3 * tile, tile, tile)
        Quality.luma(px)
    }

    private fun score(sample: Sample, encoder: JpegEncoder, quality: Int): Double {
        val decoded = decode(encoder.encode(sample.bitmap, quality))
        val tiles = tiles(decoded, sample.tile)
        decoded.recycle()
        return Quality.perceived(sample.luma, tiles, sample.tile)
    }

    private fun skip(reason: SkipReason, detail: String): Nothing = throw SkippedException(reason, detail)

    private companion object {
        const val THUMBNAIL = 256
        const val LOWEST_USEFUL = 20
        val KNOWN_SPACES = listOf(ColorSpace.Named.SRGB, ColorSpace.Named.DISPLAY_P3, ColorSpace.Named.ADOBE_RGB).map { ColorSpace.get(it) }
    }
}
