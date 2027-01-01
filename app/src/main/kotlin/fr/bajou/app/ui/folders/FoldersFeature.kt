package fr.bajou.app.ui.folders

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.AfterSorting
import fr.bajou.app.ui.Feature
import fr.bajou.app.ui.SortRoute
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.rememberSystemQuestion
import fr.bajou.core.folders.Folders
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Serializable data object FoldersRoute : NavKey

/** [place] is [SCREENSHOTS], [SMALL_FOLDERS] or the path of a folder. */
@Serializable data class FolderRoute(val place: String) : NavKey

const val SCREENSHOTS = "screenshots"
const val SMALL_FOLDERS = "small-folders"

/** Files planned for a folder, and unsorted files that are neither there nor in the camera's folder. */
private val Folders.left get() = planned.size + (toSort + small + listOfNotNull(screenshots)).sumOf { it.unsorted }

fun foldersFeature(services: Services) = foldersFeature(services, justDeleted = MutableStateFlow(null))

/** [justDeleted] goes from the screen of a folder, which closes, to the list, which says it. */
private fun foldersFeature(services: Services, justDeleted: MutableStateFlow<DeletedFolder?>) = Feature(
    label = R.string.folders_title,
    icon = R.drawable.ic_folder,
    route = FoldersRoute,
    left = services.filing.folders.map { it.left.toLong() },
    describe = { if (it == 0L) stringResource(R.string.folders_all_good) else plural(R.plurals.folders_left, it.toInt()) },
    whileSorting = { item, keep -> FolderChips(services.filing, item, keep) },
    afterSorting = AfterSorting(R.string.after_sorting_file, R.drawable.ic_folder, visible = services.filing.folders.map { it.planned.isNotEmpty() }) { FoldersRoute },
) { navigator ->
    entry<FoldersRoute> {
        val model = viewModel { FoldersViewModel(services.filing) }
        val folders by model.folders.collectAsStateWithLifecycle()
        val move by model.mover.state.collectAsStateWithLifecycle()
        val ask = rememberSystemQuestion(model.mover::answered)
        val deleted by model.deleted.collectAsStateWithLifecycle()
        LaunchedEffect(model) { justDeleted.filterNotNull().collect { model.deleted.value = it; justDeleted.value = null } }
        FoldersScreen(
            folders, move, deleted = deleted, onOpen = { model.deleted.value = null; navigator.open(FolderRoute(it)) }, onCreate = model::create, onBack = navigator::back,
            onMove = { model.mover.request(it).let { items -> if (items.isNotEmpty()) ask(services.requests.edit(items)) } },
        )
    }
    entry<FolderRoute> { route ->
        val model = viewModel { FolderViewModel(services.filing, route.place) }
        val state by model.state.collectAsStateWithLifecycle()
        val ask = rememberSystemQuestion(model.mover::answered)
        val askTrash = rememberSystemQuestion(model.trash::answered)
        LaunchedEffect(model) { model.trash.questions.collect { askTrash(services.requests.trash(it)) } }
        val label = placeLabel(route.place)
        val trash by model.trash.state.collectAsStateWithLifecycle()
        LaunchedEffect(trash) {
            (trash as? TrashState.Done)?.takeIf { it.folderGone }?.let { justDeleted.value = DeletedFolder(label, it.trashed); navigator.back() }
        }
        FolderScreen(
            state, model::toggle, model::toggleAll, onSort = { navigator.open(SortRoute(it.code)) },
            onAdopt = model::adopt, onRelease = { model.release(); navigator.back() }, onCreate = model::create,
            onMove = { model.move(it).let { items -> if (items.isNotEmpty()) ask(services.requests.edit(items)) } },
            onTrash = model::trashSelected, onDelete = model::delete, onBack = navigator::back,
        )
    }
}
