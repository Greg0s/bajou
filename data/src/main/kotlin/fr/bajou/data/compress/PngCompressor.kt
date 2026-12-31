package fr.bajou.data.compress

import fr.bajou.core.compress.Compressed
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.PngPhoto
import fr.bajou.core.compress.QualityLevel
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.compress.SkippedException
import fr.bajou.core.compress.worthIt
import java.io.File

/** Compresses a PNG picture, mostly screenshots. Its size in pixels never changes: small text would become hard to read. */
internal class PngCompressor {
    fun compress(original: ByteArray, settings: PhotoSettings, target: File): Compressed {
        val photo = PngPhoto.read(original)
        val thorough = settings.effort == PhotoEffort.Thorough
        fun lighter(tolerance: Int) = photo.lighten(tolerance, thorough, settings.metadata)
        val goal = settings.goal
        val (tolerance, result) = if (goal is PhotoGoal.Weight) {
            if (original.size <= goal.bytes) throw SkippedException(SkipReason.AlreadyLight, "${original.size} bytes")
            QualityLevel.entries.map { it.tolerance }.sorted().asSequence().map { it to lighter(it) }.firstOrNull { it.second.size <= goal.bytes }
                ?: throw SkippedException(SkipReason.WeightTooLow, "${goal.bytes} bytes for a ${photo.width}x${photo.height} PNG")
        } else {
            // A JPEG value means nothing here.
            val level = (goal as? PhotoGoal.Quality)?.level ?: QualityLevel.Optimal
            level.tolerance.let { it to lighter(it) }
        }
        if (!worthIt(original.size.toLong(), result.size.toLong())) throw SkippedException(SkipReason.AlreadyLight, "${original.size} to ${result.size} bytes")

        target.writeBytes(result)
        photo.findDifference(PngPhoto.read(target.readBytes()), tolerance, settings.metadata)?.let { throw SkippedException(SkipReason.WouldLose, it) }
        return Compressed(target, result.size.toLong(), photo.width, photo.height, "PNG, tolerance $tolerance")
    }
}
