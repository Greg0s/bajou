package fr.bajou.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import fr.bajou.app.ui.compress.Zone
import org.junit.Assert.assertEquals
import org.junit.Test

class ZoneTest {
    /** A picture twice as wide as the frame shows. */
    private val shown = Size(0.5f, 1f)

    /** Which part of the picture, from 0 to 1, is at [at] in the frame, along the width. */
    private fun Zone.under(at: Float) = (shown.width / zoom).let { (1 - it) * x + at * it }

    @Test fun `the point between the fingers stays under them`() {
        val zone = Zone(zoom = 3f, x = 0.4f)
        val closer = zone.moved(Offset(0.8f, 0.5f), Offset.Zero, 2f, shown)
        assertEquals(6f, closer.zoom)
        assertEquals(zone.under(0.8f), closer.under(0.8f), 0.0001f)
        val dragged = closer.moved(Offset(0.8f, 0.5f), Offset(-0.3f, 0f), 1f, shown)
        assertEquals(closer.under(0.8f), dragged.under(0.5f), 0.0001f)
    }

    @Test fun `it never leaves the picture`() {
        assertEquals(0f, Zone().moved(Offset(0.5f, 0.5f), Offset(50f, 50f), 1f, shown).x)
        assertEquals(1f, Zone().moved(Offset(0.5f, 0.5f), Offset(-50f, 0f), 1f, shown).x)
        val whole = Zone(zoom = 6f, y = 1f).moved(Offset(0.5f, 0.5f), Offset.Zero, 0.01f, shown)
        assertEquals("the frame stays full", 1f, whole.zoom)
        assertEquals("nothing left to see above or below", 0.5f, whole.y)
        assertEquals(20f, Zone().moved(Offset(0.5f, 0.5f), Offset.Zero, 100f, shown).zoom)
    }

    @Test fun `taps go closer, then back to the whole picture`() {
        assertEquals(listOf(6f, 12f, 1f, 3f), generateSequence(Zone().closer(shown)) { it.closer(shown) }.map { it.zoom }.take(4).toList())
        assertEquals("from anywhere", 6f, Zone(zoom = 4.2f).closer(shown).zoom, 0.001f)
    }
}
