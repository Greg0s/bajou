package fr.bajou.app

import android.app.Application
import fr.bajou.app.ui.dates.DetailsTools
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.media.PhoneStorage
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Wall
import fr.bajou.core.triage.WallStore
import fr.bajou.data.DeviceDetails
import fr.bajou.data.DeviceMediaImages
import fr.bajou.data.DeviceMediaRequests
import fr.bajou.data.DevicePhoneStorage
import fr.bajou.data.FileWallStore
import fr.bajou.data.MediaImages
import fr.bajou.data.MediaRequests
import fr.bajou.data.MediaStoreLibrary
import fr.bajou.data.RoomDecisionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Everything the screens need. Tests build one with fakes. */
class Services(
    val library: MediaLibrary,
    store: DecisionStore,
    wallStore: WallStore,
    val storage: PhoneStorage,
    val images: MediaImages,
    val requests: MediaRequests,
    val details: DetailsTools,
) {
    val triage = Triage(library, store)
    val wall = Wall(library, store, wallStore)
}

class MainApplication : Application() {
    val services by lazy {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val library = MediaStoreLibrary(this, scope)
        val details = DeviceDetails(this, library, scope)
        Services(
            library, RoomDecisionStore(this), FileWallStore(this), DevicePhoneStorage(this),
            DeviceMediaImages(this), DeviceMediaRequests(this), DetailsTools(details, details),
        )
    }
}
