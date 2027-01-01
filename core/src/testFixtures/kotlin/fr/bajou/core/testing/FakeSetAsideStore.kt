package fr.bajou.core.testing

import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.SetAsideStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Follows the contract that `RoomSetAsideStore` is tested against. */
class FakeSetAsideStore : SetAsideStore {
    override val keys = MutableStateFlow(emptySet<MediaKey>())
    override suspend fun add(keys: Collection<MediaKey>) = this.keys.update { it + keys }
    override suspend fun remove(keys: Collection<MediaKey>) = this.keys.update { it - keys.toSet() }
}
