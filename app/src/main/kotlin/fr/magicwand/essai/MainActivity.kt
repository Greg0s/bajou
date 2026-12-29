package fr.magicwand.essai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class EssaiModel : ViewModel() {
    var video by mutableStateOf(false)
    var items by mutableStateOf<List<Media>?>(null)
    var selection by mutableStateOf<List<Media>>(emptyList())
    var level by mutableStateOf(Level.Optimal)
    var keepMotion by mutableStateOf(true)
    var eyeTest by mutableStateOf(false)
    var codec by mutableStateOf(Codec.Hevc)
    var outcomes by mutableStateOf<List<Outcome>>(emptyList())
    var total by mutableIntStateOf(0)
    var current by mutableStateOf<Media?>(null)
    var progress by mutableFloatStateOf(0f)
    var showResults by mutableStateOf(false)
    private var job: Job? = null
    val running get() = current != null

    fun load(library: Library) = viewModelScope.launch {
        items = null
        val v = video
        val found = withContext(Dispatchers.IO) { library.recent(v) }
        if (v == video) items = found
    }

    fun toggle(m: Media) { selection = if (m in selection) selection - m else selection + m }

    fun start(library: Library, app: android.content.Context) {
        val todo = selection
        outcomes = emptyList(); total = todo.size; showResults = true; current = todo.first()
        job = viewModelScope.launch {
            try {
                val photos = PhotoCompressor(library)
                val videos = VideoCompressor(app, library)
                for (m in todo) {
                    current = m; progress = 0f
                    val o = try {
                        if (m.isVideo) videos.compress(m, level, codec) { progress = it }
                        else withContext(Dispatchers.Default) { photos.compress(m, level, keepMotion) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SkipException) {
                        Outcome(m, skipped = e.message, notes = e.notes)
                    } catch (e: OutOfMemoryError) {
                        Outcome(m, skipped = "mémoire insuffisante")
                    } catch (e: Exception) {
                        Outcome(m, skipped = "erreur : ${e.message ?: e.javaClass.simpleName}")
                    }
                    outcomes = outcomes + o
                }
            } finally {
                current = null
            }
        }
    }

    fun cancel() { job?.cancel() }
}

class MainActivity : ComponentActivity() {
    private val model: EssaiModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { EssaiTheme { Surface(Modifier.fillMaxSize()) { App(model) } } }
    }
}

@Composable
private fun EssaiTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFFA8D8C2), onPrimary = Color(0xFF0C3528), primaryContainer = Color(0xFF1F4D3F), onPrimaryContainer = Color(0xFFD5F0E3),
        background = Color(0xFF111513), surface = Color(0xFF111513), surfaceContainer = Color(0xFF1C2220), secondaryContainer = Color(0xFF2B3A34),
    ) else lightColorScheme(
        primary = Color(0xFF1F4D3F), onPrimary = Color.White, primaryContainer = Color(0xFFD5F0E3), onPrimaryContainer = Color(0xFF0C3528),
        background = Color(0xFFF8FAF7), surface = Color(0xFFF8FAF7), surfaceContainer = Color(0xFFECF1ED), secondaryContainer = Color(0xFFDDEAE3),
    ),
    content = content,
)

private val permissions = if (Build.VERSION.SDK_INT >= 33) {
    arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION)
} else {
    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)
}

@Composable
private fun App(model: EssaiModel) {
    val context = LocalContext.current
    val library = remember { Library(context.applicationContext) }
    fun allGranted() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    var granted by remember { mutableStateOf(allGranted()) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = allGranted(); refused = !granted
    }
    var compared by remember { mutableStateOf<Outcome?>(null) }
    LaunchedEffect(granted, model.video) { if (granted) model.load(library) }

    val shown = compared
    when {
        !granted -> Welcome(refused) { ask.launch(permissions) }
        shown != null -> Compare(library, shown) { compared = null }
        model.eyeTest -> EyeTest(model.selection, library) { model.eyeTest = false }
        model.showResults -> Results(model, library) { compared = it }
        else -> Picker(model, library)
    }
}

