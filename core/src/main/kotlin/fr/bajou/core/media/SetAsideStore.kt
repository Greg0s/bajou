package fr.bajou.core.media

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Files the person set aside for good: the app no longer suggests anything about them on one subject, such as their place. */
interface SetAsideStore {
    val keys: Flow<Set<MediaKey>>
    suspend fun add(keys: Collection<MediaKey>)
    suspend fun remove(keys: Collection<MediaKey>)
}

/** [new] is the same picture as [old]: moved, or made lighter. */
suspend fun SetAsideStore.follow(old: MediaKey, new: MediaKey) { if (old in keys.first()) add(listOf(new)) }
