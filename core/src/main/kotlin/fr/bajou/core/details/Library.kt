package fr.bajou.core.details

import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.flow.Flow

/** What is known of the place of a file. */
sealed interface KnownPlace {
    data class At(val point: GeoPoint) : KnownPlace
    data object None : KnownPlace

    /** The file cannot be read or edited by the app: it is never proposed. */
    data object Unreadable : KnownPlace
}

/** The places read so far. Files that are not in [known] are still [toRead]. */
data class PlaceIndex(val known: Map<MediaKey, KnownPlace>, val toRead: Int) {
    fun place(item: MediaItem): GeoPoint? = (known[item.key] as? KnownPlace.At)?.point
}

/** Android does not list where photos were taken: each file has to be opened once. The result is remembered on the device. */
interface PlaceReader {
    /** Reads what is missing while somebody listens, and emits along the way. */
    val index: Flow<PlaceIndex>
}

/** Writes dates and places in the files of the phone. The person must have accepted `MediaRequests.edit` for them. */
interface DetailsEditor {
    /** What the file says now, or null when it cannot be read. */
    suspend fun read(item: MediaItem): Details?

    /** Null when the file now holds [change], or why it was left as it was. */
    suspend fun edit(item: MediaItem, change: DetailsChange): SkipReason?

    /** Files whose writing was cut short, for example by an empty battery. They must be put back before anything else. */
    suspend fun interrupted(): List<MediaItem>

    /** Puts back the former content of the [interrupted] files. Returns how many could be restored. */
    suspend fun restore(): Int
}
