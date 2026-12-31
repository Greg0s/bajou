package fr.magicwand.essai

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.details.Change
import fr.bajou.core.details.DetailsChange
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.FilesInUse
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.data.DeviceDetails
import fr.bajou.data.DeviceMediaRequests
import fr.bajou.data.MediaStoreLibrary
import fr.bajou.data.compress.DeviceCompressionEngine
import fr.bajou.data.compress.MediaReplacer
import fr.bajou.data.compress.VideoFrames
import fr.bajou.data.uri
import java.io.File
import java.time.OffsetDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs what rewrites files in the real app, on the copies placed in `Pictures/bajou-check`, and on nothing else. Only adb can start it:
 *
 * `adb shell appops set fr.magicwand.essai MANAGE_MEDIA allow`
 * `adb shell am start -n fr.magicwand.essai/.SafetyActivity --es step replace`
 *
 * Steps: `replace` puts a lighter version in place of each file, `details` writes a date and a place, `recover` repairs what a
 * kill interrupted, `frames` measures the comparison of the frames of videos without replacing anything, `free` deletes the originals kept in the trash. The report is `Android/data/fr.magicwand.essai/files/safety/<step>.txt`,
 * whose last line is `DONE`.
 */
class SafetyActivity : ComponentActivity() {
    private val answer = CompletableDeferred<Boolean>()
    private val question = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { answer.complete(it.resultCode == Activity.RESULT_OK) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(TextView(this).apply { text = "Vérification en cours" })
        if (savedInstanceState == null) lifecycleScope.launch { run(intent.getStringExtra("step") ?: "replace") }
    }

    private suspend fun run(step: String) {
        val report = File(getExternalFilesDir(null), "safety/$step.txt")
        withContext(Dispatchers.IO) { report.parentFile!!.mkdirs(); report.delete() }
        suspend fun log(line: String) = withContext(Dispatchers.IO) { report.appendText(line + "\n"); Log.i("Safety", line) }

        val replacer = MediaReplacer(this)
        val library = MediaStoreLibrary(this, lifecycleScope)
        val items = library.items.first().filter { it.folder == FOLDER }.sortedBy { it.name }
        log("${items.size} files, note left: ${File(filesDir, "replacing").exists()}")
        when (step) {
            "recover" -> {
                replacer.recover()
                // Android takes the access back when the app is stopped by force: ask for it again, as the real app does.
                replacer.unrepaired()?.let { broken ->
                    log("not repaired without asking: ${broken.name}, ${row(broken)}")
                    question.launch(IntentSenderRequest.Builder(DeviceMediaRequests(this).edit(listOf(broken))).build())
                    if (answer.await()) replacer.recover() else log("refused by Android")
                }
                log("note left: ${File(filesDir, "replacing").exists()}")
            }
            "free" -> log("${replacer.deleteKept()} bytes freed")
            "frames" -> frames(items.filter { it.kind == MediaKind.Video }, ::log)
            else -> if (items.isEmpty()) log("nothing to do: Android has not indexed the copies yet") else {
                question.launch(IntentSenderRequest.Builder(DeviceMediaRequests(this).edit(items)).build())
                if (!answer.await()) log("refused by Android") else if (step == "details") details(items, library, ::log) else replace(items, replacer, ::log)
            }
        }
        for (item in items) log("row ${item.name}: ${row(item)}")
        log("DONE")
    }

    private suspend fun replace(items: List<MediaItem>, replacer: MediaReplacer, log: suspend (String) -> Unit) {
        val engine = DeviceCompressionEngine(this)
        val target = File(cacheDir, "safety")
        for (item in items) {
            val before = row(item)
            val start = SystemClock.elapsedRealtime()
            val outcome = try {
                val done = engine.compress(item, CompressionSettings.Optimal, target) {}
                val ready = SystemClock.elapsedRealtime()
                log("writing ${item.name}")
                replacer.replace(item, done.file)
                "${item.sizeBytes} to ${done.bytes} bytes, ${done.detail}, ${ready - start} ms and ${SystemClock.elapsedRealtime() - ready} ms to replace"
            } catch (e: SkippedException) { "skipped, ${e.reason}: ${e.message}" }
            log("${item.name}: $outcome, before $before")
        }
        target.delete()
        log("${replacer.keptBytes()} bytes kept in the trash")
    }

    /** Several ways to choose the frames that are compared: what they see, and how long they take. */
    private suspend fun frames(items: List<MediaItem>, log: suspend (String) -> Unit) {
        val engine = DeviceCompressionEngine(this)
        val check = VideoFrames(this)
        for (item in items) {
            val target = File(cacheDir, "frames").apply { delete() }
            val start = SystemClock.elapsedRealtime()
            val outcome = try { engine.compress(item, CompressionSettings.Optimal, target) {}.detail } catch (e: SkippedException) { "skipped, ${e.reason}: ${e.message}" }
            log("${item.name}: $outcome, ${SystemClock.elapsedRealtime() - start} ms in all")
            if (target.length() == 0L) continue
            // Left for the computer before anything slow, to see what a refusal was about.
            withContext(Dispatchers.IO) { target.copyTo(File(getExternalFilesDir(null), "safety/${item.name}"), overwrite = true) }
            for ((name, moments, byNumber) in listOf(Triple("5 by time", VideoFrames.FEW, false), Triple("5 by number", VideoFrames.FEW, true), Triple("15 by number", VideoFrames.MANY, true))) {
                val from = SystemClock.elapsedRealtime()
                val found = withContext(Dispatchers.IO) { check.compare(item.uri(), Uri.fromFile(target), moments, byNumber) }
                log("  $name, ${SystemClock.elapsedRealtime() - from} ms: ${found.entries.joinToString { "%.2f=%.3f".format(it.key, it.value) }}")
            }
            target.delete()
        }
    }

    private suspend fun details(items: List<MediaItem>, library: MediaStoreLibrary, log: suspend (String) -> Unit) {
        val editor = DeviceDetails(this, library, lifecycleScope, FilesInUse())
        for (item in items) {
            val skipped = editor.edit(item, DetailsChange(Change.To(DATE), Change.To(PLACE)))
            log("${item.name}: ${skipped?.let { "skipped, $it" } ?: "written"}, now ${editor.read(item)}")
        }
    }

    /** What the gallery shows of a file. */
    private suspend fun row(item: MediaItem) = withContext(Dispatchers.IO) {
        val columns = listOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.ORIENTATION)
        contentResolver.query(MediaStore.Files.getContentUri("external", item.id), columns.toTypedArray(), null, null, null)?.use { c ->
            if (c.moveToFirst()) columns.indices.joinToString { "${columns[it]}=${c.getString(it)}" } else "gone"
        }
    }

    private companion object {
        const val FOLDER = "Pictures/bajou-check/"
        val DATE: OffsetDateTime = OffsetDateTime.parse("2024-05-06T07:08:09+02:00")
        val PLACE = GeoPoint(43.4806, -1.5569)
    }
}
