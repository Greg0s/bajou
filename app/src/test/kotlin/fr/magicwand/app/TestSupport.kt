package fr.magicwand.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import fr.magicwand.data.MediaImages

/** Drawn pictures: no personal photo in the repository, and the same pixels on every run. */
val drawnImages = MediaImages { item, side ->
    val height = side * 3 / 4
    Bitmap.createBitmap(side, height, Bitmap.Config.ARGB_8888).also { bitmap ->
        val hue = item.id * 47 % 360f
        val colors = intArrayOf(Color.HSVToColor(floatArrayOf(hue, 0.35f, 0.95f)), Color.HSVToColor(floatArrayOf((hue + 50) % 360, 0.6f, 0.55f)))
        Canvas(bitmap).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, height.toFloat(), colors, null, Shader.TileMode.CLAMP) })
    }
}
