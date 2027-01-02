package fr.bajou.app.ui.compress

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.GlassSwitch
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.Motion
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.ProgressBar
import fr.bajou.app.ui.QuietButton
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.plural
import fr.bajou.app.ui.rememberOpening
import fr.bajou.app.ui.rises
import fr.bajou.app.ui.springy
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.Preset
import fr.bajou.core.media.MediaKind

/** A pane over the blurred room. What is behind it is out of focus already, so a tint is enough. */
internal fun Modifier.pane(glass: Glass = Glass.Evening, corner: Dp = 30.dp) =
    RoundedCornerShape(corner).let { clip(it).background(glass.pane).border(1.dp, glass.edge, it) }

/** A title, content that scrolls, and what must stay under the thumb. */
@Composable
internal fun EveningScreen(
    title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = BlurredRoom {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenHeader(title, onBack, actions)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 8.dp), content = content)
        Column(Modifier.padding(12.dp, 4.dp, 12.dp, 12.dp), Arrangement.spacedBy(8.dp), content = bottom)
    }
}

@Composable
fun CompressScreen(
    state: ChoiceState?, keptBytes: Long, hasAv1: Boolean, onChoose: (Preset) -> Unit, onEffort: (PhotoEffort) -> Unit, onDelete: (Preset) -> Unit,
    onOriginals: (Originals) -> Unit, onFree: () -> Unit, onBack: () -> Unit, onEffect: () -> Unit, onPro: () -> Unit, onStart: () -> Unit, onPick: () -> Unit, onPickAll: () -> Unit,
    onOutput: (MediaKind) -> Unit, onBringBack: () -> Unit,
) {
    if (state == null) return BlurredRoom { Loading() }
    val gain = state.chosen.plan.gain
    val opening = rememberOpening()
    EveningScreen(
        stringResource(R.string.compress), onBack,
        bottom = {
            // Without any file left, the screen that lists them cannot be opened.
            if (state.offered.isEmpty() && state.leftAlone > 0) QuietButton(plural(R.plurals.pick_bring_back, state.leftAlone), onClick = onBringBack)
            if (gain == 0L) Text(stringResource(R.string.compress_nothing), Modifier.fillMaxWidth().padding(16.dp), textAlign = TextAlign.Center)
            else MainButton(
                if (state.originals == Originals.Keep) plural(R.plurals.compress_copies, state.chosen.plan.items.size) else stringResource(R.string.compress_action, formatSize(gain)),
                onClick = onStart,
            )
        },
    ) {
        WhichFiles(state, onPick, onPickAll, Modifier.rises(opening))
        KeepOriginals(state.originals, state.outputs == Outputs(), state.chosen.plan.after, onOriginals, Modifier.rises(opening))
        OutputFolders(state.outputs, state.only, onOutput, Modifier.rises(opening))
        Column(Modifier.rises(opening).pane().padding(10.dp, 14.dp, 10.dp, 10.dp)) {
            if (state.before > 0) Row(
                Modifier.padding(6.dp, 0.dp, 6.dp, 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                val after = state.after(state.chosen)
                Text(formatSize(state.before), style = MaterialTheme.typography.titleMedium)
                ProgressBar(after.toFloat() / state.before, Glass.Evening, Modifier.weight(1f))
                Text(formatSize(after), color = Palette.Lamp, style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
                state.presets.forEachIndexed { i, choice -> PresetCard(
                    Modifier.rises(opening, 1 + i), choice.preset, formatSize(state.after(choice)).takeIf { state.before > 0 }, choice == state.chosen, hasAv1,
                    onChoose = { onChoose(choice.preset) }, onDelete = { onDelete(choice.preset) },
                ) }
            }
            if (state.only != MediaKind.Video) Effort(state.chosen.preset.settings.photo.effort, onEffort)
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
                SmallAction(R.drawable.ic_eye, R.string.see_effect, onEffect)
                SmallAction(R.drawable.ic_sliders, R.string.pro_mode, onPro)
            }
            Text(
                stringResource(R.string.compress_estimate), Modifier.padding(8.dp, 10.dp, 8.dp, 2.dp),
                color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (keptBytes > 0) KeptOriginals(keptBytes, onFree)
    }
}

/** Says what is about to be compressed, and lets the person change it. */
@Composable
private fun WhichFiles(state: ChoiceState, onPick: () -> Unit, onPickAll: () -> Unit, modifier: Modifier) = Row(
    modifier.padding(bottom = 12.dp).fillMaxWidth().pane(corner = 24.dp).padding(16.dp, 10.dp, 8.dp, 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
) {
    val count = state.chosen.plan.items.size
    Column(Modifier.weight(1f)) {
        Text(if (state.picked) plural(R.plurals.pick_done, count) else plural(R.plurals.pick_everything, count), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(if (state.picked) R.string.pick_only_these else R.string.pick_or_some), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (state.picked) PlainButton(stringResource(R.string.pick_take_all), onClick = onPickAll)
    if (state.offered.isNotEmpty()) Surface(onPick, Modifier.springy(), color = Glass.Evening.tile, contentColor = Palette.Lamp, shape = CircleShape) {
        Text(stringResource(if (state.picked) R.string.pick_change else R.string.pick_open), Modifier.padding(18.dp, 14.dp), style = MaterialTheme.typography.titleSmall)
    }
}

/** The gain and the cost are both said: neither answer is a trap. */
@Composable
private fun Effort(chosen: PhotoEffort, onChoose: (PhotoEffort) -> Unit) = Column(Modifier.padding(top = 4.dp)) {
    Segments(
        stringResource(R.string.effort), PhotoEffort.entries.map { it to stringResource(if (it == PhotoEffort.Fast) R.string.effort_fast else R.string.effort_thorough) },
        chosen, stringResource(R.string.effort_hint), onChoose = onChoose,
    )
    Text(
        stringResource(if (chosen == PhotoEffort.Fast) R.string.effort_fast_why else R.string.effort_thorough_why), Modifier.padding(8.dp, 8.dp, 8.dp, 0.dp),
        color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
    )
}

/** Most people leave it off, so it stays small. Off, it still says what happens to the originals. On, it says what that costs. */
@Composable
private fun KeepOriginals(chosen: Originals, nextTo: Boolean, copies: Long, onChoose: (Originals) -> Unit, modifier: Modifier) = Row(
    modifier.padding(bottom = 12.dp).fillMaxWidth().pane(corner = 24.dp)
        .toggleable(chosen == Originals.Keep, role = Role.Switch) { onChoose(if (it) Originals.Keep else Originals.Remove) }.padding(16.dp, 10.dp, 14.dp, 10.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(R.string.originals_keep), style = MaterialTheme.typography.titleMedium)
        Text(
            if (chosen == Originals.Remove) stringResource(R.string.originals_removed) else stringResource(if (nextTo) R.string.originals_kept else R.string.originals_kept_elsewhere, formatSize(copies)),
            color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
        )
    }
    GlassSwitch(chosen == Originals.Keep)
}

@Composable
private fun RowScope.SmallAction(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) =
    Surface(onClick, Modifier.weight(1f).springy(), color = Glass.Evening.tile, contentColor = Glass.Evening.text, shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.heightIn(min = 52.dp).padding(8.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(22.dp))
            Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
        }
    }

@Composable
private fun KeptOriginals(bytes: Long, onFree: () -> Unit) {
    Row(Modifier.padding(top = 12.dp).fillMaxWidth().pane(corner = 24.dp).padding(16.dp, 8.dp, 8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.kept_in_trash, formatSize(bytes)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        FreeButton(stringResource(R.string.kept_free), onFree)
    }
}

/** Deleting originals cannot be undone: it always asks first. */
@Composable
internal fun FreeButton(label: String, onFree: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    PlainButton(label) { asking = true }
    if (asking) Confirm(R.string.free_title, stringResource(R.string.free_text), R.string.delete, onDismiss = { asking = false }) { asking = false; onFree() }
}

@Composable
internal fun Confirm(@StringRes title: Int, text: String?, @StringRes action: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismiss,
    confirmButton = { TextButton(onConfirm) { Text(stringResource(action)) } },
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    title = { Text(stringResource(title)) },
    text = text?.let { { Text(it) } },
)

@Composable
internal fun PlainButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = TextButton(
    onClick, modifier.heightIn(min = 48.dp).springy(), colors = ButtonDefaults.textButtonColors(contentColor = Palette.Lamp),
) { Text(label, textAlign = TextAlign.Center) }

@Composable
private fun PresetCard(modifier: Modifier, preset: Preset, after: String?, chosen: Boolean, hasAv1: Boolean, onChoose: () -> Unit, onDelete: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val glass = Glass.Evening
    val color = MaterialTheme.colorScheme.primary
    val frame by animateColorAsState(if (chosen) color else color.copy(alpha = 0f), Motion.out(200), label = "frame")
    Column(
        modifier.springy().clip(shape).background(glass.tile).border(3.dp, frame, shape)
            .selectable(chosen, role = Role.RadioButton, onClick = onChoose).fillMaxWidth().animateContentSize(Motion.out(260)).padding(14.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(when (preset.id) { Preset.Optimal.id -> R.drawable.ic_spark; Preset.Light.id -> R.drawable.ic_shrink; else -> R.drawable.ic_star }), null)
            Column(Modifier.weight(1f)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(presetName(preset), style = MaterialTheme.typography.titleMedium)
                    when (preset.id) {
                        Preset.Optimal.id -> Tag(R.string.preset_optimal_tag)
                        Preset.Light.id -> {}
                        else -> Tag(R.string.preset_mine_tag)
                    }
                }
                Text(
                    stringResource(
                        when (preset.id) {
                            Preset.Optimal.id -> R.string.preset_optimal_why
                            Preset.Light.id -> R.string.preset_light_why
                            else -> R.string.preset_mine_why
                        },
                    ),
                    color = glass.softText, style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (after != null) Text(after, style = MaterialTheme.typography.titleMedium)
        }
        if (chosen) {
            HorizontalDivider(color = glass.edge)
            Detail(R.drawable.ic_photo, R.string.preset_photos, photoDetail(preset))
            Detail(R.drawable.ic_video, R.string.preset_videos, videoDetail(preset, hasAv1))
            Detail(R.drawable.ic_check, R.string.preset_kept, keptDetail(preset.settings.photo))
            if (preset.id > 0) DeletePreset(onDelete)
        }
    }
}

@Composable
private fun DeletePreset(onDelete: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    PlainButton(stringResource(R.string.preset_delete)) { asking = true }
    if (asking) Confirm(R.string.preset_delete, null, R.string.delete, onDismiss = { asking = false }) { asking = false; onDelete() }
}

@Composable
internal fun Tag(@StringRes label: Int) = Text(
    stringResource(label), Modifier.background(Palette.Lamp, CircleShape).padding(10.dp, 3.dp), color = Palette.Ink, style = MaterialTheme.typography.labelMedium,
)

@Composable
private fun Detail(@DrawableRes icon: Int, @StringRes label: Int, text: String) = Row {
    Icon(painterResource(icon), null, Modifier.size(20.dp))
    Spacer(Modifier.width(10.dp))
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(Glass.Evening.text, fontWeight = FontWeight.Bold)) { append(stringResource(label)); append(". ") }
            append(text)
        },
        color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
    )
}
