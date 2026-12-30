package fr.bajou.app.ui

import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.format.FormatStyle
import java.util.Locale

// The interface is only in French, whatever the language of the phone: mixing both would read badly.
private val french = Locale.FRENCH
private const val NBSP = '\u00A0'

fun formatCount(count: Int): String = NumberFormat.getIntegerInstance(french).format(count)

/** Decimal units, like Android's own settings. */
fun formatSize(bytes: Long): String = when {
    bytes >= 999_500_000 -> "%.1f${NBSP}Go".format(french, bytes / 1e9)
    bytes >= 9_950_000 -> "%.0f${NBSP}Mo".format(french, bytes / 1e6)
    bytes >= 999_500 -> "%.1f${NBSP}Mo".format(french, bytes / 1e6)
    else -> "%.0f${NBSP}ko".format(french, bytes / 1e3)
}

/** "118": the unit is said once for both figures of a pair. */
fun formatGigabytes(bytes: Long): String = "%.0f".format(french, bytes / 1e9)

fun formatMonth(month: YearMonth): String = month.format(DateTimeFormatter.ofPattern("LLLL yyyy", french))

/** "d’août 2026", "de juin 2026". */
fun formatOfMonth(month: YearMonth): String = formatMonth(month).let { if (it.first() in "ao") "d’$it" else "de $it" }

fun formatDate(date: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    date.atZone(zone).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(french))

fun formatDay(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, french).replaceFirstChar { it.titlecase(french) }

/** "21 h", "18 h 30". */
fun formatTime(time: LocalTime): String = time.format(DateTimeFormatter.ofPattern(if (time.minute == 0) "H\u00A0'h'" else "H\u00A0'h'\u00A0mm", french))
