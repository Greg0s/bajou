package fr.magicwand.core.media

import kotlinx.coroutines.flow.Flow

/** The photos and videos the person lets the app see. */
interface MediaLibrary {
    /** Emits the whole library, then again after each change. Files in the system trash are left out. */
    val items: Flow<List<MediaItem>>

    /** Reads the library again, for changes Android does not announce, such as a new permission. */
    fun refresh()

    /** Reads the system index now, and returns the files of [keys] still in the library. */
    suspend fun stillPresent(keys: Set<MediaKey>): Set<MediaKey>
}
