package fr.bajou.core.testing

import fr.bajou.core.details.Change
import fr.bajou.core.details.DateTaken
import fr.bajou.core.details.Details
import fr.bajou.core.details.DetailsChange
import fr.bajou.core.details.DetailsEditor
import fr.bajou.core.details.KnownPlace
import fr.bajou.core.details.PlaceIndex
import fr.bajou.core.details.PlaceReader
import fr.bajou.core.details.SkipReason
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Files whose dates and places live in memory. Those that are not in [placed] have a date and no place. */
class FakeDetails(items: List<MediaItem>, placed: Map<MediaItem, GeoPoint> = emptyMap()) : PlaceReader, DetailsEditor {
    val files = MutableStateFlow<Map<MediaKey, Details>>(
        items.associate { it.key to Details(DateTaken(LocalDateTime.ofInstant(it.takenAt, ZoneOffset.UTC), it.takenAt), placed[it]) },
    )
    val refused = HashMap<MediaKey, SkipReason>()
    var broken = emptyList<MediaItem>()

    override val index = files.map { files ->
        PlaceIndex(files.mapValues { (_, details) -> details.place?.let(KnownPlace::At) ?: KnownPlace.None }, toRead = 0)
    }

    override suspend fun read(item: MediaItem) = files.value[item.key]

    override suspend fun edit(item: MediaItem, change: DetailsChange): SkipReason? {
        refused[item.key]?.let { return it }
        val old = files.value[item.key] ?: return SkipReason.Unreachable
        val date = when (val date = change.date) {
            Change.Keep -> old.date
            Change.Remove -> null
            is Change.To -> DateTaken(date.value.toLocalDateTime(), date.value.toInstant())
        }
        val place = when (val place = change.place) { Change.Keep -> old.place; Change.Remove -> null; is Change.To -> place.value }
        files.update { it + (item.key to Details(date, place)) }
        return null
    }

    override suspend fun interrupted() = broken
    override suspend fun restore() = broken.size.also { broken = emptyList() }
}
