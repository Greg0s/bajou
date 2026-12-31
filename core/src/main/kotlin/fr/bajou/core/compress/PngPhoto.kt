package fr.bajou.core.compress

import fr.bajou.core.ExifBytes
import fr.bajou.core.details.Change
import fr.bajou.core.details.DetailsChange
import fr.bajou.core.details.ExifBlock
import fr.bajou.core.details.blankXmp
import java.io.ByteArrayOutputStream
import java.util.stream.Collectors
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.abs

/**
 * Makes a PNG picture lighter, screenshots above all, and keeps it a PNG.
 *
 * PNG describes each pixel by its difference with its neighbours. Rounding small differences makes them repeat, so the file
 * shrinks a lot, and no value is ever further from the original than the tolerance. Plain areas and text backgrounds stay exact.
 */
class PngPhoto private constructor(private val header: Header, private val chunks: List<Chunk>, private val pixels: ByteArray) {
    val width get() = header.width
    val height get() = header.height

    internal class Chunk(val type: String, val content: ByteArray)

    internal class Header(val width: Int, val height: Int, val depth: Int, val color: Int) {
        val channels = when (color) { GREY, PALETTE -> 1; GREY_ALPHA -> 2; RGB -> 3; RGBA -> 4; else -> refuse("color type $color") }
        val hasAlpha = color == GREY_ALPHA || color == RGBA

        /** Distance between a byte and the same one in the pixel before. */
        val step = maxOf(1, channels * depth / 8)
        val row = rowBytes(width)
        fun rowBytes(width: Int) = ((width.toLong() * channels * depth + 7) / 8).toInt()

        fun bytes(): ByteArray = ByteArray(13).also { put32(it, 0, width); put32(it, 4, height); it[8] = depth.toByte(); it[9] = color.toByte() }
    }

    /**
     * The picture written again, lighter. [tolerance] is how far a color value, from 0 to 255, may go: 0 changes nothing at all.
     * [thorough] tries more ways to describe the picture.
     */
    fun lighten(tolerance: Int, thorough: Boolean, metadata: Metadata = Metadata.Keep): ByteArray {
        val opaque = withoutUselessAlpha()
        val ways = if (thorough) Way.entries else listOf(Way.Plain, Way.Smallest)
        val allowed = opaque.allowed(tolerance)
        fun written(way: Way) = deflate(opaque.filtered(allowed, way), if (thorough) 9 else 6)
        // Each way holds one more copy of the picture: all at once only for the size of a screen.
        val tries = if (opaque.pixels.size <= SCREEN_BYTES) ways.parallelStream().map(::written).collect(Collectors.toList()) else ways.map(::written)
        val body = tries.minBy { it.size }
        val out = ByteArrayOutputStream(body.size + 1000)
        out.write(SIGNATURE)
        write(out, Chunk("IHDR", opaque.header.bytes()))
        var written = false
        for (chunk in opaque.chunks.mapNotNull { it.with(metadata) }) {
            if (chunk.type != "IDAT") write(out, chunk) else if (!written) { write(out, Chunk("IDAT", body)); written = true }
        }
        write(out, Chunk("IEND", ByteArray(0)))
        return out.toByteArray()
    }

    /** First thing that [lighter] should not have changed, or null. */
    fun findDifference(lighter: PngPhoto, tolerance: Int, metadata: Metadata = Metadata.Keep): String? {
        val expected = withoutUselessAlpha()
        val a = expected.header
        val b = lighter.header
        if (a.width != b.width || a.height != b.height || a.depth != b.depth || a.color != b.color) return "picture format"
        fun others(photo: PngPhoto) = photo.chunks.filter { it.type != "IDAT" }
        val wanted = others(expected).mapNotNull { it.with(metadata) }
        val found = others(lighter)
        if (wanted.size != found.size || wanted.indices.any { wanted[it].type != found[it].type || !wanted[it].content.contentEquals(found[it].content) }) return "metadata"
        val allowed = expected.allowed(tolerance)
        for (i in expected.pixels.indices) {
            val limit = if (a.hasAlpha && i % a.row % a.channels == a.channels - 1) 0 else allowed
            if (abs((expected.pixels[i].toInt() and 0xFF) - (lighter.pixels[i].toInt() and 0xFF)) > limit) return "picture"
        }
        return null
    }

