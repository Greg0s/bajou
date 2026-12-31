package fr.bajou.core.details

import fr.bajou.core.JpegContainer
import fr.bajou.core.media.MediaKind
import java.time.temporal.ChronoUnit

/** A named value of a video, such as the model of the phone. [type] is the one of the file format, [TEXT] or [DECIMAL] most of the time. */
class VideoLabel(val name: String, val type: Int, val value: ByteArray) {
    companion object {
        const val TEXT = 1
        const val DECIMAL = 23
    }
}

/** The labels, and how many tracks there are of each kind: some iPhones add a depth map or a sound in relief. */
class VideoContents(val labels: List<VideoLabel>, val pictureTracks: Int, val soundTracks: Int)

/** Reads and edits the date and place written in a photo or video. Pure computation: nothing is written here. */
object DetailsFile {
    fun read(source: ByteSource, kind: MediaKind): Details = guarded {
        if (kind == MediaKind.Video) Mp4Details.read(source)
        else {
            val head = source.read(0, minOf(source.size, HEAD_BYTES).toInt())
            // Thousands of photos are read in a row: the first bytes of a JPEG are enough.
            val exif = if (photoFormat(head) == Jpeg) JpegContainer.exifInHead(head) else source.readAll().let { photoFormat(it).exif(it) }
            exif?.let { ExifBlock.of(it).details() } ?: Details(null, null)
        }
    }

    /**
     * Prepares an edit, and checks its result as if it were already written.
     * Throws [SkippedFileException] when the file cannot be edited without a doubt.
     */
    fun edit(source: ByteSource, kind: MediaKind, change: DetailsChange): FileEdit = guarded {
        if (kind == MediaKind.Video) {
            val edit = Mp4Details.edit(source, change)
            val result = EditedSource(source, edit)
            check(Mp4Details.read(source), Mp4Details.read(result), change)
            if (Mp4Details.untouched(source) != Mp4Details.untouched(result)) failed("the video itself would change")
            return@guarded edit
        }
        val photo = source.readAll()
        val format = photoFormat(photo)
        val old = format.exif(photo)
        if (old == null && change.date !is Change.To && change.place !is Change.To) return@guarded FileEdit(emptyList(), source.size)
        val before = old?.let(ExifBlock::of) ?: ExifBlock.empty()
        val block = old?.let(ExifBlock::of) ?: ExifBlock.empty()
        block.edit(change)
        val result = format.edit(photo, block.bytes(), change)
        val after = ExifBlock.of(format.exif(result) ?: failed("the new Exif data is missing"))
        check(before.details(), after.details(), change)
        if (before.untouched() != after.untouched()) failed("other Exif data would change")
        if (format.untouched(photo) != format.untouched(result)) failed("the photo itself would change")
        FileEdit.between(photo, result)
    }

    /** What a new encoding could lose without a word. */
    fun contents(video: ByteSource): VideoContents = guarded { Mp4Details.contents(video) }

    /** Room for the Exif data, at most 64 KB, and for what may come before it. */
    private const val HEAD_BYTES = 200_000L

    private fun check(before: Details, after: Details, change: DetailsChange) {
        val dateIsRight = when (val date = change.date) {
            Change.Keep -> after.date == before.date
            Change.Remove -> after.date == null
            is Change.To -> after.date?.exact == date.value.toInstant().truncatedTo(ChronoUnit.SECONDS)
        }
        if (!dateIsRight) failed("wrong date: ${after.date}")
        val placeIsRight = when (val place = change.place) {
            Change.Keep -> after.place == before.place
            Change.Remove -> after.place == null
            is Change.To -> after.place != null && after.place.distanceKm(place.value) < 0.02
        }
        if (!placeIsRight) failed("wrong place: ${after.place}")
    }

    /** A damaged file can lead anywhere: whatever happens, it is skipped and not changed. */
    private fun <T> guarded(action: () -> T): T = try {
        action()
    } catch (e: IndexOutOfBoundsException) {
        unsupported("damaged file: $e")
    } catch (e: IllegalArgumentException) {
        unsupported("damaged file: $e")
    } catch (e: NegativeArraySizeException) {
        unsupported("damaged file: $e")
    } catch (e: ArithmeticException) {
        unsupported("damaged file: $e")
    }

    private fun failed(why: String): Nothing = throw SkippedFileException(SkipReason.CheckFailed, why)
}
