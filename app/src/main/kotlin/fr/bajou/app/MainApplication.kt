package fr.bajou.app

import android.app.Application
import fr.bajou.core.compress.CompressionJob
import fr.bajou.core.compress.VideoCodec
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
import fr.bajou.data.compress.DeviceCompressionEngine
import fr.bajou.data.compress.MediaReplacer
import fr.bajou.data.compress.RoomCompressionStore
import fr.bajou.data.compress.hasHardwareEncoder
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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
    val compression: Compression,
    /** For short writes that must outlive the screen that asked for them. */
    val background: CoroutineScope,
) {
    val triage = Triage(library, decisions)
    val filing = Filing(library, decisions, folders, triage, mover)
    val wall = Wall(library, decisions, wallStore)
}

class MainApplication : Application() {
    /** Work that goes on whatever screen is shown. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val services by lazy {
        val library = MediaStoreLibrary(this, scope)
        Services(
            library, RoomDecisionStore(this), FileWallStore(this), DevicePhoneStorage(this), DeviceMediaImages(this), DeviceMediaRequests(this),
            RoomFolderStore(this), MediaMover(this), compression(library), scope,
        )
    }

    private fun compression(library: MediaLibrary): Compression {
        val engine = DeviceCompressionEngine(this)
        val store = RoomCompressionStore(this)
        val replacer = MediaReplacer(this)
        val job = CompressionJob(engine, replacer, store, { File(cacheDir, "compression") }, scope, library::refresh)
        // A crash in the middle of a replacement must not wait for the next run to be repaired.
        scope.launch { replacer.recover() }
        return Compression(store, job, replacer, engine, hasHardwareEncoder(VideoCodec.Av1)) { CompressionService.start(this) }
    }
}