    /** Only plain 8-bit colors can be rounded: elsewhere a small number can mean a very different color. */
    private fun allowed(tolerance: Int) =
        if (header.depth != 8 || header.color == PALETTE || chunks.any { it.type == "tRNS" || it.type == "cICP" }) 0 else tolerance

    /** Android often writes the transparency of pictures that have none. */
    private fun withoutUselessAlpha(): PngPhoto {
        if (header.color != RGBA || header.depth != 8) return this
        for (i in 3 until pixels.size step 4) if (pixels[i] != 0xFF.toByte()) return this
        val rgb = ByteArray(pixels.size / 4 * 3)
        var to = 0
        for (i in pixels.indices) if (i and 3 != 3) rgb[to++] = pixels[i]
        val kept = chunks.map { if (it.type == "sBIT" && it.content.size == 4) Chunk("sBIT", it.content.copyOf(3)) else it }
        return PngPhoto(Header(width, height, 8, RGB), kept, rgb)
    }

    /** How the description of each row is chosen. None is the best for every picture. */
    private enum class Way {
        /** Pixels as they are: plain areas and text. */
        Plain,

        /** Smallest differences: photos. */
        Smallest,

        /** Fewest distinct pairs of bytes: mixed screens. */
        Repeated,
    }

    private fun filtered(tolerance: Int, way: Way): ByteArray {
        val row = header.row
        val step = header.step
        val out = ByteArray((row + 1) * height)
        val filters = if (way == Way.Plain) 1 else 5
        val differences = Array(filters) { ByteArray(row) }
        // What a reader will see, on this row for each filter, and on the row above.
        val seen = Array(filters) { ByteArray(row) }
        var above = ByteArray(row)
        val pairs = IntArray(1 shl 16)
        var round = 0
        val span = 2 * tolerance + 1
        for (y in 0 until height) {
            val from = y * row
            var best = 0
            var bestScore = Int.MAX_VALUE
            for (filter in 0 until filters) {
                val difference = differences[filter]
                val now = seen[filter]
                var score = 0
                round++
                var previous = 0
                for (i in 0 until row) {
                    val value = pixels[from + i].toInt() and 0xFF
                    val left = if (i >= step) now[i - step].toInt() and 0xFF else 0
                    val up = above[i].toInt() and 0xFF
                    val corner = if (i >= step) above[i - step].toInt() and 0xFF else 0
                    val guess = predict(filter, left, up, corner)
                    var change = value - guess
                    if (tolerance > 0 && filter > 0 && !(header.hasAlpha && i % step == step - 1) && !isPlain(from + i, i, y)) {
                        val rounded = if (change >= 0) (change + tolerance) / span * span else -((tolerance - change) / span * span)
                        if (guess + rounded in 0..255) change = rounded
                    }
                    now[i] = (guess + change).toByte()
                    val byte = change and 0xFF
                    difference[i] = byte.toByte()
                    if (way == Way.Smallest) score += if (byte < 128) byte else 256 - byte
                    else if (way == Way.Repeated) {
                        val pair = previous shl 8 or byte
                        if (pairs[pair] != round) { pairs[pair] = round; score++ }
                        previous = byte
                    }
                }
                if (score < bestScore) { bestScore = score; best = filter }
            }
            out[y * (row + 1)] = best.toByte()
            differences[best].copyInto(out, y * (row + 1) + 1)
            // Swapped, not copied: the former row above is written over next time.
            seen[best].let { seen[best] = above; above = it }
        }
        return out
    }

    /** The same as its neighbours on the right and below. Such pixels stay exact: a tint over a wide area could be noticed. */
    private fun isPlain(at: Int, inRow: Int, y: Int) =
        inRow + header.step < header.row && y + 1 < height && pixels[at] == pixels[at + header.step] && pixels[at] == pixels[at + header.row]

