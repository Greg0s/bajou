package fr.bajou.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import android.util.Size
import fr.bajou.core.choose.Box
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Pictures to show on screen. */
fun interface MediaImages {
    /** Returns an upright picture whose longest side is about [side] pixels, or null if the file cannot be read. */
    suspend fun load(item: MediaItem, side: Int): Bitmap?

    /** The same picture when it is already in memory, so that it shows at once. */
    fun ready(item: MediaItem, side: Int): Bitmap? = null

    /** A photo with all the detail a screen can show, to look at closely. It is not kept in memory. */
    suspend fun sharpest(item: MediaItem): Bitmap? = load(item, 1600)

    /** Parts of a photo, sharp enough to be shown large. Boxes are fractions of the longest side. */
    suspend fun closeUps(item: MediaItem, boxes: List<Box>): List<Bitmap?> {
        val photo = load(item, 1600)
        return boxes.map { box -> photo?.cut(box) }
    }
}

/** At most [CLOSE_UP_SIDE] pixels wide. */
internal fun Bitmap.cut(box: Box): Bitmap {
    val longest = max(width, height)
    val left = (box.left * longest).toInt().coerceIn(0, width - 1)
    val top = (box.top * longest).toInt().coerceIn(0, height - 1)
    val part = Bitmap.createBitmap(
        this, left, top, (box.width * longest).toInt().coerceIn(1, width - left), (box.height * longest).toInt().coerceIn(1, height - top),
    )
    if (max(part.width, part.height) <= CLOSE_UP_SIDE) return part
    val scale = CLOSE_UP_SIDE.toFloat() / max(part.width, part.height)
    return Bitmap.createScaledBitmap(part, max(1, (part.width * scale).toInt()), max(1, (part.height * scale).toInt()), true)
}

private const val CLOSE_UP_SIDE = 480

class DeviceMediaImages internal constructor(private val read: (item: MediaItem, side: Int, software: Boolean) -> Bitmap?) : MediaImages {
    constructor(context: Context) : this({ item, side, software -> decode(context.contentResolver, item, side, software) })

    private val cache = object : LruCache<Triple<Long, Long, Any>, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: Triple<Long, Long, Any>, value: Bitmap) = value.allocationByteCount
    }

    /** Pictures being read. Two parts of a screen often want the same one at the same moment: the second waits for the first. */
    private val reading = ConcurrentHashMap<Triple<Long, Long, Any>, Mutex>()

    /** Enough at once to stay smooth, without filling the memory. */
    private val slots = Semaphore(4)

    /** A photo read almost whole takes about 30 MB. */
    private val largeSlots = Semaphore(2)

    /** The size is part of the key: a compressed file must not show its former picture. */
    private fun key(item: MediaItem, part: Any) = Triple(item.id, item.sizeBytes, part)

    override fun ready(item: MediaItem, side: Int): Bitmap? = cache[key(item, side)]

    override suspend fun load(item: MediaItem, side: Int): Bitmap? {
        val key = key(item, side)
        cache[key]?.let { return it }
        val turn = reading.computeIfAbsent(key) { Mutex() }
        return try {
            turn.withLock {
                cache[key] ?: slots.withPermit { withContext(Dispatchers.IO) { read(item, side, false) } }?.also { cache.put(key, it) }
            }
        } finally {
            reading.remove(key, turn)
        }
    }

    /** Left out of the memory kept for the other pictures: it would push them all out. */
    override suspend fun sharpest(item: MediaItem): Bitmap? = largeSlots.withPermit { withContext(Dispatchers.IO) { read(item, SHARPEST_SIDE, false) } }

    /** The photo is read once for all its boxes, which matters in a group. */
    override suspend fun closeUps(item: MediaItem, boxes: List<Box>): List<Bitmap?> {
        val keys = boxes.map { key(item, it) }
        val known = keys.map { cache[it] }
        if (known.none { it == null }) return known
        return largeSlots.withPermit {
            withContext(Dispatchers.IO) {
                val photo = read(item, LARGE_SIDE, true)
                boxes.map { photo?.cut(it) }
            }
        }.onEachIndexed { i, part -> if (part != null) cache.put(keys[i], part) }
    }

    private companion object {
        const val THUMBNAIL_SIDE = 512
        const val LARGE_SIDE = 3072
        /** What every graphics chip can draw in one piece. A 12 megapixel photo is read whole. */
        const val SHARPEST_SIDE = 4096

        fun decode(resolver: ContentResolver, item: MediaItem, side: Int, software: Boolean): Bitmap? = try {
            if (item.kind == MediaKind.Video || side <= THUMBNAIL_SIDE) resolver.loadThumbnail(item.uri(), Size(side, side), null)
            else ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, item.uri())) { decoder, info, _ ->
                if (software) decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = side.toFloat() / max(info.size.width, info.size.height)
                if (scale < 1) decoder.setTargetSize(max(1, (info.size.width * scale).toInt()), max(1, (info.size.height * scale).toInt()))
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }
}
