package fr.magicwand.essai

import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Compresses one file. A file that cannot be compressed yields an outcome with a reason, never an exception. */
suspend fun compressOrSkip(
    media: Media, level: Level, codec: Codec, keepMotion: Boolean,
    photos: PhotoCompressor, videos: VideoCompressor, constantBitrate: Boolean = false, progress: (Float) -> Unit = {},
): Outcome = try {
    if (media.isVideo) videos.compress(media, level, codec, constantBitrate, progress)
    else withContext(Dispatchers.Default) { photos.compress(media, level, keepMotion) }
} catch (e: CancellationException) {
    throw e
} catch (e: SkipException) {
    Outcome(media, skipped = e.message, notes = e.notes)
} catch (_: OutOfMemoryError) {
    Outcome(media, skipped = "mémoire insuffisante")
} catch (e: Exception) {
    Outcome(media, skipped = "erreur : ${e.message ?: e.javaClass.simpleName}")
}

/**
 * Measures every setting on the files of the `magicwand-test` folder, without any tap. Only adb can start it:
 * `adb shell am start -n fr.magicwand.essai/.BenchActivity`
 *
 * Options: `--ez videos true` skips photos, `--ez cbr true` encodes videos at a constant bitrate.
 *
 * Results go to `Android/data/fr.magicwand.essai/files/bench`: the compressed files and `report.txt`,
 * whose last line is `DONE`. Nothing stays in the gallery, so no backup app picks the results up.
 */
class BenchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val status = TextView(this).apply { gravity = Gravity.CENTER; textSize = 20f; text = "Mesures en cours" }
        setContentView(status)
        // A recreated activity would otherwise measure everything twice.
        if (savedInstanceState == null) lifecycleScope.launch {
            measure { status.text = "Mesures en cours\n$it" }
            status.text = "Mesures terminées"
        }
    }

    private suspend fun measure(show: (String) -> Unit) {
        val library = Library(this)
        val photos = PhotoCompressor(library)
        val videos = VideoCompressor(this, library)
        val constantBitrate = intent.getBooleanExtra("cbr", false)
        val videosOnly = intent.getBooleanExtra("videos", false)
        val folder = File(getExternalFilesDir(null), "bench")
        val files = withContext(Dispatchers.IO) {
            folder.deleteRecursively()
            folder.mkdirs()
            ((if (videosOnly) emptyList() else library.recent(false, folder = FOLDER)) + library.recent(true, folder = FOLDER)).sortedBy { it.name }
        }
        val report = File(folder, "report.txt")
        suspend fun log(line: String) = withContext(Dispatchers.IO) {
            report.appendText(line + "\n")
            line.lines().forEach { Log.i("Bench", it) }
        }
        log("${files.size} files, AV1 hardware encoder: ${VideoCompressor.hasHardwareEncoder(Codec.Av1)}")
        files.forEachIndexed { i, media ->
            for (level in Level.entries) for (codec in if (media.isVideo) Codec.entries else listOf(Codec.Hevc)) {
                if (media.isVideo && !VideoCompressor.hasHardwareEncoder(codec) && codec == Codec.Av1) continue
                show("${i + 1} / ${files.size}")
                val outcome = compressOrSkip(media, level, codec, keepMotion = true, photos, videos, constantBitrate)
                val label = media.name + "." + level.name + if (media.isVideo) "." + codec.name else ""
                outcome.output?.let { uri ->
                    withContext(Dispatchers.IO) {
                        val extension = if (media.isVideo) "mp4" else "jpg"
                        library.open(uri).use { input -> File(folder, "$label.$extension").outputStream().use(input::copyTo) }
                        library.deleteCopy(uri)
                    }
                }
                log("== $label\n" + report(listOf(outcome), level))
            }
        }
        log("DONE")
    }

    companion object { const val FOLDER = "magicwand-test" }
}
