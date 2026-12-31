package fr.bajou.core.compress

import java.io.ByteArrayOutputStream

/** The little that HEIC needs to know of an H.265 stream. */
object H265 {
    private const val VPS = 32
    private const val SPS = 33
    private const val PPS = 34

    /** How the numbers of a stream become colors, as H.265 numbers them (annex E.3.1). 2 means that it is not said. */
    data class Colors(val fullRange: Boolean, val primaries: Int = 2, val transfer: Int = 2, val matrix: Int = 2)

    /** Parameter sets, and the picture itself. */
    private class Units(val sets: Map<Int, ByteArray>, val picture: List<ByteArray>)

    /** Cuts a stream where 00 00 01 starts each unit. */
    private fun units(stream: ByteArray): Units {
        val starts = ArrayList<Int>()
        var i = 0
        while (i + 3 <= stream.size) {
            if (stream[i] == ZERO && stream[i + 1] == ZERO && stream[i + 2] == ONE) { starts += i + 3; i += 3 } else i++
        }
        val all = starts.mapIndexed { n, from ->
            var to = if (n + 1 < starts.size) starts[n + 1] - 3 else stream.size
            while (to > from && stream[to - 1] == ZERO) to--
            stream.copyOfRange(from, to)
        }.filter { it.size > 2 }
        return Units(all.filter { type(it) in VPS..PPS }.associateBy(::type), all.filter { type(it) < VPS })
    }

    private fun type(unit: ByteArray) = unit[0].toInt() shr 1 and 63

    /** The picture as HEIC stores it: a size before each unit, and the parameter sets kept apart. */
    fun picture(stream: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(stream.size)
        val picture = units(stream).picture
        // Only a picture that needs no other one can stand alone.
        if (picture.isEmpty() || picture.any { type(it) !in 19..20 }) broken("no picture")
        for (unit in picture) { out.write(int(unit.size)); out.write(unit) }
        return out.toByteArray()
    }

    /** The content of the `hvcC` box that goes with [picture]. */
    fun configuration(stream: ByteArray): ByteArray {
        val sets = units(stream).sets
        val sps = plain(sets[SPS] ?: broken("no parameters"))
        val out = ByteArrayOutputStream()
        out.write(1)
        // Profile and level, as they are in the parameters.
        out.write(sps, 3, 12)
        out.write(byteArrayOf(0xF0.toByte(), 0, 0xFC.toByte(), 0xFD.toByte(), 0xF8.toByte(), 0xF8.toByte(), 0, 0, 0x0F, 3))
        for (type in VPS..PPS) {
            val set = sets[type] ?: broken("no parameters")
            out.write(byteArrayOf((0x80 or type).toByte(), 0, 1, (set.size ushr 8).toByte(), set.size.toByte()))
            out.write(set)
        }
        return out.toByteArray()
    }

    /** The colors announced by an `hvcC` box, or null for anything but 8 bits per color with 4:2:0 subsampling. */
    fun colors(configuration: ByteArray): Colors? {
        fun at(i: Int) = configuration.getOrElse(i) { broken("short configuration") }.toInt() and 0xFF
        if (at(0) != 1 || at(16) and 3 != 1 || at(17) and 7 != 0 || at(18) and 7 != 0) return null
        var p = 23
        repeat(at(22)) {
            val type = at(p) and 63
            val count = at(p + 1) shl 8 or at(p + 2)
            p += 3
            repeat(count) {
                val size = at(p) shl 8 or at(p + 1)
                if (p + 2 + size > configuration.size) broken("short configuration")
                if (type == SPS) return colorsOf(plain(configuration.copyOfRange(p + 2, p + 2 + size)))
                p += 2 + size
            }
        }
        broken("no parameters")
    }

    /** Without the bytes added so that 00 00 01 never appears by chance. */
    private fun plain(unit: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(unit.size)
        for (i in unit.indices) if (!(i >= 2 && unit[i] == THREE && unit[i - 1] == ZERO && unit[i - 2] == ZERO)) out.write(unit[i].toInt())
        return out.toByteArray()
    }

    private class Bits(private val b: ByteArray, private var at: Int) {
        fun bit(): Int {
            if (at / 8 >= b.size) broken("short parameters")
            return (b[at / 8].toInt() shr (7 - at % 8) and 1).also { at++ }
        }
        fun flag() = bit() == 1
        fun bits(n: Int) = (0 until n).fold(0) { v, _ -> v shl 1 or bit() }
        fun skip(n: Int) { at += n }

        /** A number whose length depends on its value. */
        fun number(): Int {
            var zeros = 0
            while (!flag()) if (++zeros > 31) broken("wrong number")
            return ((1L shl zeros) - 1 + (bits(zeros).toLong() and 0xFFFFFFFFL)).toInt()
        }
    }

    /** Colors come at the very end of the parameters: everything before has to be read (H.265, 7.3.2.2). */
    private fun colorsOf(sps: ByteArray): Colors {
        val b = Bits(sps, 16 + 4)
        val layers = b.bits(3)
        b.skip(1 + 96)
        val present = List(layers) { b.flag() to b.flag() }
        if (layers > 0) b.skip(2 * (8 - layers))
        for ((profile, level) in present) b.skip((if (profile) 88 else 0) + (if (level) 8 else 0))
        b.number()
        if (b.number() == 3) b.skip(1)
        b.number(); b.number()
        if (b.flag()) repeat(4) { b.number() }
        b.number(); b.number()
        val orderBits = b.number() + 4
        repeat(if (b.flag()) layers + 1 else 1) { repeat(3) { b.number() } }
        repeat(6) { b.number() }
        if (b.flag() && b.flag()) skipScalingLists(b)
        b.skip(2)
        if (b.flag()) { b.skip(8); b.number(); b.number(); b.skip(1) }
        skipReferences(b)
        if (b.flag()) repeat(b.number()) { b.skip(orderBits + 1) }
        b.skip(2)
        if (!b.flag()) return Colors(fullRange = false)
        if (b.flag() && b.bits(8) == 255) b.skip(32)
        if (b.flag()) b.skip(1)
        if (!b.flag()) return Colors(fullRange = false)
        b.skip(3)
        val full = b.flag()
        if (!b.flag()) return Colors(full)
        return Colors(full, b.bits(8), b.bits(8), b.bits(8))
    }

    private fun skipScalingLists(b: Bits) {
        for (size in 0..3) for (list in 0 until 6 step if (size == 3) 3 else 1) {
            if (!b.flag()) b.number()
            else repeat(minOf(64, 1 shl (4 + 2 * size)) + if (size > 1) 1 else 0) { b.number() }
        }
    }

    private fun skipReferences(b: Bits) {
        var last = 0
        repeat(b.number()) { n ->
            last = if (n > 0 && b.flag()) {
                b.skip(1); b.number()
                (0..last).count { b.flag() || b.flag() }
            } else {
                val count = b.number() + b.number()
                if (count > 32) broken("wrong references")
                repeat(count) { b.number(); b.skip(1) }
                count
            }
        }
    }

    private fun int(v: Int) = ByteArray(4) { (v ushr (24 - 8 * it)).toByte() }
    private fun broken(why: String): Nothing = throw SkippedException(SkipReason.UnsupportedFormat, "H.265: $why")

    private const val ZERO: Byte = 0
    private const val ONE: Byte = 1
    private const val THREE: Byte = 3
}
