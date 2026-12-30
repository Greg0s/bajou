package fr.bajou.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.RoomState
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Wall
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class WallState(val room: RoomState, val hung: List<MediaItem>, val choices: List<MediaItem>)

/** [favored] are the files just sorted: the memories that are fresh come first. */
class WallViewModel(triage: Triage, private val wall: Wall, favored: Set<Long>) : ViewModel() {
    /** Fixed when the screen opens, so that hanging a photo does not move the others under the finger. */
    private val choices = MutableStateFlow<List<MediaItem>?>(null)

    val state = combine(triage.overview, wall.photos, choices.filterNotNull()) { overview, hung, choices -> WallState(overview.room, hung, choices) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { choices.value = wall.choices(favored).first() }
    }

    fun toggle(item: MediaItem) { viewModelScope.launch { wall.toggle(item) } }
}

/** The reward: the photos worth keeping end up in the room. Each tap shows on the wall at once. */
@Composable
fun WallScreen(state: WallState?, onToggle: (MediaItem) -> Unit, onBack: () -> Unit) = EveningTheme {
    if (state == null) BlurredRoom { Loading() }
    else RoomBackground(state.room, state.hung) { haze ->
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            ScreenHeader(stringResource(R.string.wall_title), onBack)
            Spacer(Modifier.weight(1f))
            Column(Modifier.padding(12.dp).fillMaxWidth().glass(Glass.Evening, RoundedCornerShape(32.dp), haze).padding(vertical = 20.dp)) {
                val side = Modifier.padding(horizontal = 20.dp)
                Text(stringResource(R.string.wall_choose), side.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(if (state.choices.isEmpty()) R.string.wall_empty else R.string.wall_help), side,
                    color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
                )
                if (state.choices.isNotEmpty()) LazyHorizontalGrid(
                    GridCells.Fixed(2), Modifier.padding(top = 16.dp).height(200.dp), contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.choices, key = { it.id }) { item ->
                        SelectableTile(item, state.hung.any { it.key == item.key }, Modifier.size(96.dp)) { onToggle(item) }
                    }
                }
                Spacer(Modifier.height(20.dp))
                MainButton(stringResource(R.string.done), side, onClick = onBack)
            }
        }
    }
}
