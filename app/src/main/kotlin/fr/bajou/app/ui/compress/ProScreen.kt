package fr.bajou.app.ui.compress

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.bajou.app.R
import fr.bajou.app.ui.Glass
import fr.bajou.app.ui.MainButton
import fr.bajou.app.ui.Motion
import fr.bajou.app.ui.Palette
import fr.bajou.app.ui.ProgressBar
import fr.bajou.app.ui.formatRoundSize
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.springy
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.ExpectedLoss
import fr.bajou.core.compress.Metadata
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.QualityLevel
import fr.bajou.core.compress.Sound
import fr.bajou.core.compress.VideoCodec
import fr.bajou.core.compress.VideoGoal
import fr.bajou.core.compress.VideoSettings
import fr.bajou.core.compress.estimate
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import java.time.Duration
import java.time.Instant
import kotlin.math.min
import kotlin.math.roundToInt

private const val MB = 1_000_000L

// Shown while the phone has no file of that kind: a Pixel 9 photo, and 30 seconds in 4K.
private val anyPhoto = MediaItem(0, "", MediaKind.Photo, 4_600_000, Instant.EPOCH, Instant.EPOCH, "", 4080, 3072)
private val anyVideo = MediaItem(0, "", MediaKind.Video, 248 * MB, Instant.EPOCH, Instant.EPOCH, "", 3840, 2160, Duration.ofSeconds(30))

/** Every setting. One goal is fixed at a time, so that two of them can never contradict each other. */
@Composable
fun ProScreen(
    settings: CompressionSettings, samples: Samples, hasAv1: Boolean, onChange: (CompressionSettings) -> Unit, onBack: () -> Unit,
    onSee: (MediaKind) -> Unit, onSave: (String) -> Unit, only: MediaKind? = null, startWith: MediaKind = only ?: MediaKind.Photo,
) {
    var kind by rememberSaveable { mutableStateOf(startWith) }
    var naming by rememberSaveable { mutableStateOf(false) }
    EveningScreen(
        stringResource(R.string.pro_mode), onBack,
        actions = {
            if (only == null) Row(Modifier.pane(corner = 24.dp).padding(4.dp).selectableGroup()) {
                for ((value, label) in listOf(MediaKind.Photo to R.string.preset_photos, MediaKind.Video to R.string.preset_videos)) {
                    Choice(stringResource(label), value == kind, Modifier, CircleShape) { kind = value }
                }
            }
        },
        bottom = {
            if (naming) Naming(onCancel = { naming = false }) { naming = false; onSave(it) }
            else Outcome(settings, if (kind == MediaKind.Photo) samples.photo ?: anyPhoto else samples.video ?: anyVideo, { onSee(kind) }) { naming = true }
        },
    ) {
        Column(Modifier.pane().padding(10.dp, 4.dp, 10.dp, 12.dp)) {
            if (kind == MediaKind.Photo) Photos(settings.photo, samples.photo ?: anyPhoto) { onChange(settings.copy(photo = it)) }
            else Videos(settings.video, samples.video ?: anyVideo, hasAv1) { onChange(settings.copy(video = it)) }
        }
    }
}

@Composable
private fun levels() = QualityLevel.entries.map { it to stringResource(it.label) }

