package fr.bajou.data

import android.content.Context
import fr.bajou.core.copies.CopyReader
import fr.bajou.core.copies.Fingerprint
import fr.bajou.core.copies.fingerprint
import fr.bajou.core.copies.sameContent
import fr.bajou.core.copies.wholePrint
import fr.bajou.core.details.ByteSource
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Compares the bytes of files on the device. A file that cannot be read whole, place included, is never called a copy. */
class DeviceCopyReader internal constructor(private val saved: RoomCopyStore, private val open: (MediaItem) -> OpenFile) : CopyReader {
    constructor(context: Context, saved: RoomCopyStore) : this(saved, { item -> DeviceFile.open(context.contentResolver, item).let { OpenFile(it, it) } })

    internal class OpenFile(val bytes: ByteSource, private val file: AutoCloseable) : AutoCloseable by file

    private val slots = Semaphore(4)

    override suspend fun fingerprints(items: List<MediaItem>): Map<MediaKey, Fingerprint> {
        val known = saved.find(items)
        val read = coroutineScope {
            items.filter { it.key !in known }.map { item ->
                async(Dispatchers.IO) { slots.withPermit { readOrNull { open(item).use { fingerprint(it.bytes) } }?.let { item to it } } }
            }.awaitAll()
        }.filterNotNull().toMap()
        if (read.isNotEmpty()) saved.save(read)
        return known + read.mapKeys { it.key.key }
    }

    override suspend fun wholePrints(items: List<MediaItem>): Map<MediaKey, Fingerprint> {
        val known = saved.findWhole(items)
        return known + coroutineScope {
            items.filter { it.key !in known }.map { item ->
                async(Dispatchers.IO) {
                    slots.withPermit {
                        // Saved one by one: a long reading that stops halfway goes on from there.
                        readOrNull { open(item).use { file -> wholePrint(file.bytes) { ensureActive() } } }?.let { saved.saveWhole(item, it); item.key to it }
                    }
                }
            }.awaitAll()
        }.filterNotNull()
    }

    override suspend fun identical(a: MediaItem, b: MediaItem): Boolean = withContext(Dispatchers.IO) {
        a.id != b.id && readOrNull { open(a).use { first -> open(b).use { second -> sameContent(first.bytes, second.bytes) { ensureActive() } } } } == true
    }

    private inline fun <T : Any> readOrNull(read: () -> T): T? = try { read() } catch (_: IOException) { null } catch (_: SecurityException) { null } catch (_: UnsupportedOperationException) { null }
}
