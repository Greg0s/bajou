package fr.bajou.app.ui.compress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.Services
import fr.bajou.app.ui.roomNow
import fr.bajou.core.compress.CompressionPlan
import fr.bajou.core.compress.Lightening
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.Preset
import fr.bajou.core.compress.compressible
import fr.bajou.core.compress.estimate
import fr.bajou.core.compress.lightenings
import fr.bajou.core.compress.plan
import fr.bajou.core.compress.settled
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PresetChoice(val preset: Preset, val plan: CompressionPlan)

/** [before] is the weight of every file that at least one preset can lighten, so that presets compare on the same base. */
data class ChoiceState(
    val presets: List<PresetChoice>, val chosen: PresetChoice, val before: Long,
    /** Files that would get lighter, picked or not. */
    val offered: List<Lightening> = emptyList(),
    /** Whether the person picked files, instead of taking them all. */
    val picked: Boolean = false,
    /** The kind of every file concerned, null when there are photos and videos. Settings of the other kind would have no effect. */
    val only: MediaKind? = null,
    val originals: Originals = Originals.Remove,
    val outputs: Outputs = Outputs(),
    /** How many files the person wants to leave as they are. */
    val leftAlone: Int = 0,
) {
    fun after(choice: PresetChoice) = before - choice.plan.gain
}

/** The files a compression could make lighter. */
internal fun candidates(services: Services): Flow<List<MediaItem>> =
    combine(services.library.items, services.compression.store.settled, services.triage.overview) { items, settled, overview ->
        compressible(items, settled, overview.verdicts)
    }.flowOn(Dispatchers.Default)

fun compressionGain(services: Services): Flow<Long?> =
    combine(candidates(services), services.compression.store.chosen) { items, chosen -> plan(items, chosen.settings).gain }
        .flowOn(Dispatchers.Default)

class CompressViewModel(private val services: Services, private val ids: Set<Long>?) : ViewModel() {
    private val compression = services.compression

    val work = compression.job.state

    /** The files the person wants to compress, null for all of them. */
    private val picked = MutableStateFlow<Set<Long>?>(null)

    /** The choice being made on the screen that lists the files, null outside of it. */
    val picking = MutableStateFlow<Set<Long>?>(null)

    /** Files just left alone: the person can still change their mind. */
    val dropped = MutableStateFlow(emptyList<MediaKey>())

    private val leftAlone = combine(services.library.items, compression.store.handled, compression.store.leftAlone.keys) { items, handled, keys ->
        if (keys.isEmpty()) emptyList() else items.filter { it.key in keys && it.key !in handled && (ids == null || it.id in ids) }.map { it.key }
    }

    private val options = combine(compression.store.originals, compression.store.outputs, leftAlone, ::Triple)

