package fr.bajou.core.compress

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Below this gain a file is left alone: a new encoding always costs a little quality. */
const val MIN_GAIN = 0.10

fun worthIt(before: Long, after: Long) = after <= before * (1 - MIN_GAIN)

/** Size of a photo once limited, or null when it already fits. A camera's "12 megapixels" can be 12.5. */
fun limitPhoto(width: Int, height: Int, maxMegapixels: Int?): Pair<Int, Int>? {
    val pixels = width.toLong() * height
    if (maxMegapixels == null || pixels <= maxMegapixels * 1_100_000L) return null
    val scale = sqrt(maxMegapixels * 1e6 / pixels)
    return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
}

/** Size of a video once limited. Encoders want even sides. */
fun limitVideo(width: Int, height: Int, maxShortSide: Int?): Pair<Int, Int> {
    val short = min(width, height)
    if (maxShortSide == null || short <= maxShortSide) return width to height
    fun side(value: Int) = (value.toDouble() * maxShortSide / short / 2).roundToInt() * 2
    return side(width) to side(height)
}

/** Reference bitrate, in HEVC at Optimal: 8 Mbit/s in 1080p30, 16 in 4K30, more at 60 frames per second. */
fun referenceBitrate(width: Int, height: Int, fps: Double): Double =
    8_000_000 * (width.toDouble() * height / (1920 * 1080)).pow(0.5) * (fps.coerceIn(24.0, 60.0) / 30).pow(0.5)

/** What sound weighs in the result, in bits per second. */
fun soundBitrate(sound: Sound, original: Int) = when (sound) {
    Sound.Intact -> original
    Sound.Lighter -> min(original, LIGHT_SOUND)
    Sound.Removed -> 0
}

const val LIGHT_SOUND = 96_000

/** Bitrate to ask from the encoder for a picture of this size. */
fun videoBitrate(goal: VideoGoal, codec: VideoCodec, width: Int, height: Int, fps: Double, seconds: Double, soundBitrate: Int): Int {
    val optimal = referenceBitrate(width, height, fps) * codec.bitrate
    return when (goal) {
        is VideoGoal.Quality -> optimal * goal.level.bitrate
        is VideoGoal.Bitrate -> goal.bitsPerSecond.toDouble()
        // The container itself takes a little room.
        is VideoGoal.Weight -> (goal.bytes * 8 * 0.97 / max(seconds, 0.1) - soundBitrate).also {
            if (it < optimal * 0.05) throw SkippedException(SkipReason.WeightTooLow, "${goal.bytes} bytes for $seconds s")
        }
    }.coerceAtMost(200e6).roundToInt()
}

/** What a person should expect to see, for the pro mode. */
enum class ExpectedLoss { None, Slight, Visible, Strong }

private fun lossAt(ratio: Double) = when {
    ratio >= 0.95 -> ExpectedLoss.None
    ratio >= 0.55 -> ExpectedLoss.Slight
    ratio >= 0.30 -> ExpectedLoss.Visible
    else -> ExpectedLoss.Strong
}

/** Rough weight of an Optimal JPEG written by the phone: 0.11 byte per pixel over 10 photos of two cameras and a Pixel 9. */
private const val BYTES_PER_PIXEL = 0.11

/** Pixel phones mark motion photos in the name. Their hidden video weighs 2 to 3 MB. */
private const val MOTION_BYTES = 2_500_000L
private val MediaItem.motionBytes get() = if (".MP." in name) MOTION_BYTES else 0L

private fun levelWeight(level: QualityLevel) = when (level) {
    QualityLevel.Low -> 0.5
    QualityLevel.Light -> 0.75
    QualityLevel.Optimal -> 1.0
    QualityLevel.Max -> 1.7
}

private fun jpegWeight(value: Int) = when {
    value >= 80 -> 1.0 + (value - 80) / 15.0
    else -> 0.3 + 0.7 * value / 80
}