@Composable
private fun Welcome(refused: Boolean, onAsk: () -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.Center,
) {
    Text("Essai de compression", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(12.dp))
    Text("Cette version crée des copies compressées dans un dossier à part. Tes originaux ne sont jamais modifiés ni supprimés.")
    Spacer(Modifier.height(24.dp))
    Button(onAsk, Modifier.fillMaxWidth().height(52.dp)) { Text("Autoriser l'accès aux photos") }
    if (refused) {
        Spacer(Modifier.height(12.dp))
        Text(
            "Il faut choisir « Tout autoriser ». Si Android ne repose plus la question, ouvre les réglages de l'application, puis Autorisations.",
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun Picker(model: EssaiModel, library: Library) {
    val context = LocalContext.current
    val av1 = remember { VideoCompressor.hasHardwareEncoder(Codec.Av1) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Text(
            "Choisis des fichiers à tester", Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
        )
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (v in listOf(false, true)) FilterChip(
                model.video == v, { if (model.video != v) { model.video = v; model.selection = emptyList() } },
                { Text(if (v) "Vidéos" else "Photos") },
            )
        }
        val items = model.items
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                items == null -> CircularProgressIndicator()
                items.isEmpty() -> Text(if (model.video) "Aucune vidéo trouvée" else "Aucune photo trouvée")
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(104.dp), Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                ) { items(items, key = { it.uri.toString() }) { Tile(it, it in model.selection, library) { model.toggle(it) } } }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (l in Level.entries) FilterChip(model.level == l, { model.level = l }, { Text(l.label) })
                    if (model.video && av1) FilterChip(
                        model.codec == Codec.Av1, { model.codec = if (model.codec == Codec.Av1) Codec.Hevc else Codec.Av1 }, { Text("Tester AV1") },
                    )
                }
                if (!model.video) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Garder l'animation des photos animées", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(model.keepMotion, { model.keepMotion = it })
                }
                Spacer(Modifier.height(8.dp))
                val n = model.selection.size
                Button({ model.start(library, context.applicationContext) }, Modifier.fillMaxWidth().height(52.dp), enabled = n > 0) {
                    Text(if (n == 0) "Sélectionne des fichiers" else "Compresser $n ${if (n > 1) "copies" else "copie"}, ${formatSize(model.selection.sumOf { it.size })}")
                }
                if (!model.video && n > 0) TextButton({ model.eyeTest = true }, Modifier.fillMaxWidth()) { Text("Régler la limite à l'œil") }
            }
        }
    }
}

/** Assez de miniatures à la fois pour rester fluide, sans saturer le téléphone. */
private val thumbnails = Semaphore(6)

