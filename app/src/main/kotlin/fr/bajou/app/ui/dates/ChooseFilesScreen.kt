package fr.bajou.app.ui.dates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.Loading
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.SelectableTile
import fr.bajou.app.ui.formatMonth
import fr.bajou.app.ui.plural
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.month
import fr.bajou.data.MediaRequests
import java.time.YearMonth
import java.time.ZoneId

/** Every file by month, latest first. Slow on a large library: not on the main thread. */
fun filesByMonth(items: List<MediaItem>, zone: ZoneId = ZoneId.systemDefault()): Map<YearMonth, List<MediaItem>> =
    items.sortedByDescending { it.takenAt }.groupBy { it.month(zone) }

/** Any photo or video of the phone, as [filesByMonth] gives them. Null while the library is read. */
@Composable
fun ChooseFilesScreen(months: Map<YearMonth, List<MediaItem>>?, onBack: () -> Unit, onChosen: (List<Long>) -> Unit) = BlurredBack {
    ScreenHeader(stringResource(R.string.dates_files_title), onBack)
    if (months == null) return@BlurredBack Loading()
    var chosen by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val picked = remember(chosen) { chosen.toHashSet() }
    LazyVerticalGrid(
        GridCells.Adaptive(104.dp), Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((month, files) in months) {
            item(month.toString(), span = { GridItemSpan(maxLineSpan) }) {
                val isAll = files.all { it.id in picked }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(formatMonth(month).replaceFirstChar { it.uppercase() }, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    SmallButton(if (isAll) R.string.dates_unselect_month else R.string.dates_select_month) {
                        val ids = files.map { it.id }
                        // Android accepts only so many files in one question.
                        chosen = if (isAll) chosen - ids.toSet() else (chosen + ids).distinct().take(MediaRequests.MAX_ITEMS)
                    }
                }
            }
            items(files, key = { it.id }) { file ->
                SelectableTile(file, file.id in picked) {
                    chosen = if (file.id in picked) chosen - file.id else (chosen + file.id).take(MediaRequests.MAX_ITEMS)
                }
            }
        }
    }
    MainButton(
        if (chosen.isEmpty()) stringResource(R.string.dates_files_none) else plural(R.plurals.dates_files_confirm, chosen.size),
        Modifier.padding(16.dp), enabled = chosen.isNotEmpty(),
    ) { onChosen(chosen) }
}

@Composable
private fun BlurredBack(content: @Composable ColumnScope.() -> Unit) = EveningTheme {
    BlurredRoom { Column(Modifier.fillMaxSize().safeDrawingPadding(), content = content) }
}
