package fr.bajou.app.ui.dates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.core.details.Change
import fr.bajou.core.details.DetailsChange
import fr.bajou.core.details.DetailsEditor
import fr.bajou.core.details.KnownPlace
import fr.bajou.core.details.PlaceGap
import fr.bajou.core.details.PlaceReader
import fr.bajou.core.details.PlacelessStore
import fr.bajou.core.details.SkipReason
import fr.bajou.core.details.placeGaps
import fr.bajou.core.details.shiftedDates
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.map.Places
import fr.bajou.core.map.WorldMap
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaLibrary
import fr.bajou.data.MediaRequests
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What this feature needs. The map and the towns are read on first use. */
class DetailsTools(
    val reader: PlaceReader, val editor: DetailsEditor, val placeless: PlacelessStore, map: () -> WorldMap = WorldMap::bundled, places: () -> Places = Places::bundled,
) {
    val map by lazy(map)
    val places by lazy(places)
}

sealed interface DatesState {
    /** [toRead] photos have not been opened yet. */
    data class Reading(val toRead: Int) : DatesState

    /** An edit was cut short, by an empty battery for example. */
    data class Repair(val items: List<MediaItem>) : DatesState
    /** [dropped] files were just left without a place: the person can still change their mind. */
    data class Editing(val draft: Draft, val dropped: Int = 0) : DatesState
    data class Working(val done: Int, val total: Int) : DatesState
    data class Done(val changed: Int, val skipped: Map<SkipReason, Int>, val hasMore: Boolean) : DatesState
    /** [placeless] is how many files the person left without a place, [dropped] how many of them just now. */
    data class NothingLeft(val skippedSome: Boolean, val placeless: Int = 0, val dropped: Int = 0) : DatesState
}

/** What the person is preparing. Nothing is written before they apply it. */
data class Draft(
    /** Every file proposed, earliest first. [items] are those still chosen. */
    val all: List<MediaItem>,
    val items: List<MediaItem> = all,
    /** Set when the app proposed these files. */
    val gap: PlaceGap? = null,
    /** Current places, for files chosen by the person. */
    val places: Map<MediaKey, GeoPoint?> = emptyMap(),
    val undated: Set<MediaKey> = emptySet(),
    val place: Change<GeoPoint> = Change.Keep,
    /** The new date of the earliest file. */
    val date: Change<OffsetDateTime> = Change.Keep,
) {
    val isReady get() = items.isNotEmpty() && (place != Change.Keep || date != Change.Keep)
    val isSuggestion get() = gap?.suggestion != null && place == Change.To(gap.suggestion)
    val hasPlace get() = items.any { places[it.key] != null }

    /** The place to show: the new one, or the one these files share. */
    val shownPlace: GeoPoint? get() = when (place) {
        is Change.To -> place.value
        Change.Remove -> null
        Change.Keep -> items.firstNotNullOfOrNull { places[it.key] }
    }
    val hasSeveralPlaces get() = place == Change.Keep && items.map { places[it.key] }.let { found ->
        val first = found.firstOrNull()
        found.any { if (it == null || first == null) it != first else it.distanceKm(first) > 10 }
    }

    /** One change for each file. */
    fun changes(zone: ZoneId): Map<MediaItem, DetailsChange> {
        val dates = (date as? Change.To)?.let { shiftedDates(items, it.value, zone) }
        return items.associateWith { DetailsChange(if (dates == null) date else Change.To(dates.getValue(it)), place) }
    }
}

