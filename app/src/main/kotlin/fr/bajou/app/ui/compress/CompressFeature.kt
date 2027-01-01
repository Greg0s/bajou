package fr.bajou.app.ui.compress

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.AfterSorting
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.Feature
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.Scenes
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.rememberSystemQuestion
import fr.bajou.core.compress.CompressionProgress
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.media.MediaKind
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** [ids] limits the work to some files. Null means the whole phone. */
@Serializable data class CompressRoute(val ids: List<Long>? = null) : NavKey

/** [draft] shows the setting of the pro mode. Otherwise the person compares the presets. A null [kind] shows photos and videos. */
@Serializable data class EffectRoute(val draft: Boolean, val kind: MediaKind? = null) : NavKey

/** Chooses where the lighter files of one [kind] go. */
@Serializable data class OutputRoute(val kind: MediaKind) : NavKey

/** [only] leaves out the settings of the other kind of file. */
@Serializable data class ProRoute(val only: MediaKind? = null) : NavKey

fun compress(services: Services) = Feature(
    label = R.string.compress,
    icon = R.drawable.ic_shrink,
    route = CompressRoute(),
    left = compressionGain(services),
    describe = { gain -> if (gain == 0L) stringResource(R.string.compress_tile_done) else stringResource(R.string.compress_tile_gain, formatSize(gain)) },
    afterSorting = AfterSorting(R.string.compress_kept_files, R.drawable.ic_shrink) { CompressRoute(it) },
) { navigator ->
    val compression = services.compression
    entry<CompressRoute> { route ->
        val model = viewModel { CompressViewModel(services, route.ids?.toSet()) }
        val work by model.work.collectAsStateWithLifecycle()
        val choice by model.choice.collectAsStateWithLifecycle()
        val room by model.room.collectAsStateWithLifecycle()
        val picking by model.picking.collectAsStateWithLifecycle()
        val dropped by model.dropped.collectAsStateWithLifecycle()
        val kept by model.keptBytes.collectAsStateWithLifecycle()
        val freed by model.freed.collectAsStateWithLifecycle()
        val ask = rememberSystemQuestion(model::answered)
        // Several questions follow each other when there are more files than Android accepts at once.
        LaunchedEffect(model) { model.questions.collect { ask(services.requests.edit(it)) } }
        EveningTheme {
            val stage: (CompressionProgress?) -> Int = { if (it == null) 0 else if (it.running) 1 else 2 }
            val leave = { model.closeResult(); navigator.back() }
            Scenes(freed, key = { it != null }) { gone -> if (gone != null) {
                // The person has already read the result. They only go back to it to carry on.
                val close = { if (work.let { it != null && !it.running && !it.outOfSpace }) leave() else model.closeFreed() }
                BackHandler(onBack = close)
                FreedScreen(gone, onDone = close)
            } else Scenes(work, key = stage) { progress -> if (progress == null) Scenes(picking to choice, key = { it.first != null }) { (files, choice) -> if (files != null && choice != null) {
                BackHandler(onBack = model::cancelPicking)
                PickScreen(choice.offered, files, choice.leftAlone, dropped.size, model::pick, model::never, model::undoNever, model::bringBack, model::cancelPicking, model::keepPicking)
            } else CompressScreen(
                choice, kept, compression.hasAv1, onChoose = model::choose, onEffort = model::work, onDelete = model::delete, onOriginals = model::keep, onFree = model::free, onBack = navigator::back,
                onEffect = { navigator.open(EffectRoute(draft = false, choice?.only)) },
                onPro = {
                    compression.draft.value = choice?.chosen?.preset?.settings ?: CompressionSettings.Optimal
                    navigator.open(ProRoute(choice?.only))
                },
                onStart = model::start, onPick = model::openPicking, onPickAll = model::pickAll, onOutput = { navigator.open(OutputRoute(it)) }, onBringBack = model::bringBack,
            ) }
            else if (progress.running) WorkingScreen(progress, onStop = model::stop, onBack = navigator::back)
            else room?.let { (state, wall) ->
                ResultScreen(progress, kept, state, wall, onFree = model::free, onContinue = model::closeResult, onDone = leave)
            } ?: BlurredRoom { Loading() } } }
        }
    }
    entry<OutputRoute> { route ->
        val model = viewModel { OutputViewModel(services, route.kind) }
        val state by model.state.collectAsStateWithLifecycle()
        EveningTheme { OutputScreen(route.kind, state, model::choose, model::create, navigator::back) }
    }
    entry<EffectRoute> { route ->
        val model = viewModel { EffectViewModel(services, route) }
        val state by model.state.collectAsStateWithLifecycle()
        EveningTheme {
            EffectScreen(
                state, keepLabel = if (route.draft) R.string.effect_back else R.string.effect_keep, model::pick, model::other, onBack = navigator::back,
                onKeep = { model.keep(); navigator.back() },
            )
        }
    }
    entry<ProRoute> { route ->
        val model = viewModel { ProViewModel(services) }
        val draft by compression.draft.collectAsStateWithLifecycle()
        val samples by model.samples.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        EveningTheme {
            ProScreen(
                draft ?: CompressionSettings.Optimal, samples, compression.hasAv1, onChange = { compression.draft.value = it }, onBack = navigator::back,
                onSee = { kind -> navigator.open(EffectRoute(draft = true, kind)) },
                onSave = { name -> scope.launch { model.save(name); navigator.back() } }, only = route.only,
            )
        }
    }
}
