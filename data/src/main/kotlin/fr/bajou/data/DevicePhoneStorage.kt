package fr.bajou.data

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.storage.StorageManager
import fr.bajou.core.media.PhoneStorage
import fr.bajou.core.media.StorageSpace
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The same figures as Android's settings: the total is the size printed on the box. */
class DevicePhoneStorage(context: Context) : PhoneStorage {
    private val stats = context.getSystemService(StorageStatsManager::class.java)

    override suspend fun read(): StorageSpace? = withContext(Dispatchers.IO) {
        try {
            val total = stats.getTotalBytes(StorageManager.UUID_DEFAULT)
            StorageSpace(total - stats.getFreeBytes(StorageManager.UUID_DEFAULT), total)
        } catch (_: IOException) {
            null
        }
    }
}
