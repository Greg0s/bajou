package fr.bajou.core.compress

import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.SetAsideStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** A setting the person can pick. The built-in ones have no name here: the interface names them. */
data class Preset(val id: Long, val name: String?, val settings: CompressionSettings) {
    fun with(effort: PhotoEffort) = copy(settings = settings.with(effort))

    companion object {
        val Optimal = Preset(-1, null, CompressionSettings.Optimal)
        val Light = Preset(-2, null, CompressionSettings.Light)
        val builtIn = listOf(Optimal, Light)
    }
}

/** What compression remembers between two uses of the app. */
interface CompressionStore {
    /** Files already dealt with. Encoding one again would only wear it out, so they are never offered again. */
    val handled: Flow<Set<MediaKey>>
    suspend fun markHandled(key: MediaKey)

    /** All or nothing. */
    suspend fun markHandled(keys: Set<MediaKey>)

    /** Files the person wants to leave as they are. Unlike [handled], they can change their mind. */
    val leftAlone: SetAsideStore

    /** Applies to every preset. It has no effect on videos. */
    val effort: Flow<PhotoEffort>
    suspend fun setEffort(effort: PhotoEffort)

    /** Applies to everything. While the originals are kept, nights stay paused: they are there to free space. */
    val originals: Flow<Originals>
    suspend fun setOriginals(originals: Originals)

    /** Where lighter files go. Applies to everything, nights included. */
    val outputs: Flow<Outputs>
    suspend fun setOutputs(outputs: Outputs)

    /** The built-in ones, then the person's own, oldest first. All carry the chosen [effort]. */
    val presets: Flow<List<Preset>>

    /** Returns the id of the new preset. */
    suspend fun savePreset(name: String, settings: CompressionSettings): Long

    /** Falls back to Optimal when the deleted preset was the chosen one. */
    suspend fun deletePreset(id: Long)

    /** One of [presets]. */
    val chosen: Flow<Preset>
    suspend fun choose(id: Long)
}

/** Every file never to offer: dealt with, or left alone. Nights follow it like the screens. */
val CompressionStore.settled: Flow<Set<MediaKey>> get() = combine(handled, leftAlone.keys) { handled, leftAlone -> handled + leftAlone }
