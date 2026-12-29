package fr.bajou.app.ui

import android.graphics.Bitmap
import androidx.annotation.PluralsRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.core.triage.LotId
import fr.bajou.data.MediaImages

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
}

@Composable
fun MediaPicture(item: MediaItem, side: Int, modifier: Modifier = Modifier, crop: Boolean = false, placeholder: Color = Color.Transparent) {
    val images = LocalMediaImages.current
    val picture by produceState<Bitmap?>(null, item.id, item.sizeBytes, side) { value = images.load(item, side) }
    val description = describe(item)
    Box(modifier.background(if (picture == null) placeholder else Color.Transparent).semantics { contentDescription = description }) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (crop) ContentScale.Crop else ContentScale.Fit) }
    }
}

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
    Text(title, Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    actions()
}

@Composable
fun Loading() = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

/** The one thing to do on this screen. */
@Composable
fun MainButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 58.dp), enabled) { Text(label, textAlign = TextAlign.Center) }
