package fr.bajou.data.compress

import android.content.Context
import android.provider.MediaStore
import fr.bajou.core.UnsupportedJpegException
import fr.bajou.core.compress.Compressed
import fr.bajou.core.compress.CompressionEngine
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.data.uri
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Uses the phone's own encoders. */
class DeviceCompressionEngine(private val context: Context) : CompressionEngine {
    private val photos = PhotoCompressor()
    private val videos = VideoCompressor(context)

    override suspend fun compress(item: MediaItem, settings: CompressionSettings, target: File, progress: (Float) -> Unit): Compressed = try {
        // Asks for the untouched file: Android would otherwise hide the place without saying so.
        val source = MediaStore.setRequireOriginal(item.uri())
        when (item.kind) {
            MediaKind.Photo -> withContext(Dispatchers.Default) {
                val original = context.contentResolver.openInputStream(source)?.use { it.readBytes() } ?: throw IOException("no content")
                photos.compress(original, settings.photo, target)
            }
            MediaKind.Video -> videos.compress(source, item.sizeBytes, settings.video, target, progress)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: SkippedException) {
        throw e
    } catch (e: UnsupportedJpegException) {
        throw SkippedException(SkipReason.UnsupportedFormat, e.message.orEmpty())
    } catch (e: UnsupportedOperationException) {
        throw SkippedException(SkipReason.NoPlaceAccess, e.toString())
    } catch (e: OutOfMemoryError) {
        throw SkippedException(SkipReason.Failed, e.toString())
    } catch (e: Exception) {
        val full = target.parentFile.let { it != null && it.usableSpace < LOW_SPACE }
        throw SkippedException(if (full) SkipReason.NotEnoughSpace else SkipReason.Failed, e.toString())
    }

    private companion object { const val LOW_SPACE = 50_000_000L }
}
