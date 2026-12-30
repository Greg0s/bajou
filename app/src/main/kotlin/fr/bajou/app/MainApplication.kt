package fr.bajou.app

import android.app.Application
import fr.bajou.core.folders.FileMover
import fr.bajou.core.folders.Filing
import fr.bajou.core.folders.FolderStore
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.media.PhoneStorage
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Wall
import fr.bajou.core.triage.WallStore
import fr.bajou.data.DeviceMediaImages
import fr.bajou.data.DeviceMediaRequests
import fr.bajou.data.DevicePhoneStorage
import fr.bajou.data.FileWallStore
import fr.bajou.data.MediaImages
import fr.bajou.data.MediaMover
import fr.bajou.data.MediaRequests
import fr.bajou.data.MediaStoreLibrary
import fr.bajou.data.RoomDecisionStore
import fr.bajou.data.RoomFolderStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Everything the screens need. Tests build one with fakes. */
class Services(
    val library: MediaLibrary,
    decisions: DecisionStore,
    wallStore: WallStore,
    val storage: PhoneStorage,
    val images: MediaImages,
    val requests: MediaRequests,
    folders: FolderStore,
    mover: FileMover,
) {
    val triage = Triage(library, decisions)
    val filing = Filing(library, decisions, folders, triage, mover)
    val wall = Wall(library, decisions, wallStore)
}

class MainApplication : Application() {
    val services by lazy {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        Services(
            MediaStoreLibrary(this, scope), RoomDecisionStore(this), FileWallStore(this), DevicePhoneStorage(this),
            DeviceMediaImages(this), DeviceMediaRequests(this),
            RoomFolderStore(this), MediaMover(this),
        )
    }
}
