package fr.bajou.core.details

import fr.bajou.core.JpegContainer
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.MediaKind
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fixtures were made by other tools (Pillow, FFmpeg, ExifInterface), so the app is not only checked against itself. */
class DetailsFileTest {
    private val biarritz = GeoPoint(43.4806, -1.5569)
    private val sydney = GeoPoint(-33.8568, 151.2153)
    private val evening = OffsetDateTime.parse("2025-12-31T23:59:58+01:00")
    private val both = DetailsChange(Change.To(evening), Change.To(sydney))

    private fun file(name: String) = checkNotNull(javaClass.getResourceAsStream(name)) { name }.use { it.readBytes() }
    private fun kind(name: String) = if (name.substringAfter('.') in setOf("mp4", "mov")) MediaKind.Video else MediaKind.Photo
    private fun read(name: String, bytes: ByteArray) = DetailsFile.read(ArraySource(bytes), kind(name))

    private fun edited(name: String, change: DetailsChange, bytes: ByteArray = file(name)): ByteArray {
        val source = ArraySource(bytes)
        val edit = DetailsFile.edit(source, kind(name), change)
        val result = EditedSource(source, edit).readAll()
        // To look at the results with other tools: -Dbajou.keep=<folder>
        System.getenv("BAJOU_KEEP")?.let { File(it, "${change.hashCode()}-$name").writeBytes(result) }
        return result
    }

    private val all = listOf("photo.jpg", "bare.jpg", "unsorted.jpg", "photo.png", "photo.heic", "no-place.heic", "end.mp4", "start.mp4", "iphone.mov")
    private val located = listOf("photo.jpg", "photo.heic", "end.mp4", "iphone.mov")

    @Test fun `reads what other tools wrote`() {
        for (name in located) {
            val details = read(name, file(name))
            assertTrue(name, details.place!!.distanceKm(biarritz) < 0.02)
            assertEquals(name, "2026-08-12T10:00", details.date!!.local.toString())
        }
        assertEquals("a photo without a zone does not pretend to know the exact time", null, read("photo.jpg", file("photo.jpg")).date!!.exact)
        assertEquals(Instant.parse("2026-08-12T10:00:00Z"), read("end.mp4", file("end.mp4")).date!!.exact)
        for (name in listOf("bare.jpg", "photo.png")) assertEquals(name, Details(null, null), read(name, file(name)))
    }

    @Test fun `lists what a video says of itself`() {
        val contents = DetailsFile.contents(ArraySource(file("iphone.mov")))
        assertEquals(1 to 0, contents.pictureTracks to contents.soundTracks)
        val labels = contents.labels.filter { it.type == VideoLabel.TEXT }.associate { it.name to String(it.value) }
        assertEquals("Apple", labels["com.apple.quicktime.make"])
        assertEquals("2026-08-12T12:00:00+0200", labels["com.apple.quicktime.creationdate"])
        assertEquals("+43.4806-001.5569+012.000/", labels["com.apple.quicktime.location.ISO6709"])
        assertEquals(0, DetailsFile.contents(ArraySource(file("end.mp4"))).labels.size)
    }

    @Test fun `writes a date and a place in every format, as often as needed`() {
        for (name in all) {
            var bytes = edited(name, both)
            assertEquals(name, evening.toInstant(), read(name, bytes).date!!.exact)
            assertTrue(name, read(name, bytes).place!!.distanceKm(sydney) < 0.02)
            val size = bytes.size
            repeat(3) { bytes = edited(name, DetailsChange(place = Change.To(if (it % 2 == 0) biarritz else sydney)), bytes) }
            assertTrue(name, read(name, bytes).place!!.distanceKm(biarritz) < 0.02)
            assertEquals("$name does not grow each time", size, bytes.size)
        }
    }

    @Test fun `accepts Exif entries in any order, as Android apps such as Snapchat write them`() {
        // Android's own ExifInterface does not sort them.
        val result = edited("unsorted.jpg", DetailsChange(place = Change.To(biarritz)))
        assertEquals(read("unsorted.jpg", file("unsorted.jpg")).date, read("unsorted.jpg", result).date)
        for (kept in listOf("Google", "Pixel 9", "Snapchat")) assertTrue(kept, String(result, Charsets.ISO_8859_1).contains(kept))
    }

    @Test fun `keeps an entry written twice`() {
        val twice = file("unsorted.jpg")
        // The model becomes a second maker.
        val at = twice.indices.first { twice[it] == 1.toByte() && twice[it + 1] == 0x10.toByte() && twice[it + 2] == 0.toByte() && twice[it + 3] == 2.toByte() }
        twice[at + 1] = 0x0F
        val result = String(edited("unsorted.jpg", both, twice), Charsets.ISO_8859_1)
        for (kept in listOf("Google", "Pixel 9")) assertTrue(kept, result.contains(kept))
    }

    @Test fun `changing one leaves the other`() {
        for (name in located) {
            val before = read(name, file(name))
            assertEquals(name, before.date, read(name, edited(name, DetailsChange(place = Change.To(sydney)))).date)
            assertEquals(name, before.place, read(name, edited(name, DetailsChange(date = Change.To(evening)))).place)
        }
    }

