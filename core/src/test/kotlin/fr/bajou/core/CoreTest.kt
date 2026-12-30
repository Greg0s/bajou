package fr.bajou.core

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private fun jpeg(quality: Float, progressive: Boolean = false, w: Int = 160, h: Int = 120): ByteArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val r = Random(1)
        for (y in 0 until h) for (x in 0 until w) image.setRGB(x, y, (x * 255 / w shl 16) or (y * 255 / h shl 8) or r.nextInt(60))
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val param = writer.defaultWriteParam
        param.compressionMode = ImageWriteParam.MODE_EXPLICIT
        param.compressionQuality = quality
        if (progressive) param.progressiveMode = ImageWriteParam.MODE_DEFAULT
        writer.output = ImageIO.createImageOutputStream(out)
        writer.write(null, IIOImage(image, null, null), param)
        (writer.output as javax.imageio.stream.ImageOutputStream).flush()
        return out.toByteArray()
    }

    private fun app(marker: Int, payload: ByteArray): ByteArray {
        val n = payload.size + 2
        return byteArrayOf(-1, marker.toByte(), (n shr 8).toByte(), n.toByte()) + payload
    }

    private fun mpf(order: ByteOrder, primarySize: Int, secondOffset: Int, secondSize: Int): ByteArray {
        val b = ByteBuffer.allocate(8 + 2 + 12 + 4 + 32).order(order)
        b.put((if (order == ByteOrder.LITTLE_ENDIAN) "II" else "MM").toByteArray()).putShort(42).putInt(8)
        b.putShort(1).putShort(0xB002.toShort()).putShort(7).putInt(32).putInt(26).putInt(0)
        b.putInt(0x030000).putInt(primarySize).putInt(0).putInt(0)
        b.putInt(0).putInt(secondSize).putInt(secondOffset).putInt(0)
        return "MPF\u0000".toByteArray() + b.array()
    }

    private val video = ByteArray(5000) { (it * 7).toByte() }
    private val gain = jpeg(0.8f, w = 40, h = 30)

    private fun phonePhoto(order: ByteOrder, progressive: Boolean = false): ByteArray {
        val plain = jpeg(0.98f, progressive)
        val xmp = "http://ns.adobe.com/xap/1.0/\u0000<x GCamera:MotionPhoto=\"1\" GCamera:MotionPhotoPresentationTimestampUs=\"5\">" +
            "<rdf:li><Container:Item Item:Semantic=\"Primary\"/></rdf:li>" +
            "<rdf:li><Container:Item Item:Semantic=\"GainMap\" Item:Length=\"${gain.size}\"/></rdf:li>" +
            "<rdf:li rdf:parseType=\"Resource\">\n<Container:Item Item:Semantic=\"MotionPhoto\" Item:Length=\"${video.size}\"/>\n</rdf:li></x>"
        val before = app(0xE1, "Exif\u0000\u0000MM\u0000*date and place".toByteArray()) + app(0xE1, xmp.toByteArray())
        val mpfSize = app(0xE2, mpf(order, 0, 0, 0)).size
        val primary = plain.size + before.size + mpfSize
        val header = 2 + before.size + 8
        return plain.copyOf(2) + before + app(0xE2, mpf(order, primary, primary - header, gain.size)) +
            plain.copyOfRange(2, plain.size) + gain + video
    }

    @Test fun `keeps metadata, HDR and motion, and moves the index`() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) for (progressive in listOf(false, true)) {
            val original = phonePhoto(order, progressive)
            val result = JpegContainer.replacePrimary(original, jpeg(0.5f))
            assertTrue(result.size < original.size)
            assertNull(JpegContainer.findDifference(original, result))
            val extras = JpegContainer.extras(result)
            assertTrue(extras.hasGainMap)
            assertEquals(video.size.toLong(), extras.motionVideoBytes)
            // The index must lead exactly to the second picture.
            val at = String(result, Charsets.ISO_8859_1).indexOf("MPF\u0000") + 4
            val b = ByteBuffer.wrap(result).order(order)
            val primary = b.getInt(at + 26 + 4)
            val second = at + b.getInt(at + 26 + 16 + 8)
            assertEquals(JpegContainer.parse(result).end, primary)
            assertArrayEquals(gain, result.copyOfRange(second, second + gain.size))
            assertNotNull(ImageIO.read(result.inputStream()))
        }
    }

    @Test fun `knows the weight of the photo before writing it`() {
        val original = phonePhoto(ByteOrder.BIG_ENDIAN)
        val picture = jpeg(0.5f)
        val expected = JpegContainer.bytesBesidesPicture(original) + picture.size
        // The header of the new picture is dropped: a few bytes only.
        assertTrue(expected - JpegContainer.replacePrimary(original, picture).size in 0..40)
        assertTrue(JpegContainer.bytesBesidesPicture(original) > gain.size + video.size)
    }

    @Test fun `removes motion without touching HDR`() {
        val original = phonePhoto(ByteOrder.BIG_ENDIAN)
        val still = JpegContainer.removeMotion(original)
        assertEquals(original.size - video.size, still.size)
        val extras = JpegContainer.extras(still)
        assertTrue(extras.hasGainMap)
        assertEquals(0L, extras.motionVideoBytes)
        assertFalse(String(still, Charsets.ISO_8859_1).contains("MotionPhoto"))
        assertArrayEquals(gain, still.copyOfRange(still.size - gain.size, still.size))
        assertSame(still, JpegContainer.removeMotion(still))
        assertNull(JpegContainer.findDifference(still, JpegContainer.replacePrimary(still, jpeg(0.5f))))
    }

    @Test fun `fine noise does not dominate the score, real damage does`() {
        val r = Random(3)
        val scene = List(9) { IntArray(64 * 64) { i -> 60 + (i % 64 / 16 * 40) } }
        val noisy = scene.map { t -> IntArray(t.size) { t[it] + r.nextInt(-5, 6) } }
        val fine = Quality.perceived(noisy, scene, 64)
        assertTrue(fine > noisy.indices.minOf { Quality.ssim(noisy[it], scene[it], 64, 64) })
        val broken = scene.mapIndexed { i, t -> if (i == 4) IntArray(t.size) { 100 } else t }
        assertTrue(Quality.perceived(scene, broken, 64) < 0.98)
        assertEquals(1.0, Quality.perceived(scene, scene, 64), 1e-9)
    }

    @Test fun `refuses a truncated file or another size`() {
        val original = phonePhoto(ByteOrder.BIG_ENDIAN)
        assertThrows(UnsupportedJpegException::class.java) { JpegContainer.replacePrimary(original, jpeg(0.5f, w = 80)) }
        assertThrows(UnsupportedJpegException::class.java) { JpegContainer.parse(jpeg(0.5f).copyOf(900)) }
        assertThrows(UnsupportedJpegException::class.java) { JpegContainer.parse(ByteArray(50)) }
    }

    @Test fun `detects changed metadata`() {
        val original = phonePhoto(ByteOrder.BIG_ENDIAN)
        val result = JpegContainer.replacePrimary(original, jpeg(0.5f))
        result[20] = (result[20] + 1).toByte()
        assertEquals("metadata", JpegContainer.findDifference(original, result))
    }

    @Test fun `ssim and quality search`() {
        val a = IntArray(64 * 64) { (it * 31) % 255 }
        assertEquals(1.0, Quality.ssim(a, a, 64, 64), 1e-9)
        assertTrue(Quality.ssim(a, IntArray(a.size) { 128 }, 64, 64) < 0.5)
        assertEquals(73, Quality.lowestQuality(50..95, 0.73) { it / 100.0 })
        assertEquals(95, Quality.lowestQuality(50..95, 2.0) { it / 100.0 })
    }

    /** A real Exif block: orientation, size and GPS, in both byte orders. */
    private fun exif(order: ByteOrder): ByteArray {
        val b = ByteBuffer.allocate(200).order(order)
        fun entry(tag: Int, type: Int, count: Int, value: Int) {
            b.putShort(tag.toShort()).putShort(type.toShort()).putInt(count)
            if (type == 3) b.putShort(value.toShort()).putShort(0) else b.putInt(value)
        }
        b.put((if (order == ByteOrder.LITTLE_ENDIAN) "II" else "MM").toByteArray()).putShort(42).putInt(8)
        b.putShort(3); entry(0x0112, 3, 1, 6); entry(0x8769, 4, 1, 60); entry(0x8825, 4, 1, 100); b.putInt(0)
        b.position(60); b.putShort(2); entry(0xA002, 4, 1, 160); entry(0xA003, 3, 1, 120); b.putInt(0)
        b.position(100); b.putShort(2); entry(1, 2, 2, 0x4E004E00); entry(2, 5, 3, 140); b.putInt(0)
        b.position(140); repeat(6) { b.putInt(0x12345678) }
        return "Exif\u0000\u0000".toByteArray() + b.array()
    }

    private fun datedPhoto(order: ByteOrder): ByteArray {
        val plain = phonePhoto(order)
        val parsed = JpegContainer.parse(plain)
        val fake = parsed.segments.first { it.marker == 0xE1 }
        val real = app(0xE1, exif(order))
        val xmp = "xmp:CreateDate=\"2026-08-12T10:00:00\" exif:GPSLatitude=\"43,28N\" "
        val rest = String(plain, fake.end, plain.size - fake.end, Charsets.ISO_8859_1).replaceFirst("<x GCamera", "<x ${xmp}GCamera")
        val growth = real.size - (fake.end - fake.start) + xmp.length
        val out = (String(plain, 0, 2, Charsets.ISO_8859_1) + String(real, Charsets.ISO_8859_1) + rest).toByteArray(Charsets.ISO_8859_1)
        // Both blocks grew: fix the length of the XMP, then the size of the main picture in the index.
        val broken = String(out, Charsets.ISO_8859_1).indexOf("http://ns.adobe.com/xap/1.0/") - 4
        val length = ((out[broken + 2].toInt() and 0xFF) shl 8 or (out[broken + 3].toInt() and 0xFF)) + xmp.length
        out[broken + 2] = (length shr 8).toByte(); out[broken + 3] = length.toByte()
        val at = String(out, Charsets.ISO_8859_1).indexOf("MPF\u0000") + 4
        val index = ByteBuffer.wrap(out).order(order)
        index.putInt(at + 30, index.getInt(at + 30) + growth)
        return out
    }

    private fun secondPicture(b: ByteArray, order: ByteOrder): ByteArray {
        val at = String(b, Charsets.ISO_8859_1).indexOf("MPF\u0000") + 4
        val index = ByteBuffer.wrap(b).order(order)
        assertEquals("size of the main picture", JpegContainer.parse(b).end, index.getInt(at + 30))
        val from = at + index.getInt(at + 50)
        return b.copyOfRange(from, from + gain.size)
    }

    private val orders = listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)
    private fun String.bytes() = toByteArray(Charsets.ISO_8859_1)
    private fun ByteArray.text() = String(this, Charsets.ISO_8859_1)

    @Test fun `removes the place and nothing else`() {
        for (order in orders) {
            val original = datedPhoto(order)
            assertArrayEquals(gain, secondPicture(original, order))
            val result = JpegContainer.removePlace(original)
            assertEquals(original.size, result.size)
            assertFalse(result.text().contains("GPSLatitude"))
            val number = ByteBuffer.allocate(4).order(order).putInt(0x12345678).array().text()
            assertTrue(original.text().contains(number))
            assertFalse(result.text().contains(number))
            assertTrue(result.text().contains("2026-08-12T10:00:00"))
            assertArrayEquals(gain, secondPicture(result, order))
            assertEquals(video.size.toLong(), JpegContainer.extras(result).motionVideoBytes)
        }
    }

    @Test fun `removes the place written in the motion video`() {
        val place = byteArrayOf(0, 0, 0, 30) + "\u00A9xyz".bytes() + byteArrayOf(0, 18, 0x15, 0xC7.toByte()) + "+43.4800-001.5600/".bytes()
        place.copyInto(video, 1000)
        val result = JpegContainer.removePlace(datedPhoto(ByteOrder.BIG_ENDIAN))
        assertFalse(result.text().contains("\u00A9xyz"))
        assertEquals("free", result.copyOfRange(result.size - video.size + 1004, result.size - video.size + 1008).text())
    }

    @Test fun `without metadata, only orientation and HDR stay`() {
        for (order in orders) {
            val result = JpegContainer.removeMetadata(datedPhoto(order))
            assertFalse(result.text().contains("2026-08-12"))
            assertFalse(result.text().contains("GPS"))
            assertTrue(result.text().contains(ExifBytes.onlyOrientation(6).text()))
            assertTrue(JpegContainer.extras(result).hasGainMap)
            assertEquals(0L, JpegContainer.extras(result).motionVideoBytes)
            assertArrayEquals(gain, secondPicture(result, order))
            assertNotNull(ImageIO.read(result.inputStream()))
        }
    }

    @Test fun `removes HDR and keeps motion`() {
        val result = JpegContainer.removeHdr(datedPhoto(ByteOrder.LITTLE_ENDIAN))
        val extras = JpegContainer.extras(result)
        assertFalse(extras.hasGainMap)
        assertFalse(result.text().contains("MPF\u0000"))
        assertArrayEquals(video, result.copyOfRange(result.size - video.size, result.size))
        assertEquals(extras.primaryBytes + video.size, result.size.toLong())
    }

    @Test fun `a smaller picture updates the Exif size`() {
        for (order in orders) {
            val prepared = JpegContainer.updateExifSize(datedPhoto(order), 80, 60)
            val result = JpegContainer.replacePrimary(prepared, jpeg(0.7f, w = 80, h = 60), resized = true)
            assertNull(JpegContainer.findDifference(prepared, result))
            assertEquals(80, JpegContainer.parse(result).width)
            val exif = ByteBuffer.wrap(result).order(order)
            val at = result.text().indexOf("Exif\u0000\u0000") + 6
            assertEquals(80, exif.getInt(at + 60 + 2 + 8))
            assertEquals(60, exif.getShort(at + 60 + 2 + 12 + 8).toInt())
            assertArrayEquals(gain, secondPicture(result, order))
        }
    }
}
