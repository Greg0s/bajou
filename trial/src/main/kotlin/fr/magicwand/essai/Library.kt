package fr.magicwand.essai

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.InputStream

data class Media(
    val uri: Uri,
    val name: String,
    val size: Long,
    val mime: String,
    val isVideo: Boolean,
    val taken: Long,
)

/**
 * [fidelity] is the lowest accepted [fr.bajou.core.Quality.perceived] score of a photo.
 * Optimal comes from measurements on a Pixel 9: no visible difference at 100 %. Light is not calibrated yet.
 */
enum class Level(val label: String, val fidelity: Double, val videoFactor: Double) {
    Optimal("Optimal", 0.990, 1.0),
    Light("Plus léger", 0.984, 0.6),
}

/** [bitrateFactor]: AV1 reaches the quality of HEVC with fewer bits. */
enum class Codec(val label: String, val mime: String, val bitrateFactor: Double) {
    Hevc("HEVC", "video/hevc", 1.0),
    Av1("AV1", "video/av01", 0.75),
}

/** Ce qui a été comparé entre l'original et la copie. [ok] vaut null si l'original n'a pas l'information. */
data class Check(val label: String, val ok: Boolean?, val detail: String = "")

class Outcome(
    val source: Media,
    val output: Uri? = null,
    val outputSize: Long = 0,
    val millis: Long = 0,
    val quality: Double? = null,
    val settings: String = "",
    val notes: List<String> = emptyList(),
    val checks: List<Check> = emptyList(),
    /** Raison pour laquelle le fichier n'a pas été compressé. */
    val skipped: String? = null,
)

/** Fichier volontairement laissé tel quel, avec une raison lisible. */
class SkipException(message: String, val notes: List<String> = emptyList()) : Exception(message)

/** Accès aux photos et vidéos. Cette version d'essai ne modifie ni ne supprime jamais un original. */
class Library(private val context: Context) {
    private val resolver = context.contentResolver

    /** Most recent files first, without the app's own copies. [folder] keeps only the files of that folder. */
    fun recent(video: Boolean, limit: Int = 400, folder: String? = null): List<Media> {
        val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_ADDED,
        )
        val found = ArrayList<Media>()
        resolver.query(
            base, columns, "${MediaStore.MediaColumns.RELATIVE_PATH} NOT LIKE ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("%$FOLDER%", if (folder == null) "%" else "%/$folder/"),
            "${MediaStore.MediaColumns.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext() && found.size < limit) {
                val added = c.getLong(5) * 1000
                found += Media(
                    ContentUris.withAppendedId(base, c.getLong(0)), c.getString(1) ?: "?", c.getLong(2),
                    c.getString(3) ?: "", video, if (c.isNull(4)) added else c.getLong(4),
                )
            }
        }
        return found
    }

    /** Lecture avec le lieu, qu'Android masque sinon. */
    fun original(uri: Uri): Uri = MediaStore.setRequireOriginal(uri)

    fun open(uri: Uri): InputStream =
        resolver.openInputStream(original(uri)) ?: throw SkipException("fichier illisible")

    /** Enregistre une copie dans un dossier à part. La copie n'apparaît qu'une fois complète. */
    fun saveCopy(source: Media, name: String, mime: String, write: (java.io.OutputStream) -> Unit): Uri {
        val collection = if (source.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (source.isVideo) "Movies/" else "Pictures/") + FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw SkipException("création de la copie refusée")
        try {
            resolver.openOutputStream(uri, "w")!!.use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    fun deleteCopy(uri: Uri) { resolver.delete(uri, null, null) }

    fun tempFile(): File = File.createTempFile("essai", ".mp4", context.cacheDir)

    /** Former product name, kept so that copies already on the test phone stay out of the list. */
    companion object { const val FOLDER = "Magicwand Essai" }
}
