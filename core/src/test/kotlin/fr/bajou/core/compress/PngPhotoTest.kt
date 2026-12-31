package fr.bajou.core.compress

import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Results are read back by Java's own PNG reader, so that both sides of `PngPhoto` cannot share a mistake. */
class PngPhotoTest {
    /** Text on a plain background, above a noisy photo. */
    private fun screen(type: Int = BufferedImage.TYPE_INT_ARGB) = BufferedImage(320, 480, type).apply {
        val g = createGraphics()
        g.color = Color(250, 248, 255); g.fillRect(0, 0, 320, 480)
        g.color = Color(40, 30, 60); g.fillRect(10, 20, 200, 12)
        val random = Random(1)
        for (y in 200 until 480) for (x in 0 until 320) setRGB(x, y, Color((x / 2 + random.nextInt(8)) % 256, (y / 3 + random.nextInt(8)) % 256, 90 + random.nextInt(8)).rgb)
        g.dispose()
    }

    private fun png(image: BufferedImage, interlaced: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("png").next()
        writer.output = ImageIO.createImageOutputStream(out)
        val settings = writer.defaultWriteParam.apply { if (interlaced) progressiveMode = ImageWriteParam.MODE_DEFAULT }
        writer.write(null, IIOImage(image, null, null), settings)
        (writer.output as javax.imageio.stream.ImageOutputStream).flush()
        return out.toByteArray()
    }

    private fun chunk(type: String, content: ByteArray): ByteArray {
        val body = type.toByteArray() + content
        fun int(v: Int) = ByteArray(4) { (v ushr (24 - 8 * it)).toByte() }
        return int(content.size) + body + int(CRC32().apply { update(body) }.value.toInt())
    }

    /** Right after the header, which always takes 33 bytes. */
    private fun ByteArray.plus(type: String, content: ByteArray) = copyOfRange(0, 33) + chunk(type, content) + copyOfRange(33, size)

    private fun image(png: ByteArray) = ImageIO.read(ByteArrayInputStream(png))

    /** Largest difference on one color of one pixel. */
    private fun distance(a: BufferedImage, b: BufferedImage): Int {
        assertEquals(a.width to a.height, b.width to b.height)
        var most = 0
        for (y in 0 until a.height) for (x in 0 until a.width) for (shift in listOf(0, 8, 16, 24)) {
            most = maxOf(most, abs((a.getRGB(x, y) ushr shift and 0xFF) - (b.getRGB(x, y) ushr shift and 0xFF)))
        }
        return most
    }

    @Test fun `no color goes further than the tolerance`() {
        val original = png(screen())
        val photo = PngPhoto.read(original)
        val sizes = listOf(0, 2, 4, 8).map { tolerance ->
            val lighter = photo.lighten(tolerance, thorough = true)
            assertTrue("$tolerance", distance(image(original), image(lighter)) <= tolerance)
            assertNull(photo.findDifference(PngPhoto.read(lighter), tolerance))
            lighter.size
        }
        assertEquals(sizes.sortedDescending(), sizes)
        assertTrue("$sizes", sizes[1] < sizes[0] * 0.7)
    }

    @Test fun `plain areas stay exact`() {
        val before = screen()
        val after = image(PngPhoto.read(png(before)).lighten(8, thorough = true))
        for (y in 0 until 199) for (x in 0 until 318) if (before.getRGB(x, y) == before.getRGB(x + 1, y) && before.getRGB(x, y) == before.getRGB(x, y + 1)) {
            assertEquals("$x $y", before.getRGB(x, y), after.getRGB(x, y))
        }
    }

