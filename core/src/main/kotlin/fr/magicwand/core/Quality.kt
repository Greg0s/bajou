package fr.magicwand.core

import kotlin.math.pow
import kotlin.math.roundToInt

object Quality {
    private const val C1 = 6.5025
    private const val C2 = 58.5225

    /** Ressemblance de deux images en niveaux de gris (SSIM), de 0 à 1 pour identiques. */
    fun ssim(a: IntArray, b: IntArray, width: Int, height: Int): Double {
        require(a.size == b.size && a.size == width * height && width >= 8 && height >= 8)
        var total = 0.0
        var count = 0
        for (y in 0..height - 8 step 4) for (x in 0..width - 8 step 4) {
            var sa = 0; var sb = 0; var saa = 0; var sbb = 0; var sab = 0
            for (j in 0 until 8) {
                var i = (y + j) * width + x
                repeat(8) {
                    val va = a[i]; val vb = b[i]
                    sa += va; sb += vb; saa += va * va; sbb += vb * vb; sab += va * vb
                    i++
                }
            }
            val ma = sa / 64.0
            val mb = sb / 64.0
            val varA = saa / 64.0 - ma * ma
            val varB = sbb / 64.0 - mb * mb
            val cov = sab / 64.0 - ma * mb
            total += ((2 * ma * mb + C1) * (2 * cov + C2)) / ((ma * ma + mb * mb + C1) * (varA + varB + C2))
            count++
        }
        return total / count
    }

    /** Réduit l'image de moitié. */
    fun half(a: IntArray, width: Int, height: Int): IntArray {
        val w = width / 2
        return IntArray(w * (height / 2)) {
            val i = it / w * 2 * width + it % w * 2
            (a[i] + a[i + 1] + a[i + width] + a[i + width + 1] + 2) / 4
        }
    }

    /**
     * Fidélité perçue de plusieurs zones carrées, de 0 à 1.
     *
     * La comparaison se fait à demi-définition : au pixel près, le bruit du capteur dominait la mesure
     * et imposait une qualité bien trop haute. À cette échelle, une même valeur correspond à une même
     * qualité perçue (SSIMULACRA2) d'une image à l'autre : 0,990 vers 70, 0,993 vers 75, 0,996 vers 80.
     * La moyenne compte, sauf si une zone est nettement plus abîmée que les autres.
     */
    fun perceived(a: List<IntArray>, b: List<IntArray>, size: Int): Double {
        val scores = a.indices.map { ssim(half(a[it], size, size), half(b[it], size, size), size / 2, size / 2) }
        return minOf(scores.average(), scores.min() + 0.008)
    }

    fun luma(argb: IntArray) = IntArray(argb.size) {
        val c = argb[it]
        (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
    }

    /** Plus petite qualité de [range] dont le score atteint [target], ou le maximum sinon. */
    fun lowestQuality(range: IntRange, target: Double, score: (Int) -> Double): Int {
        var lo = range.first
        var hi = range.last
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (score(mid) >= target) hi = mid else lo = mid + 1
        }
        return lo
    }

    /** Débit vidéo visé : 8 Mbit/s (1 Mo/s) en 1080p30, 16 en 4K30, davantage à 60 images/s. */
    fun videoBitrate(width: Int, height: Int, fps: Double, factor: Double): Int {
        val pixels = width.toDouble() * height / (1920.0 * 1080.0)
        return (8_000_000 * pixels.pow(0.5) * (fps.coerceIn(24.0, 60.0) / 30.0).pow(0.5) * factor).roundToInt()
    }
}