    @Test fun `a removed place leaves no trace in the file`() {
        for (name in located) {
            val source = file(name)
            val result = edited(name, DetailsChange(place = Change.Remove))
            assertNull(name, read(name, result).place)
            assertEquals(name, read(name, source).date, read(name, result).date)
            assertFalse(name, String(result, Charsets.ISO_8859_1).contains("43.48"))
            assertEquals("$name: nothing left to remove", 0, DetailsFile.edit(ArraySource(result), kind(name), DetailsChange(place = Change.Remove)).writes.size)
        }
    }

    @Test fun `removes a date`() {
        for (name in located) {
            val result = edited(name, DetailsChange(date = Change.Remove))
            assertNull(name, read(name, result).date)
            assertEquals(name, read(name, file(name)).place, read(name, result).place)
        }
    }

    @Test fun `a video gets a few writes, whatever its size`() {
        val video = file("start.mp4")
        val edit = DetailsFile.edit(ArraySource(video), MediaKind.Video, both)
        assertTrue(edit.writes.sumOf { it.bytes.size } < 4_000)
        val mdat = String(video, Charsets.ISO_8859_1).indexOf("mdat")
        assertArrayEquals("images do not move", video.copyOfRange(mdat, video.size), edited("start.mp4", both).copyOfRange(mdat, video.size))
    }

    @Test fun `keeps the private notes of the camera where they were`() {
        val result = JpegContainer.exif(edited("photo.jpg", both))!!
        val before = JpegContainer.exif(file("photo.jpg"))!!
        val text = "maker-private"
        assertEquals(String(before, Charsets.ISO_8859_1).indexOf(text), String(result, Charsets.ISO_8859_1).indexOf(text))
    }

    private fun app1(content: ByteArray) = byteArrayOf(-1, 0xE1.toByte(), ((content.size + 2) shr 8).toByte(), (content.size + 2).toByte()) + content

    /** The photo, then a short video, as phones store motion photos. */
    private fun motionPhoto(xmp: String): ByteArray {
        val plain = file("photo.jpg")
        return plain.copyOf(2) + app1("http://ns.adobe.com/xap/1.0/\u0000$xmp".toByteArray()) + plain.copyOfRange(2, plain.size) + file("end.mp4")
    }

    @Test fun `also erases the place from the text data and from the video of a motion photo`() {
        val size = file("end.mp4").size
        val xmp = """<x GCamera:MicroVideoOffset="$size" exif:GPSLatitude="43,28.8N" tiff:Make="Google"><exif:GPSLongitude>1,33.4W</exif:GPSLongitude><xmp:CreateDate>2026</xmp:CreateDate></x>"""
        val source = motionPhoto(xmp)
        val result = edited("photo.jpg", DetailsChange(place = Change.Remove), source)
        val text = String(result, Charsets.ISO_8859_1)
        for (trace in listOf("43,28", "1,33.4", "43.48", "GPSL")) assertFalse(trace, text.contains(trace))
        assertTrue(text.contains("tiff:Make=\"Google\"") && text.contains("<xmp:CreateDate>2026"))
        val video = result.copyOfRange(result.size - size, result.size)
        assertEquals(size.toLong(), JpegContainer.extras(result).motionVideoBytes)
        assertNull(read("end.mp4", video).place)
        assertEquals(read("end.mp4", file("end.mp4")).date, read("end.mp4", video).date)
    }

    @Test fun `damaged or unknown files are skipped, never changed`() {
        for (name in listOf("photo.gif" to "GIF89a".toByteArray() + ByteArray(50), "empty.jpg" to ByteArray(0))) {
            assertThrows(name.first, SkippedFileException::class.java) { edited(name.first, both, name.second) }
        }
        val random = Random(7)
        for (name in all) repeat(300) {
            val bytes = file(name)
            repeat(4) { bytes[random.nextInt(bytes.size)] = random.nextInt().toByte() }
            val cut = if (it % 3 == 0) bytes.copyOf(random.nextInt(bytes.size)) else bytes
            try { edited(name, both, cut) } catch (_: SkippedFileException) {}
        }
    }

    @Test fun `an edit is only the difference`() {
        val old = ByteArray(1_000) { it.toByte() }
        fun apply(new: ByteArray) = FileEdit.between(old, new).also { assertArrayEquals(new, EditedSource(ArraySource(old), it).readAll()) }
        assertEquals(1, apply(old.copyOf().also { it[500] = 0 }).writes.single().bytes.size)
        assertTrue(apply(old.copyOf()).isEmpty)
        apply(old.copyOf(900)); apply(old + 1); apply(old.copyOf(10) + old)
        val parts = EditedSource(ArraySource(old), FileEdit.between(old, old.copyOf(1_200)))
        val out = ByteArrayOutputStream()
        for (at in 0 until 1_200 step 7) out.write(parts.read(at.toLong(), minOf(7, 1_200 - at)))
        assertArrayEquals(old.copyOf(1_200), out.toByteArray())
    }
}
