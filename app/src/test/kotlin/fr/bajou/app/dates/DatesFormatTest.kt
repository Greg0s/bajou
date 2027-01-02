package fr.bajou.app.dates

import fr.bajou.app.ui.dates.formatCoordinates
import fr.bajou.app.ui.dates.formatDays
import fr.bajou.app.ui.dates.formatRegion
import fr.bajou.app.ui.dates.formatTown
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.map.Place
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class DatesFormatTest {
    private fun days(from: String, to: String, locale: Locale = Locale.FRENCH) =
        formatDays(LocalDateTime.parse("${from}T09:05"), LocalDateTime.parse("${to}T10:00"), clock24 = false, locale).replace('\u00A0', ' ')

    @Test fun readsLikeASentence() {
        val morning = LocalDateTime.parse("2026-08-14T09:05")
        assertEquals("14 août 2026 à 09:05", formatDays(morning, morning, clock24 = false, Locale.FRENCH))
        assertEquals("14 août 2026", days("2026-08-14", "2026-08-14"))
        assertEquals("14 et 15 août 2026", days("2026-08-14", "2026-08-15"))
        assertEquals("du 14 au 20 août 2026", days("2026-08-14", "2026-08-20"))
        assertEquals("du 31 juillet au 2 août 2026", days("2026-07-31", "2026-08-02"))
        assertEquals("du 31 décembre 2025 au 1er janvier 2026", days("2025-12-31", "2026-01-01"))
        assertEquals("33,8568° S, 151,2153° E", formatCoordinates(GeoPoint(-33.8568, 151.2153), Locale.FRENCH))
    }

    @Test fun readsLikeASentenceInEnglish() {
        val morning = LocalDateTime.parse("2026-08-14T09:05")
        assertEquals("August 14, 2026 at 9:05\u00A0AM", formatDays(morning, morning, clock24 = false, Locale.US))
        assertEquals("14 August 2026 at 09:05", formatDays(morning, morning, clock24 = true, Locale.UK))
        assertEquals("August 14, 2026", days("2026-08-14", "2026-08-14", Locale.US))
        assertEquals("August 14–20, 2026", days("2026-08-14", "2026-08-20", Locale.US))
        assertEquals("14–20 August 2026", days("2026-08-14", "2026-08-20", Locale.UK))
        assertEquals("July 31 – August 2, 2026", days("2026-07-31", "2026-08-02", Locale.US))
        assertEquals("December 31, 2025 – January 1, 2026", days("2025-12-31", "2026-01-01", Locale.US))
        assertEquals("33.8568° S, 70.5000° W", formatCoordinates(GeoPoint(-33.8568, -70.5), Locale.US))
    }

    @Test fun townsAndCountriesAreTranslated() {
        val london = Place("Londres", "Westminster", "GB", GeoPoint(51.5, -0.12), 9_000_000, "London")
        assertEquals("Londres, Royaume-Uni", listOf(formatTown(london, Locale.FRENCH), formatRegion(london, Locale.FRENCH).substringAfter(", ")).joinToString(", "))
        assertEquals("London, United Kingdom", listOf(formatTown(london, Locale.US), formatRegion(london, Locale.US).substringAfter(", ")).joinToString(", "))
    }
}
