package fr.magicwand.essai

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.Mp4LocationData
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import fr.magicwand.core.Quality
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Réencode une vidéo avec l'encodeur du téléphone, sans changer sa définition ni ses images par seconde. */
@OptIn(UnstableApi::class)
class VideoCompressor(private val context: Context, private val library: Library) {

    private class Info(
        val width: Int, val height: Int, val rotation: Int, val durationMs: Long, val bitrate: Int,
        val fps: Double, val date: String?, val location: String?, val transfer: String?, val hasAudio: Boolean,
    )

    suspend fun compress(media: Media, level: Level, codec: Codec, constantBitrate: Boolean = false, progress: (Float) -> Unit): Outcome {
        val start = SystemClock.elapsedRealtime()
        val source = library.original(media.uri)
        val before = withContext(Dispatchers.IO) { info(source) }
        val target = Quality.videoBitrate(before.width, before.height, before.fps, level.videoFactor * codec.bitrateFactor)
        if (before.bitrate in 1 until (target * 1.25).toInt()) throw SkipException("déjà assez légère")

        val temp = withContext(Dispatchers.IO) { library.tempFile() }
        try {
            val export = export(source, temp, target, codec, constantBitrate, before.location, progress)
            // Media3 réduit la définition sans prévenir quand l'encodeur ne gère pas celle d'origine.
            val encoded = withContext(Dispatchers.IO) { info(Uri.fromFile(temp)) }
            if (display(encoded) != display(before)) {
                throw SkipException("l'encodeur ${codec.label} aurait changé la définition en ${encoded.width}×${encoded.height}")
            }
            if (temp.length() > media.size * 0.9) throw SkipException("gain trop faible")
            val name = media.name.substringBeforeLast('.') + ".mp4"
            val uri = withContext(Dispatchers.IO) {
                library.saveCopy(media, name, "video/mp4") { out -> temp.inputStream().use { it.copyTo(out, 1 shl 20) } }
            }
            val millis = SystemClock.elapsedRealtime() - start
            return withContext(Dispatchers.IO) {
                val quality = runCatching { quality(source, library.original(uri), before.durationMs) }
                    .onFailure { Log.w("Essai", "Fidelity not measured", it) }
                val after = info(library.original(uri))
                Outcome(
                    source = media, output = uri, outputSize = temp.length(), millis = millis,
                    quality = quality.getOrNull(),
                    settings = "${codec.label}, ${"%.1f".format(target / 8e6)} Mo/s visé, encodeur ${export.videoEncoderName ?: "?"}",
                    notes = listOfNotNull(
                        "${before.width}×${before.height}, ${"%.0f".format(before.fps)} images/s, ${before.durationMs / 1000} s",
                        "vitesse : ${"%.1f".format(before.durationMs.toDouble() / millis)}× le temps réel",
                        quality.exceptionOrNull()?.let { "fidélité non mesurée : ${it.message ?: it.javaClass.simpleName}" },
                    ),
                    checks = compare(before, after),
                )
            }
        } finally {
            withContext(Dispatchers.IO) { temp.delete() }
        }
    }

