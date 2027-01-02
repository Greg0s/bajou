package fr.bajou.app.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import fr.bajou.app.appLocale
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

private const val NBSP = '\u00A0'

internal val Locale.isFrench get() = language == "fr"

/** Made once for a language: lists format a month or a date for each line, while they scroll. */
private class DateFormats(val locale: Locale) {
    val monthAndYear: DateTimeFormatter = DateTimeFormatter.ofPattern("LLLL yyyy", locale)
    val longDate: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
}

@Volatile private var lastFormats: DateFormats? = null
private fun formats(locale: Locale) = lastFormats?.takeIf { it.locale == locale } ?: DateFormats(locale).also { lastFormats = it }

fun formatCount(count: Int, locale: Locale = appLocale()): String = NumberFormat.getIntegerInstance(locale).format(count)

/** Decimal units, like Android's own settings. */
fun formatSize(bytes: Long, locale: Locale = appLocale()): String {
    fun text(pattern: String, value: Double, french: String, english: String) = pattern.format(locale, value) + NBSP + if (locale.isFrench) french else english
    return when {
        bytes >= 999_500_000 -> text("%.1f", bytes / 1e9, "Go", "GB")
        bytes >= 9_950_000 -> text("%.0f", bytes / 1e6, "Mo", "MB")
        bytes >= 999_500 -> text("%.1f", bytes / 1e6, "Mo", "MB")
        else -> text("%.0f", bytes / 1e3, "ko", "kB")
    }
}

/** For round sizes offered as choices: "2 Mo" rather than "2,0 Mo". */
fun formatRoundSize(bytes: Long, locale: Locale = appLocale()) = formatSize(bytes, locale).replace(Regex("[.,]0(?!\\d)"), "")

fun formatMonth(month: YearMonth, locale: Locale = appLocale()): String = month.format(formats(locale).monthAndYear)

/** "d’août 2026", "de juin 2026". English needs nothing before the month. */
fun formatOfMonth(month: YearMonth, locale: Locale = appLocale()): String =
    formatMonth(month, locale).let { if (!locale.isFrench) it else if (it.first() in "ao") "d’$it" else "de $it" }

fun formatDate(date: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = appLocale()): String =
    date.atZone(zone).format(formats(locale).longDate)

fun formatDay(day: DayOfWeek, locale: Locale = appLocale()): String = day.getDisplayName(TextStyle.FULL, locale).replaceFirstChar { it.titlecase(locale) }

/** "0:42", "1:02:03", like any video player. */
fun formatLength(length: Duration): String =
    if (length.toHours() > 0) "%d:%02d:%02d".format(length.toHours(), length.toMinutesPart(), length.toSecondsPart()) else "%d:%02d".format(length.toMinutes(), length.toSecondsPart())

/** "21 h" and "18 h 30" in French, "9:00 PM" or "21:00" in English. [clock24] comes from [is24Hour]. */
fun formatTime(time: LocalTime, clock24: Boolean, locale: Locale = appLocale()): String = time.format(
    DateTimeFormatter.ofPattern(
        when {
            locale.isFrench -> if (time.minute == 0) "H\u00A0'h'" else "H\u00A0'h'\u00A0mm"
            clock24 -> "HH:mm"
            else -> "h:mm\u00A0a"
        },
        locale,
    ),
)

/** French always counts to 24. In English, the phone's own setting decides. */
@Composable
fun is24Hour() = appLocale().isFrench || DateFormat.is24HourFormat(LocalContext.current)
