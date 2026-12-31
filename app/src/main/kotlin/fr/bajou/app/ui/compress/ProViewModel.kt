package fr.bajou.app.ui.compress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bajou.app.Services
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.plan
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** One ordinary file of each kind, among those worth compressing, to show what a setting would give. */
data class Samples(val photo: MediaItem? = null, val video: MediaItem? = null)

class ProViewModel(private val services: Services) : ViewModel() {
    val samples = candidates(services).map { items ->
        val worth = plan(items, CompressionSettings.Optimal).items
        fun ordinary(kind: MediaKind) = worth.filter { it.kind == kind && it.width > 0 }.sortedBy { it.sizeBytes }.let { it.getOrNull(it.size / 2) }
        Samples(ordinary(MediaKind.Photo), ordinary(MediaKind.Video))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Samples())

    suspend fun save(name: String) {
        val store = services.compression.store
        store.choose(store.savePreset(name, services.compression.draft.value ?: return))
    }
}
