package fr.bajou.core.choose

import fr.bajou.core.testing.Pictures
import java.awt.image.BufferedImage
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class FacesTest {
    private val detector = FaceDetector(model)
    private fun faces(name: String) = detector.faces(picture(name).pixels())

    /** Reference values computed by ONNX Runtime 1.29 on the published model, with the same picture. */
    @Test fun theNetworkGivesTheSameAnswersAsTheOriginal() {
        val seen = model.detect(BufferedImage(640, 512, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().drawImage(picture("big-0"), 0, 0, null) }.pixels())
        assertEquals(8, seen.size)
        val expected = listOf(
            0.9160f to listOf(218.7f, 217.2f, 302.4f, 323.7f, 238.8f, 254.5f, 273.1f, 293.2f),
            0.9029f to listOf(517.8f, 220.9f, 593.8f, 313.2f, 536.4f, 256.5f, 569.3f, 291.2f),
        )
        for ((found, reference) in seen.zip(expected)) {
            assertEquals(reference.first, found.score, 0.002f)
            val values = with(found.box) { listOf(left, top, right, bottom) } + found.marks.first().let { listOf(it.x, it.y) } + found.marks.last().let { listOf(it.x, it.y) }
            for ((a, b) in values.zip(reference.second)) assertEquals(b, a, 0.3f)
        }
    }

    @Test fun findsALargeFaceWhateverItsExpression() {
        for (name in Pictures.solo) assertEquals(name, 1, faces(name).size)
    }

    @Test fun findsEveryoneInAGroup() {
        for (name in Pictures.group) assertEquals(name, 10, faces(name).size)
    }

    @Test fun findsNobodyInALandscape() {
        val hills = BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 600) for (x in 0 until 800) hills.setRGB(x, y, if (y > 300 + 60 * Math.sin(x / 90.0)) 0x3C7A4A else 0xA9D6E8 - y / 8)
        assertEquals(emptyList<Face>(), detector.faces(hills.pixels()))
    }

    @Test fun theCloseUpIsASquareInsideThePhoto() {
        val face = Box(0.9f, 0.0f, 1.0f, 0.12f)
        val square = closeUp(face, 1f, 0.75f)
        assertEquals(square.width, square.height, 1e-5f)
        assertTrue(square.left >= 0 && square.top >= 0 && square.right <= 1.00001f && square.bottom <= 0.75f)
        assertTrue("shows the whole face", square.left <= face.left && square.bottom >= face.bottom)
        val huge = closeUp(Box(0f, 0f, 0.7f, 0.75f), 1f, 0.75f)
        assertEquals(0.75f, huge.width, 1e-5f)
    }

    @Test fun aMovedPhoneChangesNoFaceAndAnExpressionDoes() {
        val open = faces("solo-open").single().portrait
        val moved = detector.faces(picture("solo-open").moved(0.03, -0.02, 0.95, 4.0, 0.85).pixels()).single().portrait
        assertTrue("moved: ${open.changeFrom(moved)}", open.changeFrom(moved) < 0.12f)
        for (name in Pictures.solo.drop(1)) {
            val change = open.changeFrom(faces(name).single().portrait)
            assertTrue("$name: $change", change > 0.3f)
        }
    }

    @Test fun shrinkingAveragesAndNeverEnlarges() {
        val stripes = Pixels(4, 2, IntArray(8) { if (it % 2 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() })
        val small = stripes.shrunkTo(2)
        assertEquals(2 to 1, small.width to small.height)
        assertTrue(small.argb.all { abs((it and 255) - 127) <= 1 })
        assertSame(stripes, stripes.shrunkTo(10))
    }

    private companion object { val model = YuNet.load() }
}
