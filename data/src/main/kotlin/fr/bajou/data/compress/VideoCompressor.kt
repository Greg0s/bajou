package fr.bajou.data.compress

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.MdtaMetadataEntry
import androidx.media3.container.Mp4LocationData
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import fr.bajou.core.Quality
import fr.bajou.core.compress.Compressed
import fr.bajou.core.compress.LIGHT_SOUND
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.compress.Sound
import fr.bajou.core.compress.VideoCodec
import fr.bajou.core.compress.VideoGoal
import fr.bajou.core.compress.VideoSettings
import fr.bajou.core.compress.limitVideo
import fr.bajou.core.compress.soundBitrate
import fr.bajou.core.compress.videoBitrate
import fr.bajou.core.compress.worthIt
import fr.bajou.core.details.DetailsFile
import fr.bajou.core.details.ExtraTracks
import fr.bajou.core.details.VideoContents
import fr.bajou.core.details.VideoLabel
import fr.bajou.core.media.MediaKind
import fr.bajou.data.DeviceFile
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Encodes a video again with the phone's encoder. */
@OptIn(UnstableApi::class)
internal class VideoCompressor(private val context: Context) {

    /** [width] and [height] are as seen: an upright video may be stored lying down with a rotation. */
    private class Info(
        val width: Int, val height: Int, val durationMs: Long, val fps: Double, val date: String?,
        val place: Pair<Float, Float>?, val hdr: Boolean, val soundBitrate: Int?,
        val contents: VideoContents,
        /** Weight of the tracks that are neither picture nor sound. */
        val extraBytes: Long,
    )

    /** What the encoder is asked for. */
    private class Request(val bitrate: Int, val codec: VideoCodec, val shortSide: Int?, val maxFps: Int?, val sound: Sound, val place: Pair<Float, Float>?, val labels: List<VideoLabel>)

    /** [width] and [height] are the ones to find in the result. */
    private class Plan(val request: Request, val width: Int, val height: Int)

    private fun plan(before: Info, bytes: Long, settings: VideoSettings): Plan {
        val codec = settings.codec.takeIf { it != VideoCodec.Av1 || hasHardwareEncoder(it) } ?: VideoCodec.Hevc
        if (before.hdr && codec == VideoCodec.H264) skip(SkipReason.WouldLose, "H.264 has no HDR")
        // An iPhone can add a depth map to change the focus later, or a second sound in relief. Only one track of each kind is written.
        if (before.contents.pictureTracks > 1) skip(SkipReason.WouldLose, "${before.contents.pictureTracks} picture tracks")
        if (before.contents.soundTracks > 1 && settings.sound != Sound.Removed) skip(SkipReason.WouldLose, "${before.contents.soundTracks} sound tracks")
        val goal = settings.goal
        if (goal is VideoGoal.Weight && bytes <= goal.bytes) skip(SkipReason.AlreadyLight, "$bytes bytes")

        val (width, height) = limitVideo(before.width, before.height, settings.maxShortSide)
        val maxFps = settings.maxFps?.takeIf { before.fps > it + 1 }
        val seconds = before.durationMs / 1000.0
        // Sound that is light already would only lose quality.
        val sound = if (settings.sound == Sound.Lighter && (before.soundBitrate ?: 0) < LIGHT_SOUND * 1.25) Sound.Intact else settings.sound
        val soundRate = before.soundBitrate?.let { soundBitrate(sound, it) } ?: 0
        val bitrate = videoBitrate(goal, codec, width, height, maxFps?.toDouble() ?: before.fps, seconds, soundRate)
        if (bytes * 0.8 < (bitrate.toDouble() + soundRate) * seconds / 8) skip(SkipReason.AlreadyLight, "$bytes bytes, $bitrate bit/s wanted")
        return Plan(Request(bitrate, codec, settings.maxShortSide?.takeIf { width != before.width }, maxFps, sound, before.place, before.contents.kept()), width, height)
    }

    /** Encodes two seconds from the middle, and returns the same frame before and after, with the weight the whole video would have. */
    suspend fun preview(source: Uri, bytes: Long, settings: VideoSettings, target: File): Preview {
        val before = withContext(Dispatchers.IO) { info(source) }
        val plan = plan(before, bytes, settings)
        val start = (before.durationMs / 2 - PREVIEW_MS / 2).coerceAtLeast(0)
        val length = minOf(PREVIEW_MS, before.durationMs - start)
        export(source, target, plan.request, from = start, to = start + length) {}
        return withContext(Dispatchers.IO) {
            val a = frame(source, start + length / 2)
            val b = frame(Uri.fromFile(target), length / 2)
            if (a == null || b == null) skip(SkipReason.Unreadable, "no readable frame")
            val whole = target.length() * before.durationMs / length
            if (!worthIt(bytes, whole)) skip(SkipReason.AlreadyLight, "$bytes to about $whole bytes")
            Preview(a, b, whole)
        }
    }

    private fun frame(uri: Uri, atMs: Long): Bitmap? = MediaMetadataRetriever().run {
        try {
            setDataSource(context, uri)
            getFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
        } finally {
            release()
        }
    }

