package fr.bajou.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * A [title] at the top of the room and a [panel] at the bottom. When both do not fit, the panel glides over the room up to
 * the edges of the screen, never cut by the system bars, and the title fades away before it gets there.
 */
@Composable
fun RoomPage(title: @Composable () -> Unit, panel: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val scroll = rememberScrollState()
    LaunchedEffect(scroll) { scroll.settle() }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).heightIn(min = maxHeight).windowInsetsPadding(WindowInsets.safeDrawing), Arrangement.SpaceBetween,
    ) {
        Box(
            Modifier.graphicsLayer {
                // Half as fast as the finger, so that it seems to stay behind the panel.
                translationY = scroll.value * 0.5f
                alpha = 1 - (scroll.value / 56.dp.toPx()).coerceIn(0f, 1f)
            },
        ) { title() }
        panel()
    }
}

/** A panel that is only a little too tall never stops halfway: it goes to the nearest end. */
private suspend fun ScrollState.settle() = coroutineScope {
    snapshotFlow { isScrollInProgress }.collect { moving ->
        // Launched apart: a finger that takes over only stops this one.
        if (!moving && maxValue < viewportSize * 0.3f && value in 1..<maxValue) launch { animateScrollTo(if (value * 2 < maxValue) 0 else maxValue, Motion.out(360)) }
    }
}