    @Test fun `real transparency stays exact and a useless one goes`() {
        val glass = screen()
        for (x in 0 until 320) for (y in 200 until 300) glass.setRGB(x, y, glass.getRGB(x, y) and 0xFFFFFF or (x % 256 shl 24))
        val original = png(glass)
        val lighter = image(PngPhoto.read(original).lighten(4, thorough = true))
        for (y in 0 until 480) for (x in 0 until 320) assertEquals(glass.getRGB(x, y) ushr 24, lighter.getRGB(x, y) ushr 24)
        assertTrue(lighter.colorModel.hasAlpha())
        assertTrue(!image(PngPhoto.read(png(screen())).lighten(0, thorough = false)).colorModel.hasAlpha())
    }

    @Test fun `every kind of PNG is read`() {
        for (type in listOf(BufferedImage.TYPE_INT_RGB, BufferedImage.TYPE_BYTE_GRAY, BufferedImage.TYPE_BYTE_INDEXED, BufferedImage.TYPE_BYTE_BINARY, BufferedImage.TYPE_USHORT_GRAY)) {
            val original = png(screen(type))
            val after = image(PngPhoto.read(original).lighten(2, thorough = true)).raster
            // Not `getRGB`: Java brightens greys on the way.
            val before = image(original).raster
            for (y in 0 until 480) for (x in 0 until 320) for (band in 0 until before.numBands) {
                assertEquals("$type", before.getSample(x, y, band).toDouble(), after.getSample(x, y, band).toDouble(), 2.0)
            }
        }
        val original = png(screen(), interlaced = true)
        assertEquals("interlaced", 1, original[28].toInt())
        assertEquals(0, distance(image(original), image(PngPhoto.read(original).lighten(0, thorough = true))))
    }

    @Test fun `metadata is kept unless told otherwise`() {
        val rotated = byteArrayOf(77, 77, 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0)
        val text = "XML:com.adobe.xmp\u0000\u0000\u0000\u0000\u0000<x exif:GPSLatitude=\"48,51N\" xmp:Tool=\"a\"/>".toByteArray()
        val original = png(screen()).plus("iTXt", text).plus("eXIf", rotated)
        val photo = PngPhoto.read(original)
        fun result(metadata: Metadata) = String(photo.lighten(2, false, metadata).also { assertNull(photo.findDifference(PngPhoto.read(it), 2, metadata)) }, Charsets.ISO_8859_1)
        assertTrue(result(Metadata.Keep).let { String(text) in it && String(rotated, Charsets.ISO_8859_1) in it })
        assertTrue(result(Metadata.NoPlace).let { "GPSLatitude" !in it && "xmp:Tool" in it && "eXIf" in it })
        assertTrue("the orientation stays", result(Metadata.None).let { "xmp" !in it && "eXIf" in it })
        assertEquals("metadata", photo.findDifference(PngPhoto.read(photo.lighten(2, false, Metadata.None)), 2))
    }

    @Test fun `a wrong result is noticed`() {
        val photo = PngPhoto.read(png(screen()))
        assertNotNull(photo.findDifference(PngPhoto.read(photo.lighten(4, false)), 2))
        assertNotNull(photo.findDifference(PngPhoto.read(png(BufferedImage(320, 479, BufferedImage.TYPE_INT_RGB))), 2))
    }

    @Test fun `doubtful files are left alone`() {
        val good = png(screen())
        val broken = mapOf(
            "cut" to good.copyOf(good.size / 2), "damaged" to good.copyOf().also { it[good.size / 2] = (it[good.size / 2] + 1).toByte() },
            "followed by something" to good + byteArrayOf(1, 2, 3), "animated" to good.plus("acTL", ByteArray(8)), "JPEG" to byteArrayOf(-1, -40, -1, -32, 0, 0, 0, 0, 0, 0),
            "huge" to good.copyOf().also { it[17] = 2 }.let { it.copyOfRange(0, 8) + chunk("IHDR", it.copyOfRange(16, 29)) + it.copyOfRange(33, it.size) },
        )
        for ((name, file) in broken) assertEquals(name, SkipReason.UnsupportedFormat, assertThrows(name, SkippedException::class.java) { PngPhoto.read(file) }.reason)
    }
}
