package fr.bajou.data.compress

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.provider.MediaStore
import fr.bajou.core.UnsupportedJpegException
import fr.bajou.core.compress.CompressionEngine
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.HeicPhoto
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.PngPhoto
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.details.SkippedFileException
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.data.uri
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [bytes] is the weight of the whole file after compression. */
class Preview(val before: Bitmap, val after: Bitmap, val bytes: Long)

/** Shows what a setting does to a file, without changing the file. */
fun interface CompressionPreview {
    /** @throws fr.bajou.core.compress.SkippedException when the file would be left as it is. */
    suspend fun load(item: MediaItem, settings: CompressionSettings): Preview
}

/** Uses the phone's own encoders. */
class DeviceCompressionEngine(private val context: Context) : CompressionEngine, CompressionPreview {
    private val photos = PhotoCompressor()
    private val pngs = PngCompressor()
    private val heics = HeicCompressor()
    private val videos = VideoCompressor(context)

    override suspend fun compress(item: MediaItem, settings: CompressionSettings, target: File, progress: (Float) -> Unit) = explained(target) {
        when (item.kind) {
            MediaKind.Photo -> withContext(Dispatchers.Default) { compress(read(item), settings.photo, target) }
            MediaKind.Video -> videos.compress(source(item), item.sizeBytes, settings.video, target, progress)
        }
    }

    override suspend fun load(item: MediaItem, settings: CompressionSettings): Preview {
        val target = withContext(Dispatchers.IO) { File.createTempFile("preview", null, context.cacheDir) }
        return try {
            explained(target) {
                when (item.kind) {
                    MediaKind.Photo -> withContext(Dispatchers.Default) { preview(read(item), settings.photo, target) }
                    MediaKind.Video -> videos.preview(source(item), item.sizeBytes, settings.video, target)
                }
            }
        } finally {
            target.delete()
        }
    }

    /** The content decides: some apps save JPEG pictures under a PNG name. */
    private fun compress(original: ByteArray, settings: PhotoSettings, target: File) = when {
        PngPhoto.isPng(original) -> pngs.compress(original, settings, target)
        HeicPhoto.isHeic(original) -> heics.compress(original, settings, target)
        else -> photos.compress(original, settings, target)
    }

    /** The same photo before and after, both upright. */
    private fun preview(original: ByteArray, settings: PhotoSettings, target: File): Preview {
        val done = compress(original, settings, target)
        return Preview(upright(original), upright(target.readBytes()), done.bytes)
    }

    private fun upright(photo: ByteArray): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(photo)) { decoder, info, _ ->
        // The HDR shine would differ from one screen to another and hide what is compared.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = PREVIEW_SIDE.toFloat() / maxOf(info.size.width, info.size.height)
        if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
    }

    /** Asks for the untouched file: Android would otherwise hide the place without saying so. */
    private fun source(item: MediaItem) = MediaStore.setRequireOriginal(item.uri())

    private fun read(item: MediaItem) = context.contentResolver.openInputStream(source(item))?.use { it.readBytes() } ?: throw IOException("no content")

    /** Turns every failure into a reason to leave the file alone. */
    private suspend fun <T> explained(target: File, work: suspend () -> T): T = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: SkippedException) {
        throw e
    } catch (e: UnsupportedJpegException) {
        throw SkippedException(SkipReason.UnsupportedFormat, e.message.orEmpty())
    } catch (e: SkippedFileException) {
        throw SkippedException(SkipReason.UnsupportedFormat, e.message.orEmpty())
    } catch (e: UnsupportedOperationException) {
        throw SkippedException(SkipReason.NoPlaceAccess, e.toString())
    } catch (e: OutOfMemoryError) {
        throw SkippedException(SkipReason.Failed, e.toString())
    } catch (e: Exception) {
        val full = target.parentFile.let { it != null && it.usableSpace < LOW_SPACE }
        throw SkippedException(if (full) SkipReason.NotEnoughSpace else SkipReason.Failed, e.toString())
    }

    private companion object {
        const val LOW_SPACE = 50_000_000L

        /** The longest side of a preview: real pixels for a 12 megapixel photo. */
        const val PREVIEW_SIDE = 4096
    }
}
