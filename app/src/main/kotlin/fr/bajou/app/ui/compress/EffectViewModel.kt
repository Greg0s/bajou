package fr.bajou.app.ui.compress

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.Services
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.ExpectedLoss
import fr.bajou.core.compress.Preset
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.compress.estimate
import fr.bajou.core.compress.examples
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
