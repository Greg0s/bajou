package fr.bajou.data

import android.content.ContentResolver
import android.content.Context
import android.media.MediaScannerConnection
import android.provider.MediaStore
import android.util.Log
import fr.bajou.core.details.Details
import fr.bajou.core.details.DetailsChange
import fr.bajou.core.details.DetailsEditor
import fr.bajou.core.details.DetailsFile
import fr.bajou.core.details.KnownPlace
import fr.bajou.core.details.PlaceIndex
import fr.bajou.core.details.PlaceReader
import fr.bajou.core.details.SafeWriter
import fr.bajou.core.details.SkipReason
import fr.bajou.core.details.SkippedFileException
import fr.bajou.core.details.isFromCamera
import fr.bajou.core.details.pinning
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.FilesInUse
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.media.MediaLibrary
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

/** Reads and writes dates and places in the files of the phone. */
class DeviceDetails internal constructor(
    private val library: MediaLibrary,
    scope: CoroutineScope,
    private val database: PlaceDatabase,
    backups: File,
    private val open: (MediaItem, write: Boolean) -> DeviceFile,
    private val announce: suspend (MediaItem) -> Unit,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val inUse: FilesInUse = FilesInUse(),
) : PlaceReader, DetailsEditor {
    constructor(context: Context, library: MediaLibrary, scope: CoroutineScope, inUse: FilesInUse) : this(
        library, scope, PlaceDatabase.open(context), backups(context),
        open = { item, write -> if (write) DeviceFile.openToWrite(context.contentResolver, item) else DeviceFile.open(context.contentResolver, item) },
        announce = { rescan(context, it) }, inUse = inUse,
    )

    private val dao = database.places()
    private val writer = SafeWriter(backups)

    /** One file at a time. */
    private val writing = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    override val index = channelFlow {
        val files = library.items
        launch {
            combine(files, dao.all()) { items, rows ->
                val byId = rows.associateBy { it.mediaId }
                val shots = items.filter { it.isFromCamera }
                val known = HashMap<MediaKey, KnownPlace>()
                for (item in shots) byId[item.id]?.takeIf { it.isAbout(item) }?.let { known[item.key] = it.place() }
                PlaceIndex(known, shots.size - known.size)
            }.distinctUntilChanged().collect(::send)
        }
        // A file that changes several times is read again, but never in a loop.
        val tried = HashSet<Pair<MediaKey, Long>>()
        files.collectLatest { items ->
            val known = dao.all().first().associateBy { it.mediaId }
            items.asSequence().filter { it.isFromCamera && (it.key to it.sizeBytes) !in tried }
                .filter { item -> known[item.id].let { it == null || !it.isAbout(item) || it.sizeBytes != item.sizeBytes } }
                .sortedByDescending { it.takenAt }.chunked(READ_AT_ONCE).forEach { some ->
                    dao.save(withContext(Dispatchers.IO) { some.map(::placeOf) })
                    some.mapTo(tried) { it.key to it.sizeBytes }
                    yield()
                }
        }
    }.shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private fun placeOf(item: MediaItem): PlaceRow {
        val details = details(item)
        return row(item, item.sizeBytes, details?.place, readable = details != null)
    }

    private fun details(item: MediaItem): Details? = try {
        open(item, false).use { DetailsFile.read(it, item.kind) }
    } catch (_: IOException) { null } catch (_: SkippedFileException) { null } catch (_: SecurityException) { null } catch (_: UnsupportedOperationException) { null }

    override suspend fun read(item: MediaItem) = withContext(Dispatchers.IO) { details(item) }

    private fun row(item: MediaItem, size: Long, place: GeoPoint?, readable: Boolean = true) =
        PlaceRow(item.id, item.name, item.addedAt.toEpochMilli(), size, readable, place?.latitude, place?.longitude)

    private fun PlaceRow.isAbout(item: MediaItem) = name == item.name && addedAtMillis == item.addedAt.toEpochMilli()

    private fun PlaceRow.place(): KnownPlace = when {
        !readable -> KnownPlace.Unreadable
        latitude != null && longitude != null -> KnownPlace.At(GeoPoint(latitude, longitude))
        else -> KnownPlace.None
    }

    override suspend fun edit(item: MediaItem, change: DetailsChange): SkipReason? = withContext(NonCancellable + Dispatchers.IO) {
        writing.withLock {
            try {
                inUse.use(item.key) { write(item, change) } ?: throw SkippedFileException(SkipReason.Busy, "used by another part of the app")
                null
            } catch (e: SkippedFileException) {
                skipped(e.reason, e)
            } catch (e: IOException) {
                skipped(SkipReason.Unreachable, e)
            } catch (e: SecurityException) {
                skipped(SkipReason.Unreachable, e)
            } catch (e: UnsupportedOperationException) {
                skipped(SkipReason.Unreachable, e) // The location permission was refused: writing could lose the place.
            }
        }
    }

    private suspend fun write(item: MediaItem, change: DetailsChange) {
        val original = open(item, false).use { DetailsFile.read(it, item.kind) }
        val (size, place) = open(item, true).use { file ->
            // Android can hide the place from an app. Writing from such a copy would lose it.
            if (DetailsFile.read(file, item.kind) != original) throw SkippedFileException(SkipReason.CheckFailed, "the original is hidden")
            val pinned = change.pinning(item, original, zone())
            writer.apply(label(item), file, DetailsFile.edit(file, item.kind, pinned))
            file.size to DetailsFile.read(file, item.kind).place
        }
        dao.save(listOf(row(item, size, place)))
        announce(item)
    }

    private fun skipped(reason: SkipReason, cause: Exception): SkipReason {
        Log.w("Bajou", "Details not written, $reason: $cause")
        return reason
    }

    override suspend fun interrupted(): List<MediaItem> = withContext(Dispatchers.IO) {
        writing.withLock {
            val items = writer.interrupted().map(::item)
            val present = library.stillPresent(items.mapTo(HashSet()) { it.key })
            val (here, gone) = items.partition { it.key in present }
            gone.forEach { writer.forget(label(it)) }
            here
        }
    }

    override suspend fun restore(): Int = interrupted().count { item ->
        withContext(NonCancellable + Dispatchers.IO) {
            writing.withLock {
                try {
                    open(item, true).use { writer.restore(label(item), it) }
                    announce(item)
                    true
                } catch (_: IOException) { false } catch (_: SecurityException) { false } catch (_: UnsupportedOperationException) { false }
            }
        }
    }

    internal fun close() = database.close()

    companion object {
        private const val READ_AT_ONCE = 40

        private fun backups(context: Context) = File(context.noBackupFilesDir, "edits")

        /** Files whose edit was cut short and that still have to be put back. */
        fun halfWritten(context: Context): Set<MediaKey> = SafeWriter(backups(context)).unfinished().mapTo(HashSet()) { item(it).key }

        private fun label(item: MediaItem) = "${item.id}/${item.kind}/${item.addedAt.toEpochMilli()}/${item.name}"

        /** Enough of the file to reach it and to ask for permission. */
        private fun item(label: String): MediaItem {
            val (id, kind, added, name) = label.split('/', limit = 4)
            val addedAt = Instant.ofEpochMilli(added.toLong())
            return MediaItem(id.toLong(), name, MediaKind.valueOf(kind), 0, addedAt, addedAt, "")
        }

        /** Makes Android read the new date at once. */
        private suspend fun rescan(context: Context, item: MediaItem) {
            val resolver: ContentResolver = context.contentResolver
            @Suppress("DEPRECATION") // Only the scanner needs the path: the file itself is opened by its address.
            val path = resolver.query(item.uri(), arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return
            withTimeoutOrNull(5_000) {
                suspendCancellableCoroutine { done -> MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, _ -> if (done.isActive) done.resume(Unit) } }
            }
        }
    }
}
