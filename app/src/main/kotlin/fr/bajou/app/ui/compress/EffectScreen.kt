package fr.bajou.app.ui.compress

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.unit.toSize
import fr.bajou.app.R
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.formatSize
import fr.bajou.core.compress.ExpectedLoss
import fr.bajou.core.compress.Preset
import kotlin.math.max

/** What a tap on the zoom goes through. Fingers can stop anywhere up to [MAX_ZOOM]. */
private val ZOOMS = listOf(1f, 3f, 6f, 12f)
private const val MAX_ZOOM = 20f

/** Width of the frame, for a height of 1. */
private const val FRAME = 0.92f

/**
 * The part of a picture on screen. [x] and [y] go from 0 to 1, from one end of the picture to the other.
 * At a [zoom] of 1 the picture fills the frame.
 */
internal data class Zone(val zoom: Float = 3f, val x: Float = 0.5f, val y: Float = 0.5f) {
    /**
     * After a gesture whose fingers are at [center] and moved by [drag], both as shares of the frame.
     * [shown] is the share of the picture in the frame without zoom. What is under the fingers follows them.
     */
    fun moved(center: Offset, drag: Offset, scale: Float, shown: Size): Zone {
        val next = (zoom * scale).coerceIn(1f, MAX_ZOOM)
        fun along(at: Float, center: Float, drag: Float, shown: Float): Float {
            val before = shown / zoom
            val after = shown / next
            if (after >= 1f) return 0.5f
            return (((1 - before) * at + center * (before - after) - drag * after) / (1 - after)).coerceIn(0f, 1f)
        }
        return Zone(next, along(x, center.x, drag.x, shown.width), along(y, center.y, drag.y, shown.height))
    }

    /** The next step, around the middle of what is shown. */
    fun closer(shown: Size): Zone = moved(Offset(0.5f, 0.5f), Offset.Zero, (ZOOMS.firstOrNull { it > zoom + 0.01f } ?: ZOOMS.first()) / zoom, shown)
}

/** The share of the picture that a frame of this size shows without zoom, in each direction. */
private fun shown(frame: Size, width: Int, height: Int): Size {
    val scale = max(frame.width / width, frame.height / height)
    return Size(frame.width / scale / width, frame.height / scale / height)
}

/** The same zone of a real file, before and after. The picture can be dragged to look elsewhere, and pinched to look closer. */
@Composable
fun EffectScreen(state: EffectState, @StringRes keepLabel: Int, onPick: (Preset) -> Unit, onOther: () -> Unit, onBack: () -> Unit, onKeep: () -> Unit) {
    var lighter by rememberSaveable { mutableStateOf(true) }
    // Kept when switching versions and presets: the eye compares the same place.
    var zone by remember { mutableStateOf(Zone()) }
    LaunchedEffect(state.item) { zone = Zone(zone.zoom) }
    EveningScreen(
        stringResource(R.string.see_effect), onBack,
        actions = { if (state.canChange) PlainButton(stringResource(R.string.effect_other), onClick = onOther) },
        bottom = { MainButton(stringResource(keepLabel), onClick = onKeep) },
    ) {
        Column(Modifier.pane().padding(8.dp)) {
            val result = state.result
            val version = stringResource(if (lighter) R.string.effect_lighter else R.string.effect_original)
            Box(Modifier.fillMaxWidth().aspectRatio(FRAME).clip(RoundedCornerShape(24.dp)), Alignment.Center) {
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
                        Zoomed(result, lighter, zone, stringResource(R.string.effect_picture, version.lowercase())) { zone = it }
                        val bytes = if (lighter) result.bytes else state.item?.sizeBytes ?: 0
                        Label(stringResource(R.string.effect_tag, version, formatSize(bytes)), Modifier.align(Alignment.TopStart))
                        val zoom = "%.1f".format(zone.zoom).removeSuffix("0").trimEnd(',', '.')
                        Label(
                            stringResource(R.string.effect_zoom, zoom),
                            Modifier.align(Alignment.TopEnd).clip(CircleShape).clickable(onClickLabel = stringResource(R.string.effect_closer)) {
                                zone = zone.closer(shown(Size(FRAME, 1f), result.after.width, result.after.height))
                            },
                        )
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

@Composable
private fun Zoomed(result: EffectState.Result.Ready, lighter: Boolean, zone: Zone, description: String, onMove: (Zone) -> Unit) {
    val before = remember(result) { result.before.asImageBitmap() }
    val after = remember(result) { result.after.asImageBitmap() }
    val current by rememberUpdatedState(zone)
    val move by rememberUpdatedState(onMove)
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = description }
            .pointerInput(after) {
                val shown = shown(size.toSize(), after.width, after.height)
                detectTransformGestures { center, drag, scale, _ ->
                    fun share(at: Offset) = Offset(at.x / size.width, at.y / size.height)
                    move(current.moved(share(center), share(drag), scale, shown))
                }
            }
            .pointerInput(after) { detectTapGestures(onDoubleTap = { move(current.closer(shown(size.toSize(), after.width, after.height))) }) },
    ) {
        val image = if (lighter) after else before
        // The part shown has the shape of the frame. Both versions show the same one, whatever their size.
        val scale = max(size.width / image.width, size.height / image.height) * zone.zoom
        val part = IntSize((size.width / scale).toInt().coerceIn(1, image.width), (size.height / scale).toInt().coerceIn(1, image.height))
        drawImage(
            image, IntOffset(((image.width - part.width) * zone.x).toInt(), ((image.height - part.height) * zone.y).toInt()), part,
            dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium,
        )
    }
}
