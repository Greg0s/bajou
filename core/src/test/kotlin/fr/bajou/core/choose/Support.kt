package fr.bajou.core.choose

import fr.bajou.core.testing.Pictures
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

internal fun picture(name: String): BufferedImage = ImageIO.read(Pictures.bytes(name).inputStream())

internal fun BufferedImage.pixels() = Pixels(width, height, getRGB(0, 0, width, height, null, 0, width))

/** The same scene taken by a hand that moved: [dx] and [dy] are fractions of the width, [turn] is in degrees. */
internal fun BufferedImage.moved(dx: Double = 0.0, dy: Double = 0.0, zoom: Double = 1.0, turn: Double = 0.0, light: Double = 1.0): BufferedImage {
    val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.drawImage(this, AffineTransform().apply {
        translate(width / 2.0 + dx * width, height / 2.0 + dy * width); rotate(Math.toRadians(turn)); scale(zoom, zoom); translate(-width / 2.0, -height / 2.0)
    }, null)
    g.dispose()
    if (light != 1.0) for (y in 0 until height) for (x in 0 until width) {
        val c = out.getRGB(x, y)
        fun lit(shift: Int) = ((c shr shift and 255) * light).toInt().coerceAtMost(255) shl shift
        out.setRGB(x, y, lit(16) or lit(8) or lit(0))
    }
    return out
}
