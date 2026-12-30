package fr.magicwand.essai

import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.QualityLevel
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.compress.VideoCodec
import fr.bajou.core.compress.VideoGoal
import fr.bajou.core.compress.VideoSettings
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.data.MediaStoreLibrary
import fr.bajou.data.compress.DeviceCompressionEngine
import fr.bajou.data.compress.hasHardwareEncoder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Measures the engine of the real app on the files of the `magicwand-test` folders, without any tap. Only adb can start it:
 * `adb shell am start -n fr.magicwand.essai/.BenchActivity`
 *
 * Options: `--ez videos true` skips photos, `--ez encoders true` compares the JPEG encoders on the photos.
 *
 * Results go to `Android/data/fr.magicwand.essai/files/bench`: the compressed files and `report.txt`,
 * whose last line is `DONE`. Nothing goes to the gallery, so no backup app picks the results up.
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
        val engine = DeviceCompressionEngine(this)
        val folder = File(getExternalFilesDir(null), "bench")
        withContext(Dispatchers.IO) { folder.deleteRecursively(); folder.mkdirs() }
        val videosOnly = intent.getBooleanExtra("videos", false)
        val files = MediaStoreLibrary(this, lifecycleScope).items.first()
            .filter { it.folder.endsWith("/$FOLDER/") && (it.kind == MediaKind.Video || !videosOnly) }
            .sortedBy { it.name }
        val report = File(folder, "report.txt")
        suspend fun log(line: String) = withContext(Dispatchers.IO) {
            report.appendText(line + "\n")
            Log.i("Bench", line)
        }
        if (intent.getBooleanExtra("encoders", false)) {
            compareEncoders(files.filter { it.kind == MediaKind.Photo }, folder, ::log, show)
            log("DONE")
            return
        }
        val codecs = listOf(VideoCodec.Hevc, VideoCodec.Av1).filter { it == VideoCodec.Hevc || hasHardwareEncoder(it) }
        log("${files.size} files, codecs $codecs")
        files.forEachIndexed { i, item ->
            val video = item.kind == MediaKind.Video
            for (level in listOf(QualityLevel.Optimal, QualityLevel.Light)) for (codec in if (video) codecs else codecs.take(1)) {
                show("${i + 1} / ${files.size}")
                val label = item.name + "." + level.name + if (video) "." + codec.name else ""
                val target = File(folder, label + if (video) ".mp4" else ".jpg")
                val settings = CompressionSettings(PhotoSettings(PhotoGoal.Quality(level)), VideoSettings(VideoGoal.Quality(level), codec = codec))
                val start = SystemClock.elapsedRealtime()
                val outcome = try {
                    val done = engine.compress(item, settings, target)
                    "${item.sizeBytes} to ${done.bytes} bytes (${done.bytes * 100 / item.sizeBytes} %), ${done.width}x${done.height}, ${done.detail}"
                } catch (e: SkippedException) {
                    withContext(Dispatchers.IO) { target.delete() }
                    "skipped, ${e.reason}: ${e.message}"
                }
                log("$label: $outcome, ${SystemClock.elapsedRealtime() - start} ms")
            }
        }
        log("DONE")
    }

    /** Three rounds, in a different order each time: a phone slows down as it warms up. */
    private suspend fun compareEncoders(photos: List<MediaItem>, folder: File, log: suspend (String) -> Unit, show: (String) -> Unit) {
        val warmUp = File(folder, "warm-up.jpg")
        for (encoder in encoders) runCatching { DeviceCompressionEngine(this, encoder).compress(photos.first(), CompressionSettings.Optimal, warmUp) }
        warmUp.delete()
        for (round in 0 until 3) photos.forEachIndexed { i, item ->
            show("Tour ${round + 1} / 3, photo ${i + 1} / ${photos.size}")
            for (k in encoders.indices) {
                val encoder = encoders[(k + i + round * 2) % encoders.size]
                val target = File(folder, "${item.name}.${encoder.name}.jpg")
                val start = SystemClock.elapsedRealtime()
                val outcome = try {
                    val done = DeviceCompressionEngine(this, encoder).compress(item, CompressionSettings.Optimal, target)
                    val total = SystemClock.elapsedRealtime() - start
                    val opening = withContext(Dispatchers.Default) {
                        val bytes = target.readBytes()
                        val from = SystemClock.elapsedRealtime()
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size).recycle()
                        SystemClock.elapsedRealtime() - from
                    }
                    "${item.sizeBytes};${done.bytes};${done.width}x${done.height};${done.detail};total $total ms;encode ${encoder.lastMs} ms;open $opening ms"
                } catch (e: SkippedException) {
                    "skipped, ${e.reason}: ${e.message}"
                }
                log("round $round;${item.name};${encoder.name};$outcome")
            }
        }
    }

    companion object { const val FOLDER = "magicwand-test" }
}
