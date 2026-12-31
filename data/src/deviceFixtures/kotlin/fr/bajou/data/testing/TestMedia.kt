package fr.bajou.data.testing

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import java.time.Instant

fun grantMedia(): GrantPermissionRule = GrantPermissionRule.grant(
    Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
)

/** Adds a test file to the phone's library. The app under test owns it. */
fun addMedia(asset: String, kind: MediaKind, folder: String = if (kind == MediaKind.Video) "Movies/" else "Pictures/"): MediaItem {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val resolver = instrumentation.targetContext.contentResolver
    val bytes = instrumentation.context.assets.open(asset).use { it.readBytes() }
    val video = kind == MediaKind.Video
    val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val name = "test-${System.nanoTime()}-$asset"
    val uri = resolver.insert(base, ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, if (asset.endsWith(".mov")) "video/quicktime" else if (video) "video/mp4" else if (asset.endsWith(".png")) "image/png" else if (asset.endsWith(".heic")) "image/heic" else "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
    })!!
    resolver.openOutputStream(uri)!!.use { it.write(bytes) }
    // Android reads the size and the duration of the file a moment after it is written.
    fun indexedSize() = resolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)!!.use { if (it.moveToFirst()) it.getLong(0) else 0L }
    val end = System.currentTimeMillis() + 10_000
    while (indexedSize() != bytes.size.toLong()) {
        check(System.currentTimeMillis() < end) { "$name was never indexed: ${indexedSize()} of ${bytes.size} bytes" }
        Thread.sleep(20)
    }
    return MediaItem(ContentUris.parseId(uri), name, kind, bytes.size.toLong(), Instant.EPOCH, Instant.EPOCH, folder)
}
