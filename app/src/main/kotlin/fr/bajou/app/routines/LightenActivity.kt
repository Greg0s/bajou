package fr.bajou.app.routines

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import fr.bajou.app.MainApplication
import fr.bajou.core.compress.CompressionPlan
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.plan
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Compresses what was just shot, from a tap on the notification. It shows nothing of its own:
 * Android only takes a request to rewrite files from a screen, and answers it without a question when the person lets the app manage media.
 */
class LightenActivity : ComponentActivity() {
    private val app get() = application as MainApplication
    private var offer: Pair<CompressionPlan, CompressionSettings>? = null

    private val question = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        // After a rotation behind the question, the offer is gone and nothing starts: the app still lists the files.
        val (plan, settings) = offer ?: return@registerForActivityResult finish()
        if (it.resultCode == Activity.RESULT_OK) app.services.compression.start(plan, settings)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        lifecycleScope.launch {
            val services = app.services
            val (all, settings) = services.routines.fresh()
            val files = all.items.take(MediaRequests.MAX_ITEMS)
            if (files.isEmpty() || services.compression.job.state.value?.running == true) return@launch finish()
            if (services.compression.store.originals.first() == Originals.Keep) {
                // No original changes: Android has nothing to ask.
                services.compression.start(plan(files, settings), settings, Originals.Keep)
                return@launch finish()
            }
            offer = plan(files, settings) to settings
            question.launch(IntentSenderRequest.Builder(services.requests.edit(files)).build())
        }
    }
}
