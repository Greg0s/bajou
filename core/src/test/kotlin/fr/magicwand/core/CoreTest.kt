package fr.magicwand.core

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
        val before = app(0xE1, "Exif\u0000\u0000MM\u0000*lieu et date".toByteArray()) + app(0xE1, xmp.toByteArray())
        val mpfSize = app(0xE2, mpf(order, 0, 0, 0)).size
        val primary = plain.size + before.size + mpfSize
        val header = 2 + before.size + 8
        return plain.copyOf(2) + before + app(0xE2, mpf(order, primary, primary - header, gain.size)) +
            plain.copyOfRange(2, plain.size) + gain + video
    }

    @Test fun `garde metadonnees, HDR et animation, et recale l'index`() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) for (progressive in listOf(false, true)) {
            val original = phonePhoto(order, progressive)
            val result = JpegContainer.replacePrimary(original, jpeg(0.5f))
            assertTrue(result.size < original.size)
            assertNull(JpegContainer.findDifference(original, result))
            val extras = JpegContainer.extras(result)
            assertTrue(extras.hasGainMap)
            assertEquals(video.size.toLong(), extras.motionVideoBytes)
            // L'index doit mener exactement à la deuxième image.
            val at = String(result, Charsets.ISO_8859_1).indexOf("MPF\u0000") + 4
            val b = ByteBuffer.wrap(result).order(order)
            val primary = b.getInt(at + 26 + 4)
            val second = at + b.getInt(at + 26 + 16 + 8)
            assertEquals(JpegContainer.parse(result).end, primary)
            assertArrayEquals(gain, result.copyOfRange(second, second + gain.size))
            assertNotNull(ImageIO.read(result.inputStream()))
        }
    }

    @Test fun `retire l'animation sans toucher au HDR`() {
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

    @Test fun `le bruit fin ne domine pas la mesure, une vraie degradation si`() {
        val r = Random(3)
        val scene = List(9) { IntArray(64 * 64) { i -> 60 + (i % 64 / 16 * 40) } }
        val noisy = scene.map { t -> IntArray(t.size) { t[it] + r.nextInt(-5, 6) } }
        val fine = Quality.perceived(noisy, scene, 64)
        assertTrue(fine > noisy.indices.minOf { Quality.ssim(noisy[it], scene[it], 64, 64) })
        val broken = scene.mapIndexed { i, t -> if (i == 4) IntArray(t.size) { 100 } else t }
        assertTrue(Quality.perceived(scene, broken, 64) < 0.98)
        assertEquals(1.0, Quality.perceived(scene, scene, 64), 1e-9)
    }

    @Test fun `refuse un fichier tronque ou d'une autre taille`() {
        val original = phonePhoto(ByteOrder.BIG_ENDIAN)
        assertThrows(UnsupportedJpegException::class.java) { JpegContainer.replacePrimary(original, jpeg(0.5f, w = 80)) }
        assertThrows(UnsupportedJpegException::class.java) { JpegContainer.parse(jpeg(0.5f).copyOf(900)) }
        assertThrows(UnsupportedJpegException::class.java) { JpegContainer.parse(ByteArray(50)) }
    }

    @Test fun `detecte une metadonnee modifiee`() {
        val original = phonePhoto(ByteOrder.BIG_ENDIAN)
        val result = JpegContainer.replacePrimary(original, jpeg(0.5f))
        result[20] = (result[20] + 1).toByte()
        assertEquals("métadonnées", JpegContainer.findDifference(original, result))
    }

    @Test fun `ssim et recherche de qualite`() {
        val a = IntArray(64 * 64) { (it * 31) % 255 }
        assertEquals(1.0, Quality.ssim(a, a, 64, 64), 1e-9)
        assertTrue(Quality.ssim(a, IntArray(a.size) { 128 }, 64, 64) < 0.5)
        assertEquals(73, Quality.lowestQuality(50..95, 0.73) { it / 100.0 })
        assertEquals(95, Quality.lowestQuality(50..95, 2.0) { it / 100.0 })
    }

    @Test fun `debit video`() {
        assertEquals(8_000_000, Quality.videoBitrate(1920, 1080, 30.0, 1.0))
        assertEquals(16_000_000, Quality.videoBitrate(2160, 3840, 30.0, 1.0))
    }
}
