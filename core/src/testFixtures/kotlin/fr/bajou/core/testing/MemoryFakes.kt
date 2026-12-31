package fr.bajou.core.testing

import fr.bajou.core.backup.MemoryNoteStore
import fr.bajou.core.backup.MemoryNotes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Follows the contract that `FileMemoryNoteStore` is tested against. */
class FakeMemoryNoteStore(start: MemoryNotes = MemoryNotes()) : MemoryNoteStore {
    override val notes = MutableStateFlow(start)
    override fun update(change: (MemoryNotes) -> MemoryNotes) = notes.update(change)
}
