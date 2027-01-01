package fr.bajou.core.details

import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** The files the person wants to leave without a place: the app no longer suggests one for them. */
interface PlacelessStore {
    val keys: Flow<Set<MediaKey>>
    suspend fun add(keys: Collection<MediaKey>)
    suspend fun remove(keys: Collection<MediaKey>)
}

/** [new] is the same picture as [old]: moved, or made lighter. */
suspend fun PlacelessStore.follow(old: MediaKey, new: MediaKey) { if (old in keys.first()) add(listOf(new)) }
