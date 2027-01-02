package fr.bajou.app.ui.routines

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimeInputDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.Motion
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.formatDay
import fr.bajou.app.ui.formatTime
import fr.bajou.app.ui.is24Hour
import fr.bajou.app.ui.springy
import fr.bajou.core.routines.WeeklyTime
import java.time.DayOfWeek
import java.time.LocalTime

/** The day and the time of the weekly reminder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WeeklyTimeDialog(at: WeeklyTime, onDismiss: () -> Unit, onSave: (WeeklyTime) -> Unit) {
    var day by rememberSaveable { mutableStateOf(at.day) }
    val clock = rememberTimePickerState(at.time.hour, at.time.minute, is24Hour = is24Hour())
    val time = LocalTime.of(clock.hour, clock.minute)
    AlertDialog(
        onDismiss,
        confirmButton = { TextButton({ onSave(WeeklyTime(day, time)) }) { Text(stringResource(R.string.weekly_save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.weekly_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(4.dp)) {
                    for (choice in DayOfWeek.entries) Day(choice, choice == day, Modifier.weight(1f)) { day = choice }
                }
                val colors = TimeInputDefaults.colors()
                TimeInput(
                    clock,
                    colors = colors.copy(
                        timeTextFieldColors = colors.timeTextFieldColors.copy(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest, focusedTextColor = Palette.Lamp, focusedIndicatorColor = Palette.Lamp,
                        ),
                    ),
                )
                Text(
                    stringResource(R.string.weekly_about, formatDay(day), formatTime(time, clock.is24hour)),
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
    )
}

@Composable
private fun Day(day: DayOfWeek, chosen: Boolean, modifier: Modifier, onChoose: () -> Unit) {
    val fill by animateColorAsState(if (chosen) Palette.Lamp else Glass.Evening.tile, Motion.out(180), label = "fill")
    val name = formatDay(day)
    Box(
        modifier.springy().clip(RoundedCornerShape(14.dp)).background(fill).selectable(chosen, role = Role.RadioButton, onClick = onChoose)
            .heightIn(min = 48.dp).semantics { contentDescription = name },
        Alignment.Center,
    ) { Text(name.take(1), color = if (chosen) Palette.Ink else Color.White, style = MaterialTheme.typography.labelLarge) }
}
