package fr.bajou.core.compress

/**
 * How close to the original a file stays. [fidelity] is the lowest accepted `Quality.perceived` score of a photo,
 * [bitrate] multiplies the reference bitrate of a video.
 *
 * Optimal was measured on a Pixel 9: no visible difference at 100 %. Light adds a little grain in dark areas.
 */
enum class QualityLevel(val fidelity: Double, val bitrate: Double) {
    Low(0.970, 0.35), Light(0.984, 0.6), Optimal(0.990, 1.0), Max(0.9965, 1.5)
}

/** The one thing the person fixes. Everything else follows from it. */
sealed interface PhotoGoal {
    data class Quality(val level: QualityLevel) : PhotoGoal
    data class Weight(val bytes: Long) : PhotoGoal

    /** The raw JPEG setting, from 0 to 100, the same for every photo. */
    data class Jpeg(val value: Int) : PhotoGoal
}

sealed interface VideoGoal {
    data class Quality(val level: QualityLevel) : VideoGoal
    data class Weight(val bytes: Long) : VideoGoal

    /** In bits per second, picture only. */
    data class Bitrate(val bitsPerSecond: Int) : VideoGoal
}

/** [None] also removes the motion video, which carries its own date. */
enum class Metadata { Keep, NoPlace, None }

enum class Sound { Intact, Lighter, Removed }

/** [bitrate]: share of the HEVC bitrate needed for the same quality. AV1 was measured, H.264 is a usual value. */
enum class VideoCodec(val mime: String, val bitrate: Double) {
    Av1("video/av01", 0.75), Hevc("video/hevc", 1.0), H264("video/avc", 1.5)
}

/** Null limits keep the size of the original. A limit never enlarges anything. */
data class PhotoSettings(
    val goal: PhotoGoal = PhotoGoal.Quality(QualityLevel.Optimal),
    val maxMegapixels: Int? = null,
    val keepHdr: Boolean = true,
    val keepMotion: Boolean = true,
    val metadata: Metadata = Metadata.Keep,
)

data class VideoSettings(
    val goal: VideoGoal = VideoGoal.Quality(QualityLevel.Optimal),
    /** 1080 for "1080p", whatever the orientation. */
    val maxShortSide: Int? = null,
    val maxFps: Int? = null,
    /** A phone without a hardware AV1 encoder uses HEVC instead: software would take hours. */
    val codec: VideoCodec = VideoCodec.Av1,
    val sound: Sound = Sound.Intact,
)

data class CompressionSettings(val photo: PhotoSettings = PhotoSettings(), val video: VideoSettings = VideoSettings()) {
    companion object {
        val Optimal = CompressionSettings()
        val Light = CompressionSettings(
            PhotoSettings(PhotoGoal.Quality(QualityLevel.Light)), VideoSettings(VideoGoal.Quality(QualityLevel.Light)),
        )
    }
}

/** Why a file was left as it was. */
enum class SkipReason {
    AlreadyLight, UnsupportedFormat, Unreadable,

    /** The copy would have lost something the settings ask to keep. */
    WouldLose,

    /** The wanted weight cannot be reached at this picture size. */
    WeightTooLow,

    /** Android does not let other apps write in this folder, such as WhatsApp's. */
    ProtectedFolder,
    NotEnoughSpace,

    /** Without this permission Android hides the place, and the copy would lose it. */
    NoPlaceAccess, Failed,
}

class SkippedException(val reason: SkipReason, detail: String) : Exception(detail)