@Composable
private fun Photos(photo: PhotoSettings, sample: MediaItem, onChange: (PhotoSettings) -> Unit) {
    val goal = photo.goal
    val hint = if (goal is PhotoGoal.Jpeg) R.string.pro_jpeg_hint else R.string.pro_fix_hint
    val goals = listOf(PhotoGoal.Quality(QualityLevel.Optimal) to R.string.pro_quality, PhotoGoal.Weight(MB) to R.string.pro_weight, PhotoGoal.Jpeg(85) to R.string.pro_jpeg)
    Segments(
        stringResource(R.string.pro_fix), goals.map { (value, label) -> value to stringResource(label) }, goals.first { it.first::class == goal::class }.first,
        stringResource(hint),
    ) { if (it::class != goal::class) onChange(photo.copy(goal = it)) }
    val jpeg = stringResource(R.string.pro_jpeg)
    when (goal) {
        is PhotoGoal.Quality -> Segments(stringResource(R.string.pro_quality), levels(), goal.level, showLabel = false) { onChange(photo.copy(goal = PhotoGoal.Quality(it))) }
        is PhotoGoal.Weight -> Segments(
            stringResource(R.string.pro_weight), listOf(MB / 2, MB, 2 * MB, 3 * MB).map { it to formatRoundSize(it) }, goal.bytes, showLabel = false,
        ) { onChange(photo.copy(goal = PhotoGoal.Weight(it))) }
        is PhotoGoal.Jpeg -> Segments(jpeg, listOf(60, 75, 85, 95).map { it to "$it" }, goal.value, showLabel = false) { onChange(photo.copy(goal = PhotoGoal.Jpeg(it))) }
    }
    val pixels = (sample.width.toLong() * sample.height / 1e6).toInt()
    Segments(
        stringResource(R.string.pro_size), listOf(null to stringResource(R.string.pro_unchanged)) + listOf(12, 8, 4, 2).map { it to "$it" }, photo.maxMegapixels,
        stringResource(R.string.pro_original, stringResource(R.string.pro_megapixels, pixels)),
    ) { onChange(photo.copy(maxMegapixels = it)) }
    val keepOrNot = listOf(true to stringResource(R.string.keep), false to stringResource(R.string.pro_remove))
    Segments(stringResource(R.string.pro_hdr), keepOrNot, photo.keepHdr, stringResource(R.string.pro_hdr_hint)) { onChange(photo.copy(keepHdr = it)) }
    Segments(stringResource(R.string.pro_motion), keepOrNot, photo.keepMotion && photo.metadata != Metadata.None, stringResource(R.string.pro_motion_hint)) {
        // The motion video carries its own date: keeping it means keeping dates.
        onChange(photo.copy(keepMotion = it, metadata = if (it && photo.metadata == Metadata.None) Metadata.NoPlace else photo.metadata))
    }
    Segments(
        stringResource(R.string.pro_date_place),
        listOf(
            Metadata.Keep to stringResource(R.string.keep), Metadata.NoPlace to stringResource(R.string.pro_without_place),
            Metadata.None to stringResource(R.string.pro_without_all),
        ),
        photo.metadata,
    ) { onChange(photo.copy(metadata = it)) }
}

@Composable
private fun Videos(video: VideoSettings, sample: MediaItem, hasAv1: Boolean, onChange: (VideoSettings) -> Unit) {
    val goal = video.goal
    val goals = listOf(
        VideoGoal.Quality(QualityLevel.Optimal) to R.string.pro_quality, VideoGoal.Weight(25 * MB) to R.string.pro_weight, VideoGoal.Bitrate(12_000_000) to R.string.pro_bitrate,
    )
    Segments(
        stringResource(R.string.pro_fix), goals.map { (value, label) -> value to stringResource(label) }, goals.first { it.first::class == goal::class }.first,
        stringResource(R.string.pro_fix_hint),
    ) { if (it::class != goal::class) onChange(video.copy(goal = it)) }
    when (goal) {
        is VideoGoal.Quality -> Segments(stringResource(R.string.pro_quality), levels(), goal.level, showLabel = false) { onChange(video.copy(goal = VideoGoal.Quality(it))) }
        is VideoGoal.Weight -> Segments(
            stringResource(R.string.pro_weight), listOf(16, 25, 50, 100).map { it * MB to formatSize(it * MB) }, goal.bytes, showLabel = false,
        ) { onChange(video.copy(goal = VideoGoal.Weight(it))) }
        is VideoGoal.Bitrate -> Segments(
            stringResource(R.string.pro_bitrate), listOf(6, 12, 20, 40).map { it * 1_000_000 to stringResource(R.string.pro_mbits, it) }, goal.bitsPerSecond, showLabel = false,
        ) { onChange(video.copy(goal = VideoGoal.Bitrate(it))) }
    }
    val short = min(sample.width, sample.height)
    Segments(
        stringResource(R.string.pro_resolution),
        listOf(null to stringResource(R.string.pro_unchanged)) + listOf(1440, 1080, 720).map { it to stringResource(R.string.pro_short_side, it) },
        video.maxShortSide, stringResource(R.string.pro_original, if (short == 2160) "4K" else stringResource(R.string.pro_short_side, short)),
    ) { onChange(video.copy(maxShortSide = it)) }
    Segments(
        stringResource(R.string.pro_fps), listOf(null to stringResource(R.string.pro_unchanged_plural), 60 to "60", 30 to "30", 24 to "24"), video.maxFps,
    ) { onChange(video.copy(maxFps = it)) }
    val codecs = if (hasAv1) VideoCodec.entries else VideoCodec.entries - VideoCodec.Av1
    val codec = if (hasAv1 || video.codec != VideoCodec.Av1) video.codec else VideoCodec.Hevc
    val format = when (codec) {
        VideoCodec.Av1 -> R.string.pro_format_av1
        VideoCodec.Hevc -> R.string.pro_format_hevc
        VideoCodec.H264 -> R.string.pro_format_h264
    }
    Segments(stringResource(R.string.pro_format), codecs.map { it to codecName(it, hasAv1) }, codec, stringResource(format)) { onChange(video.copy(codec = it)) }
    Segments(
        stringResource(R.string.pro_sound),
        listOf(Sound.Intact to stringResource(R.string.sound_intact), Sound.Lighter to stringResource(R.string.sound_lighter), Sound.Removed to stringResource(R.string.sound_removed)),
        video.sound,
    ) { onChange(video.copy(sound = it)) }
}

