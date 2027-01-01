package fr.bajou.app.ui.compress

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.Celebrate
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.MediaPicture
import fr.bajou.app.ui.Motion
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.RoomBackground
import fr.bajou.app.ui.countedUp
import fr.bajou.app.ui.counting
import fr.bajou.app.ui.describe
import fr.bajou.app.ui.formatCount
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.roomPanel
import fr.bajou.core.compress.CompressionProgress
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.RoomState

@Composable
fun WorkingScreen(progress: CompressionProgress, onStop: () -> Unit, onBack: () -> Unit) = EveningScreen(
    stringResource(R.string.working_title), onBack,
    bottom = {
        CompositionLocalProvider(LocalContentColor provides Glass.Day.text) {
            Column(Modifier.fillMaxWidth().pane(Glass.Day, 32.dp).padding(16.dp, 16.dp, 16.dp, 8.dp), Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val item = progress.current
                    if (item != null) MediaPicture(item, 320, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)), crop = true)
                    Column(Modifier.weight(1f)) {
                        if (item != null) {
                            Text(describe(item), style = MaterialTheme.typography.titleSmall)
                            Text(formatSize(item.sizeBytes), color = Glass.Day.softText, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(
                        stringResource(R.string.working_position, formatCount((progress.done + 1).coerceAtMost(progress.total)), formatCount(progress.total)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Text(stringResource(if (progress.originals == Originals.Keep) R.string.working_help_copies else R.string.working_help), style = MaterialTheme.typography.bodyMedium)
                androidx.compose.material3.TextButton(
                    onStop, Modifier.align(Alignment.CenterHorizontally),
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = Glass.Day.text),
                ) { Text(stringResource(R.string.working_stop)) }
            }
        }
    },
) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Ring(progress.progress)
        val copies = progress.originals == Originals.Keep
        Text(if (copies) formatCount(progress.compressed) else formatSize(counting(progress.gained)), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.displayLarge)
        Text(
            if (copies) stringResource(R.string.working_copies, formatCount(progress.total)) else stringResource(R.string.working_expected, formatSize(progress.expectedGain)),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun Ring(progress: Float) {
    val description = stringResource(R.string.working_progress, (progress * 100).toInt())
    val shown by animateFloatAsState(progress, tween(600, easing = Motion.Out), label = "progress")
    Box(Modifier.size(280.dp).semantics { contentDescription = description }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = 16.dp.toPx()
            val box = Size(size.width - width, size.height - width)
            val corner = Offset(width / 2, width / 2)
            drawCircle(Color.White.copy(alpha = 0.3f), radius = box.width / 2, style = Stroke(width))
            drawArc(Palette.Lamp, -90f, 360 * shown, false, corner, box, style = Stroke(width, cap = StrokeCap.Round))
        }
        Image(painterResource(R.drawable.hamster_work), null, Modifier.size(212.dp))
    }
}

/** From here on, the space freed deserves a celebration. */
private const val BIG_GAIN = 1_000_000_000L

@Composable
fun ResultScreen(
    progress: CompressionProgress, keptBytes: Long, room: RoomState, wall: List<MediaItem>, onFree: () -> Unit, onContinue: () -> Unit, onDone: () -> Unit,
) = RoomBackground(room, wall) { haze ->
    val copies = progress.originals == Originals.Keep
    Celebrate(progress.compressed > 0 && !progress.outOfSpace, big = progress.gained >= BIG_GAIN)
    Column(Modifier.fillMaxSize().safeDrawingPadding(), Arrangement.SpaceBetween) {
        Text(
            when {
                progress.outOfSpace -> stringResource(R.string.result_full)
                progress.compressed == 0 -> stringResource(R.string.result_nothing)
                copies -> plural(R.plurals.result_copies, progress.compressed)
                else -> stringResource(R.string.result_gained, formatSize(countedUp(progress.gained)))
            },
            Modifier.padding(24.dp, 16.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall,
        )
        Column(
            Modifier.padding(12.dp).fillMaxWidth().roomPanel(Glass.Evening, haze).verticalScroll(rememberScrollState()).padding(16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            if (progress.compressed > 0) Text(if (copies) stringResource(if (progress.outputs == Outputs()) R.string.result_copies_where else R.string.result_copies_elsewhere) else plural(R.plurals.result_files, progress.compressed), style = MaterialTheme.typography.titleMedium)
            if (progress.unmoved > 0) Text(plural(R.plurals.result_unmoved, progress.unmoved), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
            val skipped = progress.skipped.entries.sortedByDescending { it.value }
            if (skipped.isNotEmpty()) Column {
                Text(plural(R.plurals.result_skipped, skipped.sumOf { it.value }), style = MaterialTheme.typography.titleSmall)
                for ((reason, count) in skipped) Text(
                    stringResource(R.string.result_reason, formatCount(count), stringResource(reason.label)),
                    color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
                )
            }
            // The originals of former times have nothing to do with these copies, unless their space is needed.
            if (keptBytes > 0 && (!copies || progress.outOfSpace)) {
                Text(
                    stringResource(if (progress.outOfSpace) R.string.result_full_help else R.string.result_trash),
                    color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
                )
                FreeButton(stringResource(R.string.result_free, formatSize(keptBytes)), onFree)
            }
            if (progress.outOfSpace) MainButton(stringResource(R.string.result_continue), onClick = onContinue)
            else MainButton(stringResource(R.string.done), onClick = onDone)
        }
    }
}

private val SkipReason.label @StringRes get() = when (this) {
    SkipReason.AlreadyLight -> R.string.skip_already_light
    SkipReason.UnsupportedFormat -> R.string.skip_unsupported
    SkipReason.Unreadable -> R.string.skip_unreadable
    SkipReason.WouldLose -> R.string.skip_would_lose
    SkipReason.WeightTooLow -> R.string.skip_weight
    SkipReason.NoPlaceAccess -> R.string.skip_place_access
    SkipReason.NotEnoughSpace, SkipReason.Failed -> R.string.skip_failed
}
