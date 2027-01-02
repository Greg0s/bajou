package fr.bajou.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.RoomState
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Wall
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** The room as it is now, with the photos of its wall, for the screens that only show it behind something else. */
fun roomNow(triage: Triage, wall: Wall): Flow<Pair<RoomState, List<MediaItem>>> = combine(triage.overview, wall.photos) { overview, photos -> overview.room to photos }

/** How many rooms are on screen. The icons of the system bars follow it, so no screen has to declare its own. */
val LocalRoomsOnScreen = staticCompositionLocalOf { mutableIntStateOf(0) }

@Composable
private fun CountRoom() {
    val rooms = LocalRoomsOnScreen.current
    DisposableEffect(rooms) {
        rooms.intValue++
        onDispose { rooms.intValue-- }
    }
}

/** Whether one more photo can hang on the wall: its frame is already there, on every screen that shows the room. */
val LocalEmptyFrame = compositionLocalOf { false }

internal val LocalRoomView = staticCompositionLocalOf { RoomView() }

/**
 * The room fills the screen and shows [state], whole, above the panel marked with [roomPanel]. It lives: Bajou
 * breathes, blinks, and everything answers a touch. A change is animated piece by piece: a book lands on the shelf, a box goes.
 * It repeats what the text says, so screen readers skip it. [frames] lets the person change the photos on the wall.
 */
@Composable
fun RoomBackground(
    state: RoomState, wall: List<MediaItem>, opening: () -> Float = { 1f }, frames: FrameChange? = FrameChange(LocalEmptyFrame.current), night: Night? = null,
    content: @Composable BoxScope.(HazeState) -> Unit,
) {
    val haze = rememberHazeState()
    val view = remember { RoomView() }
    val life = rememberRoomLife()
    val art = if (state.lit) eveningRoom else dayRoom
    val curtain = LocalCurtain.current
    SideEffect { curtain?.landing = { art.earsOnScreen(state.cheeks, it.width, it.height, view) } }
    val light = animateFloatAsState(if (state.lit) 1f else 0f, tween(900), label = "light")
    val falls = animateFloatAsState(if (night != null) 1f else 0f, tween(1_200), label = "night")
    val sleeps = night?.sleeps == true
    // Both lights are drawn only while one fades into the other.
    val showsDay by remember { derivedStateOf { light.value < 1f } }
    val showsEvening by remember { derivedStateOf { light.value > 0f } }

    @Composable
    fun Scene(life: RoomLife?) {
        if (showsDay) RoomScene(dayRoom, state, wall, frames, view, life, opening, Modifier.fillMaxSize(), falls::value, sleeps)
        if (showsEvening) RoomScene(eveningRoom, state, wall, frames, view, life, opening, Modifier.fillMaxSize().graphicsLayer { alpha = light.value }, falls::value, sleeps)
    }
    Box(Modifier.fillMaxSize().background(Palette.Wall).answersTouch(art, state, wall.size, frames, view, life)) {
        CountRoom()
        // The glass blurs a still copy, hidden by the living room: blurring again for each frame would drain the battery.
        Box(Modifier.fillMaxSize().hazeSource(haze)) { Scene(null) }
        Scene(life)
        // Keeps the title readable, whatever part of the wall is behind it.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x8C231C47), 0.2f to Color.Transparent)))
        CompositionLocalProvider(LocalContentColor provides Color.White, LocalRoomView provides view, LocalPoke provides life::poke) { content(haze) }
    }
}

/** Everything in the room answers a finger, where no button is. */
@Composable
private fun Modifier.answersTouch(art: RoomArt, state: RoomState, photos: Int, frames: FrameChange?, view: RoomView, life: RoomLife): Modifier {
    val shown = photos + if (frames?.empty == true) 1 else 0
    val onFrame by rememberUpdatedState(frames?.onTouch)
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val sparks = LocalSparks.current
    return pointerInput(life) {
        awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); life.wake() } }
    }.pointerInput(art, state, shown) {
        var hearts = -MORE_HEARTS_SECONDS
        detectTapGestures { finger ->
            val panelTop = view.panelTop(size.height.toFloat())
            if (finger.y >= panelTop) return@detectTapGestures
            val framing = frame(art, size.width.toFloat(), size.height.toFloat(), panelTop)
            val at = framing.toRoom(finger)
            val target = art.touched(at, state, shown) { RoomPictures.get(resources, it) }
            onFrame?.invoke(art.frames.indexOfFirst { it.layer === target }.takeIf { it >= 0 })
            if (target == null) return@detectTapGestures
            if (target is BajouArt) life.poke() else life.touch(target, at.x)
            // Many quick taps do not pile up clouds of hearts.
            if (target is BajouArt && life.time - hearts >= MORE_HEARTS_SECONDS) {
                hearts = life.time
                sparks.burst(Burst.Hearts, finger)
            }
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        }
    }.pointerInput(art, state) {
        val strokes = Strokes(12.dp.toPx())
        detectStrokes({ finger ->
            val panelTop = view.panelTop(size.height.toFloat())
            val framing = frame(art, size.width.toFloat(), size.height.toFloat(), panelTop)
            finger.y < panelTop && art.onBajou(framing.toRoom(finger), state) { RoomPictures.get(resources, it) }
        }) { finger, by, millis ->
            val framing = frame(art, size.width.toFloat(), size.height.toFloat(), view.panelTop(size.height.toFloat()))
            life.pet(framing.toRoom(finger), by / framing.scale)
            // A purr under the finger, and a heart now and then.
            val felt = strokes.slide(by.getDistance(), millis)
            if (felt.tick) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            if (felt.heart) sparks.burst(Burst.Stroke, finger)
        }
    }
}

/** How long after some hearts a tap brings more. */
private const val MORE_HEARTS_SECONDS = 0.5f

/** The main panel over the room, which stays visible above it. */
@Composable
fun Modifier.roomPanel(glass: Glass, behind: HazeState, shape: Shape = RoundedCornerShape(32.dp)): Modifier {
    val view = LocalRoomView.current
    return testTag(ROOM_PANEL).onGloballyPositioned { view.panelTop = it.positionInRoot().y }.glass(glass, shape, behind)
}

internal const val ROOM_PANEL = "room panel"

/** The room out of focus, behind a photo to look at. */
@Composable
fun BlurredRoom(content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize().background(Palette.Ink)) {
    CountRoom()
    Image(painterResource(R.drawable.room_blurred), null, Modifier.fillMaxSize().blur(22.dp), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Color(0x8C231C47)))
    CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
}

@Composable
fun Modifier.glass(glass: Glass, shape: Shape, behind: HazeState): Modifier = clip(shape)
    .hazeBlur(
        input = HazeInput.Sources(behind),
        style = HazeBlurStyle {
            blurRadius(26.dp)
            noiseFactor(0f)
            backgroundColor(Palette.Wall)
            colorEffects(listOf(HazeColorEffect.tint(glass.pane)))
        },
    )
    .border(1.dp, glass.edge, shape)
