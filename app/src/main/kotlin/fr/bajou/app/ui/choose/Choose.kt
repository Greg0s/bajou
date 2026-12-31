package fr.bajou.app.ui.choose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.Feature
import fr.bajou.app.ui.Navigator
import fr.bajou.app.ui.ReviewRoute
import fr.bajou.app.ui.plural
import fr.bajou.core.choose.SimilarPhotos
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Serializable data object CopiesRoute : NavKey
@Serializable data object ChooseRoute : NavKey

/** The tile counts the copies first, and the series once there are none. Both travel in the one number a tile has. */
private const val COPIES = 1_000_000L

/** Files present several times, then choosing among near-identical photos. */
fun choose(services: Services): Feature {
    val similar = SimilarPhotos(services.triage.overview, services.photoReader)
    return Feature(
        R.string.choose_tile, R.drawable.ic_choose, CopiesRoute,
        // "Nothing left" is only true once every file has been looked at.
        left = combine(services.copies.found, similar.found) { copies, series ->
            val left = copies.extraCount * COPIES + series.series.size
            if (left == 0L && (copies.searching || series.searching)) null else left
        },
        describe = {
            when {
                it >= COPIES -> plural(R.plurals.copies_tile, (it / COPIES).toInt())
                it > 0 -> plural(R.plurals.choose_tile_left, it.toInt())
                else -> stringResource(R.string.choose_tile_done)
            }
        },
        screens = { navigator ->
            entry<CopiesRoute> { CopiesOrSeries(services, similar, navigator) }
            entry<ChooseRoute> { Series(services, similar, navigator) }
        },
    )
}

/** Without any copy, the series show at once: nobody needs to see an empty list first. */
@Composable
private fun CopiesOrSeries(services: Services, similar: SimilarPhotos, navigator: Navigator) {
    val model = viewModel { CopiesViewModel(services.copies, similar.found.map { it.series.size }) }
    val state by model.state.collectAsStateWithLifecycle()
    var skipped by rememberSaveable { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(state == null) { if (skipped == null) state?.let { skipped = it.choices.isEmpty() } }
    if (skipped == true) return Series(services, similar, navigator)
    val settled = state?.settled
    LaunchedEffect(settled) {
        if (settled == null) return@LaunchedEffect
        if (settled.discarded > 0) navigator.replace(ReviewRoute) else if (settled.different == 0) navigator.replace(ChooseRoute)
    }
    CopiesScreen(state, model::toggle, model::confirm, onSeries = { navigator.open(ChooseRoute) }, onBack = navigator::back)
}

@Composable
private fun Series(services: Services, similar: SimilarPhotos, navigator: Navigator) {
    val model = viewModel { ChooseViewModel(services.triage, services.wall, similar) }
    val state by model.state.collectAsStateWithLifecycle()
    ChooseScreen(
        state, model::toggle, model::confirm, model::later, model::undo,
        onBack = navigator::back, onReview = { navigator.replace(ReviewRoute) },
    )
}
