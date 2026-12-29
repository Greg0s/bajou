package fr.magicwand.core.triage

import fr.magicwand.core.media.MediaItem
import java.time.YearMonth
import java.time.format.DateTimeParseException

/** Names a group of files sorted in one go. [code] is stable: it can be saved or put in a navigation route. */
sealed interface LotId {
    val code: String

    data object HeavyVideos : LotId { override val code = "heavy-videos" }
    data object Screenshots : LotId { override val code = "screenshots" }
    data class Month(val month: YearMonth) : LotId { override val code get() = month.toString() }

    companion object {
        fun parse(code: String): LotId? = when (code) {
            HeavyVideos.code -> HeavyVideos
            Screenshots.code -> Screenshots
            else -> try { Month(YearMonth.parse(code)) } catch (_: DateTimeParseException) { null }
        }
    }
}

/** Files still to sort, in the order to show them. Never empty. */
data class Lot(val id: LotId, val items: List<MediaItem>) {
    val sizeBytes get() = items.sumOf { it.sizeBytes }
}