    private suspend fun export(
        source: Uri, output: File, bitrate: Int, codec: Codec, constantBitrate: Boolean, location: String?, progress: (Float) -> Unit,
    ): ExportResult = withContext(Dispatchers.Main) {
        coroutineScope {
            val settings = VideoEncoderSettings.Builder().setBitrate(bitrate)
                .apply { if (constantBitrate) setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) }.build()
            val place = location?.let(::parseLocation)
            val muxer = InAppMp4Muxer.Factory { entries ->
                if (place != null && entries.none { it is Mp4LocationData }) entries.add(Mp4LocationData(place.first, place.second))
            }
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(codec.mime)
                .setEncoderFactory(
                    DefaultEncoderFactory.Builder(context).setRequestedVideoEncoderSettings(settings).build(),
                )
                .setMuxerFactory(muxer)
                .build()
            val ticker = launch {
                val holder = ProgressHolder()
                while (true) {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100f)
                    delay(250)
                }
            }
            try {
                suspendCancellableCoroutine { done ->
                    transformer.addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) = done.resume(exportResult)
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) =
                            done.resumeWithException(exportException)
                    })
                    done.invokeOnCancellation { transformer.cancel() }
                    transformer.start(EditedMediaItem.Builder(MediaItem.fromUri(source)).build(), output.path)
                }
            } finally {
                ticker.cancel()
            }
        }
    }

    private fun info(uri: Uri): Info {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            fun int(key: Int) = r.extractMetadata(key)?.toDoubleOrNull()?.toLong()
            val duration = int(MediaMetadataRetriever.METADATA_KEY_DURATION) ?: 0
            val frames = int(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT) ?: 0
            val width = int(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
            val height = int(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
            if (width == 0 || height == 0 || duration == 0L) throw SkipException("vidéo illisible")
            return Info(
                width, height, int(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0, duration,
                int(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toInt() ?: 0,
                if (frames > 0) frames * 1000.0 / duration else 30.0,
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE),
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION),
                transfer(uri),
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
            )
        } finally {
            r.release()
        }
    }

    /** « HDR » ou « SDR ». */
    private fun transfer(uri: Uri): String {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") != true) continue
                val t = if (f.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) f.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
                return if (t == MediaFormat.COLOR_TRANSFER_HLG || t == MediaFormat.COLOR_TRANSFER_ST2084) "HDR" else "SDR"
            }
            return "SDR"
        } finally {
            extractor.release()
        }
    }

    private fun compare(a: Info, b: Info): List<Check> {
        val pa = a.location?.let(::parseLocation)
        val pb = b.location?.let(::parseLocation)
        // Une vidéo sans date porte celle de 1904, le zéro du format MP4.
        val date = a.date?.takeUnless { it.startsWith("1904") }
        return listOf(
            Check("Date", date?.let { it == b.date }, date.orEmpty()),
            Check("Lieu", pa?.let { pb != null && abs(it.first - pb.first) < 0.001 && abs(it.second - pb.second) < 0.001 }, a.location.orEmpty()),
            Check("Orientation et taille", display(a) == display(b), "${a.width}×${a.height}"),
            Check("Images par seconde", abs(a.fps - b.fps) < 1, "%.0f".format(a.fps)),
            Check("Durée", abs(a.durationMs - b.durationMs) < 200, "${a.durationMs / 1000} s"),
            Check("Son", if (a.hasAudio) b.hasAudio else null),
            Check("Couleurs ${a.transfer}", a.transfer == b.transfer),
        )
    }

    /** Taille telle qu'on la voit : une vidéo verticale peut être stockée couchée avec une rotation. */
    private fun display(i: Info) = if (i.rotation % 180 == 0) i.width to i.height else i.height to i.width

    private fun parseLocation(s: String): Pair<Float, Float>? =
        Regex("([+-]\\d+(?:\\.\\d+)?)([+-]\\d+(?:\\.\\d+)?)").find(s)?.let { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }

    /** Compares the center of a few frames at full resolution. The worst one counts. */
    private fun quality(a: Uri, b: Uri, durationMs: Long): Double {
        // One video at a time: two open 4K decoders compete for the same hardware.
        val before = frames(a, durationMs)
        val after = frames(b, durationMs)
        val common = before.keys.intersect(after.keys)
        check(common.isNotEmpty()) { "aucune image commune lisible (${before.size} et ${after.size} sur ${SAMPLES.size})" }
        return common.minOf { at ->
            val fa = before.getValue(at)
            val fb = after.getValue(at)
            check(fa.size == fb.size) { "tailles différentes" }
            Quality.perceived(listOf(fa), listOf(fb), sqrt(fa.size.toDouble()).toInt())
        }
    }

    /** Center of the readable frames, by position. Android sometimes fails to decode one: the others are enough. */
    private fun frames(uri: Uri, durationMs: Long): Map<Double, IntArray> {
        val found = HashMap<Double, IntArray>()
        for (at in SAMPLES) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                val frame = r.getFrameAtTime((durationMs * 1000 * at).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
                if (frame == null) Log.w("Essai", "No frame at $at") else {
                    found[at] = center(frame, minOf(768, frame.width, frame.height) / 2 * 2)
                }
            } finally {
                r.release()
            }
        }
        return found
    }

    private fun center(frame: Bitmap, size: Int): IntArray {
        val px = IntArray(size * size)
        frame.getPixels(px, 0, size, (frame.width - size) / 2, (frame.height - size) / 2, size, size)
        frame.recycle()
        return Quality.luma(px)
    }

    companion object {
        private val SAMPLES = listOf(0.1, 0.3, 0.5, 0.7, 0.9)

        /** Seul un encodeur matériel est assez rapide pour être utile. */
        fun hasHardwareEncoder(codec: Codec) = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.isHardwareAccelerated && info.supportedTypes.any { it.equals(codec.mime, true) }
        }
    }
}
