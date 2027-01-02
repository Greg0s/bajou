package fr.bajou.app

import fr.bajou.app.ui.formatCount
import fr.bajou.app.ui.formatDate
import fr.bajou.app.ui.formatLength
import fr.bajou.app.ui.formatOfMonth
import fr.bajou.app.ui.formatRoundSize
import fr.bajou.app.ui.formatSize
import fr.bajou.app.ui.formatTime
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    private fun String.plain() = replace('\u00A0', ' ').replace('\u202F', ' ')

    @Test fun sizesNeverShowAThousandOfTheSmallerUnit() {
        val expected = mapOf(
            0L to "0 ko", 999_499L to "999 ko", 999_500L to "1,0 Mo", 4_250_000L to "4,3 Mo", 9_960_000L to "10 Mo",
            999_499_999L to "999 Mo", 999_500_000L to "1,0 Go", 41_300_000_000L to "41,3 Go",
        )
        for ((bytes, text) in expected) assertEquals(text.replace(' ', '\u00A0'), formatSize(bytes, Locale.FRENCH))
    }

    @Test fun lengthsReadLikeOnAnyPlayer() =
        assertEquals(listOf("0:00", "0:42", "12:05", "1:02:03"), listOf(0L, 42, 725, 3_723).map { formatLength(Duration.ofSeconds(it)) })

    @Test fun monthsTakeTheRightArticle() {
        val months = (1..12).map { formatOfMonth(YearMonth.of(2026, it), Locale.FRENCH) }
        assertEquals("de janvier 2026", months[0])
        assertEquals(setOf("d’avril 2026", "d’août 2026", "d’octobre 2026"), months.filter { it.startsWith("d’") }.toSet())
    }

    @Test fun englishHasItsOwnUnitsAndOrder() {
        assertEquals("41.3 GB", formatSize(41_300_000_000, Locale.US).plain())
        assertEquals("10 MB", formatSize(9_960_000, Locale.US).plain())
        assertEquals("12 kB", formatSize(12_000, Locale.US).plain())
        assertEquals("9,000", formatCount(9_000, Locale.US))
        assertEquals("August 2026", formatOfMonth(YearMonth.of(2026, 8), Locale.US))
        val day = Instant.parse("2026-08-14T12:00:00Z")
        assertEquals("August 14, 2026", formatDate(day, ZoneOffset.UTC, Locale.US))
        assertEquals("14 August 2026", formatDate(day, ZoneOffset.UTC, Locale.UK))
    }

    @Test fun roundSizesAreShort() =
        assertEquals(listOf("2 Mo", "2 MB", "500 kB", "1.5 MB"), listOf(formatRoundSize(2_000_000, Locale.FRENCH), formatRoundSize(2_000_000, Locale.US), formatRoundSize(500_000, Locale.US), formatRoundSize(1_500_000, Locale.US)).map { it.plain() })

    @Test fun timesFollowTheLanguageThenThePhone() {
        val (evening, half) = LocalTime.of(21, 0) to LocalTime.of(18, 30)
        assertEquals(listOf("21 h", "18 h 30"), listOf(evening, half).map { formatTime(it, true, Locale.FRENCH).plain() })
        assertEquals(listOf("9:00 PM", "6:30 PM"), listOf(evening, half).map { formatTime(it, false, Locale.US).plain() })
        assertEquals("21:00", formatTime(evening, true, Locale.US))
    }
}
