package fr.bajou.data.compress

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import fr.bajou.core.Quality
import fr.bajou.core.compress.Compressed
import fr.bajou.core.compress.HeicPhoto
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.QualityLevel
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.compress.worthIt
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln

/** Compresses a HEIC photo, the format of iPhones, and keeps it a HEIC. Its size in pixels never changes, and neither does its gain map. */
internal class HeicCompressor {
    fun compress(original: ByteArray, settings: PhotoSettings, target: File): Compressed {
        val photo = HeicPhoto.read(original)
        val picture = decode(photo.unturned())
        val before = thumbnail(picture)
        val (step, result) = try {
            if (picture.width != photo.width || picture.height != photo.height) skip(SkipReason.UnsupportedFormat, "read as ${picture.width}x${picture.height}")
            // The color profile is copied from the original: pixels must stay in its color space.
            if (picture.colorSpace !in KNOWN_SPACES) skip(SkipReason.UnsupportedFormat, "color space ${picture.colorSpace}")
            fun lighter(step: Int) = photo.replacePicture(Kvazaar.encode(picture, photo.tileWidth, photo.tileHeight, photo.colors, step), settings.metadata)
            when (val goal = settings.goal) {
                is PhotoGoal.Weight -> {
                    if (original.size <= goal.bytes) skip(SkipReason.AlreadyLight, "${original.size} bytes")
                    forWeight(goal.bytes, photo.bytesBesidesPicture, ::lighter)
                }
                // A JPEG value means nothing here.
                else -> step((goal as? PhotoGoal.Quality)?.level ?: QualityLevel.Optimal).let { it to lighter(it) }
            }
        } finally {
            picture.recycle()
        }
        if (!worthIt(original.size.toLong(), result.size.toLong())) skip(SkipReason.AlreadyLight, "${original.size} to ${result.size} bytes")

        target.writeBytes(result)
        val written = HeicPhoto.read(target.readBytes())
        photo.findDifference(written, settings.metadata)?.let { skip(SkipReason.WouldLose, it) }
        check(before, decode(written.unturned()).let { decoded -> thumbnail(decoded).also { decoded.recycle() } })
        return Compressed(target, result.size.toLong(), photo.width, photo.height, "HEIC $step")
    }

    /**
     * The same step gives the same quality on every photo, so nothing has to be searched. On 7 photos of 5 cameras,
     * 22 gave SSIMULACRA2 76 to 80, and 18 gave 84 to 86.
     */
    private fun step(level: QualityLevel) = when (level) {
        QualityLevel.Low -> 27
        QualityLevel.Light -> 24
        QualityLevel.Optimal -> 21
        QualityLevel.Max -> 16
    }

    /** The smallest step that fits. One more step takes about a tenth off the picture. */
    private fun forWeight(bytes: Long, besides: Int, lighter: (Int) -> ByteArray): Pair<Int, ByteArray> {
        var best: Pair<Int, ByteArray>? = null
        var tooHeavy = FINEST - 1
        var step = 24
        while (true) {
            val result = lighter(step)
            if (result.size <= bytes) best = step to result else tooHeavy = step
            val limit = best?.first ?: (COARSEST + 1)
            if (limit - tooHeavy <= 1) break
            val away = ln((result.size - besides).coerceAtLeast(1) / (bytes - besides).coerceAtLeast(1).toDouble()) / 0.1
            step = (step + (if (away > 0) ceil(away) else floor(away)).toInt()).coerceIn(tooHeavy + 1, limit - 1)
        }
        return best ?: skip(SkipReason.WeightTooLow, "$bytes bytes")
    }

    /** Read by the phone, the new picture shows the same thing in the same colors. */
    private fun check(before: IntArray, after: IntArray) {
        if (Quality.ssim(Quality.luma(before), Quality.luma(after), THUMBNAIL, THUMBNAIL) < 0.85) skip(SkipReason.WouldLose, "picture")
        for (shift in listOf(0, 8, 16)) {
            fun mean(pixels: IntArray) = pixels.sumOf { it shr shift and 0xFF }.toDouble() / pixels.size
            if (abs(mean(before) - mean(after)) > 2) skip(SkipReason.WouldLose, "colors")
        }
    }

    private fun thumbnail(picture: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(picture, THUMBNAIL, THUMBNAIL, true)
        return IntArray(THUMBNAIL * THUMBNAIL).also { small.getPixels(it, 0, THUMBNAIL, 0, 0, THUMBNAIL, THUMBNAIL) }
    }

    private fun decode(photo: ByteArray): Bitmap {
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return BitmapFactory.decodeByteArray(photo, 0, photo.size, options) ?: skip(SkipReason.Unreadable, "unreadable picture")
    }

    private fun skip(reason: SkipReason, detail: String): Nothing = throw SkippedException(reason, detail)

    private companion object {
        const val THUMBNAIL = 256
        const val FINEST = 10
        const val COARSEST = 38
        val KNOWN_SPACES = listOf(ColorSpace.Named.SRGB, ColorSpace.Named.DISPLAY_P3, ColorSpace.Named.ADOBE_RGB).map { ColorSpace.get(it) }
    }
}
