package fr.bajou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind

/** One file as large as the screen, over the grid. A finger slides to its neighbours. */
@Composable
internal fun LargeView(
    files: List<MediaItem>, start: Int, marked: (MediaItem) -> Boolean, onMark: (MediaItem, Boolean) -> Unit, onPage: (Int) -> Unit = {}, onClose: () -> Unit,
) = Box(Modifier.fillMaxSize().background(Color(0xFF120E26))) {
    val pages = rememberPagerState(start) { files.size }
    LaunchedEffect(pages.settledPage) { onPage(pages.settledPage) }
    HorizontalPager(pages, Modifier.fillMaxSize(), pageSpacing = 16.dp, key = { files[it].id }) { page ->
        val item = files[page]
        val picture = rememberPicture(item, 1600) ?: rememberPicture(item, 320)
        val description = describe(item)
        Box(Modifier.fillMaxSize().semantics { contentDescription = description }) {
            if (item.kind == MediaKind.Video) VideoPicture(item, picture, Modifier.fillMaxSize(), PaddingValues(16.dp, 16.dp, 16.dp, 90.dp), Modifier.safeDrawingPadding()) {}
            else ZoomablePicture(item, picture, rememberZoom(), Modifier.fillMaxSize())
        }
    }
    val item = files.getOrNull(pages.currentPage) ?: return@Box
    Row(Modifier.safeDrawingPadding().fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        FilledIconButton(onClose, Modifier.size(48.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = OverPhoto, contentColor = Color.White)) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.grid_back))
        }
        Text(
            stringResource(R.string.lot_detail, formatDate(item.takenAt), formatSize(item.sizeBytes)),
            Modifier.background(OverPhoto, CircleShape).padding(14.dp, 8.dp), color = Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
    val discard = marked(item)
    Button(
        { onMark(item, !discard) }, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp).heightIn(min = 58.dp).widthIn(min = 180.dp).springy(),
        colors = ButtonDefaults.buttonColors(containerColor = if (discard) Palette.Honey else Palette.Rug, contentColor = Palette.Ink),
    ) {
        Icon(painterResource(if (discard) R.drawable.ic_undo else R.drawable.ic_close), null, Modifier.padding(end = 8.dp).size(22.dp))
        Text(stringResource(if (discard) R.string.grid_keep_after_all else R.string.discard))
    }
}
