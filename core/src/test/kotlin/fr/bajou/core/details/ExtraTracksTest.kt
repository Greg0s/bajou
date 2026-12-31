package fr.bajou.core.details

import org.junit.Assert.*
import org.junit.Test

/** `extras.mp4` has subtitles and a time code. The other two are its picture and sound only, with another clock, index last or first. */
class ExtraTracksTest {
    private class Memory(var bytes: ByteArray) : EditableFile {
        override val size get() = bytes.size.toLong()
        override fun read(offset: Long, count: Int) = ArraySource(bytes).read(offset, count)
        override fun write(offset: Long, bytes: ByteArray) {
            if (offset + bytes.size > size) this.bytes = this.bytes.copyOf(offset.toInt() + bytes.size)
            bytes.copyInto(this.bytes, offset.toInt())
        }
        override fun resize(size: Long) { bytes = bytes.copyOf(size.toInt()) }
        override fun sync() {}
    }

    private fun file(name: String) = javaClass.getResourceAsStream(name)!!.use { it.readBytes() }
    private val source = ArraySource(file("extras.mp4"))

    @Test fun `the extra tracks follow, whatever the place of the index`() {
        assertTrue(ExtraTracks.bytes(source) in 1..200)
        for (name in listOf("plain.mp4", "plain-front.mp4")) {
            val target = Memory(file(name))
            assertEquals(0, ExtraTracks.bytes(target))
            assertFalse(ExtraTracks.same(source, target))
            ExtraTracks.copy(source, target)
            assertTrue(name, ExtraTracks.same(source, target))
            assertEquals("picture and sound are still found", 1 to 1, DetailsFile.contents(target).let { it.pictureTracks to it.soundTracks })
        }
    }

    @Test fun `a video without extra tracks does not change`() {
        val target = Memory(file("plain.mp4"))
        ExtraTracks.copy(ArraySource(file("plain-front.mp4")), target)
        assertArrayEquals(file("plain.mp4"), target.bytes)
    }

    @Test fun `a changed track is noticed`() {
        val target = Memory(file("plain.mp4"))
        ExtraTracks.copy(source, target)
        val at = String(target.bytes, Charsets.ISO_8859_1).lastIndexOf("move 2")
        target.bytes[at] = 'M'.code.toByte()
        assertFalse(ExtraTracks.same(source, target))
    }

    @Test fun `a damaged track is refused before anything is written`() {
        val bytes = file("extras.mp4")
        val at = String(bytes, Charsets.ISO_8859_1).lastIndexOf("stsz")
        bytes[at + 8] = 0x7F
        val target = Memory(file("plain.mp4"))
        assertThrows(SkippedFileException::class.java) { ExtraTracks.copy(ArraySource(bytes), target) }
        assertArrayEquals(file("plain.mp4"), target.bytes)
    }
}
