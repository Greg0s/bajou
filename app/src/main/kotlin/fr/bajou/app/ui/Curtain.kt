package fr.bajou.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What hides the app while it opens. It goes on from the picture Android shows first, with Bajou at the same place, and
 * leaves as soon as the first screen has something to show: it never makes anyone wait.
 */
@Stable
class Curtain {
    /** The first screen is there behind it. */
    var ready by mutableStateOf(false)

    /** Android's own picture is gone. */
    var uncovered by mutableStateOf(false)
        private set
    internal var logo by mutableStateOf<Rect?>(null)
        private set

    /** Where the ears of the Bajou of the room are, on a screen of this size. Null when the first screen has no room. */
    internal var landing: ((Size) -> List<Offset>)? = null

    /** Android's picture leaves: [logo] is where it showed Bajou, in pixels of the window. */
    fun takeOver(logo: Rect?) {
        this.logo = logo?.takeIf { it.width > 0 && it.height > 0 }
        uncovered = true
    }
}

/** The curtain still in front of the room, if any. */
internal val LocalCurtain = staticCompositionLocalOf<Curtain?> { null }

internal const val CURTAIN = "curtain"

/** Nothing takes longer than this without a word. */
internal const val SLOW_OPENING = 600L

/** Android does not show its picture every time, and does not say so. */
private const val NO_PICTURE = 500L

@Composable
fun CurtainLayer(curtain: Curtain) {
    val open = remember { Animatable(0f) }
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(curtain) {
        withTimeoutOrNull(NO_PICTURE) { snapshotFlow { curtain.uncovered }.first { it } }
        snapshotFlow { curtain.ready }.first { it }
        open.animateTo(1f, tween(500, easing = LinearEasing))
    }
    LaunchedEffect(Unit) { delay(SLOW_OPENING); if (!curtain.ready) slow = true }
    if (open.value >= 1f) return
    BoxWithConstraints(Modifier.fillMaxSize().testTag(CURTAIN).drawBehind { drawRect(Palette.Wall, alpha = 1 - part(open.value, 0.3f, 0.9f)) }) {
        val waiting = rememberInfiniteTransition(label = "waiting")
        val breath by waiting.animateFloat(0f, 0f, infiniteRepeatable(keyframes { durationMillis = 3_200; 1f at 1_600 }), label = "breath")
        val blink by waiting.animateFloat(0f, 0f, infiniteRepeatable(keyframes { durationMillis = 3_200; 0f at 900; 1f at 970; 1f at 1_050; 0f at 1_130 }), label = "blink")
        val glow by animateFloatAsState(if (slow) 1f else 0f, tween(900), label = "glow")
        val face = painterResource(R.drawable.app_icon_foreground)
        val lid = remember { Path() }
        Canvas(Modifier.fillMaxSize()) {
            // Without a place from Android, the one its guidelines give.
            val logo = curtain.logo ?: Rect(center, LOGO.toPx() / 2)
            val halo = logo.width * 0.7f
            val glow = glow * (1 - part(open.value, 0f, 0.4f))
            if (glow > 0f) drawCircle(Brush.radialGradient(listOf(Palette.Lamp.copy(alpha = 0.34f * glow), Color.Transparent), logo.center, halo), halo, logo.center)
            // Bajou goes to its place in the room, ears on ears, and the one of the room takes over.
            val unit = logo.width / ICON
            val ears = EARS.map { logo.topLeft + it * unit }
            val landing = curtain.landing?.invoke(this.size)
            val way = Motion.Glide.transform(part(open.value, 0f, 0.75f))
            val size = 1 + 0.018f * breath * glow + if (landing == null) -0.08f * way else ((landing[1].x - landing[0].x) / (ears[1].x - ears[0].x) - 1) * way
            val middle = (ears[0] + ears[1]) / 2f
            val move = if (landing == null) Offset.Zero else ((landing[0] + landing[1]) / 2f - middle) * way
            val shown = 1 - part(open.value, if (landing == null) 0.2f else 0.7f, 1f)
            translate(move.x, move.y) { scale(size, middle) {
                translate(logo.left, logo.top) {
                    with(face) { draw(logo.size, shown) }
                    if (blink > 0f && open.value == 0f) for (eye in EYES) {
                        val at = Offset(eye.x * unit, eye.y * unit)
                        val half = Size(5.4f * unit, 6.2f * unit)
                        // The lid comes down over the eye, then only its edge shows.
                        drawOval(FUR, at - Offset(half.width, half.height), Size(half.width * 2, half.height * 2 * blink))
                        if (blink == 1f) {
                            lid.rewind()
                            lid.moveTo(at.x - 4.2f * unit, at.y)
                            lid.quadraticTo(at.x, at.y + 4f * unit, at.x + 4.2f * unit, at.y)
                            drawPath(lid, Palette.Ink, style = Stroke(2f * unit, cap = StrokeCap.Round))
                        }
                    }
                }
            } }
        }
        if (slow) Waiting(Modifier.align(Alignment.TopCenter).offset(y = maxHeight / 2 + LOGO * 0.36f).graphicsLayer { alpha = 1 - part(open.value, 0f, 0.4f) })
    }
}

@Composable
private fun Waiting(modifier: Modifier) {
    val opening = rememberOpening(700)
    val pass by rememberInfiniteTransition(label = "pass").animateFloat(0f, 1f, infiniteRepeatable(tween(1_600, easing = LinearEasing)), label = "pass")
    Column(modifier.fillMaxWidth().rises(opening), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
        Text(stringResource(R.string.opening), color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        // It shows that the work goes on, not how much is left: nobody knows before the end.
        Box(Modifier.width(120.dp).height(4.dp).clip(CircleShape).background(Color(0x33FFFFFF))) {
            Box(Modifier.width(48.dp).height(4.dp).graphicsLayer { translationX = (168 * Motion.Glide.transform(pass) - 48).dp.toPx() }.background(Palette.Lamp, CircleShape))
        }
    }
}

/** How far [progress] is between [from] and [to]. */
private fun part(progress: Float, from: Float, to: Float) = ((progress - from) / (to - from)).coerceIn(0f, 1f)

private val LOGO = 288.dp

/** In the units of the icon's picture. */
private const val ICON = 108f
private val EARS = listOf(Offset(40.4f, 37.9f), Offset(67.6f, 37.9f))
private val EYES = listOf(Offset(44.1f, 52.8f), Offset(63.9f, 52.8f))
private val FUR = Color(0xFFF28C2E)
