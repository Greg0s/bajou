package fr.bajou.app.ui.compress

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import fr.bajou.app.R
import fr.bajou.app.Services
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.rememberSystemQuestion
import fr.bajou.core.media.MediaItem
import kotlinx.coroutines.launch

/**
 * Once the app was stopped by force or the phone restarted, Android no longer lets it repair a file whose replacement was cut short.
 * Tells the person and asks them, each time they come back to the app until it is done.
 */
@Composable
fun RepairCutReplacement(services: Services) {
    val replacer = services.compression.replacer
    var broken by remember { mutableStateOf<MediaItem?>(null) }
    val ask = rememberSystemQuestion { accepted ->
        if (accepted) services.background.launch { replacer.recover(); services.library.refresh() }
    }
    LifecycleStartEffect(Unit) {
        val work = lifecycleScope.launch { replacer.recover(); broken = replacer.unrepaired() }
        onStopOrDispose { work.cancel() }
    }
    broken?.let { item ->
        // Like every other question of compression.
        EveningTheme { CutReplacementDialog(item.name, onLater = { broken = null }) { broken = null; ask(services.requests.edit(listOf(item))) } }
    }
}

@Composable
private fun CutReplacementDialog(name: String, onLater: () -> Unit, onRepair: () -> Unit) = AlertDialog(
    onLater,
    confirmButton = { TextButton(onRepair) { Text(stringResource(R.string.cut_repair)) } },
    dismissButton = { TextButton(onLater) { Text(stringResource(R.string.cut_later)) } },
    title = { Text(stringResource(R.string.cut_title)) }, text = { Text(stringResource(R.string.cut_text, name)) },
)