/** [ids] are the files chosen by the person. Null to go through the photos without a place. */
class DatesViewModel(
    private val library: MediaLibrary, private val tools: DetailsTools, private val ids: Set<Long>?,
    private val zone: ZoneId = ZoneId.systemDefault(), private val work: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val shown = MutableStateFlow<DatesState>(DatesState.Reading(0))
    val state: Flow<DatesState> get() = shown

    /** The person's own photos on the map. */
    val dots = MutableStateFlow(emptyList<GeoPoint>())
    private val later = HashSet<MediaKey>()
    private var dropped = emptyList<MediaKey>()
    private var requested: Draft? = null

    init {
        viewModelScope.launch { start() }
        viewModelScope.launch {
            tools.reader.index.collect { index ->
                // Points a few hundred meters apart are the same dot.
                dots.value = withContext(work) {
                    index.known.keys.mapNotNull { (index.known[it] as? KnownPlace.At)?.point }
                        .distinctBy { (it.latitude * 300).toInt() to (it.longitude * 300).toInt() }.take(MAX_DOTS)
                }
            }
        }
    }

    private suspend fun start() {
        val broken = tools.editor.interrupted()
        if (broken.isNotEmpty()) shown.value = DatesState.Repair(broken) else next()
    }

    /** Shows the next group, or the files chosen by the person. */
    private suspend fun next() {
        val items = library.items.first()
        if (ids != null) {
            val chosen = items.filter { it.id in ids }.sortedBy { it.takenAt }
            val read = chosen.associateWith { tools.editor.read(it) }
            shown.value = if (chosen.isEmpty()) DatesState.NothingLeft(false) else DatesState.Editing(
                Draft(chosen, places = chosen.associate { it.key to read[it]?.place }, undated = chosen.filter { read[it] != null && read[it]?.date == null }.mapTo(HashSet()) { it.key }),
            )
            return
        }
        shown.value = DatesState.Reading(0)
        val index = tools.reader.index.onEach { if (it.toRead > 0) shown.value = DatesState.Reading(it.toRead) }.first { it.toRead == 0 }
        val placeless = tools.placeless.keys.first()
        val files = library.items.first()
        val gap = withContext(work) { placeGaps(files, index, placeless) }.firstOrNull { gap -> gap.items.none { it.key in later } }
        shown.value = if (gap == null) DatesState.NothingLeft(later.isNotEmpty(), files.count { it.key in placeless && index.place(it) == null }, dropped.size) else DatesState.Editing(
            Draft(gap.items, gap = gap, place = gap.suggestion?.let { Change.To(it) } ?: Change.Keep), dropped.size,
        )
    }

    private fun edit(change: (Draft) -> Draft) = shown.update { if (it is DatesState.Editing) it.copy(change(it.draft)) else it }

    fun setPlace(place: Change<GeoPoint>) = edit { it.copy(place = place) }
    fun setDate(first: LocalDateTime) = edit { it.copy(date = Change.To(first.atZone(zone).toOffsetDateTime())) }
    fun removeDate() = edit { it.copy(date = Change.Remove) }
    fun toggle(item: MediaItem) = edit { draft -> draft.copy(items = draft.all.filter { if (it == item) it !in draft.items else it in draft.items }) }

    fun later() {
        val draft = (shown.value as? DatesState.Editing)?.draft ?: return
        draft.all.mapTo(later) { it.key }
        continueToNext()
    }

    /** Never suggests the chosen files again. Those left out come back at once, as a group of their own. */
    fun never() {
        val draft = (shown.value as? DatesState.Editing)?.draft?.takeIf { it.items.isNotEmpty() } ?: return
        dropped = draft.items.map { it.key }
        viewModelScope.launch { tools.placeless.add(dropped); next() }
    }

    fun undoNever() {
        val keys = dropped.ifEmpty { return }
        dropped = emptyList()
        viewModelScope.launch { tools.placeless.remove(keys); next() }
    }

    /** Suggests again every file left without a place. */
    fun bringBack() {
        dropped = emptyList()
        viewModelScope.launch { tools.placeless.remove(tools.placeless.keys.first()); next() }
    }

    /** The files Android must ask about before [apply]. */
    fun request(): List<MediaItem> {
        val draft = (shown.value as? DatesState.Editing)?.draft?.takeIf { it.isReady } ?: return emptyList()
        return draft.items.take(MediaRequests.MAX_ITEMS).also { requested = draft.copy(items = it) }
    }

    fun answered(accepted: Boolean) {
        val draft = requested.takeIf { accepted } ?: return
        requested = null
        viewModelScope.launch {
            val skipped = HashMap<SkipReason, Int>()
            val changes = draft.changes(zone)
            changes.entries.forEachIndexed { i, (item, change) ->
                shown.value = DatesState.Working(i, changes.size)
                tools.editor.edit(item, change)?.let { reason ->
                    skipped.merge(reason, 1, Int::plus)
                    later += item.key // Proposing it again would fail again.
                }
            }
            library.refresh()
            shown.value = DatesState.Done(changes.size - skipped.values.sum(), skipped, hasMore = ids == null)
        }
    }

    fun repair(accepted: Boolean) {
        if (accepted) viewModelScope.launch { tools.editor.restore(); library.refresh(); start() }
    }

    fun continueToNext() {
        dropped = emptyList()
        viewModelScope.launch { next() }
    }

    private companion object { const val MAX_DOTS = 400 }
}

/** How many photos have no place. Null while they are being read, and below zero when files need a repair. */
fun missingPlaces(library: MediaLibrary, tools: DetailsTools): Flow<Long?> = flow {
    val broken = tools.editor.interrupted().size
    if (broken > 0) emitAll(flowOf(-broken.toLong()))
    else emitAll(combine(library.items, tools.reader.index, tools.placeless.keys) { items, index, placeless -> if (index.toRead > 0) null else placeGaps(items, index, placeless).sumOf { it.items.size }.toLong() })
}.flowOn(Dispatchers.Default)
