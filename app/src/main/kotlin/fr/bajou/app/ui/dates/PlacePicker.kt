package fr.bajou.app.ui.dates

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.Palette
import fr.bajou.core.details.Change
import fr.bajou.core.map.GeoPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Found(val title: String, val detail: String, val point: GeoPoint, val zoom: Double)

/** The map moves under the pin. A search or a tap on one of the person's own photos is more precise than a finger. */
@Composable
fun PlacePicker(draft: Draft, atlas: Atlas?, dots: List<GeoPoint>, onBack: () -> Unit, onPick: (Change<GeoPoint>) -> Unit, search: String = "") {
    val focus = 0.45f
    val map = rememberMapState(draft.shownPlace)
    val scope = rememberCoroutineScope()
    val keyboard = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf(search) }
    val work = LocalMapWork.current
    val results by produceState<List<Found>?>(null, query, atlas) {
        value = if (query.isBlank() || atlas == null) null else withContext(work) {
            GeoPoint.parse(query)?.let { listOf(Found(formatCoordinates(it), atlas.places.nearest(it)?.let { town -> formatTown(town) }.orEmpty(), it, 12.0)) }
                ?: atlas.places.search(query).map { Found(formatTown(it), formatRegion(it), it.point, 11.0) }
        }
    }
    fun choose(found: Found) {
        query = ""
        keyboard.clearFocus()
        scope.launch { map.glideTo(found.point, found.zoom) }
    }
    BackHandler { if (query.isEmpty()) onBack() else query = "" }
    MapScreen(atlas, map, dots, onBack, focus, interactive = true, covered = 124.dp) { haze ->
        Pin(draft.items.firstOrNull() ?: draft.all.first(), focus)
        Column(Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(12.dp), Arrangement.spacedBy(8.dp)) {
            for ((icon, label, step) in listOf(Triple(R.drawable.ic_plus, R.string.dates_zoom_in, 1.0), Triple(R.drawable.ic_minus, R.string.dates_zoom_out, -1.0))) {
                FilledIconButton(
                    { scope.launch { map.glideTo(map.point, map.zoom + step) } },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Palette.Paper, contentColor = Palette.Ink),
                ) { Icon(painterResource(icon), stringResource(label)) }
            }
        }
        Panel(haze) {
            val name = placeName(map.point, atlas).orEmpty()
            Text(name, Modifier.padding(horizontal = 4.dp), minLines = 1, style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.dates_pick_help), Modifier.padding(horizontal = 4.dp), color = Glass.Day.softText, style = MaterialTheme.typography.bodyMedium,
            )
            MainButton(stringResource(R.string.dates_pick_place)) { onPick(Change.To(map.point)) }
            if (draft.hasPlace) Box(Modifier.fillMaxWidth(), Alignment.Center) { SmallButton(R.string.dates_remove_place) { onPick(Change.Remove) } }
            Text(stringResource(R.string.dates_map_credit), Modifier.fillMaxWidth(), color = Glass.Day.softText, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
        }
        CompositionLocalProvider(LocalContentColor provides Palette.Ink) {
            Column(Modifier.safeDrawingPadding().padding(12.dp, 64.dp, 12.dp, 12.dp).imePadding(), Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.dates_search)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) }, singleLine = true, shape = CircleShape,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { results?.firstOrNull()?.let(::choose) }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Palette.Paper, unfocusedContainerColor = Palette.Paper, focusedTextColor = Palette.Ink, unfocusedTextColor = Palette.Ink,
                        focusedLeadingIconColor = Palette.InkSoft, unfocusedLeadingIconColor = Palette.InkSoft,
                        focusedPlaceholderColor = Palette.InkSoft, unfocusedPlaceholderColor = Palette.InkSoft, unfocusedBorderColor = Palette.Paper,
                    ),
                )
                results?.let { found ->
                    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp), Palette.Paper, Palette.Ink) {
                        if (found.isEmpty()) Text(stringResource(R.string.dates_search_nothing), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge)
                        else LazyColumn { items(found) { FoundRow(it) { choose(it) } } }
                    }
                }
            }
        }
    }
}

@Composable
private fun FoundRow(found: Found, onClick: () -> Unit) = Surface(onClick, Modifier.fillMaxWidth(), color = Palette.Paper, contentColor = Palette.Ink) {
    Column(Modifier.heightIn(min = 56.dp).padding(20.dp, 8.dp), Arrangement.Center) {
        Text(found.title, style = MaterialTheme.typography.titleMedium)
        if (found.detail.isNotEmpty()) Text(found.detail, color = Palette.InkSoft, style = MaterialTheme.typography.bodyMedium)
    }
}
