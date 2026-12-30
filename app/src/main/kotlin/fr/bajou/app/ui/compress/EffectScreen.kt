package fr.bajou.app.ui.compress

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.formatSize
import fr.bajou.core.compress.ExpectedLoss
import fr.bajou.core.compress.Preset
import kotlin.math.max

private const val ZOOM = 3f

/** The same zone of a real file, before and after. The picture can be dragged to look elsewhere. */
@Composable
fun EffectScreen(state: EffectState, @StringRes keepLabel: Int, onPick: (Preset) -> Unit, onOther: () -> Unit, onBack: () -> Unit, onKeep: () -> Unit) {
    var lighter by rememberSaveable { mutableStateOf(true) }
    // Kept when switching versions and presets: the eye compares the same place.
    var place by remember(state.item) { mutableStateOf(Offset(0.5f, 0.5f)) }
    EveningScreen(
        stringResource(R.string.see_effect), onBack,
        actions = { if (state.canChange) PlainButton(stringResource(R.string.effect_other), onClick = onOther) },
        bottom = { MainButton(stringResource(keepLabel), onClick = onKeep) },
    ) {
        Column(Modifier.pane().padding(8.dp)) {
            val result = state.result
            val version = stringResource(if (lighter) R.string.effect_lighter else R.string.effect_original)
            Box(Modifier.fillMaxWidth().aspectRatio(0.92f).clip(RoundedCornerShape(24.dp)), Alignment.Center) {
                when (result) {
                    EffectState.Result.Loading -> CircularProgressIndicator()
                    EffectState.Result.Searching -> Column(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.effect_searching), textAlign = TextAlign.Center)
                    }
                    EffectState.Result.NothingYet -> Text(stringResource(R.string.effect_nothing_yet), Modifier.padding(24.dp), textAlign = TextAlign.Center)
                    EffectState.Result.LeftAlone -> Text(stringResource(R.string.effect_left_alone), Modifier.padding(24.dp), textAlign = TextAlign.Center)
                    EffectState.Result.Failed -> Text(stringResource(R.string.effect_failed), Modifier.padding(24.dp), textAlign = TextAlign.Center)
                    is EffectState.Result.Ready -> {
                        Zoomed(result, lighter, place, stringResource(R.string.effect_picture, version.lowercase())) { place = it }
                        val bytes = if (lighter) result.bytes else state.item?.sizeBytes ?: 0
                        Label(stringResource(R.string.effect_tag, version, formatSize(bytes)), Modifier.align(Alignment.TopStart))
                        Label(stringResource(R.string.effect_zoom), Modifier.align(Alignment.TopEnd))
                    }
                }
            }
            Segments(
                stringResource(R.string.effect_same),
                listOf(false to stringResource(R.string.effect_original), true to stringResource(R.string.effect_lighter)), lighter, showLabel = false,
            ) { lighter = it }
            if (state.presets.size > 1) Segments(
                stringResource(R.string.effect_preset), state.presets.map { it to presetName(it) }, state.chosen,
            ) { preset -> preset?.let(onPick) }
            if (result is EffectState.Result.Ready) Text(
                stringResource(
                    when (result.loss) {
                        ExpectedLoss.None -> R.string.effect_none
                        ExpectedLoss.Slight -> R.string.effect_slight
                        else -> R.string.effect_visible
                    },
                ),
                Modifier.padding(8.dp, 14.dp, 8.dp, 8.dp), style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun Label(text: String, modifier: Modifier) =
    Text(text, modifier.padding(12.dp).pane(corner = 16.dp).padding(12.dp, 6.dp), style = MaterialTheme.typography.labelMedium)

/** Shows a third of the picture. [place] is the center of the zone, from 0 to 1 in each direction. */
@Composable
private fun Zoomed(result: EffectState.Result.Ready, lighter: Boolean, place: Offset, description: String, onMove: (Offset) -> Unit) {
    val before = remember(result) { result.before.asImageBitmap() }
    val after = remember(result) { result.after.asImageBitmap() }
    var current by remember { mutableStateOf(place) }
    current = place
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = description }.pointerInput(Unit) {
            detectDragGestures { change, drag ->
                change.consume()
                fun move(at: Float, by: Float, side: Int) = (at - by / side / ZOOM).coerceIn(0f, 1f)
                current = Offset(move(current.x, drag.x, size.width), move(current.y, drag.y, size.height))
                onMove(current)
            }
        },
    ) {
        val image = if (lighter) after else before
        // The zone has the shape of the frame. Both versions show the same one, whatever their size.
        val scale = max(size.width / image.width, size.height / image.height) * ZOOM
        val zone = IntSize((size.width / scale).toInt().coerceIn(1, image.width), (size.height / scale).toInt().coerceIn(1, image.height))
        drawImage(
            image, IntOffset(((image.width - zone.width) * place.x).toInt(), ((image.height - zone.height) * place.y).toInt()), zone,
            dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium,
        )
    }
}
