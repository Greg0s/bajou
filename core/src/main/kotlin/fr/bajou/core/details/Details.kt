package fr.bajou.core.details

import fr.bajou.core.map.GeoPoint
import java.time.Instant
import java.time.OffsetDateTime

/** When and where a file says it was taken. Null when the file does not say it. */
data class Details(val date: DateTaken?, val place: GeoPoint?)

/** A date as written in a file. Older photos do not say in which time zone: [exact] is then null. */
data class DateTaken(val local: java.time.LocalDateTime, val exact: Instant?)

sealed interface Change<out T> {
    data object Keep : Change<Nothing>
    data object Remove : Change<Nothing>
    data class To<T>(val value: T) : Change<T>
}

data class DetailsChange(val date: Change<OffsetDateTime> = Change.Keep, val place: Change<GeoPoint> = Change.Keep) {
    val isEmpty get() = date == Change.Keep && place == Change.Keep
}

/** Why a file was left as it was. */
enum class SkipReason {
    /** A format, or a variant of a format, that the app cannot edit without a doubt. */
    Unsupported,

    /** The file cannot be opened: moved, deleted, or no longer allowed. */
    Unreachable,

    /** The new version did not pass the checks, so the file was not touched. */
    CheckFailed,

    /** Writing failed, for example because the phone is full. The file is back to its former content. */
    WriteFailed,

    /** Another part of the app is rewriting the file, for example to compress it. */
    Busy,
}

/** The file is left alone rather than risking to damage it. */
class SkippedFileException(val reason: SkipReason, message: String) : Exception(message)

internal fun unsupported(why: String): Nothing = throw SkippedFileException(SkipReason.Unsupported, why)
