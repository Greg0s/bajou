package fr.bajou.core.compress

import fr.bajou.core.folders.FileMover
import fr.bajou.core.folders.sameFolder
import fr.bajou.core.media.FilesInUse
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Puts a compressed file in place of its original, or next to it. */
interface OriginalReplacer {
    /**
     * Keeps the original in the system trash, writes [lighter] in its place, and reads the result back.
     * The file keeps its id, name, dates and folder. If anything goes wrong the original is put back.
     *
     * @throws SkippedException when the original stays as it was.
     */
    suspend fun replace(item: MediaItem, lighter: File)

    /** Returns once Android has read the last replaced file again, which it does late. Moving that file before could make it lose its id. */
    suspend fun settle()

    /**
     * Adds [lighter] as a new file in [folder], or next to [item] when it is null, with the same date, and reads it back. The original is only read.
     * Returns what identifies the new file.
     *
     * @throws SkippedException when nothing was added.
     */
    suspend fun addCopy(item: MediaItem, lighter: File, folder: String? = null): MediaKey

    /** Finishes or undoes a replacement that a crash interrupted. Call it before any other work. */
    suspend fun recover()

    /**
     * The file that [recover] could not repair, because Android wants to hear the person first, as after the app was stopped by force or the phone restarted.
     * Its original is back in the gallery, next to it. Null when everything is in order.
     */
    suspend fun unrepaired(): MediaItem?

    /** Weight of the originals still in the trash. */
    suspend fun keptBytes(): Long

    /** Deletes these originals for good, to free their space now. Returns the bytes freed. */
    suspend fun deleteKept(): Long
}

data class CompressionProgress(
    val total: Int,
    val expectedGain: Long,
    val done: Int = 0,
    val gained: Long = 0,
    val compressed: Int = 0,
    val skipped: Map<SkipReason, Int> = emptyMap(),
    /** The file being compressed, and how far it is, from 0 to 1. */
    val current: MediaItem? = null,
    val currentProgress: Float = 0f,
    val running: Boolean = true,
    /** The phone is full: the others wait until space is freed. */
    val outOfSpace: Boolean = false,
    /** With [Originals.Keep], nothing is ever [gained]. */
    val originals: Originals = Originals.Remove,
    val outputs: Outputs = Outputs(),
    /** Files that are lighter, but could not leave their folder for the one of [outputs]. */
    val unmoved: Int = 0,
) {
    val progress get() = if (total == 0) 1f else ((done + currentProgress) / total).coerceIn(0f, 1f)
}

/** Compresses files one after the other, whatever screen is shown. */
class CompressionJob(
    private val engine: CompressionEngine,
    private val replacer: OriginalReplacer,
    private val store: CompressionStore,
    private val workFolder: () -> File,
    private val scope: CoroutineScope,
    private val inUse: FilesInUse = FilesInUse(),
    /** Called after each replaced file, as Android announces changes late. */
    private val onReplaced: () -> Unit = {},
    private val mover: FileMover = FileMover { _, _ -> null },
    /** Called when a move changed the key of a file, with the former one. */
    private val onNewKey: suspend (MediaKey, MediaItem) -> Unit = { _, _ -> },
    /** Called with the original and its new copy. */
    private val onCopied: suspend (MediaItem, MediaKey) -> Unit = { _, _ -> },
) {
    private val progress = MutableStateFlow<CompressionProgress?>(null)

    /** Null when nothing was started, or once the result has been seen. */
    val state: StateFlow<CompressionProgress?> = progress
    private var job: Job? = null

    /** Does nothing while another run is going on. */
    fun start(plan: CompressionPlan, settings: CompressionSettings, originals: Originals = Originals.Remove) {
        if (progress.value?.running == true) return
        progress.value = CompressionProgress(plan.items.size, if (originals == Originals.Keep) 0 else plan.gain, originals = originals)
        job = scope.launch {
            try {
                val target = File(workFolder().apply { mkdirs() }, "current")
                // Read here, so that nights and notifications follow the same choice as the screen.
                val outputs = store.outputs.first()
                progress.update { it?.copy(outputs = outputs) }
                replacer.recover()
                // Nothing can be replaced before that file is repaired: the app asks about it when it opens.
                if (originals == Originals.Remove && replacer.unrepaired() != null) return@launch
                for (item in plan.items) if (!compress(item, settings, originals, outputs.of(item.kind), target)) break
                target.delete()
            } finally {
                progress.update { it?.copy(running = false, current = null, currentProgress = 0f) }
            }
        }
    }

    /** Leaves the current file as it was. Files already replaced stay so. */
    suspend fun stop() { job?.cancelAndJoin() }

    fun clear() { progress.update { if (it?.running == true) it else null } }

    /** Returns false when it is no use going on. */
    private suspend fun compress(item: MediaItem, settings: CompressionSettings, originals: Originals, folder: String?, target: File): Boolean {
        progress.update { it?.copy(current = item, currentProgress = 0f) }
        val skipped = try {
            inUse.use(item.key) { finish(item, settings, originals, folder, target) } ?: throw SkippedException(SkipReason.Failed, "used by another part of the app")
            null
        } catch (e: CancellationException) {
            target.delete()
            throw e
        } catch (e: SkippedException) {
            e.reason
        }
        if (skipped == SkipReason.NotEnoughSpace) {
            progress.update { it?.copy(outOfSpace = true) }
            return false
        }
        if (skipped != null) {
            if (skipped.lasting) store.markHandled(item.key)
            progress.update { it?.copy(skipped = it.skipped + (skipped to (it.skipped[skipped] ?: 0) + 1)) }
        }
        progress.update { it?.copy(done = it.done + 1, currentProgress = 0f) }
        return true
    }

    private suspend fun finish(item: MediaItem, settings: CompressionSettings, originals: Originals, folder: String?, target: File) {
        val lighter = engine.compress(item, settings, target) { done -> progress.update { it?.copy(currentProgress = done) } }
        // From here on, stopping in the middle would only mean undoing the work.
        withContext(NonCancellable) {
            val gained = if (originals == Originals.Keep) {
                val copy = replacer.addCopy(item, lighter.file, folder)
                store.markHandled(copy)
                onCopied(item, copy)
                0
            } else {
                replacer.replace(item, lighter.file)
                item.sizeBytes - lighter.bytes
            }
            // Before the move: whatever happens to it, the file is never compressed twice.
            store.markHandled(item.key)
            val moved = originals == Originals.Keep || folder == null || sameFolder(folder, item.folder) || move(item.copy(sizeBytes = lighter.bytes), folder)
            progress.update { it?.copy(unmoved = it.unmoved + if (moved) 0 else 1, gained = it.gained + gained, compressed = it.compressed + 1) }
            onReplaced()
        }
    }

    /** The file is safe and lighter already: one that cannot move simply stays in its folder. */
    private suspend fun move(item: MediaItem, folder: String): Boolean {
        replacer.settle()
        val moved = mover.move(item, folder) ?: return false
        if (moved.key != item.key) {
            store.markHandled(moved.key)
            onNewKey(item.key, moved)
        }
        return true
    }

    /** The others can succeed another day or with another setting. */
    private val SkipReason.lasting get() = this in setOf(SkipReason.AlreadyLight, SkipReason.UnsupportedFormat, SkipReason.Unreadable, SkipReason.WouldLose)
}