    suspend fun compress(source: Uri, bytes: Long, settings: VideoSettings, target: File, progress: (Float) -> Unit): Compressed {
        val before = withContext(Dispatchers.IO) { info(source) }
        val plan = plan(before, bytes, settings)
        var request = plan.request
        val goal = settings.goal
        var export = export(source, target, request, progress = progress)
        if (goal is VideoGoal.Weight) {
            // Encoders overshoot, more so on short or busy scenes. Two sizes tell how this one reacts to the bitrate.
            var last = 0L to 0L
            repeat(3) {
                val size = target.length() + before.extraBytes
                if (size <= goal.bytes) return@repeat
                val slope = (size - last.second).toDouble() / (request.bitrate - last.first)
                val corrected = request.bitrate - (size - goal.bytes * 0.97) / slope.coerceAtLeast(before.durationMs / 80_000.0)
                last = request.bitrate.toLong() to size
                if (corrected < plan.request.bitrate * 0.1) skip(SkipReason.WeightTooLow, "$size bytes instead of ${goal.bytes}")
                request = Request(corrected.toInt(), request.codec, request.shortSide, request.maxFps, request.sound, request.place, request.labels)
                export = export(source, target, request, progress = progress)
            }
            if (target.length() + before.extraBytes > goal.bytes) skip(SkipReason.WeightTooLow, "${target.length()} bytes instead of ${goal.bytes}")
        }

        return withContext(Dispatchers.IO) {
            // Media3 leaves out what is neither picture nor sound, such as the movements of the phone.
            DeviceFile.open(context.contentResolver, source).use { original ->
                DeviceFile(ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_WRITE)).use { ExtraTracks.copy(original, it) }
                DeviceFile.open(context.contentResolver, Uri.fromFile(target)).use { if (!ExtraTracks.same(original, it)) skip(SkipReason.WouldLose, "extra tracks") }
            }
            val written = Uri.fromFile(target)
            val after = info(written)
            difference(before, after, plan.width, plan.height, request.maxFps, request.sound)?.let { skip(SkipReason.WouldLose, it) }
            if (!worthIt(bytes, target.length())) skip(SkipReason.AlreadyLight, "$bytes to ${target.length()} bytes")
            val alike = likeness(source, written, before.durationMs)
            if (alike < 0.5) skip(SkipReason.WouldLose, "picture, likeness $alike")
            Compressed(
                target, target.length(), after.width, after.height,
                "${request.codec.name}, ${request.bitrate / 1000} kbit/s asked, ${"%.1f".format(after.fps)} fps, likeness ${"%.3f".format(alike)}, ${export.videoEncoderName}",
            )
        }
    }

    private suspend fun export(
        source: Uri, output: File, request: Request, from: Long = 0, to: Long? = null, progress: (Float) -> Unit,
    ): ExportResult = withContext(Dispatchers.Main) {
        coroutineScope {
            val encoders = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(request.bitrate).build())
            val builder = Transformer.Builder(context).setVideoMimeType(request.codec.mime)
            // Without these settings, Media3 copies the sound as it is.
            if (request.sound == Sound.Lighter) {
                encoders.setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(LIGHT_SOUND).build())
                builder.setAudioMimeType(MimeTypes.AUDIO_AAC)
            }
            val muxer = InAppMp4Muxer.Factory { entries ->
                val place = request.place
                if (place != null && entries.none { it is Mp4LocationData }) entries.add(Mp4LocationData(place.first, place.second))
                val present = entries.filterIsInstance<MdtaMetadataEntry>().mapTo(HashSet()) { it.key }
                for (label in request.labels) if (label.name !in present) entries.add(MdtaMetadataEntry(label.name, label.value, label.type))
            }
            val transformer = builder.setEncoderFactory(encoders.build()).setMuxerFactory(muxer).build()
            val effects = buildList<Effect> {
                request.maxFps?.let { add(FrameDropEffect.createDefaultFrameDropEffect(it.toFloat())) }
                request.shortSide?.let { add(Presentation.createForShortSide(it)) }
            }
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(source).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).setEndPositionMs(to ?: C.TIME_END_OF_SOURCE).build(),
                ).build(),
            )
                .setRemoveAudio(request.sound == Sound.Removed)
                .setEffects(Effects(emptyList(), effects))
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
                    // Media3 only accepts calls from the thread that built it.
                    done.invokeOnCancellation { context.mainExecutor.execute { transformer.cancel() } }
                    transformer.start(item, output.path)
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
            fun number(key: Int) = r.extractMetadata(key)?.toDoubleOrNull()?.toLong() ?: 0
            val duration = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val frames = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
            val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            if (width == 0 || height == 0 || duration == 0L) skip(SkipReason.Unreadable, "no video track")
            val upright = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 == 0L
            val tracks = tracks(uri)
            val (contents, details, extraBytes) = DeviceFile.open(context.contentResolver, uri).use {
                Triple(DetailsFile.contents(it), DetailsFile.read(it, MediaKind.Video), ExtraTracks.bytes(it))
            }
            return Info(
                if (upright) width else height, if (upright) height else width, duration,
                if (frames > 0) frames * 1000.0 / duration else 30.0,
                // A video without a date carries the one of 1904, the zero of the MP4 format.
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.takeUnless { it.startsWith("1904") },
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(::parsePlace)
                    // Android does not read the place where iPhones write it.
                    ?: details.place?.let { it.latitude.toFloat() to it.longitude.toFloat() },
                tracks.first, tracks.second, contents, extraBytes,
            )
        } finally {
            r.release()
        }
    }

    /** Whether the picture is HDR, and the bitrate of the sound, null without sound. */
    private fun tracks(uri: Uri): Pair<Boolean, Int?> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var hdr = false
            var sound: Int? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    val transfer = if (f.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) f.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
                    hdr = hdr || transfer == MediaFormat.COLOR_TRANSFER_HLG || transfer == MediaFormat.COLOR_TRANSFER_ST2084
                } else if (mime.startsWith("audio/")) {
                    sound = if (f.containsKey(MediaFormat.KEY_BIT_RATE)) f.getInteger(MediaFormat.KEY_BIT_RATE) else 192_000
                }
            }
            return hdr to sound
        } finally {
            extractor.release()
        }
    }

    /** First thing the result lost without being asked to, or null. */
    private fun difference(a: Info, b: Info, width: Int, height: Int, maxFps: Int?, sound: Sound): String? {
        // Media3 lowers the resolution without a word when the encoder cannot do it. A wanted limit is rounded.
        val slack = if (width == a.width) 0 else 2
        return when {
            abs(b.width - width) > slack || abs(b.height - height) > slack -> "size, ${b.width}x${b.height} instead of ${width}x$height"
            a.date != null && a.date != b.date -> "date"
            a.place != null && (b.place == null || abs(a.place.first - b.place.first) > 0.001 || abs(a.place.second - b.place.second) > 0.001) -> "place"
            abs(a.durationMs - b.durationMs) > 200 -> "duration, ${b.durationMs} instead of ${a.durationMs} ms"
            maxFps == null && abs(a.fps - b.fps) > 1 -> "frame rate, ${b.fps} instead of ${a.fps}"
            maxFps != null && b.fps !in maxFps * 0.7..maxFps + 1.0 -> "frame rate, ${b.fps} instead of $maxFps"
            (a.soundBitrate != null && sound != Sound.Removed) != (b.soundBitrate != null) -> "sound"
            a.hdr != b.hdr -> "HDR"
            a.contents.kept().any { label -> b.contents.labels.none { it.name == label.name && it.value.contentEquals(label.value) } } -> "camera details"
            else -> null
        }
    }

    /** Media3 writes texts and decimal numbers only. The others are technical, such as how an iPhone plays the video back. */
    private fun VideoContents.kept() = labels.filter { it.type == VideoLabel.TEXT || it.type == VideoLabel.DECIMAL }

    private fun parsePlace(s: String): Pair<Float, Float>? =
        Regex("([+-]\\d+(?:\\.\\d+)?)([+-]\\d+(?:\\.\\d+)?)").find(s)?.let { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }

    /**
     * Compares small versions of a few frames, to catch a broken result, green or black for example.
     * It says nothing about fine quality, and a dropped frame shifts the picture a little: the median counts.
     */
    private fun likeness(a: Uri, b: Uri, durationMs: Long): Double {
        // One video at a time: two open 4K decoders compete for the same hardware.
        val before = frames(a, durationMs)
        val after = frames(b, durationMs)
        val common = before.keys.intersect(after.keys)
        if (common.isEmpty()) skip(SkipReason.Unreadable, "no readable frame, ${before.size} before and ${after.size} after")
        return common.map { Quality.ssim(before.getValue(it), after.getValue(it), FRAME, FRAME) }.sorted()[common.size / 2]
    }

    /** Android sometimes fails to decode a frame: the others are enough. */
    private fun frames(uri: Uri, durationMs: Long): Map<Double, IntArray> = buildMap {
        for (at in SAMPLES) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                val frame = r.getFrameAtTime((durationMs * 1000 * at).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) ?: continue
                val small = Bitmap.createScaledBitmap(frame, FRAME, FRAME, true)
                put(at, Quality.luma(IntArray(FRAME * FRAME).also { small.getPixels(it, 0, FRAME, 0, 0, FRAME, FRAME) }))
                frame.recycle()
            } finally {
                r.release()
            }
        }
    }

    private fun skip(reason: SkipReason, detail: String): Nothing = throw SkippedException(reason, detail)

    private companion object {
        val SAMPLES = listOf(0.1, 0.3, 0.5, 0.7, 0.9)
        const val FRAME = 128
        const val PREVIEW_MS = 2_000L
    }
}

/** Only a hardware encoder is fast enough to be useful. */
fun hasHardwareEncoder(codec: VideoCodec) = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
    info.isEncoder && info.isHardwareAccelerated && info.supportedTypes.any { it.equals(codec.mime, true) }
}
