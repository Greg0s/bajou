package fr.bajou.data

import android.content.Context
import android.net.Uri
import fr.bajou.core.backup.Backup
import fr.bajou.core.backup.BackupFile
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where a backup goes: a file the person picks in Android's own screen, on the phone or in any app that keeps files. */
interface BackupPlace {
    /** Returns once the file was read again and holds everything. @throws IOException otherwise. */
    suspend fun write(place: Uri, backup: Backup)

    /** @throws BackupFile.Unreadable when it is not a whole backup. */
    suspend fun read(place: Uri): Backup
}

class DeviceBackupPlace(context: Context) : BackupPlace {
    private val resolver = context.contentResolver

    override suspend fun write(place: Uri, backup: Backup) = withContext(Dispatchers.IO) {
        val bytes = BackupFile.write(backup)
        opening {
            // "t": a file that is replaced by a shorter one must not keep its end.
            (resolver.openOutputStream(place, "wt") ?: throw IOException("no stream")).use { it.write(bytes) }
            val written = (resolver.openInputStream(place) ?: throw IOException("no stream")).use { it.readBytes() }
            if (!written.contentEquals(bytes)) throw IOException("the file is not what was written")
        }
    }

    override suspend fun read(place: Uri) = withContext(Dispatchers.IO) {
        opening { (resolver.openInputStream(place) ?: throw IOException("no stream")).use { BackupFile.read(it.buffered()) } }
    }

    /** The app that holds the file can refuse in its own way. */
    private inline fun <T> opening(work: () -> T): T = try { work() } catch (e: SecurityException) { throw IOException(e) } catch (e: IllegalArgumentException) { throw IOException(e) }
}
