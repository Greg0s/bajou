package fr.bajou.app.ui.dates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.is24Hour
import fr.bajou.core.details.Change
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The day, then the time, of the earliest file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateDialogs(draft: Draft, onDismiss: () -> Unit, onRemove: () -> Unit, onPick: (LocalDateTime) -> Unit) {
    val start = remember {
        (draft.date as? Change.To)?.value?.toLocalDateTime()
            ?: draft.items.ifEmpty { draft.all }.first().takenAt.atZone(ZoneId.systemDefault()).toLocalDateTime()
    }
    // The picker counts days at midnight, universal time.
    val day = rememberDatePickerState(start.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    val time = rememberTimePickerState(start.hour, start.minute, is24Hour = is24Hour())
    var isDayChosen by remember { mutableStateOf(false) }
    if (!isDayChosen) DatePickerDialog(
        onDismiss,
        confirmButton = { TextButton({ isDayChosen = true }, enabled = day.selectedDateMillis != null) { Text(stringResource(R.string.dates_next)) } },
        dismissButton = {
            Row {
                TextButton(onRemove) { Text(stringResource(R.string.dates_remove_date)) }
                TextButton(onDismiss) { Text(stringResource(R.string.dates_cancel)) }
            }
        },
    ) { DatePicker(day, Modifier.verticalScroll(rememberScrollState())) }
    else AlertDialog(
        onDismiss,
        confirmButton = {
            TextButton({
                val date = Instant.ofEpochMilli(day.selectedDateMillis!!).atOffset(ZoneOffset.UTC).toLocalDate()
                // The seconds are kept when the minute does not change.
                val seconds = if (time.hour == start.hour && time.minute == start.minute) start.second else 0
                onPick(date.atTime(LocalTime.of(time.hour, time.minute, seconds)))
            }) { Text(stringResource(R.string.dates_pick_date)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.dates_cancel)) } },
        title = { Text(stringResource(R.string.dates_pick_time)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
                if (draft.items.size > 1) Text(stringResource(R.string.dates_shift_help), style = MaterialTheme.typography.bodyMedium)
                TimeInput(time)
            }
        },
    )
}
