package fr.bajou.app.ui.compress

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import fr.bajou.app.R
import fr.bajou.app.ui.formatSize
import fr.bajou.core.compress.Metadata
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.Preset
import fr.bajou.core.compress.QualityLevel
import fr.bajou.core.compress.Sound
import fr.bajou.core.compress.VideoCodec
import fr.bajou.core.compress.VideoGoal

@Composable
fun presetName(preset: Preset) = preset.name ?: stringResource(if (preset.id == Preset.Light.id) R.string.preset_light else R.string.preset_optimal)

internal val QualityLevel.label get() = when (this) {
    QualityLevel.Low -> R.string.quality_low
    QualityLevel.Light -> R.string.quality_light
    QualityLevel.Optimal -> R.string.quality_optimal
    QualityLevel.Max -> R.string.quality_max
}

internal fun codecName(codec: VideoCodec, hasAv1: Boolean) = when (codec) {
    VideoCodec.Av1 -> if (hasAv1) "AV1" else "HEVC"
    VideoCodec.Hevc -> "HEVC"
    VideoCodec.H264 -> "H.264"
}

private fun sentence(parts: List<String>) = parts.joinToString(", ").replaceFirstChar { it.uppercase() }

@Composable
private fun quality(level: QualityLevel) = stringResource(R.string.detail_quality, stringResource(level.label).lowercase())

@Composable
fun photoDetail(preset: Preset): String {
    if (preset.id == Preset.Optimal.id) return stringResource(R.string.preset_photo_optimal)
    if (preset.id == Preset.Light.id) return stringResource(R.string.preset_photo_light)
    val photo = preset.settings.photo
    val goal = when (val goal = photo.goal) {
        is PhotoGoal.Quality -> quality(goal.level)
        is PhotoGoal.Weight -> stringResource(R.string.detail_weight, formatSize(goal.bytes))
        is PhotoGoal.Jpeg -> stringResource(R.string.detail_jpeg, goal.value)
    }
    val size = photo.maxMegapixels?.let { stringResource(R.string.pro_megapixels, it) }
    return sentence(listOfNotNull(goal, size))
}

@Composable
fun videoDetail(preset: Preset, hasAv1: Boolean): String {
    val video = preset.settings.video
    val codec = codecName(video.codec, hasAv1)
    if (preset.id == Preset.Optimal.id) return stringResource(R.string.preset_video_optimal, codec)
    if (preset.id == Preset.Light.id) return stringResource(R.string.preset_video_light, codec)
    val goal = when (val goal = video.goal) {
        is VideoGoal.Quality -> quality(goal.level)
        is VideoGoal.Weight -> stringResource(R.string.detail_weight, formatSize(goal.bytes))
        is VideoGoal.Bitrate -> stringResource(R.string.pro_mbits, goal.bitsPerSecond / 1_000_000)
    }
    val sound = when (video.sound) {
        Sound.Intact -> null
        Sound.Lighter -> stringResource(R.string.detail_sound_lighter)
        Sound.Removed -> stringResource(R.string.detail_sound_removed)
    }
    return sentence(
        listOfNotNull(
            codec, goal, video.maxShortSide?.let { stringResource(R.string.pro_short_side, it) }, video.maxFps?.let { stringResource(R.string.detail_fps, it) }, sound,
        ),
    )
}

@Composable
fun keptDetail(photo: PhotoSettings): String {
    val kept = listOfNotNull(
        stringResource(R.string.detail_date).takeIf { photo.metadata != Metadata.None },
        stringResource(R.string.detail_place).takeIf { photo.metadata == Metadata.Keep },
        stringResource(R.string.detail_hdr).takeIf { photo.keepHdr },
        stringResource(R.string.detail_motion).takeIf { photo.keepMotion && photo.metadata != Metadata.None },
    )
    return sentence(kept.ifEmpty { listOf(stringResource(R.string.detail_nothing)) })
}
