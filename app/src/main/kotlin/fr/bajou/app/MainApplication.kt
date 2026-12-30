package fr.bajou.app

import android.app.Application
import fr.bajou.core.choose.PhotoReader
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.Triage
import fr.bajou.data.DeviceMediaImages
import fr.bajou.data.DeviceMediaRequests
import fr.bajou.data.DevicePhotoReader
import fr.bajou.data.MediaImages
import fr.bajou.data.MediaRequests
import fr.bajou.data.MediaStoreLibrary
import fr.bajou.data.PrintStore
import fr.bajou.data.RoomDecisionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Everything the screens need. Tests build one with fakes. */
class Services(
    val library: MediaLibrary,
    store: DecisionStore,
    val images: MediaImages,
    val requests: MediaRequests,
    val photoReader: PhotoReader = PhotoReader.None,
) {
    val triage = Triage(library, store)
}

class MainApplication : Application() {
    val services by lazy {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val images = DeviceMediaImages(this)
        Services(
            MediaStoreLibrary(this, scope), RoomDecisionStore(this), images, DeviceMediaRequests(this),
            DevicePhotoReader(images, PrintStore(this)),
        )
    }
}
