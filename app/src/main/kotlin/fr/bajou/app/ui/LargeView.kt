package fr.bajou.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/** [open]: the file to show over the screen behind, below 0 for none. [button] decides about it. */
@Composable
internal fun LargeView(
    files: List<MediaItem>, open: Int, onPage: (Int) -> Unit = {}, onClose: () -> Unit,
    label: @Composable (MediaItem) -> String = { stringResource(R.string.lot_detail, formatDate(it.takenAt), formatSize(it.sizeBytes)) },
    button: @Composable (MediaItem) -> Unit = {},
) {
    // Kept while it closes: there would be nothing left to fade.
    var last by remember { mutableIntStateOf(0) }
    if (open >= 0) last = open
    BackHandler(open >= 0, onClose)
    AnimatedVisibility(open >= 0, enter = fadeIn(Motion.out(180)) + scaleIn(Motion.out(260), 0.94f), exit = fadeOut(Motion.out(160)) + scaleOut(Motion.out(180), 0.96f)) {
        LargePages(files, last.coerceIn(files.indices), { last = it; onPage(it) }, onClose, label, button)
    }
}

/** One file as large as the screen. A finger slides to its neighbours. */
@Composable
private fun LargePages(
    files: List<MediaItem>, start: Int, onPage: (Int) -> Unit, onClose: () -> Unit, label: @Composable (MediaItem) -> String, button: @Composable (MediaItem) -> Unit,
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
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.large_close))
        }
        Text(
            label(item),
            Modifier.padding(start = 12.dp).background(OverPhoto, RoundedCornerShape(20.dp)).padding(14.dp, 8.dp), color = Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
    Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp)) { button(item) }
}

@Composable
internal fun LargeButton(label: Int, icon: Int, color: Color, onClick: () -> Unit) = Button(
    onClick, Modifier.heightIn(min = 58.dp).widthIn(min = 180.dp).springy(), colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Palette.Ink),
) {
    Icon(painterResource(icon), null, Modifier.padding(end = 8.dp).size(22.dp))
    Text(stringResource(label))
}
