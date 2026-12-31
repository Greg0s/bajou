package fr.bajou.data.compress

import android.graphics.Bitmap
import androidx.annotation.Keep
import fr.bajou.core.compress.H265
import java.nio.ByteBuffer

/** An H.265 encoder that behaves the same on every phone. Its sources and the script that builds it are in `third_party/kvazaar`. */
@Keep
internal object Kvazaar {
    init { System.loadLibrary("bajoukvazaar") }

    /** One picture per tile, from left to right then downwards. [step] goes from 1, almost untouched, to 51. */
    fun encode(picture: Bitmap, tileWidth: Int, tileHeight: Int, colors: H265.Colors, step: Int): List<ByteArray> {
        val all = write(picture, tileWidth, tileHeight, colors.primaries, colors.transfer, colors.matrix, step) ?: error("kvazaar failed")
        val from = ByteBuffer.wrap(all)
        return buildList { while (from.hasRemaining()) add(ByteArray(from.int).also(from::get)) }
    }

    /** Null when it fails. */
    private external fun write(picture: Bitmap, tileWidth: Int, tileHeight: Int, primaries: Int, transfer: Int, matrix: Int, step: Int): ByteArray?
}
