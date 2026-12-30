package fr.bajou.app.dates

import fr.bajou.app.ui.dates.formatCoordinates
import fr.bajou.app.ui.dates.formatDays
import fr.bajou.core.map.GeoPoint
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class DatesFormatTest {
    private fun days(from: String, to: String) = formatDays(LocalDateTime.parse("${from}T09:05"), LocalDateTime.parse("${to}T10:00"))

    @Test fun readsLikeASentence() {
        val morning = LocalDateTime.parse("2026-08-14T09:05")
        assertEquals("14 août 2026 à 09:05", formatDays(morning, morning))
        assertEquals("14 août 2026", days("2026-08-14", "2026-08-14"))
        assertEquals("14 et 15 août 2026", days("2026-08-14", "2026-08-15"))
        assertEquals("du 14 au 20 août 2026", days("2026-08-14", "2026-08-20"))
        assertEquals("du 31 juillet au 2 août 2026", days("2026-07-31", "2026-08-02"))
        assertEquals("du 31 décembre 2025 au 1er janvier 2026", days("2025-12-31", "2026-01-01"))
        assertEquals("33,8568° S, 151,2153° E", formatCoordinates(GeoPoint(-33.8568, 151.2153)))
    }
}
