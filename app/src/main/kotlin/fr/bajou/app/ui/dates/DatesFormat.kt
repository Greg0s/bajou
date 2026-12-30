package fr.bajou.app.ui.dates

import fr.bajou.core.map.GeoPoint
import fr.bajou.core.map.Place
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val french = Locale.FRENCH
/** In French the first day of a month reads "1er". */
private fun LocalDateTime.text(pattern: String) = day + format(DateTimeFormatter.ofPattern(pattern, french))
private val LocalDateTime.day get() = if (dayOfMonth == 1) "1er" else "$dayOfMonth"

/** "14 août 2026 à 09:05", "14 et 15 août 2026", "du 14 au 20 août 2026", "du 30 juillet au 2 août 2026". */
fun formatDays(first: LocalDateTime, last: LocalDateTime): String {
    val a = first.toLocalDate()
    val b = last.toLocalDate()
    return when {
        first == last -> first.text(" MMMM yyyy 'à' HH:mm")
        a == b -> first.text(" MMMM yyyy")
        a.year != b.year -> "du ${first.text(" MMMM yyyy")} au ${last.text(" MMMM yyyy")}"
        a.month != b.month -> "du ${first.text(" MMMM")} au ${last.text(" MMMM yyyy")}"
        a.plusDays(1) == b -> "${first.day} et ${last.text(" MMMM yyyy")}"
        else -> "du ${first.day} au ${last.text(" MMMM yyyy")}"
    }
}

/** "48,8584° N, 2,2945° E". */
fun formatCoordinates(point: GeoPoint): String = "%.4f° %s, %.4f° %s".format(
    french, Math.abs(point.latitude), if (point.latitude < 0) "S" else "N", Math.abs(point.longitude), if (point.longitude < 0) "O" else "E",
)

/** "Pyrénées-Atlantiques, France". */
fun formatRegion(place: Place): String =
    listOf(place.region, Locale.Builder().setRegion(place.countryCode).build().getDisplayCountry(french)).filter { it.isNotEmpty() }.distinct().joinToString(", ")
