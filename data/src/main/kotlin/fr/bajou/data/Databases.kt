package fr.bajou.data

import android.content.Context
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import fr.bajou.core.media.MediaKey
import java.time.Instant

/** Every database of the app opens here. [name] is null for one that lives in memory. */
internal inline fun <reified T : RoomDatabase> databaseBuilder(context: Context, name: String?): RoomDatabase.Builder<T> =
    (if (name == null) Room.inMemoryDatabaseBuilder<T>(context) else Room.databaseBuilder<T>(context, name)).setDriver(AndroidSQLiteDriver())

/** The file a row speaks of. */
internal fun mediaKey(id: Long, name: String, addedAtMillis: Long) = MediaKey(id, name, Instant.ofEpochMilli(addedAtMillis))
