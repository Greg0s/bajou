package fr.bajou.app.ui.routines

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.RoomBackground
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.Scenes
import fr.bajou.app.ui.formatCount
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.glass
import fr.bajou.app.ui.hops
import fr.bajou.app.ui.rememberOpening
import fr.bajou.app.ui.rises
import fr.bajou.app.ui.roomPanel
import fr.bajou.app.ui.springy
import fr.bajou.core.media.MediaItem
import fr.bajou.core.routines.NightReport
import fr.bajou.core.routines.Routine
import fr.bajou.core.triage.RoomState

data class RoutinesState(
    val room: RoomState, val wall: List<MediaItem>,
    /** The routines that really run: switched on, and allowed by Android. */
    val on: Set<Routine>,
    val lastNight: NightReport?, val noSpace: Boolean,
)

@Composable
fun RoutinesScreen(state: RoutinesState?, onTurn: (Routine, Boolean) -> Unit, onBack: () -> Unit) {
    Scenes(state, key = { it == null }) { if (it == null) BlurredRoom { Loading() } else Routines(it, onTurn, onBack) }
}

@Composable
private fun Routines(state: RoutinesState, onTurn: (Routine, Boolean) -> Unit, onBack: () -> Unit) {
    val opening = rememberOpening()
    val glass = Glass.Evening
    // The evening light whatever is left to sort: this screen is about the night.
    RoomBackground(state.room.copy(lit = true), state.wall) { haze ->
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight), Arrangement.SpaceBetween) {
                ScreenHeader(stringResource(R.string.routines_title), onBack)
                Column(
                    Modifier.padding(12.dp).rises(opening).fillMaxWidth().roomPanel(glass, haze).padding(12.dp), Arrangement.spacedBy(8.dp),
                ) {
                    for (routine in Routine.entries) RoutineRow(Modifier.rises(opening, 1 + routine.ordinal), routine, routine in state.on) { onTurn(routine, it) }
                    Column(Modifier.padding(8.dp, 4.dp), Arrangement.spacedBy(8.dp)) {
                        if (state.noSpace) Text(stringResource(R.string.routines_no_space), style = MaterialTheme.typography.titleSmall)
                        else state.lastNight?.let {
                            Text(
                                pluralStringResource(R.plurals.routines_last_night, it.compressed, formatCount(it.compressed), formatSize(it.gained)),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        Text(stringResource(R.string.routines_never_discard), color = glass.softText, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineRow(modifier: Modifier, routine: Routine, on: Boolean, onTurn: (Boolean) -> Unit) = Row(
    modifier.springy(to = 0.97f).clip(RoundedCornerShape(24.dp)).background(Glass.Evening.tile).toggleable(on, role = Role.Switch, onValueChange = onTurn).fillMaxWidth().padding(14.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Icon(painterResource(routine.icon), null, Modifier.align(Alignment.Top).hops(on, 1.6f))
    Column(Modifier.weight(1f)) {
        Text(stringResource(routine.label), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(routine.text), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
    }
    // The whole row is the switch.
    Switch(
        on, null,
        colors = SwitchDefaults.colors(
            checkedTrackColor = MaterialTheme.colorScheme.primary, checkedThumbColor = Color.White,
            uncheckedTrackColor = Glass.Evening.edge, uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent,
        ),
    )
}

private val Routine.icon @DrawableRes get() = when (this) {
    Routine.Night -> R.drawable.ic_moon
    Routine.Sunday -> R.drawable.ic_cards
    Routine.RightAfter -> R.drawable.ic_spark
}
private val Routine.label @StringRes get() = when (this) {
    Routine.Night -> R.string.routine_night
    Routine.Sunday -> R.string.routine_sunday
    Routine.RightAfter -> R.string.routine_right_after
}
private val Routine.text @StringRes get() = when (this) {
    Routine.Night -> R.string.routine_night_text
    Routine.Sunday -> R.string.routine_sunday_text
    Routine.RightAfter -> R.string.routine_right_after_text
}
