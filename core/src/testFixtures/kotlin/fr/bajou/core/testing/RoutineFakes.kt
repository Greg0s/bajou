package fr.bajou.core.testing

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.routines.NightBlock
import fr.bajou.core.routines.Notices
import fr.bajou.core.routines.RoutineMemory
import fr.bajou.core.routines.RoutineStore
import fr.bajou.core.routines.WriteAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Follows the contract that `FileRoutineStore` is tested against. */
class FakeRoutineStore(start: RoutineMemory = RoutineMemory()) : RoutineStore {
    override val memory = MutableStateFlow(start)
    override fun update(change: (RoutineMemory) -> RoutineMemory) = memory.update(change)
}

class FakeWriteAccess(override var silent: Boolean = true) : WriteAccess {
    val open = HashSet<Long>()
    override suspend fun allowed(items: List<MediaItem>): Set<MediaKey> = items.filter { it.id in open }.mapTo(HashSet()) { it.key }
}

class FakeNotices : Notices {
    val shown = ArrayList<String>()
    override fun somethingToSort(count: Int) { shown += "sort $count" }
    override fun freshFiles(count: Int, gain: Long?) { shown += if (gain == null) "copies of $count" else "fresh $count" }
    override fun nightBlocked(block: NightBlock, count: Int) { shown += "$block $count" }
}
