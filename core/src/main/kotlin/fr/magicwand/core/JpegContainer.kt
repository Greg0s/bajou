package fr.magicwand.core

/** Fichier JPEG que l'on préfère laisser intact plutôt que de risquer de l'abîmer. */
class UnsupportedJpegException(message: String) : Exception(message)

/**
 * Remplace uniquement l'image principale d'un JPEG.
 *
 * Tout le reste est recopié octet par octet depuis l'original : Exif, XMP, profil de couleur,
 * carte de luminosité (Ultra HDR) et vidéo des photos animées, rangées après l'image principale.
 */
object JpegContainer {

    class Segment(val marker: Int, val start: Int, val end: Int) {
        val isApp get() = marker in 0xE0..0xEF
    }

    class Parsed(
        val segments: List<Segment>,
        val scanStart: Int,
        /** Fin de l'image principale, marqueur EOI compris. */
        val end: Int,
        val width: Int,
        val height: Int,
    )

    fun parse(b: ByteArray): Parsed {
        if (b.size < 4 || u8(b, 0) != 0xFF || u8(b, 1) != 0xD8) unsupported("pas un JPEG")
        val segments = ArrayList<Segment>()
        var width = 0
        var height = 0
        var scanStart = -1
        var p = 2
        while (true) {
            if (p + 1 >= b.size || u8(b, p) != 0xFF) unsupported("structure inattendue")
            val marker = u8(b, p + 1)
            when {
                marker == 0xFF -> { p++; continue }
                marker == 0xD9 -> {
                    if (scanStart < 0 || width == 0 || height == 0) unsupported("image absente")
                    return Parsed(segments, scanStart, p + 2, width, height)
                }
            }
            if (p + 3 >= b.size) unsupported("fichier tronqué")
            val end = p + 2 + u16(b, p + 2)
            if (end > b.size || end < p + 4) unsupported("fichier tronqué")
            if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                height = u16(b, p + 5)
                width = u16(b, p + 7)
            }
            if (marker == 0xDA) {
                if (scanStart < 0) scanStart = p
                p = skipEntropyData(b, end)
            } else {
                if (scanStart < 0) segments += Segment(marker, p, end)
                p = end
            }
        }
    }

    private fun skipEntropyData(b: ByteArray, from: Int): Int {
        var p = from
        while (p + 1 < b.size) {
            if (b[p] == 0xFF.toByte()) {
                val m = u8(b, p + 1)
                if (m != 0 && m != 0xFF && m !in 0xD0..0xD7) return p
            }
            p++
        }
        unsupported("fichier tronqué")
    }

    /** [encoded] fournit les pixels, [original] fournit tout le reste. */
    fun replacePrimary(original: ByteArray, encoded: ByteArray): ByteArray {
        val o = parse(original)
        val e = parse(encoded)
        if (o.width != e.width || o.height != e.height) unsupported("dimensions différentes")

        // APP14 (Adobe) décrit le codage des couleurs de l'ancienne image : ne pas le reprendre.
        val head = o.segments.filter { (it.isApp && it.marker != 0xEE) || it.marker == 0xFE }
        val tables = e.segments.filter { !it.isApp && it.marker != 0xFE }
        val tail = original.size - o.end
        val primarySize = 2 + head.sumOf { it.end - it.start } + tables.sumOf { it.end - it.start } +
            (e.end - e.scanStart)
        val out = ByteArray(primarySize + tail)
        out[0] = 0xFF.toByte()
        out[1] = 0xD8.toByte()
        var p = 2
        fun copy(src: ByteArray, start: Int, end: Int) {
            src.copyInto(out, p, start, end)
            p += end - start
        }
        for (s in head) {
            val at = p
            copy(original, s.start, s.end)
            if (isMpf(original, s)) patchMpf(out, at, s.end - s.start, s.start, o.end, primarySize)
        }
        for (s in tables) copy(encoded, s.start, s.end)
        copy(encoded, e.scanStart, e.end)
        check(p == primarySize)
        copy(original, o.end, original.size)
        return out
    }

    /** Vérifie que rien d'autre que l'image principale n'a changé. Renvoie la première anomalie. */
    fun findDifference(original: ByteArray, result: ByteArray): String? {
        val o = parse(original)
        val r = parse(result)
        if (o.width != r.width || o.height != r.height) return "dimensions"
        fun keep(b: ByteArray, p: Parsed) = p.segments
            .filter { it.isApp && it.marker != 0xEE && !isMpf(b, it) }
            .map { b.copyOfRange(it.start, it.end) }
        val a = keep(original, o)
        val c = keep(result, r)
        if (a.size != c.size || a.indices.any { !a[it].contentEquals(c[it]) }) return "métadonnées"
        if (original.size - o.end != result.size - r.end) return "données annexes"
        for (i in 0 until original.size - o.end) {
            if (original[o.end + i] != result[r.end + i]) return "données annexes"
        }
        return null
    }

    private fun isMpf(b: ByteArray, s: Segment) =
        s.marker == 0xE2 && s.end - s.start > 16 && matches(b, s.start + 4, "MPF\u0000")

    /**
     * L'index MPF donne la position des images suivantes, comptée depuis son propre en-tête :
     * il faut la recalculer quand l'image principale change de taille.
     */
    private fun patchMpf(out: ByteArray, at: Int, size: Int, oldAt: Int, oldEnd: Int, newEnd: Int) {
        val h = at + 8
        val limit = at + size
        val little = when {
            matches(out, h, "II") -> true
            matches(out, h, "MM") -> false
            else -> unsupported("index MPF illisible")
        }
        fun get16(i: Int) = if (little) u8(out, i) or (u8(out, i + 1) shl 8) else u16(out, i)
        fun get32(i: Int) = if (little) get16(i) or (get16(i + 2) shl 16) else (get16(i) shl 16) or get16(i + 2)
        fun put32(i: Int, v: Int) {
            for (k in 0..3) out[i + k] = (v ushr (if (little) 8 * k else 24 - 8 * k)).toByte()
        }
        fun need(ok: Boolean) { if (!ok) unsupported("index MPF illisible") }
        val ifd = h + get32(h + 4)
        need(ifd in h until limit - 2)
        val shift = (newEnd - at) - (oldEnd - oldAt)
        for (n in 0 until get16(ifd)) {
            val f = ifd + 2 + 12 * n
            need(f + 12 <= limit)
            if (get16(f) != 0xB002) continue
            val bytes = get32(f + 4)
            val entries = h + get32(f + 8)
            need(bytes % 16 == 0 && entries >= h && entries + bytes <= limit)
            for (i in 0 until bytes / 16) {
                val entry = entries + 16 * i
                if (i == 0) put32(entry + 4, get32(entry + 4) + newEnd - oldEnd)
                else if (get32(entry + 8) != 0) put32(entry + 8, get32(entry + 8) + shift)
            }
        }
    }

    class Extras(val hasGainMap: Boolean, val motionVideoBytes: Long, val primaryBytes: Long)

    /** Repère la carte de luminosité et la vidéo intégrée, d'après le XMP. */
    fun extras(b: ByteArray): Extras {
        val p = parse(b)
        val xmp = p.segments
            .filter { it.marker == 0xE1 && matches(b, it.start + 4, XMP_ID) }
            .joinToString("") { String(b, it.start + 4 + XMP_ID.length, it.end - it.start - 4 - XMP_ID.length, Charsets.UTF_8) }
        val tail = (b.size - p.end).toLong()
        val items = Regex("<Container:Item\\b[^>]*>").findAll(xmp).map { it.value }
        val motion = items.firstOrNull { it.contains("Semantic=\"MotionPhoto\"") }
            ?.let { Regex("Length=\"(\\d+)\"").find(it) }
            ?: Regex("MicroVideoOffset=\"(\\d+)\"").find(xmp)
        val video = motion?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it in 1..tail } ?: 0
        return Extras(items.any { it.contains("Semantic=\"GainMap\"") } && tail > 0, video, p.end.toLong())
    }

    /**
     * Retire la vidéo d'une photo animée. Le reste du fichier ne bouge pas : la mention de la vidéo
     * dans le XMP est effacée par des espaces, pour que l'image reste une photo HDR ordinaire.
     */
    fun removeMotion(b: ByteArray): ByteArray {
        val video = extras(b).motionVideoBytes.toInt()
        if (video == 0) return b
        val out = b.copyOf(b.size - video)
        for (s in parse(b).segments) {
            if (s.marker != 0xE1 || !matches(b, s.start + 4, XMP_ID)) continue
            val from = s.start + 4 + XMP_ID.length
            fun blank(m: MatchResult) = " ".repeat(m.value.length)
            val text = String(b, from, s.end - from, Charsets.ISO_8859_1)
                .replace(Regex("<rdf:li\\b[^>]*>\\s*<Container:Item\\b[^>]*Semantic=\"MotionPhoto\"[^>]*(/>|>\\s*</Container:Item>)\\s*</rdf:li>"), ::blank)
                .replace(Regex("\\b\\w+:(MotionPhoto|MicroVideo)(Version|Offset|PresentationTimestampUs)?=\"[^\"]*\""), ::blank)
            text.toByteArray(Charsets.ISO_8859_1).copyInto(out, from)
        }
        if (extras(out).motionVideoBytes != 0L) unsupported("animation impossible à retirer proprement")
        return out
    }

    private const val XMP_ID = "http://ns.adobe.com/xap/1.0/\u0000"

    private fun matches(b: ByteArray, at: Int, s: String) =
        at + s.length <= b.size && s.indices.all { u8(b, at + it) == s[it].code }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun u16(b: ByteArray, i: Int) = (u8(b, i) shl 8) or u8(b, i + 1)
    private fun unsupported(why: String): Nothing = throw UnsupportedJpegException(why)
}
