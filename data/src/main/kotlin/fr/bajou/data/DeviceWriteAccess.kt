package fr.bajou.data

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.provider.MediaStore
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.routines.WriteAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DeviceWriteAccess(private val context: Context) : WriteAccess {
    /** Android still asks when the app may not read the places. */
    override val silent get() =
        MediaStore.canManageMedia(context) && context.checkSelfPermission(ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    override suspend fun allowed(items: List<MediaItem>): Set<MediaKey> = withContext(Dispatchers.IO) {
        items.chunked(500).flatMapTo(HashSet()) { part ->
            val answers = context.checkUriPermissions(part.map { it.uri() }, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            part.filterIndexed { i, _ -> answers[i] == PackageManager.PERMISSION_GRANTED }.map { it.key }
        }
    }
}
