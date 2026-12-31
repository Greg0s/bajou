package fr.bajou.core.compress

import fr.bajou.core.details.ArraySource
import fr.bajou.core.details.DetailsFile
import fr.bajou.core.media.MediaKind
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

/** `iphone.heic` was drawn for this test, laid out as iPhones do. `lighter.tiles` holds the same picture, encoded again. */
class HeicPhotoTest {
    private fun file(name: String) = javaClass.getResourceAsStream(name)!!.use { it.readBytes() }
    private val original = file("iphone.heic")
    private val photo = HeicPhoto.read(original)
    private val tiles = ByteBuffer.wrap(file("lighter.tiles")).let { all -> buildList { while (all.hasRemaining()) add(ByteArray(all.int).also(all::get)) } }

    private fun details(b: ByteArray) = DetailsFile.read(ArraySource(b), MediaKind.Photo)
    private fun ByteArray.text() = String(this, Charsets.ISO_8859_1)
    private fun ByteArray.with(from: String, to: String) = text().also { assertTrue(from in it) }.replace(from, to).toByteArray(Charsets.ISO_8859_1)
    private fun refusal(b: ByteArray) = assertThrows(SkippedException::class.java) { HeicPhoto.read(b) }.also { assertEquals(SkipReason.UnsupportedFormat, it.reason) }.message!!

    @Test fun `reads how the picture is cut`() {
        assertEquals(listOf(400, 240, 256, 256, 2), photo.run { listOf(width, height, tileWidth, tileHeight, columns) })
        assertEquals(H265.Colors(fullRange = true, matrix = 6), photo.colors)
        assertTrue(HeicPhoto.isHeic(original))
        assertFalse(HeicPhoto.isHeic(ByteArray(100)))
    }

    @Test fun `only the picture changes`() {
        val lighter = photo.replacePicture(tiles)
        assertTrue("${original.size} to ${lighter.size}", lighter.size < original.size)
        val written = HeicPhoto.read(lighter)
        assertNull(photo.findDifference(written))
        assertEquals(details(original), details(lighter))
        assertNotNull(details(lighter).place)
        assertEquals(photo.bytesBesidesPicture.toDouble(), written.bytesBesidesPicture.toDouble(), 10.0)
        // Doing it again gives the same file: nothing piles up.
        assertArrayEquals(lighter, written.replacePicture(tiles))
    }

    @Test fun `removes the place, or everything`() {
        val noPlace = photo.replacePicture(tiles, Metadata.NoPlace)
        assertNull(photo.findDifference(HeicPhoto.read(noPlace), Metadata.NoPlace))
        assertNull(details(noPlace).place)
        assertEquals(details(original).date, details(noPlace).date)
        assertFalse("GPSLatitude" in noPlace.text())
        val none = photo.replacePicture(tiles, Metadata.None)
        assertNull(details(none).place)
        assertNull(details(none).date)
        assertFalse("iPhone 15" in none.text() || "2026-08-12" in none.text())
        assertTrue("HDR needs this one", "HDRGainMapVersion=\"65536\"" in none.text())
    }

    @Test fun `sees what a lighter photo lost`() {
        val lighter = photo.replacePicture(tiles)
        fun difference(b: ByteArray) = photo.findDifference(HeicPhoto.read(b))
        assertEquals("Exif", difference(lighter.with("iPhone 15", "iPhone 16")))
        assertEquals("mime", difference(lighter.with("65536", "65537")))
        assertTrue(difference(lighter.with("hdrgainmap", "hdrgainmop"))!!.startsWith("properties"))
        assertEquals("hvc1", difference(lighter.copyOf().also { it[lighter.text().indexOf("HDRGainMap:HDR") - 800] = 7 }))
        assertNotNull(difference(photo.unturned()))
    }

    @Test fun `the gain map keeps its own coding when it was shared with the tiles`() {
        // The gain map now points to the coding of the tiles, 2, instead of its own, 7.
        val at = original.text().indexOf("ipma") + 12
        val links = original.copyOfRange(at, original.size).text()
        val shared = original.copyOf().also { it[at + links.indexOf("\u0087\u0008\u0085\u0089")] = 0x82.toByte() }
        val before = HeicPhoto.read(shared)
        assertNull(before.findDifference(HeicPhoto.read(before.replacePicture(tiles))))
    }

    @Test fun `leaves alone what it does not know`() {
        assertTrue("sequence" in refusal(original + byteArrayOf(0, 0, 0, 8) + "moov".toByteArray()))
        assertTrue("imir" in refusal(original.with("irot", "imir")))
        val ten = original.text().indexOf("hvcC") + 4
        assertTrue("8 bits" in refusal(original.copyOf().also { it[ten + 17] = 0xFA.toByte() }))
        assertTrue("iovl" in refusal(original.with("grid", "iovl")))
        val more = original.copyOf(original.size + 200).also { it.fill(1, original.size) }
        val mdat = original.text().indexOf("mdat") - 4
        ByteBuffer.wrap(more).putInt(mdat, more.size - mdat)
        assertTrue("200 unknown" in refusal(more))
        assertThrows(SkippedException::class.java) { HeicPhoto.read(original.copyOf(original.size - 100)) }
    }

    @Test fun `a picture that needs another one is refused`() {
        val broken = tiles[0].copyOf().also { b -> b[b.text().indexOf("\u0000\u0000\u0001\u0026") + 3] = 2 }
        assertThrows(SkippedException::class.java) { photo.replacePicture(listOf(tiles[0], broken)) }
    }
}
