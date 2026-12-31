package fr.bajou.core.folders

import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.flow.Flow

/** Remembers the person's folders and where files must go. Nothing here touches a file. */
interface FolderStore {
    /** Paths of the folders the person chose. A new folder exists only here until a file is moved into it. */
    val folders: Flow<Set<String>>
    val plans: Flow<Map<MediaKey, String>>

    suspend fun add(folder: String)

    /** Adds folders and plans saved elsewhere, all or nothing. */
    suspend fun restore(folders: Set<String>, plans: Map<MediaKey, String>)

    /** Forgets the folder and what was planned for it. */
    suspend fun remove(folder: String)
    suspend fun plan(key: MediaKey, folder: String)
    suspend fun unplan(keys: Set<MediaKey>)
}
