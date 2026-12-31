package fr.bajou.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.backup.MemoryNotes
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileMemoryNoteStoreTest {
    @Test fun survivesARestart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(MemoryNotes(), FileMemoryNoteStore(context).notes.value)
        val notes = MemoryNotes(met = true, savedAt = Instant.parse("2026-12-31T12:00:00Z"))
        FileMemoryNoteStore(context).update { notes }
        assertEquals(notes, FileMemoryNoteStore(context).notes.value)
    }
}
