package fr.bajou.app.ui.choose

import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.Feature
import fr.bajou.app.ui.ReviewRoute
import fr.bajou.app.ui.plural
import fr.bajou.core.choose.SimilarPhotos
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Serializable data object ChooseRoute : NavKey

/** Choosing among near-identical photos. */
fun choose(services: Services): Feature {
    val similar = SimilarPhotos(services.triage.overview, services.photoReader)
    return Feature(
        R.string.choose_tile, R.drawable.ic_choose, ChooseRoute,
        // "Nothing left" is only true once every photo has been looked at.
        left = similar.found.map { if (it.searching && it.series.isEmpty()) null else it.series.size.toLong() },
        describe = { if (it == 0L) stringResource(R.string.choose_tile_done) else plural(R.plurals.choose_tile_left, it.toInt()) },
        screens = { navigator ->
            entry<ChooseRoute> {
                val model = viewModel { ChooseViewModel(services.triage, services.wall, similar) }
                val state by model.state.collectAsStateWithLifecycle()
                ChooseScreen(
                    state, model::toggle, model::confirm, model::later, model::undo,
                    onBack = navigator::back, onReview = { navigator.replace(ReviewRoute) },
                )
            }
        },
    )
}
