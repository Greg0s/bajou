package fr.magicwand.essai

import android.Manifest
import android.content.ContentValues
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule

fun grantMedia(): GrantPermissionRule = GrantPermissionRule.grant(
    Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION,
)

/** Ajoute un fichier de test à la photothèque du téléphone. */
fun addMedia(asset: String, video: Boolean, folder: String? = null): Media {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val resolver = instrumentation.targetContext.contentResolver
    val bytes = instrumentation.context.assets.open(asset).use { it.readBytes() }
    val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val mime = if (video) "video/mp4" else "image/jpeg"
    val name = "test-${System.nanoTime()}-$asset"
    val uri = resolver.insert(base, ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        folder?.let { put(MediaStore.MediaColumns.RELATIVE_PATH, it) }
    })!!
    resolver.openOutputStream(uri)!!.use { it.write(bytes) }
    return Media(uri, name, bytes.size.toLong(), mime, video, 0)
}
