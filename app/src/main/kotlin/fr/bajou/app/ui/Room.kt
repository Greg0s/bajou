package fr.bajou.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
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
import fr.bajou.core.triage.Room

private val Room.picture get() = when (this) {
    Room.Messy -> R.drawable.room_messy
    Room.Fresh -> R.drawable.room_fresh
    Room.Tidy -> R.drawable.room_tidy
}

/** The room fills the screen. Its look repeats what the text says, so screen readers skip it. */
@Composable
fun RoomBackground(room: Room, content: @Composable BoxScope.(HazeState) -> Unit) = Box(Modifier.fillMaxSize().background(Palette.Wall)) {
    val haze = rememberHazeState()
    Image(painterResource(room.picture), null, Modifier.fillMaxSize().hazeSource(haze), Alignment.TopCenter, ContentScale.Crop)
    // Keeps the title readable, whatever part of the wall is behind it.
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x8C231C47), 0.3f to Color.Transparent)))
    CompositionLocalProvider(LocalContentColor provides Color.White) { content(haze) }
}

/** The room out of focus, behind a photo to look at. */
@Composable
fun BlurredRoom(content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize().background(Palette.Ink)) {
    Image(painterResource(R.drawable.room_messy), null, Modifier.fillMaxSize().blur(22.dp), contentScale = ContentScale.Crop)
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