    private fun Chunk.with(metadata: Metadata): Chunk? = when (metadata) {
        Metadata.Keep -> this
        Metadata.NoPlace -> when (type) {
            "eXIf" -> Chunk(type, ExifBlock.of(content).also { it.edit(WITHOUT_PLACE) }.bytes())
            "tEXt", "zTXt", "iTXt" -> {
                val text = String(content, Charsets.ISO_8859_1)
                val packed = type == "zTXt" || (type == "iTXt" && text.getOrNull(text.indexOf('\u0000') + 1) == '\u0001')
                if (text.startsWith("Raw profile type") || (packed && text.startsWith(XMP))) refuse("place hidden in a text")
                Chunk(type, blankXmp(text, WITHOUT_PLACE).toByteArray(Charsets.ISO_8859_1))
            }
            else -> this
        }
        // Without its orientation, a picture would lie on its side.
        Metadata.None -> if (type != "eXIf") takeIf { type in PICTURE } else ExifBytes(content, 0, content.size).orientation().takeIf { it != 1 }
            ?.let { Chunk(type, ExifBytes.onlyOrientation(it).let { segment -> segment.copyOfRange(10, segment.size) }) }
    }

    companion object {
        private const val GREY = 0
        private const val RGB = 2
        private const val PALETTE = 3
        private const val GREY_ALPHA = 4
        private const val RGBA = 6
        private const val XMP = "XML:com.adobe.xmp"
        private val SIGNATURE = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
        private val WITHOUT_PLACE = DetailsChange(place = Change.Remove)

        /** What the picture needs to look right, HDR included. */
        private val PICTURE = setOf("PLTE", "IDAT", "tRNS", "cHRM", "gAMA", "iCCP", "sBIT", "sRGB", "cICP", "mDCV", "cLLI", "bKGD", "pHYs", "gmAP", "gdAT")

        /** The largest phone screens. */
        private const val SCREEN_BYTES = 16_000_000

        /** Larger pictures do not fit in the memory of an app. */
        private const val MAX_BYTES = 200_000_000L

        fun isPng(file: ByteArray) = file.size > 8 && SIGNATURE.indices.all { file[it] == SIGNATURE[it] }

        /** @throws SkippedException when the file cannot be read without a doubt. */
        fun read(file: ByteArray): PngPhoto {
            if (!isPng(file)) refuse("not a PNG")
            val chunks = ArrayList<Chunk>()
            var at = 8
            while (chunks.lastOrNull()?.type != "IEND") {
                if (at + 12 > file.size) refuse("cut short")
                val size = get32(file, at)
                if (size < 0 || size > file.size - at - 12) refuse("broken chunk")
                val crc = CRC32().apply { update(file, at + 4, size + 4) }.value.toInt()
                if (crc != get32(file, at + 8 + size)) refuse("damaged chunk")
                chunks += Chunk(String(file, at + 4, 4, Charsets.ISO_8859_1), file.copyOfRange(at + 8, at + 8 + size))
                at += 12 + size
            }
            if (at != file.size) refuse("unknown data at the end")
            if (chunks.any { it.type == "acTL" }) refuse("animated")
            val first = chunks.first()
            if (first.type != "IHDR" || first.content.size != 13) refuse("no header")
            val (compression, filter, interlace) = first.content.slice(10..12).map { it.toInt() }
            val header = Header(get32(first.content, 0), get32(first.content, 4), first.content[8].toInt(), first.content[9].toInt())
            if (header.width <= 0 || header.height <= 0 || header.depth !in setOf(1, 2, 4, 8, 16) || compression != 0 || filter != 0) refuse("unknown header")
            if (interlace !in 0..1 || (interlace == 1 && header.depth < 8)) refuse("interlaced")
            if (header.row.toLong() * header.height > MAX_BYTES) refuse("too large")
            val pixels = if (interlace == 0) pixels(header, chunks, listOf(header.width to header.height)).single() else assemble(header, chunks)
            return PngPhoto(header, chunks.filter { it.type != "IHDR" && it.type != "IEND" }, pixels)
        }

        /** One picture for each of the [sizes], as they follow each other in the file. */
        private fun pixels(header: Header, chunks: List<Chunk>, sizes: List<Pair<Int, Int>>): List<ByteArray> {
            val inflater = Inflater()
            val data = chunks.filter { it.type == "IDAT" }.iterator()
            fun fill(into: ByteArray) {
                var at = 0
                while (at < into.size) {
                    val read = try { inflater.inflate(into, at, into.size - at) } catch (e: DataFormatException) { refuse("broken pixels, $e") }
                    at += read
                    if (read == 0) if (inflater.needsInput() && data.hasNext()) inflater.setInput(data.next().content) else refuse("missing pixels")
                }
            }
            try {
                return sizes.map { (width, height) ->
                    val row = header.rowBytes(width)
                    val out = ByteArray(row * height)
                    val kind = ByteArray(1)
                    var line = ByteArray(row)
                    var above = ByteArray(row)
                    for (y in 0 until height) {
                        fill(kind); fill(line)
                        val filter = kind[0].toInt()
                        if (filter !in 0..4) refuse("unknown filter")
                        if (filter != 0) for (i in 0 until row) {
                            val left = if (i >= header.step) line[i - header.step].toInt() and 0xFF else 0
                            val corner = if (i >= header.step) above[i - header.step].toInt() and 0xFF else 0
                            line[i] = (line[i] + predict(filter, left, above[i].toInt() and 0xFF, corner)).toByte()
                        }
                        line.copyInto(out, y * row)
                        line = above.also { above = line }
                    }
                    out
                }
            } finally {
                inflater.end()
            }
        }

        /** An interlaced picture is stored as seven smaller ones, from coarse to fine. */
        private fun assemble(header: Header, chunks: List<Chunk>): ByteArray {
            class Pass(val x: Int, val y: Int, val dx: Int, val dy: Int) {
                val size = (header.width - x + dx - 1) / dx to (header.height - y + dy - 1) / dy
            }
            val passes = listOf(Pass(0, 0, 8, 8), Pass(4, 0, 8, 8), Pass(0, 4, 4, 8), Pass(2, 0, 4, 4), Pass(0, 2, 2, 4), Pass(1, 0, 2, 2), Pass(0, 1, 1, 2))
                .filter { it.size.first > 0 && it.size.second > 0 }
            val out = ByteArray(header.row * header.height)
            pixels(header, chunks, passes.map { it.size }).forEachIndexed { k, part ->
                val pass = passes[k]
                val (width, height) = pass.size
                for (y in 0 until height) for (x in 0 until width) {
                    val from = (y * width + x) * header.step
                    part.copyInto(out, (pass.y + y * pass.dy) * header.row + (pass.x + x * pass.dx) * header.step, from, from + header.step)
                }
            }
            return out
        }

        private fun predict(filter: Int, left: Int, up: Int, corner: Int): Int = when (filter) {
            0 -> 0
            1 -> left
            2 -> up
            3 -> (left + up) / 2
            else -> {
                val a = abs(up - corner)
                val b = abs(left - corner)
                val c = abs(left + up - 2 * corner)
                if (a <= b && a <= c) left else if (b <= c) up else corner
            }
        }

        private fun deflate(data: ByteArray, level: Int): ByteArray {
            val deflater = Deflater(level)
            try {
                deflater.setInput(data)
                deflater.finish()
                val out = ByteArrayOutputStream(data.size / 8)
                val buffer = ByteArray(1 shl 16)
                while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
                return out.toByteArray()
            } finally {
                deflater.end()
            }
        }

        private fun write(out: ByteArrayOutputStream, chunk: Chunk) {
            val body = chunk.type.toByteArray(Charsets.ISO_8859_1) + chunk.content
            val number = ByteArray(4)
            put32(number, 0, chunk.content.size)
            out.write(number)
            out.write(body)
            put32(number, 0, CRC32().apply { update(body) }.value.toInt())
            out.write(number)
        }

        private fun get32(b: ByteArray, at: Int) = (0..3).fold(0) { v, k -> (v shl 8) or (b[at + k].toInt() and 0xFF) }
        private fun put32(b: ByteArray, at: Int, v: Int) { for (k in 0..3) b[at + k] = (v ushr (24 - 8 * k)).toByte() }
        private fun refuse(why: String): Nothing = throw SkippedException(SkipReason.UnsupportedFormat, "PNG, $why")
    }
}
