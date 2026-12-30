package fr.bajou.core.details

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SafeWriterTest {
    @get:Rule val folder = TemporaryFolder()
    private val old = ByteArray(1_000) { it.toByte() }
    private val writer by lazy { SafeWriter(folder.root) }

    private class PowerCut : Error()

    /** Fails, or stops the whole app, after [steps] operations. */
    private class Storage(var bytes: ByteArray, var steps: Int = Int.MAX_VALUE, val cut: Boolean = false, var lies: Boolean = false) : EditableFile {
        private fun step() { if (steps-- == 0) if (cut) throw PowerCut() else throw IOException("full") }
        override val size get() = bytes.size.toLong()
        override fun read(offset: Long, count: Int) = bytes.copyOfRange(offset.toInt(), offset.toInt() + count)
        override fun write(offset: Long, bytes: ByteArray) {
            step()
            if (offset + bytes.size > size) this.bytes = this.bytes.copyOf(offset.toInt() + bytes.size)
            bytes.copyInto(this.bytes, offset.toInt())
            if (lies) { this.bytes[offset.toInt()]++; lies = false }
        }
        override fun resize(size: Long) { step(); bytes = bytes.copyOf(size.toInt()) }
        override fun sync() = step()
    }

    private val edits = listOf(
        FileEdit(listOf(FileEdit.Write(10, ByteArray(5)), FileEdit.Write(500, ByteArray(20))), 1_000),
        FileEdit(listOf(FileEdit.Write(10, ByteArray(5)), FileEdit.Write(1_000, ByteArray(300))), 1_300),
        FileEdit(listOf(FileEdit.Write(900, ByteArray(50))), 950),
        FileEdit(listOf(FileEdit.Write(900, ByteArray(400))), 1_300),
    )

    @Test fun `writes, and leaves nothing behind`() {
        for (edit in edits) {
            val file = Storage(old)
            val expected = EditedSource(ArraySource(old), edit).readAll()
            writer.apply("a", file, edit)
            assertArrayEquals(expected, file.bytes)
            assertEquals(0, folder.root.list()!!.size)
        }
    }

    @Test fun `a full or lying storage gives the original back`() {
        for (edit in edits) for (steps in 0..edit.writes.size) {
            val file = Storage(old.copyOf(), steps)
            assertEquals(SkipReason.WriteFailed, assertThrows(SkippedFileException::class.java) { writer.apply("a", file, edit) }.reason)
            assertArrayEquals(old, file.bytes)
        }
        val file = Storage(old.copyOf(), lies = true)
        assertThrows(SkippedFileException::class.java) { writer.apply("a", file, edits[0]) }
        assertArrayEquals(old, file.bytes)
        assertEquals(emptyList<String>(), writer.interrupted())
    }

    @Test fun `the original comes back after a power cut, at any moment`() {
        for (edit in edits) for (steps in 0..edit.writes.size) {
            val file = Storage(old.copyOf(), steps, cut = true)
            assertThrows(PowerCut::class.java) { writer.apply("a", file, edit) }
            val restarted = SafeWriter(folder.root)
            assertEquals(listOf("a"), restarted.interrupted())
            assertThrows("the backup is never overwritten", SkippedFileException::class.java) { restarted.apply("a", Storage(file.bytes), edit) }
            val same = Storage(file.bytes)
            restarted.restore("a", same)
            assertArrayEquals(old, same.bytes)
            assertEquals(emptyList<String>(), restarted.interrupted())
        }
    }

    @Test fun `an incomplete backup is dropped, since the original was not touched`() {
        folder.root.resolve("1.backup").writeBytes(ByteArray(30))
        assertEquals(emptyList<String>(), writer.interrupted())
        assertEquals(0, folder.root.list()!!.size)
    }
}
