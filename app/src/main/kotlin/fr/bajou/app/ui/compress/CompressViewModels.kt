package fr.bajou.app.ui.compress

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.Services
import fr.bajou.core.compress.CompressionPlan
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.ExpectedLoss
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.Preset
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.compress.compressible
import fr.bajou.core.compress.Lightening
import fr.bajou.core.compress.estimate
import fr.bajou.core.compress.lightenings
import fr.bajou.core.compress.examples
import fr.bajou.core.compress.plan
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.data.MediaRequests
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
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
import kotlinx.coroutines.flow.update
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
) {
    fun after(choice: PresetChoice) = before - choice.plan.gain
}

private fun candidates(services: Services): Flow<List<MediaItem>> =
    combine(services.library.items, services.compression.store.handled, services.triage.overview) { items, handled, overview ->
        compressible(items, handled, overview.verdicts)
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

    /** Null while the library is being read. */
    val choice = combine(candidates(services), compression.store.presets, compression.store.chosen, compression.store.originals, picked) { all, presets, chosen, originals, picked ->
        val offered = if (ids == null) all else all.filter { it.id in ids }
        val items = if (picked == null) offered else offered.filter { it.id in picked }
        val choices = presets.map { PresetChoice(it, plan(items, it.settings)) }
        val worth = choices.flatMapTo(HashSet()) { it.plan.items }
        ChoiceState(choices, choices.firstOrNull { it.preset.id == chosen.id } ?: choices.first(), worth.sumOf { it.sizeBytes }, lightenings(offered, chosen.settings), picked != null,
            items.mapTo(HashSet()) { it.kind }.singleOrNull(), originals)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The room behind the result, as sorted as the phone is. Null while the library is being read. */
    val room = combine(services.triage.overview, services.wall.photos) { overview, wall -> overview.room to wall }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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
    fun openPicking() { picking.value = picked.value ?: emptySet() }
    fun pick(files: Set<Long>) { picking.value = files }
    fun cancelPicking() { picking.value = null }
    fun keepPicking() {
        val files = picking.value ?: return
        val all = choice.value?.offered.orEmpty().all { it.item.id in files }
        picked.value = files.takeIf { it.isNotEmpty() && !all }
        picking.value = null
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

data class EffectState(
    /** The file on screen, null while none was found. */
    val item: MediaItem? = null,
    val presets: List<Preset> = emptyList(),
    val chosen: Preset? = null,
    val result: Result = Result.Loading,
    val canChange: Boolean = false,
) {
    sealed interface Result {
        data object Loading : Result

        /** At least one file was tried in vain. The person must know why it takes longer. */
        data object Searching : Result
        data class Ready(val before: Bitmap, val after: Bitmap, val bytes: Long, val loss: ExpectedLoss) : Result

        /** Nothing found in the time allowed, but some files were not tried. */
        data object NothingYet : Result

        /** No file would get lighter. */
        data object LeftAlone : Result
        data object Failed : Result
    }
}

/** Shows real results only: a file that the setting would leave as it is gives way to the next one. */
class EffectViewModel(
    private val services: Services, private val route: EffectRoute,
    /** After this time no other file is tried: nobody should wait without an end. */
    private val patience: Duration = 5.seconds,
) : ViewModel() {
    private val compression = services.compression
    val state = MutableStateFlow(EffectState())
    private var files = emptyList<MediaItem>()

    /** Files already tried in vain, with the setting. */
    private val useless = HashMap<Pair<MediaKey, CompressionSettings>, SkipReason>()
    private var search: Job? = null

    init {
        viewModelScope.launch {
            files = candidates(services).first()
            val draft = compression.draft.value.takeIf { route.draft }?.let { Preset(0, null, it) }
            val presets = if (draft != null) listOf(draft) else compression.store.presets.first()
            state.value = EffectState(presets = presets)
            show(draft ?: compression.store.chosen.first(), next = false)
        }
    }

    /** Looks for an example from the current file on, or from the one after it. */
    private fun show(preset: Preset, next: Boolean) {
        val previous = search
        val current = state.value.item
        state.update { it.copy(chosen = preset, result = EffectState.Result.Loading) }
        search = viewModelScope.launch {
            // Two videos must not be encoded at once.
            previous?.cancelAndJoin()
            val settings = preset.settings
            val all = withContext(Dispatchers.Default) { examples(files, settings, route.kind) }
            val from = all.indexOfFirst { it.key == current?.key }.let { if (it >= 0 && next) it + 1 else it.coerceAtLeast(0) }
            val start = TimeSource.Monotonic.markNow()
            var tried = false
            for (item in all.drop(from) + all.take(from)) {
                if (item.key to settings in useless) continue
                if (tried && start.elapsedNow() >= patience) {
                    state.update { it.copy(item = null, result = EffectState.Result.NothingYet, canChange = true) }
                    return@launch
                }
                if (tried) state.update { it.copy(result = EffectState.Result.Searching) }
                tried = true
                try {
                    val preview = compression.preview.load(item, settings)
                    val ready = EffectState.Result.Ready(preview.before, preview.after, preview.bytes, estimate(item, settings).loss)
                    state.update { it.copy(item = item, result = ready, canChange = all.count { other -> other.key to settings !in useless } > 1) }
                    return@launch
                } catch (e: SkippedException) {
                    useless[item.key to settings] = e.reason
                }
            }
            val broken = all.isNotEmpty() && all.none { useless[it.key to settings] == SkipReason.AlreadyLight }
            state.update { it.copy(item = null, result = if (broken) EffectState.Result.Failed else EffectState.Result.LeftAlone, canChange = false) }
        }
    }

    fun pick(preset: Preset) { if (state.value.chosen != preset) show(preset, next = false) }

    fun other() { state.value.chosen?.let { show(it, next = true) } }

    fun keep() {
        val preset = state.value.chosen ?: return
        // Outlives the screen, which closes at once.
        if (!route.draft) services.background.launch { compression.store.choose(preset.id) }
    }
}

/** One ordinary file of each kind, among those worth compressing, to show what a setting would give. */
data class Samples(val photo: MediaItem? = null, val video: MediaItem? = null)

class ProViewModel(private val services: Services) : ViewModel() {
    val samples = candidates(services).map { items ->
        val worth = plan(items, CompressionSettings.Optimal).items
        fun ordinary(kind: MediaKind) = worth.filter { it.kind == kind && it.width > 0 }.sortedBy { it.sizeBytes }.let { it.getOrNull(it.size / 2) }
        Samples(ordinary(MediaKind.Photo), ordinary(MediaKind.Video))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Samples())

    suspend fun save(name: String) {
        val store = services.compression.store
        store.choose(store.savePreset(name, services.compression.draft.value ?: return))
    }
}
