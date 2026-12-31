package fr.bajou.app

import fr.bajou.app.ui.formatLength
import fr.bajou.app.ui.formatOfMonth
import fr.bajou.app.ui.formatSize
import java.time.Duration
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun sizesNeverShowAThousandOfTheSmallerUnit() {
        val expected = mapOf(
            0L to "0 ko", 999_499L to "999 ko", 999_500L to "1,0 Mo", 4_250_000L to "4,3 Mo", 9_960_000L to "10 Mo",
            999_499_999L to "999 Mo", 999_500_000L to "1,0 Go", 41_300_000_000L to "41,3 Go",
        )
        for ((bytes, text) in expected) assertEquals(text.replace(' ', '\u00A0'), formatSize(bytes))
    }

    @Test fun lengthsReadLikeOnAnyPlayer() =
        assertEquals(listOf("0:00", "0:42", "12:05", "1:02:03"), listOf(0L, 42, 725, 3_723).map { formatLength(Duration.ofSeconds(it)) })

    @Test fun monthsTakeTheRightArticle() {
        val months = (1..12).map { formatOfMonth(YearMonth.of(2026, it)) }
        assertEquals("de janvier 2026", months[0])
        assertEquals(setOf("d’avril 2026", "d’août 2026", "d’octobre 2026"), months.filter { it.startsWith("d’") }.toSet())
    }
}
