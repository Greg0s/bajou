package fr.bajou.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.TextureView
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import fr.bajou.app.R
import fr.bajou.core.media.MediaItem
import fr.bajou.data.uri
import java.time.Duration
import kotlinx.coroutines.delay

/** Off until the person asks: sorting often happens next to other people. Kept from one video to the next. */
private var soundOn by mutableStateOf(false)

/** One video played inside the app. Nothing is loaded before [start]. */
@Stable
private class VideoPlayback(private val context: Context, private val item: MediaItem, private val onFailure: () -> Unit) : Player.Listener {
    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    /** Until then, the still picture stays. */
    var drawn by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(0)
        private set
    val length get() = item.duration.toMillis().takeIf { it > 0 } ?: player?.duration?.takeIf { it > 0 } ?: 1

    fun start() {
        if (player != null) return
        player = ExoPlayer.Builder(context).build().also {
            it.addListener(this)
            it.setMediaItem(androidx.media3.common.MediaItem.fromUri(item.uri()))
            it.hear(soundOn)
            it.playWhenReady = true
            it.prepare()
        }
    }

    fun toggle() = player?.run {
        if (isPlaying) pause() else {
            if (playbackState == Player.STATE_ENDED) seekTo(0)
            play()
        }
    }

    fun seek(share: Float) {
        position = (share * length).toLong()
        player?.seekTo(position)
    }

    fun toggleSound() { soundOn = !soundOn; player?.hear(soundOn) }

    /** A silent video leaves the person's music alone. */
    private fun ExoPlayer.hear(on: Boolean) {
        volume = if (on) 1f else 0f
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), on)
    }

    fun follow() { player?.let { position = it.currentPosition } }
    fun pause() { player?.pause() }
    fun release() {
        player?.release()
        player = null
        playing = false
        drawn = false
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; follow() }
    override fun onRenderedFirstFrame() { drawn = true }
    override fun onPlayerError(error: PlaybackException) { release(); onFailure() }
}

/** Plays in place, over its still [picture]. If the app cannot read it, another one is asked to. [around] is drawn on top, and knows whether the video has started. */
@Composable
internal fun BoxScope.VideoPicture(item: MediaItem, picture: Bitmap?, modifier: Modifier, barPadding: PaddingValues, barInsets: Modifier = Modifier, around: @Composable BoxScope.(started: Boolean) -> Unit) {
    val context = LocalContext.current
    val noPlayer = stringResource(R.string.sort_no_player)
    val video = remember(item.key) { VideoPlayback(context.applicationContext, item) { openElsewhere(context, item, noPlayer) } }
    DisposableEffect(video) { onDispose(video::release) }
    LifecycleResumeEffect(video) { onPauseOrDispose { video.pause() } }
    if (video.playing) LaunchedEffect(video) { while (true) { video.follow(); delay(100) } }
    val player = video.player
    Box(modifier, Alignment.Center) {
        if (picture != null) Image(picture.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        if (player != null) AndroidView(
            { TextureView(it).also(player::setVideoTextureView) },
            // The still picture tells the real shape: the size in the index can be the one before rotation.
            Modifier.aspectRatio(if (picture == null) 1f else picture.width.toFloat() / picture.height).graphicsLayer { alpha = if (video.drawn) 1f else 0f },
        ) { it.keepScreenOn = video.playing }
    }
    if (player == null) FilledIconButton(
        video::start, Modifier.align(Alignment.Center).size(72.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = OverPhoto, contentColor = Color.White),
    ) { Icon(painterResource(R.drawable.ic_play), stringResource(R.string.sort_play), Modifier.size(32.dp)) }
    around(player != null)
    if (player != null) VideoBar(
        video.playing, video.position, video.length, soundOn, Modifier.align(Alignment.BottomCenter).then(barInsets).padding(barPadding), { video.toggle() }, video::seek, video::toggleSound,
    )
}

private fun openElsewhere(context: Context, item: MediaItem, noPlayer: String) = try {
    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(item.uri(), "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
} catch (_: ActivityNotFoundException) {
    Toast.makeText(context, noPlayer, Toast.LENGTH_LONG).show()
}

/** Pause, where the video is, and its sound. Times are in milliseconds. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoBar(
    playing: Boolean, position: Long, length: Long, sound: Boolean, modifier: Modifier = Modifier,
    onToggle: () -> Unit, onSeek: (Float) -> Unit, onSound: () -> Unit,
) = Row(modifier.fillMaxWidth().background(OverPhoto, CircleShape).padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    val share = (position.toFloat() / length).coerceIn(0f, 1f)
    val slider = remember { SliderState(share) }
    SideEffect { slider.value = share }
    val where = stringResource(R.string.video_position)
    IconButton(onToggle) { Icon(painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (playing) R.string.video_pause else R.string.sort_play), Modifier.size(24.dp), tint = Color.White) }
    Slider(
        slider, onSeek, Modifier.weight(1f).semantics { contentDescription = where },
        thumb = { Box(Modifier.size(14.dp).background(Color.White, CircleShape)) },
        track = { ProgressBar(it.value, Glass.Evening, Modifier.fillMaxWidth().height(4.dp)) },
    )
    Text(formatLength(Duration.ofMillis(position)), color = Color.White, style = MaterialTheme.typography.labelMedium)
    IconButton(onSound) { Icon(painterResource(if (sound) R.drawable.ic_sound else R.drawable.ic_muted), stringResource(if (sound) R.string.video_mute else R.string.video_unmute), Modifier.size(24.dp), tint = Color.White) }
}
