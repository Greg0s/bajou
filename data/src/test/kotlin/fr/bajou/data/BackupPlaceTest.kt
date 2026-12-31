package fr.bajou.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.backup.Backup
import fr.bajou.core.backup.BackupFile
import fr.bajou.core.backup.SavedFile
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.Verdict
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupPlaceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val place = DeviceBackupPlace(context)
    private val file = File(context.cacheDir, "bajou.bajou")
    private val noon = Instant.parse("2026-12-31T12:00:00Z")
    private fun backup(files: Int) = Backup(noon, List(files) { photo(it + 1L).run { SavedFile(key, takenAt, sizeBytes, Verdict.Keep) } })

    @Test fun aShorterBackupReplacesALongerOne() = runBlocking {
        for (files in listOf(500, 2)) {
            place.write(Uri.fromFile(file), backup(files))
            assertEquals(backup(files), place.read(Uri.fromFile(file)))
        }
    }

    @Test fun aFileThatCannotBeWrittenIsNotCalledSaved() {
        assertThrows(IOException::class.java) { runBlocking { place.write(Uri.fromFile(File(context.cacheDir, "missing/bajou.bajou")), backup(1)) } }
    }

    @Test fun anotherFileIsRefused() {
        file.writeText("not a backup")
        assertThrows(BackupFile.Unreadable::class.java) { runBlocking { place.read(Uri.fromFile(file)) } }
    }
}
