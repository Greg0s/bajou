package fr.bajou.app.ui.compress

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Celebrate
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.StorageBar
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.rememberPicture
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.StorageSpace
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.launch

/** How many prints fly out, whatever the number of originals. The times are in seconds. */
private const val PRINTS = 16
private const val FIRST = 0.7f
private const val EVERY = 0.13f
private const val FLIGHT = 1.7f
private const val LAST = FIRST + PRINTS * EVERY
private const val SECONDS = LAST + 1.7f

/** The originals are gone for good. [before] is the storage just before, null when Android did not say, and [photos] a few of the files made lighter. */
data class Freed(val bytes: Long, val before: StorageSpace?, val media: Long, val photos: List<MediaItem>)

/**
 * The trash has just been emptied: Bajou lets go of the originals it kept in its cheeks. They float up and melt into light,
 * its cheeks go down, and the space comes back on the bar. A touch goes straight to the end.
 */
@Composable
fun FreedScreen(state: Freed, onDone: () -> Unit) = BlurredRoom {
    val freed = state.bytes
    var seen by rememberSaveable { mutableStateOf(false) }
    val clock = remember { Animatable(if (seen) SECONDS else 0f) }
    val scope = rememberCoroutineScope()
    var finished by remember { mutableStateOf(seen) }
    LaunchedEffect(Unit) {
        clock.animateTo(SECONDS, tween(((SECONDS - clock.value) * 1000).toInt(), easing = LinearEasing)) {
            if (value >= LAST + 0.2f && !finished) { finished = true; seen = true }
        }
    }
    Celebrate(finished, big = freed >= 1_000_000_000L)

    val prints = state.photos.map { rememberPicture(it, 320)?.asImageBitmap() }
    val bajou = listOf(R.drawable.hamster_full, R.drawable.hamster_half, R.drawable.hamster_free).map { ImageBitmap.imageResource(it) }
    val gone = { smooth((clock.value - FIRST) / (LAST - FIRST)) }
    val shown = { smooth((clock.value - LAST) / 0.6f) }
    var page by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var room by remember { mutableStateOf<Rect?>(null) }
    Canvas(Modifier.fillMaxSize().onPlaced { page = it }.pointerInput(Unit) { detectTapGestures { scope.launch { clock.snapTo(SECONDS); finished = true; seen = true } } }) {
        val time = clock.value
        // Between the title and the pane, smaller when large text leaves less room.
        val bottom = room?.bottom ?: size.height
        val side = minOf(236.dp.toPx(), (room?.height ?: size.height) - 24.dp.toPx())
        val middle = Offset(size.width / 2, minOf(size.height * 0.47f, bottom - 16.dp.toPx() - side / 2))
        halo(middle, gone(), time)
        // The ones behind Bajou first, then Bajou, then the ones that pass in front.
        for (i in 0 until PRINTS) if (i % 3 == 0) print(i, time, middle, prints)
        bajou(middle, side, time, bajou)
        for (i in 0 until PRINTS) if (i % 3 != 0) print(i, time, middle, prints)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp, 24.dp, 24.dp, 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.freed_title, formatSize((freed * gone().toDouble()).toLong())),
            Modifier.fillMaxWidth().padding(top = 24.dp).semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.displaySmall,
        )
        Spacer(Modifier.weight(1f).fillMaxWidth().onPlaced { here -> room = page?.takeIf { it.isAttached }?.localBoundingBoxOf(here) })
        if (state.before != null) Column(Modifier.fillMaxWidth().pane(Glass.Evening, 28.dp).padding(18.dp), Arrangement.spacedBy(12.dp)) {
            val back = (freed * gone().toDouble()).toLong()
            Text(stringResource(R.string.home_share_free, formatSize(state.before.total - state.before.used + back)), style = MaterialTheme.typography.titleMedium)
            StorageBar(state.before.copy(used = state.before.used - back), state.media, Glass.Evening)
        }
        Box(Modifier.graphicsLayer { alpha = shown(); translationY = (1 - shown()) * 20.dp.toPx() }) {
            Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.freed_text), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                MainButton(stringResource(R.string.done), enabled = finished, onClick = onDone)
            }
        }
    }
}

private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** A warm light that grows as the room is made. */
private fun DrawScope.halo(middle: Offset, gone: Float, time: Float) {
    val radius = size.width * (0.42f + 0.2f * gone + 0.01f * sin(time * 2))
    drawCircle(Brush.radialGradient(listOf(Palette.Lamp.copy(alpha = 0.12f + 0.3f * gone), Color.Transparent), middle, radius), radius, middle)
}

