package fr.bajou.app

import android.app.Application
import android.content.IntentSender
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.Triage
import fr.bajou.data.DeviceMediaImages
import fr.bajou.data.MediaImages
import fr.bajou.data.MediaStoreLibrary
import fr.bajou.data.MediaTrash
import fr.bajou.data.RoomDecisionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Everything the screens need. Tests build one with fakes. */
class Services(
    val library: MediaLibrary,
    store: DecisionStore,
    val images: MediaImages,
    /** Builds the system request that moves files to the trash, after Android asked the person. */
    val trashRequest: (List<MediaItem>) -> IntentSender,
) {
    val triage = Triage(library, store)
}

class MainApplication : Application() {
    val services by lazy {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        Services(MediaStoreLibrary(this, scope), RoomDecisionStore(this), DeviceMediaImages(this), MediaTrash(this)::request)
    }
}
