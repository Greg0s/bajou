package fr.magicwand.essai

import android.os.Build

fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.2f Go".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f Mo".format(bytes / 1e6)
    else -> "%.0f ko".format(bytes / 1e3)
}

fun formatTime(ms: Long): String = when {
    ms >= 60_000 -> "${ms / 60_000} min ${ms / 1000 % 60} s"
    else -> "%.1f s".format(ms / 1000.0)
}

fun gain(before: Long, after: Long) = (100.0 * (after - before) / before.coerceAtLeast(1)).let { (if (it < 0) "−" else "+") + "%.0f %%".format(kotlin.math.abs(it)) }

/** Texte à partager. Ni nom de fichier, ni lieu, ni date : seulement des mesures. */
fun report(outcomes: List<Outcome>, level: Level): String = buildString {
    appendLine("Magicwand Essai ${BuildInfo.VERSION}, ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, réglage ${level.label}")
    outcomes.forEachIndexed { i, o ->
        val kind = if (o.source.isVideo) "Vidéo" else "Photo"
        append("${i + 1}. $kind ${formatSize(o.source.size)}")
        if (o.skipped != null) {
            appendLine(" : non compressée, ${o.skipped}")
            if (o.notes.isNotEmpty()) appendLine("   " + o.notes.joinToString(" ; "))
        } else {
            append(" → ${formatSize(o.outputSize)} (${gain(o.source.size, o.outputSize)}) en ${formatTime(o.millis)}")
            o.quality?.let { append(", fidélité %.3f".format(it)) }
            appendLine(", ${o.settings}")
            if (o.notes.isNotEmpty()) appendLine("   " + o.notes.joinToString(" ; "))
            appendLine("   " + o.checks.joinToString(" ; ") { c ->
                c.label + " " + when (c.ok) { true -> "ok"; false -> "PERDU"; null -> "absent de l'original" }
            })
        }
    }
}

object BuildInfo { const val VERSION = "0.3.1" }

/** Limite choisie à l'œil pour une photo. Sert à caler la mesure de fidélité sur un vrai regard. */
class EyeChoice(val size: Long, val image: Long, val chosenImage: Long, val quality: Int, val fidelity: Double, val autoQuality: Int)

fun eyeReport(choices: List<EyeChoice>): String = buildString {
    appendLine("Magicwand Essai ${BuildInfo.VERSION}, ${Build.MODEL}, limites choisies à l'œil")
    choices.forEachIndexed { i, c ->
        appendLine(
            "${i + 1}. Photo ${formatSize(c.size)}, image ${formatSize(c.image)} → ${formatSize(c.chosenImage)} " +
                "(${gain(c.image, c.chosenImage)}), qualité ${c.quality}, fidélité ${"%.4f".format(c.fidelity)}, réglage Optimal : qualité ${c.autoQuality}",
        )
    }
}
