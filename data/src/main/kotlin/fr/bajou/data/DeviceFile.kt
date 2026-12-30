package fr.bajou.data

import android.content.ContentResolver
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import fr.bajou.core.details.EditableFile
import fr.bajou.core.media.MediaItem
import java.io.Closeable
import java.io.EOFException
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.ByteBuffer

/** Direct access to the bytes of a photo or video. Reading fails, rather than hiding the place, without the location permission. */
internal class DeviceFile(private val descriptor: ParcelFileDescriptor) : EditableFile, Closeable {
    private val input = FileInputStream(descriptor.fileDescriptor).channel
    private val output = FileOutputStream(descriptor.fileDescriptor).channel

    override val size get() = input.size()

    override fun read(offset: Long, count: Int): ByteArray {
        val buffer = ByteBuffer.allocate(count)
        while (buffer.hasRemaining()) if (input.read(buffer, offset + buffer.position()) < 0) throw EOFException()
        return buffer.array()
    }

    override fun write(offset: Long, bytes: ByteArray) {
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) output.write(buffer, offset + buffer.position())
    }

    override fun resize(size: Long) { if (size < this.size) output.truncate(size) else if (size > this.size) write(size - 1, ByteArray(1)) }
    override fun sync() = output.force(true)
    override fun close() = descriptor.close()

    companion object {
        fun open(resolver: ContentResolver, item: MediaItem, write: Boolean = false) = DeviceFile(
            resolver.openFileDescriptor(MediaStore.setRequireOriginal(item.uri()), if (write) "rw" else "r") ?: throw FileNotFoundException(item.name),
        )
    }
}
