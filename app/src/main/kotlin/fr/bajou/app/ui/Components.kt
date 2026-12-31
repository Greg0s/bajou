package fr.bajou.app.ui

import android.graphics.Bitmap
import androidx.annotation.PluralsRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.folders.folderLabel
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.core.triage.LotId
import fr.bajou.data.MediaImages
import kotlinx.coroutines.delay

val LocalMediaImages = staticCompositionLocalOf<MediaImages> { error("No MediaImages provided") }

@Composable
fun plural(@PluralsRes id: Int, count: Int) = pluralStringResource(id, count, formatCount(count))

@Composable
fun describe(item: MediaItem) =
    stringResource(if (item.kind == MediaKind.Video) R.string.sort_video_description else R.string.sort_photo_description, formatDate(item.takenAt))

@Composable
fun lotName(id: LotId) = when (id) {
    LotId.HeavyVideos -> stringResource(R.string.lot_heavy_videos)
    LotId.Screenshots -> stringResource(R.string.lot_screenshots)
    is LotId.Month -> formatMonth(id.month).replaceFirstChar { it.uppercase() }
    is LotId.Folder -> folderLabel(id.path)
}

/** Null while it loads, or when the file cannot be read. */
@Composable
fun rememberPicture(item: MediaItem, side: Int): Bitmap? {
    val images = LocalMediaImages.current
    // A picture already read shows on the first frame: scrolling back or opening a page again does not flash.
    return produceState(remember(item.id, item.sizeBytes, side) { images.ready(item, side) }, item.id, item.sizeBytes, side) { value = images.load(item, side) }.value
}

@Composable
fun MediaPicture(item: MediaItem, side: Int, modifier: Modifier = Modifier, crop: Boolean = false, placeholder: Color = Color.Transparent) {
    val picture = rememberPicture(item, side)
    val description = describe(item)
    Box(modifier.background(placeholder).semantics { contentDescription = description }) {
        val shown by animateFloatAsState(if (picture == null) 0f else 1f, Motion.out(180), label = "picture")
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { alpha = shown }, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit) }
    }
}

/** A photo to pick, for any screen where several files are chosen. [selected] shows as a frame and a check mark. */
@Composable
fun SelectableTile(item: MediaItem, selected: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val frame by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0f), Motion.out(160), label = "frame")
    Box(
        modifier.aspectRatio(1f).springy().clip(shape).toggleable(selected, role = Role.Checkbox) { onToggle() }.border(3.dp, frame, shape),
    ) {
        MediaPicture(item, 320, Modifier.fillMaxSize(), crop = true, placeholder = MaterialTheme.colorScheme.surfaceContainerHighest)
        Check(selected, Modifier.align(Alignment.TopEnd).padding(8.dp), 24.dp)
    }
}

/** A check mark that settles in place when the person picks something. */
@Composable
fun Check(shown: Boolean, modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Box(modifier.size(size)) {
        AnimatedVisibility(
            shown, enter = scaleIn(Motion.out(220), 0.7f) + fadeIn(Motion.out(140)), exit = scaleOut(Motion.out(120), 0.8f) + fadeOut(Motion.out(120)),
        ) {
            Icon(
                painterResource(R.drawable.ic_check), null,
                Modifier.size(size).background(MaterialTheme.colorScheme.primary, CircleShape).padding(size / 6), tint = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    IconButton(onBack, Modifier.springy(to = 0.92f)) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
    Text(title, Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    actions()
}

@Composable
fun Loading() = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    // Most of the time the screen is ready first: a wheel that only flashes feels slower than nothing.
    val late by produceState(false) { delay(400); value = true }
    if (late) CircularProgressIndicator()
}

/** A pane that opens something. It gives way under the finger. */
@Composable
fun PressableTile(onClick: () -> Unit, glass: Glass, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(onClick, modifier.springy(), color = glass.tile, contentColor = glass.text, shape = RoundedCornerShape(24.dp), content = content)
}

/** Everything else that can be done. It takes the color of what is around it. */
@Composable
fun QuietButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = TextButton(
    onClick, modifier.fillMaxWidth().heightIn(min = 48.dp).springy(), colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
) { Text(label, textAlign = TextAlign.Center) }

/** The one thing to do on this screen. */
@Composable
fun MainButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 58.dp).springy(enabled), enabled) { Text(label, textAlign = TextAlign.Center) }
}

/** Shows a state, on glass. The row around it takes the taps, so that the whole of it is the switch. */
@Composable
fun GlassSwitch(on: Boolean) = Switch(
    on, null,
    colors = SwitchDefaults.colors(
        checkedTrackColor = MaterialTheme.colorScheme.primary, checkedThumbColor = Color.White,
        uncheckedTrackColor = Glass.Evening.edge, uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent,
    ),
)
