package fr.bajou.app.ui.compress

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.Services
import fr.bajou.core.compress.CompressionPlan
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.ExpectedLoss
import fr.bajou.core.compress.Preset
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.compress.canCompress
import fr.bajou.core.compress.estimate
import fr.bajou.core.compress.plan
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.core.triage.Verdict
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PresetChoice(val preset: Preset, val plan: CompressionPlan)

/** [before] is the weight of every file that at least one preset can lighten, so that presets compare on the same base. */
data class ChoiceState(val presets: List<PresetChoice>, val chosen: PresetChoice, val before: Long) {
    fun after(choice: PresetChoice) = before - choice.plan.gain
}

/** Files that may be compressed: neither done already, nor about to be thrown away. */
private fun candidates(services: Services): Flow<List<MediaItem>> =
    combine(services.library.items, services.compression.store.handled, services.triage.overview) { items, handled, overview ->
        items.filter { canCompress(it) && it.key !in handled && overview.verdicts[it.key] != Verdict.Discard }
    }

fun compressionGain(services: Services): Flow<Long?> =
    combine(candidates(services), services.compression.store.chosen) { items, chosen -> plan(items, chosen.settings, emptySet()).gain }
        .flowOn(Dispatchers.Default)

class CompressViewModel(services: Services, private val ids: Set<Long>?) : ViewModel() {
    private val compression = services.compression

    val work = compression.job.state

    /** Null while the library is being read. */
    val choice = combine(candidates(services), compression.store.presets, compression.store.chosen) { all, mine, chosen ->
        val items = if (ids == null) all else all.filter { it.id in ids }
        val choices = (Preset.builtIn + mine).map { PresetChoice(it, plan(items, it.settings, emptySet())) }
        val worth = choices.flatMapTo(HashSet()) { it.plan.items }
        ChoiceState(choices, choices.firstOrNull { it.preset.id == chosen.id } ?: choices.first(), worth.sumOf { it.sizeBytes })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The room behind the result, as sorted as the phone is. Null while the library is being read. */
    val room = combine(services.triage.overview, services.wall.photos) { overview, wall -> overview.room to wall }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Weight of the originals still in the trash. */
    val keptBytes = MutableStateFlow(0L)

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

    fun choose(preset: Preset) { viewModelScope.launch { compression.store.choose(preset.id) } }
    fun delete(preset: Preset) { viewModelScope.launch { compression.store.deletePreset(preset.id) } }
    fun stop() { viewModelScope.launch { compression.job.stop() } }
    fun closeResult() = compression.job.clear()

    fun free() {
        viewModelScope.launch {
            compression.replacer.deleteKept()
            keptBytes.value = compression.replacer.keptBytes()
        }
    }

    /** Asks about the plan on screen. The work starts with [answered]. */
    fun start() {
        asked = choice.value?.chosen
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
        val items = choice.plan.items.take(allowed)
        val plan = CompressionPlan(items, items.sumOf { it.sizeBytes }, items.sumOf { estimate(it, choice.preset.settings).bytes })
        compression.start(plan, choice.preset.settings)
    }
}

data class EffectState(
    /** Null when nothing can be shown. */
    val item: MediaItem? = null,
    val presets: List<Preset> = emptyList(),
    val chosen: Preset? = null,
    val result: Result = Result.Loading,
    val canChange: Boolean = false,
) {
    sealed interface Result {
        data object Loading : Result
        data class Ready(val before: Bitmap, val after: Bitmap, val bytes: Long, val loss: ExpectedLoss) : Result

        /** The file would be left as it is. */
        data object LeftAlone : Result
        data object Failed : Result
    }
}

class EffectViewModel(private val services: Services, private val route: EffectRoute) : ViewModel() {
    private val compression = services.compression
    val state = MutableStateFlow(EffectState())
    private var examples = emptyList<MediaItem>()

    init {
        viewModelScope.launch {
            val items = candidates(services).first()
            fun heaviest(kind: MediaKind) = items.filter { it.kind == kind }.sortedByDescending { it.sizeBytes }.take(EXAMPLES)
            // A photo first: it is ready at once, and its detail is easier to judge.
            examples = if (route.draft) heaviest(if (route.video) MediaKind.Video else MediaKind.Photo) else {
                val photos = heaviest(MediaKind.Photo)
                photos.take(3) + heaviest(MediaKind.Video).take(2) + photos.drop(3)
            }
            val draft = compression.draft.value.takeIf { route.draft }?.let { Preset(0, null, it) }
            val presets = if (draft != null) listOf(draft) else Preset.builtIn + compression.store.presets.first()
            val result = if (examples.isEmpty()) EffectState.Result.Failed else EffectState.Result.Loading
            state.value = EffectState(examples.firstOrNull(), presets, draft ?: compression.store.chosen.first(), result, canChange = examples.size > 1)
            state.map { it.item to it.chosen }.distinctUntilChanged().collectLatest { (item, preset) ->
                if (item != null && preset != null) {
                    val loaded = load(item, preset.settings)
                    state.update { it.copy(result = loaded) }
                }
            }
        }
    }

    private suspend fun load(item: MediaItem, settings: CompressionSettings) = try {
        val preview = compression.preview.load(item, settings)
        EffectState.Result.Ready(preview.before, preview.after, preview.bytes, estimate(item, settings).loss)
    } catch (e: SkippedException) {
        if (e.reason == SkipReason.AlreadyLight) EffectState.Result.LeftAlone else EffectState.Result.Failed
    }

    fun pick(preset: Preset) = state.update { if (it.chosen == preset) it else it.copy(chosen = preset, result = EffectState.Result.Loading) }

    fun other() = state.update {
        it.copy(item = examples[(examples.indexOf(it.item) + 1) % examples.size], result = EffectState.Result.Loading)
    }

    fun keep() {
        val preset = state.value.chosen ?: return
        // Outlives the screen, which closes at once.
        if (!route.draft) services.background.launch { compression.store.choose(preset.id) }
    }

    private companion object { const val EXAMPLES = 10 }
}

/** One ordinary file of each kind, to show what a setting would give. */
data class Samples(val photo: MediaItem? = null, val video: MediaItem? = null)

class ProViewModel(private val services: Services) : ViewModel() {
    val samples = candidates(services).map { items ->
        fun ordinary(kind: MediaKind) = items.filter { it.kind == kind && it.width > 0 }.sortedBy { it.sizeBytes }.let { it.getOrNull(it.size / 2) }
        Samples(ordinary(MediaKind.Photo), ordinary(MediaKind.Video))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Samples())

    suspend fun save(name: String) {
        val store = services.compression.store
        store.choose(store.savePreset(name, services.compression.draft.value ?: return))
    }
}
