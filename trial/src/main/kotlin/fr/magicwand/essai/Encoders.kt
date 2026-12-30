package fr.magicwand.essai

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.annotation.Keep
import fr.bajou.data.compress.PhotoEncoder

@Keep object Mozjpeg {
    init { System.loadLibrary("mozjpegtrial") }
    external fun encode(bitmap: Bitmap, quality: Int, mode: Int): ByteArray?
}

@Keep object Jpegli {
    init { System.loadLibrary("jpeglitrial") }
    external fun encode(bitmap: Bitmap, quality: Int, mode: Int): ByteArray?
}

/** Remembers how long the last picture took: the whole photo is encoded last, after the search for its quality. */
class Timed(val name: String, private val encoder: PhotoEncoder) : PhotoEncoder {
    var lastMs = 0L
        private set

    override fun encode(picture: Bitmap, quality: Int): ByteArray {
        val start = SystemClock.elapsedRealtime()
        return encoder.encode(picture, quality).also { lastMs = SystemClock.elapsedRealtime() - start }
    }
}

/** Baseline pictures open faster, progressive ones are a little lighter. */
val encoders = listOf(
    Timed("android", PhotoEncoder.Android),
    Timed("moz-best") { b, q -> Mozjpeg.encode(b, q, 0) ?: error("mozjpeg failed") },
    Timed("moz-baseline") { b, q -> Mozjpeg.encode(b, q, 2) ?: error("mozjpeg failed") },
    Timed("jpegli-progressive") { b, q -> Jpegli.encode(b, q, 0) ?: error("jpegli failed") },
    Timed("jpegli-baseline") { b, q -> Jpegli.encode(b, q, 2) ?: error("jpegli failed") },
)
