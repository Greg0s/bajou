package fr.magicwand.essai

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import fr.magicwand.core.JpegContainer
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val QUALITIES = listOf(95, 90, 85, 80, 75, 70, 60, 50, 40)

/** Une photo ouverte pour le réglage : l'original affichable, et de quoi fabriquer chaque version. */
private class EyePhoto(val media: Media, private val pixels: Bitmap, private val rotation: Int, val imageBytes: Long, private val compressor: PhotoCompressor) {
    val original: Bitmap = upright(pixels, rotation)
    val autoQuality = compressor.bestQuality(pixels, Level.Optimal).first

    class Version(val picture: Bitmap, val bytes: Long, val quality: Int)

    fun version(quality: Int): Version {
        val bytes = compressor.encode(pixels, quality)
        return Version(upright(BitmapFactory.decodeByteArray(bytes, 0, bytes.size), rotation), bytes.size.toLong(), quality)
    }

    fun choose(v: Version) = EyeChoice(media.size, imageBytes, v.bytes, v.quality, compressor.fidelity(pixels, v.quality), autoQuality)

    companion object {
        /** Trois images entières tiennent en mémoire jusqu'à cette taille. */
        private const val MAX_PIXELS = 20_000_000L

        fun open(media: Media, library: Library): EyePhoto? {
            if (media.mime != "image/jpeg") return null
            val bytes = library.open(media.uri).use { it.readBytes() }
            val parsed = JpegContainer.parse(bytes)
            if (parsed.width.toLong() * parsed.height > MAX_PIXELS) return null
            val pixels = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            return EyePhoto(media, pixels, ExifInterface(bytes.inputStream()).rotationDegrees, parsed.end.toLong(), PhotoCompressor(library))
        }
    }
}

/**
 * La personne baisse la qualité de ses propres photos jusqu'à voir une différence.
 * Ses choix servent à placer le réglage « Optimal » au bon endroit.
 */
@Composable
fun EyeTest(photos: List<Media>, library: Library, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var index by remember { mutableIntStateOf(0) }
    var choices by remember { mutableStateOf(emptyList<EyeChoice>()) }
    if (index >= photos.size) EyeSummary(choices, onClose)
    else key(index) {
        EyePhotoScreen(photos[index], index + 1, photos.size, library) { choice ->
            if (choice != null) choices = choices + choice
            index++
        }
    }
}

@Composable
private fun EyePhotoScreen(media: Media, number: Int, total: Int, library: Library, onNext: (EyeChoice?) -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    var photo by remember { mutableStateOf<EyePhoto?>(null) }
    var version by remember { mutableStateOf<EyePhoto.Version?>(null) }
    var validating by remember { mutableStateOf(false) }
    var showOriginal by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(Unit) {
        val opened = withContext(Dispatchers.Default) { runCatching { EyePhoto.open(media, library) }.getOrNull() }
        if (opened == null) onNext(null) else photo = opened
    }
    LaunchedEffect(photo, step) {
        val p = photo ?: return@LaunchedEffect
        version = withContext(Dispatchers.Default) { p.version(QUALITIES[step]) }
    }
    LaunchedEffect(validating) {
        val p = photo
        val v = version
        if (validating && p != null && v != null) onNext(withContext(Dispatchers.Default) { p.choose(v) })
    }

    val p = photo
    val v = version
    val ready = v != null && v.quality == QUALITIES[step] && !validating
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier.weight(1f).fillMaxWidth().clipToBounds()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 8f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onPress = { showOriginal = true; tryAwaitRelease(); showOriginal = false }) },
            contentAlignment = Alignment.Center,
        ) {
            if (p == null || v == null) CircularProgressIndicator() else Image(
                (if (showOriginal) p.original else v.picture).asImageBitmap(), null,
                Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                contentScale = ContentScale.Fit,
            )
            Text(
                if (showOriginal) "Original" else "Version compressée",
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp).background(Color(0xCC000000), CircleShape).padding(16.dp, 8.dp),
                color = Color.White, fontWeight = FontWeight.SemiBold,
            )
        }
        Surface {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Text("Photo $number sur $total", style = MaterialTheme.typography.labelLarge)
                Text(
                    if (p != null && v != null) "Image ${formatSize(p.imageBytes)} → ${formatSize(v.bytes)} (${gain(p.imageBytes, v.bytes)})" else "Préparation…",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                )
                Slider(
                    step.toFloat(), { step = it.roundToInt() }, enabled = p != null && !validating,
                    valueRange = 0f..(QUALITIES.size - 1).toFloat(), steps = QUALITIES.size - 2,
                )
                Text(
                    "Va vers la droite tant que tu ne vois pas de différence. Garde le doigt sur l'image pour voir l'original, et zoome comme d'habitude.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Button({ validating = true }, Modifier.fillMaxWidth().height(52.dp), enabled = ready) { Text("Cette version me convient") }
            }
        }
    }
}

@Composable
private fun EyeSummary(choices: List<EyeChoice>, onClose: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
        if (choices.isEmpty()) {
            Text("Aucune photo utilisable", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text("Choisis des photos JPEG de moins de 20 mégapixels.")
        } else {
            val before = choices.sumOf { it.image }
            val after = choices.sumOf { it.chosenImage }
            Text(gain(before, after), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            Text("sur les images, avec les limites que tu as choisies. Aucun fichier n'a été créé.")
            Spacer(Modifier.height(24.dp))
            Button({
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, eyeReport(choices))
                context.startActivity(Intent.createChooser(send, "Partager les réglages"))
            }, Modifier.fillMaxWidth().height(52.dp)) { Text("Partager mes choix") }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClose, Modifier.fillMaxWidth().height(52.dp)) { Text("Fermer") }
    }
}