    /** Null while the library is being read. */
    val choice = combine(candidates(services), compression.store.presets, compression.store.chosen, options, picked) { all, presets, chosen, (originals, outputs, leftAlone), picked ->
        val offered = if (ids == null) all else all.filter { it.id in ids }
        val items = if (picked == null) offered else offered.filter { it.id in picked }
        val choices = presets.map { PresetChoice(it, plan(items, it.settings)) }
        val worth = choices.flatMapTo(HashSet()) { it.plan.items }
        ChoiceState(choices, choices.firstOrNull { it.preset.id == chosen.id } ?: choices.first(), worth.sumOf { it.sizeBytes }, lightenings(offered, chosen.settings), picked != null,
            items.mapTo(HashSet()) { it.kind }.singleOrNull(), originals, outputs, leftAlone.size)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The room behind the result, as sorted as the phone is. Null while the library is being read. */
    val room = roomNow(services.triage, services.wall).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Weight of the originals still in the trash. */
    val keptBytes = MutableStateFlow(0L)

    /** What was just freed, until the person has seen it. */
    val freed = MutableStateFlow<Freed?>(null)

    /** Groups of files to ask Android about, one after the other. */
    private val pending = Channel<List<MediaItem>>(Channel.CONFLATED)
    val questions = pending.receiveAsFlow()
    private var asked: PresetChoice? = null
    private var allowed = 0

    init {
        viewModelScope.launch {
            work.map { it?.running }.distinctUntilChanged().collect { keptBytes.value = compression.replacer.keptBytes() }
        }
    }

    /** Starts empty rather than full: someone who picks wants a few files, and one tap takes them all. */
    fun openPicking() { dropped.value = emptyList(); picking.value = picked.value ?: emptySet() }
    fun pick(files: Set<Long>) { picking.value = files }
    fun cancelPicking() { picking.value = null }
    fun keepPicking() {
        val files = picking.value ?: return
        val all = choice.value?.offered.orEmpty().all { it.item.id in files }
        picked.value = files.takeIf { it.isNotEmpty() && !all }
        picking.value = null
    }
    /** The files picked on the screen that lists them will never be offered again, at night either. */
    fun never() {
        val files = picking.value ?: return
        val keys = choice.value?.offered.orEmpty().filter { it.item.id in files }.map { it.item.key }.ifEmpty { return }
        picking.value = emptySet()
        picked.value = picked.value?.minus(files)?.ifEmpty { null }
        dropped.value = keys
        viewModelScope.launch { compression.store.leftAlone.add(keys) }
    }

    fun undoNever() {
        val keys = dropped.value
        dropped.value = emptyList()
        viewModelScope.launch { compression.store.leftAlone.remove(keys) }
    }

    fun bringBack() {
        dropped.value = emptyList()
        viewModelScope.launch { compression.store.leftAlone.remove(leftAlone.first()) }
    }

    fun pickAll() { picked.value = null }

    fun choose(preset: Preset) { viewModelScope.launch { compression.store.choose(preset.id) } }
    fun work(effort: PhotoEffort) { viewModelScope.launch { compression.store.setEffort(effort) } }
    fun keep(originals: Originals) { viewModelScope.launch { compression.store.setOriginals(originals) } }
    fun delete(preset: Preset) { viewModelScope.launch { compression.store.deletePreset(preset.id) } }
    fun stop() { viewModelScope.launch { compression.job.stop() } }
    fun closeResult() = compression.job.clear()

    fun free() {
        viewModelScope.launch {
            val before = services.storage.read()
            val items = services.library.items.first()
            val handled = compression.store.handled.first()
            val bytes = compression.replacer.deleteKept()
            // Nothing to show when Android refused.
            if (bytes > 0) freed.value = withContext(Dispatchers.Default) {
                Freed(bytes, before, items.sumOf { it.sizeBytes }, items.filter { it.key in handled }.take(5))
            }
            keptBytes.value = compression.replacer.keptBytes()
        }
    }

    fun closeFreed() { freed.value = null }

    /** Asks about the plan on screen. The work starts with [answered], or at once when no original changes. */
    fun start() {
        val state = choice.value ?: return
        if (state.originals == Originals.Keep) return run(state.chosen, state.chosen.plan.items, Originals.Keep)
        asked = state.chosen
        allowed = 0
        remaining()?.let(pending::trySend)
    }

    private fun remaining() = asked?.plan?.items?.drop(allowed)?.take(MediaRequests.MAX_ITEMS)?.takeIf { it.isNotEmpty() }

    /** Compresses what the person allowed, even if they stopped at the second question. */
    fun answered(accepted: Boolean) {
        val choice = asked ?: return
        if (accepted) {
            allowed += remaining()?.size ?: 0
            remaining()?.let { pending.trySend(it); return }
        }
        asked = null
        if (allowed == 0) return
        run(choice, choice.plan.items.take(allowed), Originals.Remove)
    }

    private fun run(choice: PresetChoice, items: List<MediaItem>, originals: Originals) {
        val plan = CompressionPlan(items, items.sumOf { it.sizeBytes }, items.sumOf { estimate(it, choice.preset.settings).bytes })
        compression.start(plan, choice.preset.settings, originals)
        picked.value = null
    }
}
