package fr.bajou.data

import android.graphics.Bitmap
import fr.bajou.core.choose.Face
import fr.bajou.core.choose.FaceDetector
import fr.bajou.core.choose.PhotoReader
import fr.bajou.core.choose.Pixels
import fr.bajou.core.choose.Thumbprint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Compares photos on the device, from the same pictures as the ones on screen. */
class DevicePhotoReader(private val images: MediaImages, private val saved: PrintStore) : PhotoReader {
    private val detector by lazy { FaceDetector() }

    /** Finding faces keeps a processor core busy: the others stay free for the screen. */
    private val slots = Semaphore(2)

    override suspend fun prints(photos: List<MediaItem>): Map<MediaKey, Thumbprint> {
        val known = saved.find(photos.map { it.key })
        // By parts, so that a long search which is interrupted does not start over.
        return photos.filter { it.key !in known }.chunked(32).fold(known) { all, part ->
            val read = coroutineScope {
                part.map { photo -> async { images.load(photo, PRINT_SIDE)?.let { photo.key to Thumbprint.of(it.pixels()) } } }.awaitAll()
            }.filterNotNull().toMap()
            if (read.isNotEmpty()) saved.save(read)
            all + read
        }
    }

    override suspend fun faces(photo: MediaItem): List<Face> = slots.withPermit {
        val picture = images.load(photo, FaceDetector.READ_SIDE) ?: return emptyList()
        withContext(Dispatchers.Default) { detector.faces(picture.pixels()) }
    }

    private companion object { const val PRINT_SIDE = 128 }
}

private fun Bitmap.pixels(): Pixels {
    // Pictures made for the screen live in graphics memory, where pixels cannot be read.
    val readable = if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this
    val colors = IntArray(readable.width * readable.height)
    readable.getPixels(colors, 0, readable.width, 0, 0, readable.width, readable.height)
    return Pixels(readable.width, readable.height, colors)
}
