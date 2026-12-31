package fr.bajou.data.compress

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import fr.bajou.core.Quality
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException

/**
 * Compares small versions of a few frames, to catch a broken result, green or black for example.
 * It says nothing about fine quality.
 */
class VideoFrames(private val context: Context) {
    /**
     * From 0 to 1. When both videos have the same number of frames, the very same ones are compared and the least alike counts.
     * Otherwise, dropped frames shift the picture a little: the median counts.
     */
    fun likeness(a: Uri, b: Uri): Double {
        val sameFrames = count(a).let { it > 0 && it == count(b) }
        val found = compare(a, b, if (sameFrames) MANY else FEW, sameFrames)
        if (found.isEmpty()) throw SkippedException(SkipReason.Unreadable, "no readable frame")
        return if (sameFrames) found.values.min() else found.values.sorted()[found.size / 2]
    }

    private fun count(uri: Uri) = MediaMetadataRetriever().run {
        try { setDataSource(context, uri); extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0 } finally { release() }
    }

    /** The likeness at each of the [moments] that both videos could show, from 0, the start, to 1. */
    fun compare(a: Uri, b: Uri, moments: List<Double>, byNumber: Boolean): Map<Double, Double> {
        // One video at a time: two open 4K decoders compete for the same hardware.
        val before = read(a, moments, byNumber)
        val after = read(b, moments, byNumber)
        return before.keys.intersect(after.keys).associateWith { Quality.ssim(before.getValue(it), after.getValue(it), SIDE, SIDE) }
    }

    private fun read(uri: Uri, moments: List<Double>, byNumber: Boolean): Map<Double, IntArray> = buildMap {
        for (moment in moments) {
            // Android sometimes fails to decode a frame, and the same reader then fails on the next ones: the others are enough.
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                fun number(key: Int) = r.extractMetadata(key)?.toLongOrNull() ?: 0
                val frame = try {
                    if (byNumber) r.getFrameAtIndex((number(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT) * moment).toInt())
                    else r.getFrameAtTime((number(MediaMetadataRetriever.METADATA_KEY_DURATION) * 1000 * moment).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
                } catch (_: IllegalStateException) { null } catch (_: IllegalArgumentException) { null } ?: continue
                val small = Bitmap.createScaledBitmap(frame, SIDE, SIDE, true)
                put(moment, Quality.luma(IntArray(SIDE * SIDE).also { small.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }))
                frame.recycle()
            } finally {
                r.release()
            }
        }
    }

    companion object {
        val FEW = listOf(0.1, 0.3, 0.5, 0.7, 0.9)
        val MANY = List(15) { (it + 0.5) / 15 }
        private const val SIDE = 128
    }
}
