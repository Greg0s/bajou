package fr.bajou.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import fr.bajou.app.ui.SortActions
import fr.bajou.app.ui.dates.DetailsTools
import fr.bajou.core.backup.Backup
import fr.bajou.core.backup.BackupFile
import fr.bajou.core.backup.MemoryNoteStore
import fr.bajou.core.backup.MemoryNotes
import fr.bajou.core.choose.PhotoReader
import fr.bajou.core.compress.CompressionEngine
import fr.bajou.core.compress.CompressionJob
import fr.bajou.core.compress.CompressionStore
import fr.bajou.core.compress.OriginalReplacer
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.copies.CopyReader
import fr.bajou.core.copies.CopyStore
import fr.bajou.core.details.PlacelessStore
import fr.bajou.core.folders.FileMover
import fr.bajou.core.folders.FolderStore
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.media.StorageSpace
import fr.bajou.core.routines.RoutineStore
import fr.bajou.core.routines.WriteAccess
import fr.bajou.core.testing.FakeCompressionEngine
import fr.bajou.core.testing.FakeCompressionStore
import fr.bajou.core.testing.FakeCopyStore
import fr.bajou.core.testing.FakeDetails
import fr.bajou.core.testing.FakeFolderStore
import fr.bajou.core.testing.FakeMemoryNoteStore
import fr.bajou.core.testing.FakeNotices
import fr.bajou.core.testing.FakeOriginalReplacer
import fr.bajou.core.testing.FakePlacelessStore
import fr.bajou.core.testing.FakeRoutineStore
import fr.bajou.core.testing.FakeSortModeStore
import fr.bajou.core.testing.FakeWallStore
import fr.bajou.core.testing.FakeWriteAccess
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.SortModeStore
import fr.bajou.core.triage.Verdict
import fr.bajou.core.triage.WallStore
import fr.bajou.data.BackupPlace
import fr.bajou.data.MediaImages
import fr.bajou.data.MediaRequests
import fr.bajou.data.compress.CompressionPreview
import fr.bajou.data.compress.Preview
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * How long a test waits for something to happen, in milliseconds. Only a failing test waits that long:
 * a shorter limit saves nothing and fails on a busy machine, where opening the first screen alone takes seconds.
 */
const val PATIENCE = 30_000L

/** Drawn pictures: no personal photo in the repository, and the same pixels on every run. */
val drawnImages = MediaImages { item, side ->
    val height = side * 3 / 4
    Bitmap.createBitmap(side, height, Bitmap.Config.ARGB_8888).also { bitmap ->
        val hue = item.id * 47 % 360f
        val colors = intArrayOf(Color.HSVToColor(floatArrayOf(hue, 0.35f, 0.95f)), Color.HSVToColor(floatArrayOf((hue + 50) % 360, 0.6f, 0.55f)))
        Canvas(bitmap).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, height.toFloat(), colors, null, Shader.TileMode.CLAMP) })
    }
}

/** Keeps the bytes of one file. */
class FakeBackupPlace : BackupPlace {
    var file: ByteArray? = null
    var full = false
    override suspend fun write(place: Uri, backup: Backup) { if (full) throw IOException("full") else file = BackupFile.write(backup) }
    override suspend fun read(place: Uri) = BackupFile.read((file ?: throw IOException("gone")).inputStream())
}

/** For screens that are only looked at. */
val noSorting = object : SortActions {
    override fun decide(item: MediaItem, verdict: Verdict) {}
    override fun undo() {}
    override fun mark(item: MediaItem, discard: Boolean) {}
    override fun keepRest() {}
    override fun show(mode: SortMode) {}
}

/** The whole app on fakes. */
fun testServices(
    library: MediaLibrary, decisions: DecisionStore, requests: MediaRequests, compressed: CompressionStore = FakeCompressionStore(),
    engine: CompressionEngine = FakeCompressionEngine(), replacer: OriginalReplacer = FakeOriginalReplacer(),
    walls: WallStore = FakeWallStore(), modes: SortModeStore = FakeSortModeStore(), folders: FolderStore = FakeFolderStore(), mover: FileMover = FileMover { _, _ -> error("Nothing to move here") },
    routines: RoutineStore = FakeRoutineStore(), access: WriteAccess = FakeWriteAccess(),
    details: FakeDetails = FakeDetails(emptyList()), placeless: PlacelessStore = FakePlacelessStore(),
    images: MediaImages = drawnImages, photoReader: PhotoReader = PhotoReader.None,
    notes: MemoryNoteStore = FakeMemoryNoteStore(MemoryNotes(met = true)), backups: BackupPlace = FakeBackupPlace(),
    copyReader: CopyReader = CopyReader.None, copyStore: CopyStore = FakeCopyStore(),
): Services {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val folder = Files.createTempDirectory("compression").toFile()
    val preview = CompressionPreview { item, _ ->
        (engine as? FakeCompressionEngine)?.held?.get(item.id)?.await()
        (engine as? FakeCompressionEngine)?.refused?.get(item.id)?.let { throw SkippedException(it, "refused by the test") }
        drawnImages.load(item, 800)!!.let { Preview(it, it, item.sizeBytes / 4) }
    }
    lateinit var services: Services
    val job = CompressionJob(engine, replacer, compressed, { folder }, scope, mover = mover, onNewKey = { old, new -> services.follow(old, new) })
    val compression = Compression(compressed, job, replacer, preview, hasAv1 = true) {}
    services = Services(
        library, decisions, walls, modes, { StorageSpace(104_000_000_000, 128_000_000_000) }, images, requests, folders, mover,
        compression, routines, access, FakeNotices(), scope, DetailsTools(details, details, placeless), photoReader = photoReader, notes = notes, backups = backups, copyReader = copyReader, copyStore = copyStore,
    )
    return services
}
