package fr.bajou.app.ui.dates

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.Feature
import fr.bajou.app.ui.Navigator
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.rememberSystemQuestion
import fr.bajou.core.map.Places
import fr.bajou.core.map.WorldMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Goes through the photos without a place. */
@Serializable data object DatesRoute : NavKey
@Serializable data object ChooseFilesRoute : NavKey
@Serializable data class EditDetailsRoute(val ids: List<Long>) : NavKey

fun dates(services: Services) = Feature(
    label = R.string.dates_title,
    icon = R.drawable.ic_place,
    route = DatesRoute,
    left = missingPlaces(services.library, services.details),
    describe = { left ->
        when {
            left < 0 -> plural(R.plurals.dates_tile_repair, (-left).toInt())
            left == 0L -> stringResource(R.string.dates_tile_done)
            else -> plural(R.plurals.dates_tile_left, left.toInt())
        }
    },
    screens = { navigator ->
        entry<DatesRoute> { Dates(services, null, navigator) }
        entry<EditDetailsRoute> { Dates(services, it.ids.toSet(), navigator) }
        chooseFiles(services, navigator)
    },
)

@Composable
private fun Dates(services: Services, ids: Set<Long>?, navigator: Navigator) {
    val work = LocalMapWork.current
    val model = viewModel { DatesViewModel(services.library, services.details, ids, work = work) }
    val state by model.state.collectAsStateWithLifecycle(DatesState.Reading(0))
    val dots by model.dots.collectAsStateWithLifecycle()
    val atlas by produceState<Atlas?>(null) { value = withContext(work) { Atlas(services.details.map, services.details.places) } }
    val ask = rememberSystemQuestion(model::answered)
    val askRepair = rememberSystemQuestion(model::repair)
    DatesScreen(
        state, atlas, dots,
        DatesActions(
            onBack = navigator::back, onPlace = model::setPlace, onDate = model::setDate, onRemoveDate = model::removeDate, onToggle = model::toggle,
            onApply = { model.request().let { if (it.isNotEmpty()) ask(services.requests.edit(it)) } },
            onLater = model::later, onNever = model::never, onUndoNever = model::undoNever, onBringBack = model::bringBack, onContinue = model::continueToNext,
            onRepair = { askRepair(services.requests.edit(it)) },
            onOthers = if (ids == null) ({ navigator.open(ChooseFilesRoute) }) else null,
        ),
    )
}

private fun EntryProviderScope<NavKey>.chooseFiles(services: Services, navigator: Navigator) = entry<ChooseFilesRoute> {
    val months by remember { services.library.items.map(::filesByMonth).flowOn(Dispatchers.Default) }.collectAsStateWithLifecycle(null)
    ChooseFilesScreen(months, onBack = navigator::back) { navigator.replace(EditDetailsRoute(it)) }
}

/** The bundled map and its towns. */
class Atlas(val map: WorldMap, val places: Places)
