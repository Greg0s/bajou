package fr.bajou.app.ui.dates

import androidx.collection.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.bajou.app.ui.Palette
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.map.MapLayer
import fr.bajou.core.map.Place
import fr.bajou.core.map.Places
import fr.bajou.core.map.WorldMap
import fr.bajou.core.map.WorldMap.TileId
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the map is prepared. Tests do it at once, so that a picture is always complete. */
val LocalMapWork = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.Default }

/** What the map shows. At zoom n, the world is 256 dp x 2^n wide. */
@Stable
class MapState(point: GeoPoint, zoom: Double) {
    /** The point under the pin, on the flat map. */
    var x by mutableDoubleStateOf(point.x)
        private set
    var y by mutableDoubleStateOf(point.y)
        private set
    var zoom by mutableDoubleStateOf(zoom.coerceIn(ZOOMS))
        private set

    val point get() = GeoPoint.fromMap(x, y)

    /** Moves by a part of the world's width. */
    fun move(dx: Double, dy: Double) {
        x = (x + dx).mod(1.0)
        y = (y + dy).coerceIn(0.02, 0.98)
    }

    fun zoomBy(steps: Double) { zoom = (zoom + steps).coerceIn(ZOOMS) }

    fun show(point: GeoPoint, zoom: Double = this.zoom) { x = point.x; y = point.y; this.zoom = zoom.coerceIn(ZOOMS) }

    /** Glides when the target is near. A long flight would only be dizzying. */
    suspend fun glideTo(point: GeoPoint, zoom: Double = this.zoom) {
        val dx = (point.x - x + 0.5).mod(1.0) - 0.5
        val dy = point.y - y
        if (maxOf(abs(dx), abs(dy)) * 2.0.pow(this.zoom) > 3) return show(point, zoom)
        val (x0, y0, z0) = Triple(x, y, this.zoom)
        val target = zoom.coerceIn(ZOOMS)
        Animatable(0f).animateTo(1f, tween(280, easing = FastOutSlowInEasing)) {
            x = (x0 + dx * value).mod(1.0); y = y0 + dy * value; this@MapState.zoom = z0 + (target - z0) * value
        }
    }

    companion object {
        /** Beyond this the bundled map has nothing more to show. */
        val ZOOMS = 1.0..13.0
        val Saver = listSaver<MapState, Double>({ listOf(it.point.latitude, it.point.longitude, it.zoom) }, { MapState(GeoPoint(it[0], it[1]), it[2]) })
    }
}

@Composable
fun rememberMapState(point: GeoPoint?, zoom: Double = 10.0): MapState =
    rememberSaveable(saver = MapState.Saver) { if (point == null) MapState(FRANCE, 5.0) else MapState(point, zoom) }

private val FRANCE = GeoPoint(46.6, 2.4)

private class Drawing(val layer: MapLayer, val path: Path)
private class Label(val place: Place, val text: TextLayoutResult)

/**
 * The bundled map. [state]'s point is shown at [focus], a fraction of the height, so that a panel can cover the bottom.
 * [dots] are places of the person's own photos. No name is written in the [covered] part, at the top.
 */
@OptIn(FlowPreview::class)
@Composable
fun WorldMapView(
    map: WorldMap?, places: Places?, state: MapState, modifier: Modifier = Modifier, focus: Float = 0.5f, dots: List<GeoPoint> = emptyList(),
    interactive: Boolean = true, covered: Dp = 0.dp,
) = BoxWithConstraints(modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val work = LocalMapWork.current
    val scope = rememberCoroutineScope()
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val unit = with(density) { 256.dp.toPx() }
    fun world() = unit * 2.0.pow(state.zoom)

    /** The part of the flat map on screen. The left side can be below 0: the world repeats. */
    val view by remember(width, height, focus) {
        derivedStateOf {
            val world = world()
            val left = state.x - width / 2 / world
            val top = state.y - height * focus / world
            doubleArrayOf(left, top, left + width / world, top + height / world)
        }
    }
    val drawings = remember(map) { mutableStateMapOf<TileId, List<Drawing>>() }
    val recent = remember(map) { LruCache<TileId, Unit>(MAX_TILES) }
    val visible by remember(width, height, focus) { derivedStateOf { tiles(levelAt(state.zoom), view) } }
    LaunchedEffect(map, work) {
        if (map == null) return@LaunchedEffect
        snapshotFlow { visible }.collectLatest { shown ->
            // The rough map comes first, so that there is always something to see.
            for (id in ROUGH + shown.map { it.first }) if (recent[id] == null) {
                drawings[id] = withContext(work) { map.tile(id).map { Drawing(it.layer, path(it)) } }
                recent.put(id, Unit)
            }
            if (drawings.size > MAX_TILES) (drawings.keys - recent.snapshot().keys).forEach(drawings::remove)
        }
    }

    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(color = Palette.Ink, shadow = Shadow(Color.White, blurRadius = 8f))
    var labels by remember { mutableStateOf(emptyList<Label>()) }
    LaunchedEffect(places, work) {
        if (places == null) return@LaunchedEffect
        snapshotFlow { view }.distinctUntilChanged { a, b -> a.contentEquals(b) }.collectLatest { v ->
            val found = withContext(work) {
                val left = v[0].mod(1.0)
                places.within(left, v[1].coerceAtLeast(0.0), left + v[2] - v[0], v[3].coerceAtMost(1.0), LABELS)
            }
            labels = found.map { Label(it, measurer.measure(formatTown(it), style, maxLines = 1)) }
        }
    }

    val currentDots by rememberUpdatedState(dots)
    val gestures = if (!interactive) Modifier else Modifier
        .pointerInput(state, focus) {
            detectTransformGestures { center, pan, zoom, _ ->
                val before = world()
                state.move(-pan.x / before, -pan.y / before)
                val old = state.zoom
                state.zoomBy(log2(zoom.toDouble()))
                // The point under the fingers stays there.
                val pull = (1 - 2.0.pow(old - state.zoom)) / before
                state.move((center.x - size.width / 2) * pull, (center.y - size.height * focus) * pull)
            }
        }
        .pointerInput(state, focus) {
            detectTapGestures(
                onDoubleTap = { scope.launch { state.glideTo(state.point, state.zoom + 1) } },
                onTap = { tap ->
                    val v = view
                    fun distance(p: GeoPoint): Double {
                        val dx = (p.x - v[0]).mod(1.0) * world() - tap.x
                        val dy = (p.y - v[1]) * world() - tap.y
                        return dx * dx + dy * dy
                    }
                    val dot = currentDots.minByOrNull(::distance)?.takeIf { distance(it) < 28.dp.toPx().let { r -> r * r } }
                    val world = world()
                    scope.launch { state.glideTo(dot ?: GeoPoint.fromMap(v[0] + tap.x / world, v[1] + tap.y / world)) }
                },
            )
        }

    Canvas(Modifier.fillMaxSize().then(gestures)) {
        drawRect(MapColors.Sea)
        val v = view
        val world = world()
        if (visible.any { it.first !in drawings }) for ((id, column) in tiles(ROUGH_LEVEL, v)) drawings[id]?.let { drawTile(it, id, column, v, world) }
        for ((id, column) in visible) drawings[id]?.let { drawTile(it, id, column, v, world) }
        fun position(p: GeoPoint) = Offset(((p.x - v[0]).mod(1.0) * world).toFloat(), ((p.y - v[1]) * world).toFloat())
        for (dot in dots) position(dot).let {
            drawCircle(Color.White, 7.dp.toPx(), it)
            drawCircle(Palette.Honey, 5.dp.toPx(), it)
        }
        drawLabels(labels, covered.toPx(), ::position)
    }
}

