package fr.bajou.data

import android.content.Context
import fr.bajou.core.backup.MemoryNoteStore
import fr.bajou.core.backup.MemoryNotes
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow

/** Two values: a preference file is enough. */
class FileMemoryNoteStore(context: Context) : MemoryNoteStore {
    private val file = context.getSharedPreferences("memory", Context.MODE_PRIVATE)
    override val notes = MutableStateFlow(
        MemoryNotes(file.getBoolean("met", false), if (file.contains("saved")) Instant.ofEpochMilli(file.getLong("saved", 0)) else null),
    )

    @Synchronized override fun update(change: (MemoryNotes) -> MemoryNotes) {
        val next = change(notes.value)
        file.edit().run {
            putBoolean("met", next.met)
            next.savedAt?.let { putLong("saved", it.toEpochMilli()) }
            apply()
        }
        notes.value = next
    }
}
