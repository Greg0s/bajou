package fr.bajou.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.core.triage.Lot
import fr.bajou.core.triage.LotId
import fr.bajou.core.triage.Overview

/** Every lot still to sort, for the person who does not want the one suggested on the home screen. */
@Composable
fun LotsScreen(overview: Overview?, onSort: (LotId) -> Unit, onReview: () -> Unit, onBack: () -> Unit) = EveningTheme {
    BlurredRoom {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            ScreenHeader(stringResource(R.string.lots_title), onBack)
            if (overview == null) Loading()
            else {
                val opening = rememberOpening()
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(overview.lots, key = { _, lot -> lot.id.code }) { i, lot -> LotRow(lot, Modifier.animateItem().rises(opening, i.coerceAtMost(6))) { onSort(lot.id) } }
                    item {
                        Column(Modifier.padding(8.dp, 12.dp)) {
                            if (overview.lots.isEmpty()) Text(stringResource(R.string.home_all_sorted), style = MaterialTheme.typography.bodyLarge)
                            if (overview.sortedMonths.isNotEmpty()) Text(
                                plural(R.plurals.home_sorted_months, overview.sortedMonths.size),
                                color = Glass.Evening.softText, style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
                if (overview.toDiscard.isNotEmpty()) MainButton(plural(R.plurals.home_review, overview.toDiscard.size), Modifier.padding(16.dp), onClick = onReview)
            }
        }
    }
}

@Composable
private fun LotRow(lot: Lot, modifier: Modifier, onSort: () -> Unit) = PressableTile(onSort, Glass.Evening, modifier.fillMaxWidth()) {
    Column(Modifier.heightIn(min = 64.dp).padding(16.dp, 12.dp), Arrangement.Center) {
        Text(lotName(lot.id), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.lot_detail, plural(R.plurals.home_items, lot.items.size), formatSize(lot.sizeBytes)),
            color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
        )
    }
}
