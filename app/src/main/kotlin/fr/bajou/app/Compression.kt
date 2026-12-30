package fr.bajou.app

import fr.bajou.core.compress.CompressionJob
import fr.bajou.core.compress.CompressionPlan
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.CompressionStore
import fr.bajou.core.compress.OriginalReplacer
import fr.bajou.data.compress.CompressionPreview
import kotlinx.coroutines.flow.MutableStateFlow

/** Everything the compression screens need. */
class Compression(
    val store: CompressionStore,
    val job: CompressionJob,
    val replacer: OriginalReplacer,
    val preview: CompressionPreview,
    /** Whether this phone can write the lightest video format. */
    val hasAv1: Boolean,
    /** Keeps the app alive while [job] runs. */
    private val keepAlive: () -> Unit,
) {
    /** The setting being tuned in the pro mode, null outside of it. */
    val draft = MutableStateFlow<CompressionSettings?>(null)

    /** Android must have allowed the app to rewrite these files. */
    fun start(plan: CompressionPlan, settings: CompressionSettings) {
        job.start(plan, settings)
        keepAlive()
    }
}

internal const val CACHE_MEASURE = 1
