package fr.bajou.core.testing

import fr.bajou.core.compress.*
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

/** Follows the contract that `RoomCompressionStore` is tested against. */
class FakeCompressionStore : CompressionStore {
    override val handled = MutableStateFlow(emptySet<MediaKey>())
    override val leftAlone = FakeSetAsideStore()
    override val effort = MutableStateFlow(PhotoEffort.Thorough)
    private val mine = MutableStateFlow(emptyList<Preset>())
    override val presets = combine(mine, effort) { mine, effort -> (Preset.builtIn + mine).map { it.with(effort) } }
    private val choice = MutableStateFlow(Preset.Optimal.id)
    private var nextId = 1L

    override suspend fun markHandled(key: MediaKey) = handled.update { it + key }
    override suspend fun markHandled(keys: Set<MediaKey>) = handled.update { it + keys }
    override suspend fun savePreset(name: String, settings: CompressionSettings): Long =
        nextId++.also { id -> mine.update { it + Preset(id, name, settings) } }
    override suspend fun deletePreset(id: Long) = mine.update { all -> all.filter { it.id != id } }
    override val originals = MutableStateFlow(Originals.Remove)
    override suspend fun setOriginals(originals: Originals) { this.originals.value = originals }
    override val outputs = MutableStateFlow(Outputs())
    override suspend fun setOutputs(outputs: Outputs) { this.outputs.value = outputs }
    override suspend fun setEffort(effort: PhotoEffort) { this.effort.value = effort }
    override val chosen = combine(presets, choice) { all, id -> all.firstOrNull { it.id == id } ?: all.first() }
    override suspend fun choose(id: Long) { choice.value = id }
}

/** Divides every file by four, except those of [refused]. A file in [held] waits until its value completes. */
class FakeCompressionEngine : CompressionEngine {
    val refused = HashMap<Long, SkipReason>()
    val held = HashMap<Long, CompletableDeferred<Unit>>()
    val asked = ArrayList<Pair<Long, CompressionSettings>>()

    override suspend fun compress(item: MediaItem, settings: CompressionSettings, target: File, progress: (Float) -> Unit): Compressed {
        asked += item.id to settings
        progress(0.5f)
        held[item.id]?.await()
        refused[item.id]?.let { throw SkippedException(it, "refused by the test") }
        target.writeText("lighter ${item.id}")
        return Compressed(target, item.sizeBytes / 4, item.width, item.height, "fake")
    }
}

class FakeOriginalReplacer : OriginalReplacer {
    val replaced = ArrayList<Long>()
    var recovered = 0
    var kept = 0L

    /** Bytes free for originals. */
    var space = Long.MAX_VALUE

    override suspend fun replace(item: MediaItem, lighter: File) {
        check(lighter.readText() == "lighter ${item.id}")
        if (kept + item.sizeBytes > space) throw SkippedException(SkipReason.NotEnoughSpace, "full")
        kept += item.sizeBytes
        replaced += item.id
    }
    override suspend fun settle() {}
    val copied = ArrayList<Long>()

    /** Where each of [copied] went, null for the folder of its original. */
    val copyFolders = ArrayList<String?>()
    override suspend fun addCopy(item: MediaItem, lighter: File, folder: String?): MediaKey {
        check(lighter.readText() == "lighter ${item.id}")
        copied += item.id
        copyFolders += folder
        return MediaKey(item.id + 1_000_000, "copy of ${item.name}", item.addedAt)
    }
    /** The repair succeeds once [allowed]. */
    var broken: MediaItem? = null
    var allowed = false
    override suspend fun unrepaired() = broken
    override suspend fun recover() { recovered++; if (allowed) broken = null }
    override suspend fun keptBytes() = kept
    override suspend fun deleteKept() = kept.also { kept = 0 }
}
