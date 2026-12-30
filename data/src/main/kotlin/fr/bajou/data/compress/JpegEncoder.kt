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

    override fun fidelity(level: QualityLevel) = level.fidelity

    private external fun write(picture: Bitmap, quality: Int): ByteArray?
}