/** A row of choices, one of which is always taken. */
@Composable
internal fun <T> Segments(label: String, choices: List<Pair<T, String>>, chosen: T, hint: String? = null, showLabel: Boolean = true, onChoose: (T) -> Unit) = Column {
    if (showLabel) Row(Modifier.fillMaxWidth().padding(6.dp, 12.dp, 6.dp, 6.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        if (hint != null) Text(hint, Modifier.weight(1f), Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
    } else Box(Modifier.height(6.dp))
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Max).background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(18.dp)).padding(4.dp).selectableGroup(),
        Arrangement.spacedBy(4.dp),
    ) {
        for ((value, name) in choices) {
            val description = stringResource(R.string.pro_choice, label, name)
            // A long word gets more room than "8".
            val weight = name.length.coerceIn(5, 11).toFloat()
            Choice(name, value == chosen, Modifier.weight(weight).fillMaxHeight().semantics { contentDescription = description }) { onChoose(value) }
        }
    }
}

@Composable
private fun Choice(name: String, chosen: Boolean, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(14.dp), onChoose: () -> Unit) {
    val fill by animateColorAsState(if (chosen) Palette.Lamp else Palette.Lamp.copy(alpha = 0f), Motion.out(180), label = "fill")
    Box(
        modifier.springy().clip(shape).background(fill).selectable(chosen, role = Role.RadioButton, onClick = onChoose)
            .heightIn(min = 48.dp).padding(horizontal = if (shape == CircleShape) 14.dp else 2.dp),
        Alignment.Center,
    ) { Text(name, color = if (chosen) Palette.Ink else Color.White, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center) }
}

/** What the setting gives on an ordinary file of the phone. */
@Composable
private fun Outcome(settings: CompressionSettings, sample: MediaItem, onSee: () -> Unit, onSave: () -> Unit) = Column(Modifier.pane().padding(12.dp)) {
    val guess = estimate(sample, settings)
    val video = sample.kind == MediaKind.Video
    val alert = when (guess.loss) {
        ExpectedLoss.None, ExpectedLoss.Slight -> Palette.Lamp
        ExpectedLoss.Visible -> Color(0xFFFFB08A)
        ExpectedLoss.Strong -> Color(0xFFFF8F80)
    }
    Row(Modifier.padding(horizontal = 6.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        Text(stringResource(R.string.pro_estimate, formatSize(guess.bytes)), style = MaterialTheme.typography.headlineSmall)
        val before = formatSize(sample.sizeBytes)
        Text(
            if (video) stringResource(R.string.pro_estimate_video, (sample.duration.toMillis() / 1000.0).roundToInt(), before) else stringResource(R.string.pro_estimate_photo, before),
            Modifier.padding(bottom = 3.dp), Glass.Evening.softText, style = MaterialTheme.typography.bodyMedium,
        )
    }
    ProgressBar(guess.bytes.toFloat() / sample.sizeBytes, Glass.Evening, Modifier.fillMaxWidth().padding(6.dp, 8.dp))
    Row(Modifier.padding(6.dp, 0.dp, 6.dp, 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_eye), null, Modifier.size(20.dp), alert)
        Text(
            stringResource(
                when (guess.loss) {
                    ExpectedLoss.None -> R.string.loss_none
                    ExpectedLoss.Slight -> R.string.loss_slight
                    ExpectedLoss.Visible -> R.string.loss_visible
                    ExpectedLoss.Strong -> if (video) R.string.loss_strong_video else R.string.loss_strong_photo
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        Surface(onSee, Modifier.springy().fillMaxHeight().widthIn(min = 112.dp), color = Glass.Evening.tile, contentColor = Color.White, shape = CircleShape) {
            Box(Modifier.padding(16.dp), Alignment.Center) { Text(stringResource(R.string.see), style = MaterialTheme.typography.labelLarge) }
        }
        MainButton(stringResource(R.string.save), Modifier.weight(1f), onClick = onSave)
    }
}

/** Takes the place of the estimate, above the keyboard, with the settings still in sight. */
@Composable
private fun Naming(onCancel: () -> Unit, onSave: (String) -> Unit) = Column(Modifier.pane().padding(16.dp, 16.dp, 16.dp, 12.dp), Arrangement.spacedBy(12.dp)) {
    var name by rememberSaveable { mutableStateOf("") }
    Text(stringResource(R.string.pro_name_title), style = MaterialTheme.typography.titleLarge)
    OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.pro_name_label)) }, singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PlainButton(stringResource(R.string.cancel), onClick = onCancel)
        MainButton(stringResource(R.string.save), Modifier.weight(1f), enabled = name.isNotBlank()) { onSave(name.trim()) }
    }
}
