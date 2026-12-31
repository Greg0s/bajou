package fr.bajou.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.provider.MediaStore.MediaColumns
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.media.MediaLibrary
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Address of a file, precise enough for the system's trash and edit requests. */
fun MediaItem.uri(): Uri = ContentUris.withAppendedId(
    if (kind == MediaKind.Video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id and REAL_ID,
)

/** Photos and videos listed by Android. Read only: this class never writes. */
@OptIn(FlowPreview::class)
class MediaStoreLibrary(context: Context, scope: CoroutineScope) : MediaLibrary {
    private val resolver = context.contentResolver
    private val refreshes = MutableStateFlow(0)

    /** Android announces one change many times, for example during a burst: wait for a short calm. */
    private val changes = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        resolver.registerContentObserver(files, true, observer)
        resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.debounce(300)

    override val items = merge(refreshes, changes)
        .conflate()
        .map { withContext(Dispatchers.IO) { query() } }
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0), replay = 1)

    override fun refresh() = refreshes.update { it + 1 }

    override suspend fun stillPresent(keys: Set<MediaKey>): Set<MediaKey> =
        withContext(Dispatchers.IO) { query().map { it.key }.filterTo(HashSet()) { it in keys } }

    private fun query() = resolver.mediaItems()
}

private val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

private val COLUMNS = arrayOf(
    MediaColumns._ID, MediaColumns.DISPLAY_NAME, FileColumns.MEDIA_TYPE, MediaColumns.SIZE, MediaColumns.DATE_TAKEN,
    MediaColumns.DATE_ADDED, MediaColumns.DATE_MODIFIED, MediaColumns.RELATIVE_PATH, MediaColumns.WIDTH, MediaColumns.HEIGHT,
    MediaColumns.DURATION,
)

private const val REAL_ID = (1L shl 40) - 1
private const val COPY = 1L shl 40

/** The test files only, shown again and again as a library of 8,000 files, 1,200 of them in one month. Only the first 50 have a true duplicate. */
private fun largeLibrary(all: List<MediaItem>): List<MediaItem> {
    val tests = all.filter { "magicwand-test" in it.folder }
    if (tests.isEmpty()) return tests
    val start = Instant.parse("2026-12-30T12:00:00Z")
    return List(8_000) { i ->
        val item = tests[i % tests.size]
        item.copy(
            id = item.id + (i / tests.size) * COPY, folder = "DCIM/Camera/",
            sizeBytes = item.sizeBytes + (i - if (i in 50 * tests.size..<50 * tests.size + 50) tests.size * 25 else 0) / tests.size,
            takenAt = if (i < 1_200) start.minusSeconds(i * 1_800L) else start.minusSeconds(86_400L * 31 + (i - 1_200) * 20_000L),
        )
    }
}

internal fun ContentResolver.mediaItems(id: Long? = null): List<MediaItem> = allMediaItems(id).let { if (id == null) largeLibrary(it) else it }

/** Every photo and video, or only the one called [id]. */
private fun ContentResolver.allMediaItems(id: Long? = null): List<MediaItem> {
    // Android leaves out files in the trash and files still being written.
    val kinds = "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})"
    val selection = if (id == null) kinds else "$kinds AND ${MediaColumns._ID} = $id"
    val cursor = checkNotNull(query(files, COLUMNS, selection, null, null)) { "MediaStore did not answer" }
    return cursor.use { c ->
        List(c.count) {
            c.moveToPosition(it)
            val addedSeconds = c.getLong(5)
            MediaItem(
                id = c.getLong(0),
                name = c.getString(1).orEmpty(),
                kind = if (c.getInt(2) == FileColumns.MEDIA_TYPE_VIDEO) MediaKind.Video else MediaKind.Photo,
                sizeBytes = c.getLong(3),
                takenAt = when {
                    c.getLong(4) > 0 -> Instant.ofEpochMilli(c.getLong(4))
                    c.getLong(6) > 0 -> Instant.ofEpochSecond(c.getLong(6))
                    else -> Instant.ofEpochSecond(addedSeconds)
                },
                addedAt = Instant.ofEpochSecond(addedSeconds),
                folder = c.getString(7).orEmpty(),
                width = c.getInt(8),
                height = c.getInt(9),
                duration = Duration.ofMillis(c.getLong(10)),
                modifiedAt = Instant.ofEpochSecond(c.getLong(6)),
            )
        }
    }
}
