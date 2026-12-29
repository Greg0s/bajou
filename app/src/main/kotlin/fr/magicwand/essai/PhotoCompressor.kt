package fr.magicwand.essai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Rect
import android.os.SystemClock
import androidx.exifinterface.media.ExifInterface
import fr.magicwand.core.JpegContainer
import fr.magicwand.core.Quality
import fr.magicwand.core.UnsupportedJpegException
import java.io.ByteArrayOutputStream

/**
 * Compresse une photo JPEG à la qualité la plus basse qui reste visuellement fidèle.
 *
 * La recherche se fait sur neuf zones réparties dans l'image, puis l'image entière
 * n'est encodée qu'une seule fois : c'est ce qui garde le traitement rapide.
 */
class PhotoCompressor(private val library: Library) {

    fun compress(media: Media, level: Level): Outcome {
        val start = SystemClock.elapsedRealtime()
        if (media.mime != "image/jpeg") throw SkipException("format ${media.mime.substringAfter('/')} laissé intact pour l'instant")
        val original = library.open(media.uri).use { it.readBytes() }
        val extras = try { JpegContainer.extras(original) } catch (e: UnsupportedJpegException) { throw SkipException(e.message!!) }
        val bitmap = BitmapFactory.decodeByteArray(original, 0, original.size, BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: throw SkipException("image illisible")
        val quality: Int
        val score: Double
        val result: ByteArray
        try {
            // Le profil d'origine est recopié : les pixels doivent rester dans son espace de couleur.
            if (bitmap.colorSpace !in KNOWN_SPACES) throw SkipException("espace de couleur non pris en charge")
            val sample = sample(bitmap)
            val scores = HashMap<Int, Double>()
            fun score(q: Int) = scores.getOrPut(q) { score(sample, q) }
            quality = Quality.lowestQuality(50..95, level.ssim, ::score)
            score = score(quality)
            sample.bitmap.recycle()
            result = try {
                JpegContainer.replacePrimary(original, encode(bitmap, quality))
            } catch (e: UnsupportedJpegException) { throw SkipException(e.message!!) }
        } finally {
            bitmap.recycle()
        }
        if (result.size > original.size * 0.9) throw SkipException("déjà assez légère")
        JpegContainer.findDifference(original, result)?.let { throw SkipException("copie refusée, différence : $it") }

        val uri = library.saveCopy(media, media.name, "image/jpeg") { it.write(result) }
        val millis = SystemClock.elapsedRealtime() - start
        return Outcome(
            source = media, output = uri, outputSize = result.size.toLong(), millis = millis, quality = score,
            settings = "JPEG qualité $quality",
            notes = buildList {
                if (extras.hasGainMap) add("HDR conservé")
                if (extras.motionVideoBytes > 0) add("animation conservée : ${formatSize(extras.motionVideoBytes)}")
            },
            checks = compare(media, uri),
        )
    }

    private class Sample(val bitmap: Bitmap, val tile: Int, val luma: List<IntArray>)

    /** Assemble neuf zones de l'image. Le score retenu est celui de la moins bonne. */
    private fun sample(source: Bitmap): Sample {
        val tile = (minOf(source.width, source.height) / 3).coerceAtMost(256) / 16 * 16
        if (tile < 16) throw SkipException("image trop petite")
        val out = Bitmap.createBitmap(tile * 3, tile * 3, Bitmap.Config.ARGB_8888, false, source.colorSpace!!)
        val canvas = Canvas(out)
        for (row in 0..2) for (col in 0..2) {
            val x = (source.width - tile) * col / 2
            val y = (source.height - tile) * row / 2
            canvas.drawBitmap(source, Rect(x, y, x + tile, y + tile), Rect(col * tile, row * tile, (col + 1) * tile, (row + 1) * tile), null)
        }
        return Sample(out, tile, tiles(out, tile))
    }

    private fun tiles(b: Bitmap, tile: Int) = (0 until 9).map {
        val px = IntArray(tile * tile)
        b.getPixels(px, 0, tile, it % 3 * tile, it / 3 * tile, tile, tile)
        Quality.luma(px)
    }

    private fun score(sample: Sample, quality: Int): Double {
        val bytes = encode(sample.bitmap, quality)
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val tiles = tiles(decoded, sample.tile)
        decoded.recycle()
        return tiles.indices.minOf { Quality.ssim(sample.luma[it], tiles[it], sample.tile, sample.tile) }
    }

    private fun encode(b: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream(b.width * b.height / 4)
        check(b.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "encodage impossible" }
        return out.toByteArray()
    }

    private fun compare(source: Media, output: android.net.Uri): List<Check> {
        val a = library.open(source.uri).use { ExifInterface(it) }
        val b = library.open(output).use { ExifInterface(it) }
        fun tag(label: String, name: String): Check {
            val v = a.getAttribute(name)
            return Check(label, if (v == null) null else v == b.getAttribute(name), v.orEmpty())
        }
        val place = a.latLong
        return listOf(
            tag("Date", ExifInterface.TAG_DATETIME_ORIGINAL),
            Check("Lieu", place?.contentEquals(b.latLong), place?.joinToString { "%.4f".format(it) }.orEmpty()),
            tag("Orientation", ExifInterface.TAG_ORIENTATION),
            tag("Appareil", ExifInterface.TAG_MODEL),
        )
    }

    private companion object {
        val KNOWN_SPACES = listOf(ColorSpace.Named.SRGB, ColorSpace.Named.DISPLAY_P3, ColorSpace.Named.ADOBE_RGB).map { ColorSpace.get(it) }
    }
}
