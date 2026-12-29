package fr.magicwand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.magicwand.app.R
import fr.magicwand.core.triage.LotId
import fr.magicwand.core.triage.Overview
import fr.magicwand.core.triage.Triage
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(triage: Triage) : ViewModel() {
    /** Null until the library has been read. */
    val state = triage.overview.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun HomeScreen(overview: Overview?, partialAccess: Boolean, onSort: (LotId) -> Unit, onReview: () -> Unit, onChangeAccess: () -> Unit) {
    if (overview == null) return Loading()
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, insets.calculateTopPadding() + 24.dp, 16.dp, insets.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Summary(overview) }
        if (partialAccess) item { PartialAccess(onChangeAccess) }
        item { Actions(overview, onSort, onReview) }
        if (overview.lots.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.home_lots), Modifier.padding(top = 24.dp, bottom = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(overview.lots, key = { it.id.code }) { lot ->
                Surface(
                    { onSort(lot.id) }, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.heightIn(min = 64.dp).padding(16.dp, 12.dp), verticalArrangement = Arrangement.Center) {
                        Text(lotName(lot.id), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.lot_detail, plural(R.plurals.home_items, lot.items.size), formatSize(lot.sizeBytes)),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(overview: Overview) = Column(Modifier.padding(bottom = 16.dp)) {
    Text(stringResource(R.string.home_library), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text(formatSize(overview.sizeBytes), style = MaterialTheme.typography.displayMedium)
    val counts = listOfNotNull(
        plural(R.plurals.home_items, overview.itemCount),
        if (overview.pendingCount > 0) plural(R.plurals.home_pending, overview.pendingCount) else null,
    )
    Text(counts.joinToString(", "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    if (overview.sortedMonths.isNotEmpty()) Text(
        plural(R.plurals.home_sorted_months, overview.sortedMonths.size),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun PartialAccess(onChange: () -> Unit) = Column(Modifier.padding(bottom = 8.dp)) {
    Text(stringResource(R.string.home_partial), style = MaterialTheme.typography.bodyMedium)
    TextButton(onChange, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.home_partial_action)) }
}

@Composable
private fun Actions(overview: Overview, onSort: (LotId) -> Unit, onReview: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val next = overview.nextLot
    if (next != null) Button({ onSort(next.id) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(
            when (val id = next.id) {
                LotId.HeavyVideos -> stringResource(R.string.sort_heavy_videos)
                LotId.Screenshots -> stringResource(R.string.sort_screenshots)
                is LotId.Month -> stringResource(R.string.sort_month, formatOfMonth(id.month))
            },
        )
    } else if (overview.itemCount == 0) Text(stringResource(R.string.home_empty), style = MaterialTheme.typography.bodyLarge)
    else if (overview.toDiscard.isEmpty()) Text(stringResource(R.string.home_all_sorted), style = MaterialTheme.typography.bodyLarge)
    if (overview.toDiscard.isNotEmpty()) FilledTonalButton(onReview, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(plural(R.plurals.home_review, overview.toDiscard.size))
    }
}
