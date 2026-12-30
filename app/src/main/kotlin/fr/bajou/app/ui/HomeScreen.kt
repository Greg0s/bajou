package fr.bajou.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import fr.bajou.app.R
import fr.bajou.core.triage.Lot
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.Overview
import fr.bajou.core.triage.Room
import fr.bajou.core.triage.Triage
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(triage: Triage) : ViewModel() {
    /** Null until the library has been read. */
    val state = triage.overview.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun HomeScreen(overview: Overview?, partialAccess: Boolean, tiles: List<FeatureTile>, onSort: (LotId) -> Unit, onReview: () -> Unit, onChangeAccess: () -> Unit) {
    if (overview == null) return BlurredRoom { Loading() }
    val glass = if (overview.room == Room.Messy) Glass.Day else Glass.Evening
    RoomBackground(overview.room) { haze ->
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            // The panel leaves the room visible, and scrolls over it when the list is long.
            val roomHeight = maxHeight * 0.5f
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight), Arrangement.SpaceBetween) {
                Text(
                    stringResource(
                        when (overview.room) {
                            Room.Messy -> R.string.home_messy
                            Room.Fresh -> R.string.home_fresh
                            Room.Tidy -> R.string.home_tidy
                        },
                    ),
                    Modifier.heightIn(min = roomHeight).padding(24.dp, 16.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall,
                )
                CompositionLocalProvider(LocalContentColor provides glass.text) {
                    Column(
                        Modifier.padding(12.dp).fillMaxWidth().glass(glass, RoundedCornerShape(32.dp), haze).padding(12.dp),
                        Arrangement.spacedBy(12.dp),
                    ) {
                        Summary(overview, glass)
                        if (partialAccess) PartialAccess(onChangeAccess)
                        Actions(overview, onSort, onReview)
                        if (tiles.isNotEmpty()) Tiles(tiles, glass)
                        if (overview.lots.size > 1) Lots(overview.lots, glass, onSort)
                    }
                }
            }
        }
    }
}

/** What a tile shows. [left] is null while the feature is still counting. */
data class FeatureTile(@StringRes val label: Int, @DrawableRes val icon: Int, val left: Long?, val detail: String?, val open: () -> Unit)

@Composable
fun featureTiles(features: List<Feature>, navigator: Navigator) = features.map { feature ->
    val left by feature.left.collectAsStateWithLifecycle(null)
    FeatureTile(feature.label, feature.icon, left, left?.let { feature.describe(it) }) { navigator.open(feature.route) }
}

@Composable
private fun Tiles(tiles: List<FeatureTile>, glass: Glass) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (pair in tiles.chunked(2)) Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        for (tile in pair) Tile(tile, glass, Modifier.weight(1f).fillMaxHeight())
        if (pair.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun Tile(tile: FeatureTile, glass: Glass, modifier: Modifier) =
    Surface(tile.open, modifier, color = glass.tile, contentColor = glass.text, shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp, 12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Icon(painterResource(tile.icon), null, Modifier.size(24.dp))
                // The line below says the same in words.
                if (tile.left == 0L) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = glass.progress)
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(tile.label), style = MaterialTheme.typography.titleMedium)
            Text(tile.detail ?: stringResource(R.string.tile_counting), color = glass.softText, style = MaterialTheme.typography.bodyMedium)
        }
    }

@Composable
private fun Summary(overview: Overview, glass: Glass) = Column(Modifier.padding(8.dp, 4.dp), Arrangement.spacedBy(8.dp)) {
    if (overview.itemCount == 0) return@Column Text(stringResource(R.string.home_empty), style = MaterialTheme.typography.bodyLarge)
    Text(
        stringResource(R.string.lot_detail, plural(R.plurals.home_items, overview.itemCount), formatSize(overview.sizeBytes)),
        style = MaterialTheme.typography.titleMedium,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ProgressBar(1f - overview.pendingCount.toFloat() / overview.itemCount, glass, Modifier.weight(1f))
        Text(
            if (overview.pendingCount > 0) plural(R.plurals.home_pending, overview.pendingCount) else stringResource(R.string.home_all_sorted),
            style = MaterialTheme.typography.labelMedium,
        )
    }
    if (overview.sortedMonths.isNotEmpty()) Text(
        plural(R.plurals.home_sorted_months, overview.sortedMonths.size), color = glass.softText, style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
fun ProgressBar(progress: Float, glass: Glass, modifier: Modifier = Modifier) = LinearProgressIndicator(
    { progress }, modifier.height(10.dp), color = glass.progress, trackColor = glass.text.copy(alpha = 0.18f), strokeCap = StrokeCap.Round,
    gapSize = (-10).dp, drawStopIndicator = {},
)

@Composable
private fun PartialAccess(onChange: () -> Unit) = Column(Modifier.padding(horizontal = 8.dp)) {
    Text(stringResource(R.string.home_partial), style = MaterialTheme.typography.bodyMedium)
    TextButton(
        onChange, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
    ) { Text(stringResource(R.string.home_partial_action)) }
}

@Composable
private fun Actions(overview: Overview, onSort: (LotId) -> Unit, onReview: () -> Unit) {
    val next = overview.nextLot
    if (next != null) MainButton(
        when (val id = next.id) {
            LotId.HeavyVideos -> stringResource(R.string.sort_heavy_videos)
            LotId.Screenshots -> stringResource(R.string.sort_screenshots)
            is LotId.Month -> stringResource(R.string.sort_month, formatOfMonth(id.month))
            is LotId.Folder -> lotName(id)
        },
    ) { onSort(next.id) }
    if (overview.toDiscard.isEmpty()) return
    val review = plural(R.plurals.home_review, overview.toDiscard.size)
    // One filled button per screen: checking becomes the main action once everything is sorted.
    if (next == null) MainButton(review, onClick = onReview)
    else TextButton(
        onReview, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
    ) { Text(review) }
}

@Composable
private fun Lots(lots: List<Lot>, glass: Glass, onSort: (LotId) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (lot in lots) Surface({ onSort(lot.id) }, Modifier.fillMaxWidth(), color = glass.tile, contentColor = glass.text, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.heightIn(min = 64.dp).padding(16.dp, 12.dp), Arrangement.Center) {
            Text(lotName(lot.id), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.lot_detail, plural(R.plurals.home_items, lot.items.size), formatSize(lot.sizeBytes)),
                color = glass.softText, style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
