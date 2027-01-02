package fr.bajou.app.ui.dates

import fr.bajou.app.appLocale
import fr.bajou.app.ui.isFrench
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.map.Place
import java.time.LocalDateTime
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/** The dates of one file or of several, as they read in the middle of a sentence. [clock24] only matters in English. */
fun formatDays(first: LocalDateTime, last: LocalDateTime, clock24: Boolean, locale: Locale = appLocale()) =
    if (locale.isFrench) frenchDays(first, last, locale) else englishDays(first, last, clock24, locale)

/** "14 août 2026 à 09:05", "14 et 15 août 2026", "du 14 au 20 août 2026", "du 30 juillet au 2 août 2026". */
private fun frenchDays(first: LocalDateTime, last: LocalDateTime, locale: Locale): String {
    /** The first day of a month reads "1er". */
    fun LocalDateTime.day() = if (dayOfMonth == 1) "1er" else "$dayOfMonth"
    fun LocalDateTime.text(pattern: String) = day() + format(DateTimeFormatter.ofPattern(pattern, locale))
    val a = first.toLocalDate()
    val b = last.toLocalDate()
    return when {
        first == last -> first.text(" MMMM yyyy 'à' HH:mm")
        a == b -> first.text(" MMMM yyyy")
        a.year != b.year -> "du ${first.text(" MMMM yyyy")} au ${last.text(" MMMM yyyy")}"
        a.month != b.month -> "du ${first.text(" MMMM")} au ${last.text(" MMMM yyyy")}"
        a.plusDays(1) == b -> "${first.day()} et ${last.text(" MMMM yyyy")}"
        else -> "du ${first.day()} au ${last.text(" MMMM yyyy")}"
    }
}

/** "August 14, 2026 at 9:05 AM", "August 14–20, 2026", "July 30 – August 2, 2026", or "14–20 August 2026" where the day comes first. */
private fun englishDays(first: LocalDateTime, last: LocalDateTime, clock24: Boolean, locale: Locale): String {
    val dayFirst = DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.LONG, null, IsoChronology.INSTANCE, locale).startsWith("d")
    fun LocalDateTime.text(pattern: String) = format(DateTimeFormatter.ofPattern(pattern, locale))
    val short = if (dayFirst) "d MMMM" else "MMMM d"
    val full = if (dayFirst) "d MMMM yyyy" else "MMMM d, yyyy"
    val a = first.toLocalDate()
    val b = last.toLocalDate()
    return when {
        first == last -> "${first.text(full)} at ${first.text(if (clock24) "HH:mm" else "h:mm\u00A0a")}"
        a == b -> first.text(full)
        a.year != b.year -> "${first.text(full)} – ${last.text(full)}"
        a.month != b.month -> "${first.text(short)} – ${last.text(full)}"
        dayFirst -> "${a.dayOfMonth}–${last.text(full)}"
        else -> "${first.text(short)}–${last.text("d, yyyy")}"
    }
}

/** "48,8584° N, 2,2945° E". West is "O" in French. */
fun formatCoordinates(point: GeoPoint, locale: Locale = appLocale()): String = "%.4f° %s, %.4f° %s".format(
    locale, Math.abs(point.latitude), if (point.latitude < 0) "S" else "N",
    Math.abs(point.longitude), if (point.longitude >= 0) "E" else if (locale.isFrench) "O" else "W",
)

/** "Londres" or "London". */
fun formatTown(place: Place, locale: Locale = appLocale()) = if (locale.isFrench) place.name else place.englishName

/** "Pyrénées-Atlantiques, France". */
fun formatRegion(place: Place, locale: Locale = appLocale()): String {
    val region = if (locale.isFrench) place.region else place.englishRegion
    return listOf(region, Locale.Builder().setRegion(place.countryCode).build().getDisplayCountry(locale)).filter { it.isNotEmpty() }.distinct().joinToString(", ")
}