/** Its cheeks go down in two steps. Each print gives it a little push, and it breathes out at the end. */
private fun DrawScope.bajou(middle: Offset, side: Float, time: Float, faces: List<ImageBitmap>) {
    var push = 0f
    for (i in 0 until PRINTS) (time - FIRST - i * EVERY).let { if (it > 0) push += exp(-9 * it) * sin(it * 16) }
    val breath = smooth(time / FIRST) * (1 - smooth((time - FIRST) / 0.3f)) * 0.07f
    val relief = exp(-3 * (time - LAST - 0.1f).coerceAtLeast(0f)) * sin((time - LAST - 0.1f).coerceAtLeast(0f) * 9) * 0.06f
    val steps = listOf(FIRST + 0.45f * (LAST - FIRST), LAST + 0.05f)
    val tall = 1 + breath - 0.022f * push + relief
    drawOval(Brush.radialGradient(listOf(Color(0x66231C47), Color.Transparent), Offset(middle.x, middle.y + side * 0.46f), side * 0.42f), Offset(middle.x - side * 0.42f, middle.y + side * 0.4f), Size(side * 0.84f, side * 0.12f))
    withTransform({
        translate(middle.x, middle.y + side / 2)
        scale(1 + breath + 0.022f * push - relief * 0.6f, tall, Offset.Zero)
    }) {
        faces.forEachIndexed { i, face ->
            // The next face covers the one before, which stays whole until then: Bajou never turns transparent.
            val arrives = if (i == 0) 1f else smooth((time - steps[i - 1]) / 0.08f)
            val leaves = if (i == faces.lastIndex) 0f else smooth((time - steps[i] - 0.08f) / 0.06f)
            val alpha = arrives * (1 - leaves)
            if (alpha > 0f) drawImage(face, dstOffset = IntOffset((-side / 2).toInt(), -side.toInt()), dstSize = IntSize(side.toInt(), (side * face.height / face.width).toInt()), alpha = alpha)
        }
    }
}

/** One original: it leaves the cheeks, floats up on its side like a leaf in warm air, and melts into light. */
private fun DrawScope.print(i: Int, time: Float, middle: Offset, pictures: List<ImageBitmap?>) {
    val age = (time - FIRST - i * EVERY) / FLIGHT
    if (age <= 0f || age >= 1f) return
    val side = if (i % 2 == 0) -1 else 1
    val spread = (i * 0.618f) % 1f
    val out = 1 - (1 - age) * (1 - age)
    val x = middle.x + side * size.width * (0.14f + (0.08f + 0.15f * spread) * out) + 10.dp.toPx() * sin(age * 5 + i)
    val y = middle.y + size.height * (0.02f - (0.27f + 0.09f * spread) * (0.35f * out + 0.65f * age * age))
    val grows = smooth(age / 0.22f)
    val melts = smooth((age - 0.62f) / 0.38f)
    val width = 62.dp.toPx() * (0.25f + 0.75f * grows) * (1 - 0.45f * melts)
    val height = width * 1.2f
    val glow = sin(melts * PI.toFloat())
    if (glow > 0f) drawCircle(Brush.radialGradient(listOf(Palette.Lamp.copy(alpha = 0.75f * glow), Color.Transparent), Offset(x, y), width), width, Offset(x, y))
    withTransform({ translate(x, y); rotate(side * (6 + 24 * age) + 5 * sin(age * 6 + i), Offset.Zero) }) {
        val alpha = smooth(age / 0.08f) * (1 - melts)
        val edge = width * 0.06f
        drawRoundRect(Color(0xFF231C47), Offset(-width / 2 + edge * 0.4f, -height / 2 + edge), Size(width, height), CornerRadius(width * 0.12f), alpha = alpha * 0.22f)
        drawRoundRect(Palette.Paper, Offset(-width / 2, -height / 2), Size(width, height), CornerRadius(width * 0.12f), alpha = alpha)
        val picture = pictures.takeIf { it.isNotEmpty() }?.let { it[i % it.size] } ?: return@withTransform
        val square = minOf(picture.width, picture.height)
        drawImage(
            picture, IntOffset((picture.width - square) / 2, (picture.height - square) / 2), IntSize(square, square),
            IntOffset((-width / 2 + edge).toInt(), (-height / 2 + edge).toInt()), IntSize((width - 2 * edge).toInt(), (width - 2 * edge).toInt()), alpha = alpha,
        )
    }
}
