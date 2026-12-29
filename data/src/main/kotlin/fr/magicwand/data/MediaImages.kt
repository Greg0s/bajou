package fr.magicwand.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import android.util.Size
import fr.magicwand.core.media.MediaItem
import fr.magicwand.core.media.MediaKind
import java.io.IOException
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Pictures to show on screen. */
fun interface MediaImages {
    /** Returns an upright picture whose longest side is about [side] pixels, or null if the file cannot be read. */
    suspend fun load(item: MediaItem, side: Int): Bitmap?
}

class DeviceMediaImages(context: Context) : MediaImages {
    private val resolver = context.contentResolver
    private val cache = object : LruCache<Triple<Long, Long, Int>, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: Triple<Long, Long, Int>, value: Bitmap) = value.allocationByteCount
    }

    /** Enough at once to stay smooth, without filling the memory. */
    private val slots = Semaphore(4)

    override suspend fun load(item: MediaItem, side: Int): Bitmap? {
        // The size is part of the key: a compressed file must not show its former picture.
        val key = Triple(item.id, item.sizeBytes, side)
        cache[key]?.let { return it }
        return slots.withPermit { withContext(Dispatchers.IO) { decode(item, side) } }?.also { cache.put(key, it) }
    }

    private fun decode(item: MediaItem, side: Int): Bitmap? = try {
        if (item.kind == MediaKind.Video || side <= THUMBNAIL_SIDE) resolver.loadThumbnail(item.uri(), Size(side, side), null)
        else ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, item.uri())) { decoder, info, _ ->
            val scale = side.toFloat() / max(info.size.width, info.size.height)
            if (scale < 1) decoder.setTargetSize(max(1, (info.size.width * scale).toInt()), max(1, (info.size.height * scale).toInt()))
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private companion object { const val THUMBNAIL_SIDE = 512 }
}
