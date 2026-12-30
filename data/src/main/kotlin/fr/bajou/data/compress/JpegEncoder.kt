package fr.bajou.data.compress

import android.graphics.Bitmap
import androidx.annotation.Keep
import fr.bajou.core.compress.QualityLevel
import java.io.ByteArrayOutputStream

internal interface JpegEncoder {
    /** [quality] goes from 1 to 100. Each encoder has its own scale. */
    fun encode(picture: Bitmap, quality: Int): ByteArray

    /** The `Quality.perceived` score to reach, so that a level looks the same with every encoder. */
    fun fidelity(level: QualityLevel): Double
}

internal object AndroidJpeg : JpegEncoder {
    override fun encode(picture: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream(picture.width * picture.height / 4)
        check(picture.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "JPEG encoder failed" }
        return out.toByteArray()
    }

    override fun fidelity(level: QualityLevel) = level.fidelity
}

/** Slower and lighter. Its sources and the script that builds it are in `third_party/mozjpeg`. */
@Keep
internal object Mozjpeg : JpegEncoder {
    init { System.loadLibrary("bajoumozjpeg") }

    override fun encode(picture: Bitmap, quality: Int) = write(picture, quality) ?: error("mozjpeg failed")

    /**
     * Its losses look less bad than their score. Each value gives the same average SSIMULACRA2 as Android's encoder, over ten photos of three cameras.
     * At Max it stays half a point below, whatever the value: quality 95 is reached first.
     */
    override fun fidelity(level: QualityLevel) = when (level) {
        QualityLevel.Low -> 0.965
        QualityLevel.Light -> 0.981
        QualityLevel.Optimal -> 0.988
        QualityLevel.Max -> 0.9972
    }

    private external fun write(picture: Bitmap, quality: Int): ByteArray?
}
