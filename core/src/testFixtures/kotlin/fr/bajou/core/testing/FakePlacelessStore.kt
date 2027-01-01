package fr.bajou.core.testing

import fr.bajou.core.details.PlacelessStore
import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Follows the contract that `RoomPlacelessStore` is tested against. */
class FakePlacelessStore : PlacelessStore {
    override val keys = MutableStateFlow(emptySet<MediaKey>())
    override suspend fun add(keys: Collection<MediaKey>) = this.keys.update { it + keys }
    override suspend fun remove(keys: Collection<MediaKey>) = this.keys.update { it - keys.toSet() }
}
