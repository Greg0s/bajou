package fr.bajou.app.ui.about

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.bajou.app.Language
import fr.bajou.app.R
import fr.bajou.app.ui.BlurredRoom
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.PressableTile
import fr.bajou.app.ui.RoomBackground
import fr.bajou.app.ui.RoomPage
import fr.bajou.app.ui.ScreenHeader
import fr.bajou.app.ui.roomPanel
import fr.bajou.core.media.MediaItem
import fr.bajou.core.triage.RoomState

/** What others made and Bajou contains. [file] is the full text of the license, in `third_party/licenses`. */
enum class Work(val file: String, @StringRes val text: Int, @StringRes private val label: Int? = null, private val brand: String = "") {
    MozJpeg("mozjpeg.txt", R.string.work_mozjpeg, brand = "mozjpeg"),
    Kvazaar("kvazaar.txt", R.string.work_kvazaar, brand = "kvazaar"),
    YuNet("yunet.txt", R.string.work_yunet, brand = "YuNet"),
    Map("map.txt", R.string.work_map, R.string.work_map_name),
    Bricolage("bricolage-grotesque.txt", R.string.work_font, brand = "Bricolage Grotesque"),
    Figtree("figtree.txt", R.string.work_font, brand = "Figtree"),
    AndroidLibraries("android-libraries.txt", R.string.work_android, R.string.work_android_name);

    val title @Composable get() = label?.let { stringResource(it) } ?: brand

    fun license(context: Context) = context.assets.open(file).bufferedReader().use { it.readText() }
}

@Composable
fun SettingsScreen(
    version: String, room: RoomState, wall: List<MediaItem>, language: Language, noMailApp: Boolean,
    onLanguage: (Language) -> Unit, onMemory: () -> Unit, onPrivacy: () -> Unit, onWrite: () -> Unit, onLicenses: () -> Unit, onBack: () -> Unit,
) = PanelPage(R.string.settings, room, wall, onBack) { glass ->
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (choosing) LanguageDialog(language, onDismiss = { choosing = false }) { choosing = false; if (it != language) onLanguage(it) }
    Column(Modifier.padding(8.dp, 4.dp), Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.about_promise), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.about_promise_text), color = glass.softText, style = MaterialTheme.typography.bodyMedium)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Line(glass, R.drawable.ic_language, stringResource(R.string.language), stringResource(language.label)) { choosing = true }
        Line(glass, R.drawable.ic_box, stringResource(R.string.memory_title), stringResource(R.string.memory_row), onClick = onMemory)
        Line(glass, R.drawable.ic_lock, stringResource(R.string.about_privacy), stringResource(R.string.about_privacy_row), onClick = onPrivacy)
        Line(
            glass, R.drawable.ic_mail, stringResource(R.string.about_write),
            if (noMailApp) stringResource(R.string.about_write_to, stringResource(R.string.about_address)) else stringResource(R.string.about_write_row), onClick = onWrite,
        )
        Line(glass, R.drawable.ic_code, stringResource(R.string.about_licenses), stringResource(R.string.about_licenses_row), onClick = onLicenses)
    }
    Text(stringResource(R.string.about_version, version), Modifier.padding(8.dp, 0.dp, 8.dp, 4.dp), color = glass.softText, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun LanguageDialog(chosen: Language, onDismiss: () -> Unit, onChoose: (Language) -> Unit) = AlertDialog(
    onDismiss,
    confirmButton = {},
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    title = { Text(stringResource(R.string.language)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Column(Modifier.selectableGroup()) {
                for (language in Language.entries) Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).selectable(language == chosen, role = Role.RadioButton) { onChoose(language) }.heightIn(min = 56.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    RadioButton(language == chosen, null, Modifier.padding(start = 4.dp))
                    Text(stringResource(language.label), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                }
            }
            Text(stringResource(R.string.language_why), style = MaterialTheme.typography.bodyMedium)
        }
    },
)

private val privacy = listOf(
    R.string.privacy_short to R.string.privacy_short_text,
    R.string.privacy_reads to R.string.privacy_reads_text,
    R.string.privacy_faces to R.string.privacy_faces_text,
    R.string.privacy_keeps to R.string.privacy_keeps_text,
    R.string.privacy_backup to R.string.privacy_backup_text,
    R.string.privacy_trash to R.string.privacy_trash_text,
    R.string.privacy_write to R.string.privacy_write_text,
)

/** Says the same as the privacy policy of the Play Store, in short: change both together. */
@Composable
fun PrivacyScreen(onBack: () -> Unit) = ReadingPage(stringResource(R.string.about_privacy), onBack) {
    items(privacy) { (title, text) ->
        Column(
            Modifier.clip(RoundedCornerShape(24.dp)).background(Glass.Evening.tile).fillMaxWidth().padding(16.dp, 14.dp), Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(text, stringResource(R.string.about_address)), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun LicensesScreen(onOpen: (Work) -> Unit, onBack: () -> Unit) = ReadingPage(stringResource(R.string.about_licenses), onBack) {
    items(Work.entries) { Line(Glass.Evening, null, it.title, stringResource(it.text)) { onOpen(it) } }
}

/** [text] is a legal text, shown word for word. */
@Composable
fun LicenseScreen(work: Work, text: String, onBack: () -> Unit) = ReadingPage(work.title, onBack) {
    items(paragraphs(text)) { Text(it, Modifier.padding(horizontal = 12.dp, vertical = 2.dp), color = Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium) }
}

/** These files are cut at 80 characters, which is too wide for a phone. Lists and titles keep their lines. */
internal fun paragraphs(text: String) = text.trim().split(Regex("\\n\\s*\\n")).map { block ->
    block.lines().map { it.trim() }.reduce { before, line ->
        before + (if (line.matches(Regex("([-*=(]|\\d+\\.|http).*"))) "\n" else " ") + line
    }
}

@Composable
private fun ReadingPage(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) = BlurredRoom {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenHeader(title, onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** A panel at the bottom of the room, under the title of the page. */
@Composable
fun PanelPage(title: Int, room: RoomState, wall: List<MediaItem>, onBack: () -> Unit, panel: @Composable (Glass) -> Unit) = RoomBackground(room, wall) { haze ->
    val glass = if (room.lit) Glass.Evening else Glass.Day
    RoomPage({ ScreenHeader(stringResource(title), onBack) }, {
        CompositionLocalProvider(LocalContentColor provides glass.text) {
            Column(Modifier.padding(12.dp).fillMaxWidth().roomPanel(glass, haze).padding(12.dp), Arrangement.spacedBy(12.dp)) { panel(glass) }
        }
    })
}

@Composable
fun Line(glass: Glass, @DrawableRes icon: Int?, title: String, text: String, onClick: () -> Unit) = PressableTile(onClick, glass, Modifier.fillMaxWidth()) {
    Row(Modifier.padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (icon != null) Icon(painterResource(icon), null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, color = glass.softText, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(painterResource(R.drawable.ic_next), null, tint = glass.softText)
    }
}