/** Largest towns first. A name that would cover another one is left out. */
private fun DrawScope.drawLabels(labels: List<Label>, covered: Float, position: (GeoPoint) -> Offset) {
    val taken = ArrayList<Rect>()
    for (label in labels) {
        val at = position(label.place.point)
        val text = label.text.size
        val area = Rect(Offset(at.x - text.width / 2, at.y + 4.dp.toPx()), Size(text.width.toFloat(), text.height.toFloat())).inflate(6.dp.toPx())
        if (area.top < covered || area.left < 0 || area.right > size.width || taken.any(area::overlaps)) continue
        taken += area
        drawCircle(Palette.Ink, 2.5.dp.toPx(), at)
        drawText(label.text, topLeft = Offset(at.x - text.width / 2, at.y + 4.dp.toPx()))
    }
}

private fun DrawScope.drawTile(drawings: List<Drawing>, id: TileId, column: Int, view: DoubleArray, world: Double) {
    val n = 1 shl id.level
    val scale = (world / n / WorldMap.EXTENT).toFloat()
    withTransform({
        translate(((column.toDouble() / n - view[0]) * world).toFloat(), ((id.y.toDouble() / n - view[1]) * world).toFloat())
        scale(scale, scale, Offset.Zero)
        // Neighbours overlap a little: see tools/map/build.py.
        clipRect(-1f, -1f, WorldMap.EXTENT + 1f, WorldMap.EXTENT + 1f)
    }) {
        fun line(width: Float) = Stroke(width.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        for (drawing in drawings) when (drawing.layer) {
            MapLayer.Land -> drawPath(drawing.path, MapColors.Land, style = Fill)
            MapLayer.Lake -> drawPath(drawing.path, MapColors.Sea, style = Fill)
            MapLayer.Urban -> drawPath(drawing.path, MapColors.Town, style = Fill)
            MapLayer.River -> drawPath(drawing.path, MapColors.River, style = line(1.2f))
            MapLayer.Region -> drawPath(drawing.path, MapColors.Region, style = line(0.8f))
            MapLayer.Country -> drawPath(drawing.path, MapColors.Country, style = line(1.4f))
            MapLayer.Road -> drawPath(drawing.path, MapColors.Road, style = line(1.6f))
            MapLayer.Highway -> drawPath(drawing.path, MapColors.Highway, style = line(3f))
        }
    }
}

private fun path(shape: WorldMap.Shape) = Path().apply {
    fillType = PathFillType.EvenOdd
    for (part in shape.parts) {
        moveTo(part[0].toFloat(), part[1].toFloat())
        for (i in 2 until part.size step 2) lineTo(part[i].toFloat(), part[i + 1].toFloat())
        if (shape.layer.isArea) close()
    }
}

/** Tiles on screen, each with its column, which goes past the edges of the world. */
private fun tiles(level: Int, view: DoubleArray): List<Pair<TileId, Int>> {
    val n = 1 shl level
    val rows = floor(view[1] * n).toInt().coerceAtLeast(0)..floor(view[3] * n).toInt().coerceAtMost(n - 1)
    return (floor(view[0] * n).toInt()..floor(view[2] * n).toInt()).flatMap { column -> rows.map { TileId(level, column.mod(n), it) to column } }
}

private fun levelAt(zoom: Double) = when { zoom < 3.5 -> 1; zoom < 6.5 -> 4; else -> 7 }

private const val ROUGH_LEVEL = 1
private val ROUGH = listOf(TileId(1, 0, 0), TileId(1, 1, 0), TileId(1, 0, 1), TileId(1, 1, 1))
private const val MAX_TILES = 160
private const val LABELS = 60