data class Estimate(val bytes: Long, val loss: ExpectedLoss)

/** What [item] should weigh after compression. Only the index is read, so this is a guess, shown as such. */
fun estimate(item: MediaItem, settings: CompressionSettings): Estimate {
    val guess = if (item.kind == MediaKind.Photo) estimatePhoto(item, settings.photo) else estimateVideo(item, settings.video)
    return if (worthIt(item.sizeBytes, guess.bytes)) guess else Estimate(item.sizeBytes, ExpectedLoss.None)
}

/** What is left of a PNG. Large ones, with photos in them, gain more than plain text. Measured on 41 screenshots. */
private fun pngWeight(level: QualityLevel) = when (level) {
    QualityLevel.Low -> 0.45
    QualityLevel.Light -> 0.55
    QualityLevel.Optimal -> 0.65
    QualityLevel.Max -> 0.85
}

/** What is left of a HEIC photo, already lighter than a JPEG. At Optimal, 7 photos of 5 cameras kept 0.59 to 0.80 of theirs. */
private fun heicWeight(level: QualityLevel) = when (level) {
    QualityLevel.Low -> 0.4
    QualityLevel.Light -> 0.5
    QualityLevel.Optimal -> 0.7
    QualityLevel.Max -> 1.0
}

/** For formats that keep their size in pixels: smaller screenshots would be hard to read, and HEIC photos are cut in fixed tiles. */
private fun estimateSameSize(item: MediaItem, settings: PhotoSettings, weight: (QualityLevel) -> Double): Estimate {
    val goal = settings.goal
    if (goal is PhotoGoal.Weight) return Estimate(min(goal.bytes, item.sizeBytes), lossAt(goal.bytes / (item.sizeBytes * weight(QualityLevel.Optimal))))
    val level = (goal as? PhotoGoal.Quality)?.level ?: QualityLevel.Optimal
    return Estimate((item.sizeBytes * weight(level)).toLong(), lossAt(levelWeight(level)))
}

private fun estimatePhoto(item: MediaItem, settings: PhotoSettings): Estimate {
    if (item.extension == "png") return estimateSameSize(item, settings, ::pngWeight)
    if (item.extension == "heic") return estimateSameSize(item, settings, ::heicWeight)
    val (width, height) = limitPhoto(item.width, item.height, settings.maxMegapixels) ?: (item.width to item.height)
    val optimal = width.toDouble() * height * BYTES_PER_PIXEL * settings.effort.weight
    val motion = if (settings.keepMotion && settings.metadata != Metadata.None) item.motionBytes else 0
    val image = when (val goal = settings.goal) {
        is PhotoGoal.Quality -> optimal * levelWeight(goal.level)
        is PhotoGoal.Jpeg -> optimal * jpegWeight(goal.value)
        is PhotoGoal.Weight -> max(0.0, min((goal.bytes - motion).toDouble(), item.sizeBytes.toDouble()))
    }
    return Estimate(image.toLong() + motion, lossAt(image / max(optimal, 1.0)))
}

private fun estimateVideo(item: MediaItem, settings: VideoSettings): Estimate {
    val (width, height) = limitVideo(item.width, item.height, settings.maxShortSide)
    val seconds = item.duration.toMillis() / 1000.0
    // The index does not give the frame rate: 30 is by far the most common.
    val fps = min(30, settings.maxFps ?: 30).toDouble()
    val sound = soundBitrate(settings.sound, 192_000)
    val optimal = referenceBitrate(width, height, fps) * settings.codec.bitrate
    val bitrate = try {
        videoBitrate(settings.goal, settings.codec, width, height, fps, seconds, sound).toDouble()
    } catch (_: SkippedException) {
        return Estimate(item.sizeBytes, ExpectedLoss.Strong)
    }
    return Estimate(((bitrate + sound) * seconds / 8).toLong(), lossAt(bitrate / max(optimal, 1.0)))
}
