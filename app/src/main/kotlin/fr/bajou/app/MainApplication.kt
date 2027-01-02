package fr.bajou.app

import android.app.Application
import fr.bajou.app.routines.DeviceNotices
import fr.bajou.app.routines.RoutineScheduler
import fr.bajou.app.ui.dates.DetailsTools
import fr.bajou.core.backup.Memory
import fr.bajou.core.backup.MemoryNoteStore
import fr.bajou.core.choose.PhotoReader
import fr.bajou.core.compress.CompressionJob
import fr.bajou.core.compress.VideoCodec
import fr.bajou.core.copies.Copies
import fr.bajou.core.copies.CopyReader
import fr.bajou.core.copies.CopyStore
import fr.bajou.core.folders.FileMover
import fr.bajou.core.folders.Filing
import fr.bajou.core.folders.FolderStore
import fr.bajou.core.folders.SharedFileMover
import fr.bajou.core.media.FilesInUse
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.media.PhoneStorage
import fr.bajou.core.media.SetAsideStore
import fr.bajou.core.media.follow
import fr.bajou.core.routines.Notices
import fr.bajou.core.routines.RoutineStore
import fr.bajou.core.routines.Routines
import fr.bajou.core.routines.WriteAccess
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.SortModeStore
import fr.bajou.core.triage.Triage
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.Wall
import fr.bajou.core.triage.WallStore
import fr.bajou.data.BackupPlace
import fr.bajou.data.DeviceBackupPlace
import fr.bajou.data.DeviceCopyReader
import fr.bajou.data.DeviceDetails
import fr.bajou.data.DeviceMediaImages
import fr.bajou.data.DeviceMediaRequests
import fr.bajou.data.DevicePhoneStorage
import fr.bajou.data.DevicePhotoReader
import fr.bajou.data.DeviceWriteAccess
import fr.bajou.data.FileMemoryNoteStore
import fr.bajou.data.FileRoutineStore
import fr.bajou.data.FileSortModeStore
import fr.bajou.data.FileWallStore
import fr.bajou.data.MediaImages
import fr.bajou.data.MediaMover
import fr.bajou.data.MediaRequests
import fr.bajou.data.MediaStoreLibrary
import fr.bajou.data.PrintStore
import fr.bajou.data.RoomCopyStore
import fr.bajou.data.RoomDecisionStore
import fr.bajou.data.RoomFolderStore
import fr.bajou.data.RoomSetAsideStore
import fr.bajou.data.compress.DeviceCompressionEngine
import fr.bajou.data.compress.MediaReplacer
import fr.bajou.data.compress.RoomCompressionStore
import fr.bajou.data.compress.hasHardwareEncoder
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Everything the screens need. Tests build one with fakes. */
class Services(
    val library: MediaLibrary,
    decisions: DecisionStore,
    wallStore: WallStore,
    val sortModes: SortModeStore,
    val storage: PhoneStorage,
    val images: MediaImages,
    val requests: MediaRequests,
    folders: FolderStore,
    mover: FileMover,
    val compression: Compression,
    routineStore: RoutineStore,
    access: WriteAccess,
    notices: Notices,
    /** For short writes that must outlive the screen that asked for them. */
    val background: CoroutineScope,
    val details: DetailsTools,
    now: () -> Instant = Instant::now,
    val photoReader: PhotoReader = PhotoReader.None,
    inUse: FilesInUse = FilesInUse(),
    notes: MemoryNoteStore,
    /** Where the person keeps the backups. */
    val backups: BackupPlace,
    copyReader: CopyReader = CopyReader.None,
    copyStore: CopyStore = CopyStore.None,
) {
    val triage = Triage(library, decisions, background)
    val wall = Wall(library, decisions, wallStore)
    val filing = Filing(
        library, decisions, folders, triage,
        SharedFileMover(mover, inUse) { old, new ->
            wall.follow(old, new)
            details.placeless.follow(old, new)
            // Compressing the same photo twice would wear it out.
            if (old in compression.store.handled.first()) compression.store.markHandled(new)
            compression.store.leftAlone.follow(old, new)
        },
        background,
    )
    val copies = Copies(library, triage, folders.folders, wallStore.hung, copyReader, copyStore, background)

    /** A file that had to be copied to change folder has a new key. What the app knows about it follows. */
    suspend fun follow(old: MediaKey, new: MediaItem) {
        wall.follow(old, new.key)
        details.placeless.follow(old, new.key)
        filing.follow(old, new)
    }

    val routines = Routines(library, triage, compression.store, compression.job, storage, access, routineStore, notices, now)
    val memory = Memory(library, decisions, triage, wall, compression.store, folders, sortModes, routines, details.placeless, notes, now)
}

class MainApplication : Application() {
    /** Work that goes on whatever screen is shown. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Tests move it forward: Android gives no way to make a file look old. */
    internal var clock: () -> Instant = Instant::now

    val services by lazy {
        val library = MediaStoreLibrary(this, scope)
        val decisions = RoomDecisionStore(this)
        val inUse = FilesInUse { DeviceDetails.halfWritten(this) }
        val details = DeviceDetails(this, library, scope, inUse)
        val placeless = RoomSetAsideStore(this, "placeless.db")
        val images = DeviceMediaImages(this)
        val copies = RoomCopyStore(this)
        val mover = MediaMover(this)
        Services(
            library, decisions, FileWallStore(this), FileSortModeStore(this), DevicePhoneStorage(this), images, DeviceMediaRequests(this),
            RoomFolderStore(this), mover, compression(library, decisions, placeless, mover, inUse),
            routineStore, DeviceWriteAccess(this), DeviceNotices(this), scope, DetailsTools(details, details, placeless), { clock() },
            DevicePhotoReader(images, PrintStore(this)), inUse, FileMemoryNoteStore(this), DeviceBackupPlace(this), DeviceCopyReader(this, copies), copies,
        )
    }

    val scheduler by lazy { RoutineScheduler(this) }
    private val routineStore by lazy { FileRoutineStore(this) }

    override fun onCreate() {
        super.onCreate()
        LanguageChoice(this).apply()
        // Android forgets part of the plan when the phone restarts or the app is stopped by force.
        scope.launch { routineStore.memory.map { it.active to it.weeklyAt }.distinctUntilChanged().collect { (active, at) -> scheduler.match(active, at) } }
    }

    private fun compression(library: MediaLibrary, decisions: DecisionStore, placeless: SetAsideStore, mover: FileMover, inUse: FilesInUse): Compression {
        val engine = DeviceCompressionEngine(this)
        val store = RoomCompressionStore(this)
        val replacer = MediaReplacer(this)
        val job = CompressionJob(engine, replacer, store, { File(cacheDir, "compression") }, scope, inUse, library::refresh, mover, { old, new -> services.follow(old, new) }) { original, copy ->
            // What was kept once does not have to be sorted again.
            if (decisions.history.first().verdicts[original.key] == Verdict.Keep) decisions.decide(copy, Verdict.Keep, completes = null)
            placeless.follow(original.key, copy)
        }
        // A crash in the middle of a replacement must not wait for the next run to be repaired.
        scope.launch { replacer.recover() }
        return Compression(store, job, replacer, engine, hasHardwareEncoder(VideoCodec.Av1)) { CompressionService.start(this) }
    }
}
