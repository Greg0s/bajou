package fr.bajou.core.details

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.CheckedOutputStream

/** A file of the person, open for writing. */
interface EditableFile : ByteSource {
    fun write(offset: Long, bytes: ByteArray)
    fun resize(size: Long)

    /** Returns once everything is really on the storage. */
    fun sync()
}

/**
 * Applies an edit that was already checked, without ever being able to lose the original.
 *
 * The bytes about to be replaced are first saved in [folder], private to the app. They are deleted only once the new
 * content has been read back. Whatever interrupts the work, the former content can be put back.
 */
class SafeWriter(private val folder: File) {
    /** [label] is given back by [interrupted], to find the file again after a crash. */
    fun apply(label: String, file: EditableFile, edit: FileEdit) {
        if (edit.isEmpty) return
        folder.mkdirs()
        val backup = File(folder, "${CRC32().apply { update(label.toByteArray()) }.value}$SUFFIX")
        // An older backup is the only trace of the original of that file: never write over it.
        if (backup.exists()) throw SkippedFileException(SkipReason.WriteFailed, "a former edit was cut short")
        val old = edit.writes.map { FileEdit.Write(it.offset, file.read(it.offset, minOf(it.bytes.size.toLong(), maxOf(0, file.size - it.offset)).toInt())) } +
            if (edit.newSize < file.size) listOf(FileEdit.Write(edit.newSize, file.read(edit.newSize, (file.size - edit.newSize).toInt()))) else emptyList()
        val content = Backup(label, file.size, old.sortedBy { it.offset })
        try {
            save(backup, content)
            checkNotNull(load(backup)) { "backup unreadable" }
        } catch (e: Exception) {
            backup.delete()
            throw SkippedFileException(SkipReason.WriteFailed, "no backup possible: $e")
        }
        try {
            for (w in edit.writes) file.write(w.offset, w.bytes)
            if (file.size != edit.newSize) file.resize(edit.newSize)
            file.sync()
            val isRight = file.size == edit.newSize && edit.writes.all { file.read(it.offset, it.bytes.size).contentEquals(it.bytes) }
            if (!isRight) throw IOException("read back something else")
        } catch (e: Exception) {
            putBack(file, content)
            backup.delete()
            throw SkippedFileException(SkipReason.WriteFailed, "$e")
        }
        backup.delete()
    }

    /** Labels of the files whose edit never ended. */
    fun interrupted(): List<String> = backups().mapNotNull { file ->
        // An incomplete backup means that the original was not touched yet.
        load(file)?.label ?: null.also { file.delete() }
    }

    /** The same, without cleaning up: safe while another edit is being saved. */
    fun unfinished(): List<String> = backups().mapNotNull { load(it)?.label }

    /** Puts back the file as it was before the edit. */
    fun restore(label: String, file: EditableFile) {
        for (backup in backups()) {
            val content = load(backup)?.takeIf { it.label == label } ?: continue
            putBack(file, content)
            backup.delete()
        }
    }

    /** For a file that no longer exists. */
    fun forget(label: String) = backups().filter { load(it)?.label == label }.forEach { it.delete() }

    private fun putBack(file: EditableFile, content: Backup) {
        for (w in content.old) if (w.bytes.isNotEmpty()) file.write(w.offset, w.bytes)
        if (file.size != content.size) file.resize(content.size)
        file.sync()
        if (file.size != content.size || content.old.any { !file.read(it.offset, it.bytes.size).contentEquals(it.bytes) }) throw IOException("could not put the file back")
    }

    private fun backups() = folder.listFiles { file -> file.name.endsWith(SUFFIX) }.orEmpty().toList()

    private class Backup(val label: String, val size: Long, val old: List<FileEdit.Write>)

    private fun save(target: File, content: Backup) = FileOutputStream(target).use { stream ->
        val checked = CheckedOutputStream(stream.buffered(), CRC32())
        val out = DataOutputStream(checked)
        out.writeUTF(content.label)
        out.writeLong(content.size)
        out.writeInt(content.old.size)
        for (w in content.old) { out.writeLong(w.offset); out.writeInt(w.bytes.size); out.write(w.bytes) }
        out.writeLong(checked.checksum.value)
        out.flush()
        stream.fd.sync()
    }

    /** Null when the backup is incomplete. */
    private fun load(source: File): Backup? = try {
        source.inputStream().buffered().use { stream ->
            val checked = CheckedInputStream(stream, CRC32())
            val input = DataInputStream(checked)
            val label = input.readUTF()
            val size = input.readLong()
            val old = List(input.readInt()) {
                val offset = input.readLong()
                val count = input.readInt()
                if (count < 0 || count > source.length()) throw IOException("broken")
                FileEdit.Write(offset, ByteArray(count).also(input::readFully))
            }
            val sum = checked.checksum.value
            Backup(label, size, old).takeIf { input.readLong() == sum }
        }
    } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }

    private companion object { const val SUFFIX = ".backup" }
}
