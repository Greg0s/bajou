package fr.magicwand.app

import android.app.Application
import android.content.IntentSender
import fr.magicwand.core.media.MediaItem
import fr.magicwand.core.media.MediaLibrary
import fr.magicwand.core.triage.DecisionStore
import fr.magicwand.core.triage.Triage
import fr.magicwand.data.DeviceMediaImages
import fr.magicwand.data.MediaImages
import fr.magicwand.data.MediaStoreLibrary
import fr.magicwand.data.MediaTrash
import fr.magicwand.data.RoomDecisionStore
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
