package fr.bajou.core.details

/** Reads any part of a file, without loading a whole video in memory. */
interface ByteSource {
    val size: Long

    /** Returns exactly [count] bytes. */
    fun read(offset: Long, count: Int): ByteArray
}

class ArraySource(private val bytes: ByteArray) : ByteSource {
    override val size get() = bytes.size.toLong()
    override fun read(offset: Long, count: Int) = bytes.copyOfRange(offset.toInt(), offset.toInt() + count).also { require(offset + count <= size) }
}

fun ByteSource.readAll(): ByteArray {
    if (size > MAX_IN_MEMORY) unsupported("too large to edit: $size bytes")
    return read(0, size.toInt())
}

private const val MAX_IN_MEMORY = 120_000_000L

/** The few bytes to write to turn a file into its new version. [writes] do not overlap. */
class FileEdit(val writes: List<Write>, val newSize: Long) {
    class Write(val offset: Long, val bytes: ByteArray)

    val isEmpty get() = writes.isEmpty()

    companion object {
        fun between(old: ByteArray, new: ByteArray): FileEdit {
            val shared = minOf(old.size, new.size)
            var from = 0
            while (from < shared && old[from] == new[from]) from++
            if (from == old.size && from == new.size) return FileEdit(emptyList(), old.size.toLong())
            var to = new.size
            if (old.size == new.size) while (to > from && old[to - 1] == new[to - 1]) to--
            return FileEdit(listOf(Write(from.toLong(), new.copyOfRange(from, to))), new.size.toLong())
        }
    }
}

/** Shows a file as it will be after [edit], so that it can be checked before anything is written. */
class EditedSource(private val base: ByteSource, private val edit: FileEdit) : ByteSource {
    override val size get() = edit.newSize

    override fun read(offset: Long, count: Int): ByteArray {
        require(offset >= 0 && offset + count <= size)
        val out = ByteArray(count)
        val fromBase = minOf(count.toLong(), base.size - offset)
        if (fromBase > 0) base.read(offset, fromBase.toInt()).copyInto(out)
        for (w in edit.writes) {
            val start = maxOf(offset, w.offset)
            val end = minOf(offset + count, w.offset + w.bytes.size)
            if (start < end) w.bytes.copyInto(out, (start - offset).toInt(), (start - w.offset).toInt(), (end - w.offset).toInt())
        }
        return out
    }
}