@Composable
private fun Tile(media: Media, selected: Boolean, library: Library, onClick: () -> Unit) {
    val context = LocalContext.current
    val picture by produceState<Bitmap?>(null, media.uri) {
        value = withContext(Dispatchers.IO) {
            thumbnails.withPermit { runCatching { context.contentResolver.loadThumbnail(media.uri, Size(320, 320), null) }.getOrNull() }
        }
    }
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.aspectRatio(1f).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (selected) Modifier.border(4.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clickable(onClick = onClick)
            .semantics { this.selected = selected; contentDescription = "${media.name}, ${formatSize(media.size)}" },
    ) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (selected) 4.dp else 0.dp), contentScale = ContentScale.Crop) }
        Text(
            formatSize(media.size), Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color(0xB3000000), CircleShape).padding(8.dp, 2.dp),
            color = Color.White, style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun Results(model: EssaiModel, library: Library, onCompare: (Outcome) -> Unit) {
    val context = LocalContext.current
    val window = (context as ComponentActivity).window
    DisposableEffect(model.running) {
        if (model.running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    val close = { model.showResults = false; model.selection = emptyList() }
    BackHandler { if (model.running) model.cancel() else close() }
    val done = model.outcomes.filter { it.skipped == null }
    val before = done.sumOf { it.source.size }
    val after = done.sumOf { it.outputSize }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(Modifier.padding(16.dp)) {
            if (model.running) {
                Text("Fichier ${model.outcomes.size + 1} sur ${model.total}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                if (model.current?.isVideo == true) LinearProgressIndicator({ model.progress }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("Garde l'application ouverte pendant l'essai.", style = MaterialTheme.typography.bodyMedium)
            } else if (done.isNotEmpty()) {
                Text(gain(before, after), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                Text("${formatSize(before)} → ${formatSize(after)} en ${formatTime(done.sumOf { it.millis })}")
            } else {
                Text("Aucune copie créée", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(model.outcomes) { _, o -> ResultCard(o) { onCompare(o) } }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (model.running) {
                OutlinedButton({ model.cancel() }, Modifier.weight(1f).height(52.dp)) { Text("Arrêter") }
            } else {
                OutlinedButton(close, Modifier.weight(1f).height(52.dp)) { Text("Autre essai") }
                Button({
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report(model.outcomes, model.level))
                    context.startActivity(Intent.createChooser(send, "Partager les mesures"))
                }, Modifier.weight(1f).height(52.dp), enabled = model.outcomes.isNotEmpty()) { Text("Partager") }
            }
        }
    }
}

@Composable
private fun ResultCard(o: Outcome, onCompare: () -> Unit) = Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp)) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(o.source.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        if (o.skipped != null) {
            Text("${formatSize(o.source.size)}, non compressée : ${o.skipped}")
            if (o.notes.isNotEmpty()) Text(o.notes.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        Text(
            "${formatSize(o.source.size)} → ${formatSize(o.outputSize)}  (${gain(o.source.size, o.outputSize)}) en ${formatTime(o.millis)}",
            fontWeight = FontWeight.SemiBold,
        )
        val details = listOfNotNull(o.quality?.let { "fidélité ${"%.3f".format(it)}" }, o.settings) + o.notes
        Text(details.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        val lost = o.checks.filter { it.ok == false }
        val kept = o.checks.filter { it.ok == true }
        val absent = o.checks.filter { it.ok == null }
        if (kept.isNotEmpty()) Text("Conservé : " + kept.joinToString { it.label.lowercase() }, style = MaterialTheme.typography.bodySmall)
        if (absent.isNotEmpty()) Text("Absent de l'original : " + absent.joinToString { it.label.lowercase() }, style = MaterialTheme.typography.bodySmall)
        if (lost.isNotEmpty()) Text(
            "Perdu : " + lost.joinToString { it.label.lowercase() }, color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
        )
        if (o.source.isVideo) VideoButtons(o) else TextButton(onCompare, contentPadding = PaddingValues(0.dp)) { Text("Comparer les images") }
    }
}

@Composable
private fun VideoButtons(o: Outcome) {
    val context = LocalContext.current
    fun play(uri: android.net.Uri) = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton({ play(o.source.uri) }, contentPadding = PaddingValues(0.dp)) { Text("Voir l'original") }
        TextButton({ play(o.output!!) }, contentPadding = PaddingValues(0.dp)) { Text("Voir la copie") }
    }
}

@Composable
private fun Compare(library: Library, o: Outcome, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val pair by produceState<Pair<Bitmap, Bitmap>?>(null, o) {
        value = withContext(Dispatchers.IO) {
            runCatching { decode(library, o.source.uri) to decode(library, o.output!!) }.getOrNull()
        }
    }
    var showOriginal by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 12f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
            }
            .pointerInput(Unit) { detectTapGestures(onPress = { showOriginal = true; tryAwaitRelease(); showOriginal = false }) },
        contentAlignment = Alignment.Center,
    ) {
        val p = pair
        if (p == null) CircularProgressIndicator() else Image(
            (if (showOriginal) p.first else p.second).asImageBitmap(), null,
            Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
            contentScale = ContentScale.Fit,
        )
        Text(
            if (showOriginal) "Original, ${formatSize(o.source.size)}" else "Copie, ${formatSize(o.outputSize)}",
            Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(16.dp).background(Color(0xCC000000), CircleShape).padding(16.dp, 8.dp),
            color = Color.White, fontWeight = FontWeight.SemiBold,
        )
        Column(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Garde le doigt appuyé pour voir l'original. Écarte deux doigts pour zoomer.",
                Modifier.background(Color(0xCC000000), RoundedCornerShape(12.dp)).padding(12.dp, 8.dp), color = Color.White, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClose) { Text("Fermer") }
        }
    }
}

/** Assez grand pour juger les détails, assez petit pour tenir en mémoire en double. */
private fun decode(library: Library, uri: android.net.Uri): Bitmap {
    val bytes = library.open(uri).use { it.readBytes() }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    options.inJustDecodeBounds = false
    options.inSampleSize = if (maxOf(options.outWidth, options.outHeight) > 4200) 2 else 1
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val rotation = androidx.exifinterface.media.ExifInterface(bytes.inputStream()).rotationDegrees
    return upright(bitmap, rotation)
}

fun upright(bitmap: Bitmap, rotation: Int): Bitmap {
    if (rotation == 0) return bitmap
    val m = android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
}
