package fr.bajou.core.compress

import fr.bajou.core.media.MediaItem
import java.io.File

/** A checked compressed version. [detail] is for logs and measurements, in English. */
data class Compressed(val file: File, val bytes: Long, val width: Int, val height: Int, val detail: String)

interface CompressionEngine {
    /**
     * Writes a lighter version of [item] into [target], reads it back and checks it. The original is only read.
     *
     * @throws SkippedException when the file is better left as it is. [target] may then hold anything.
     */
    suspend fun compress(item: MediaItem, settings: CompressionSettings, target: File, progress: (Float) -> Unit = {}): Compressed
}
