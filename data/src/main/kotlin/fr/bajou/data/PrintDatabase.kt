package fr.bajou.data

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import fr.bajou.core.choose.Thumbprint
import fr.bajou.core.media.MediaKey

@Entity(tableName = "print")
internal class PrintRow(@PrimaryKey val mediaId: Long, val name: String, val addedAtMillis: Long, val colors: ByteArray)

@Dao
internal interface PrintDao {
    @Query("SELECT * FROM print WHERE mediaId IN (:ids)") suspend fun find(ids: List<Long>): List<PrintRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(rows: List<PrintRow>)
}

@Database(entities = [PrintRow::class], version = 1)
internal abstract class PrintDatabase : RoomDatabase() {
    abstract fun prints(): PrintDao
}

/** Remembers the prints, so that photos are read only once. Losing them costs time, never data. */
class PrintStore(context: Context, name: String? = "prints.db") {
    private val database =
        (if (name == null) Room.inMemoryDatabaseBuilder<PrintDatabase>(context) else Room.databaseBuilder<PrintDatabase>(context, name))
            .setDriver(AndroidSQLiteDriver())
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    suspend fun find(keys: List<MediaKey>): Map<MediaKey, Thumbprint> {
        val rows = keys.chunked(500).flatMap { part -> database.prints().find(part.map { it.id }) }.associateBy { it.mediaId }
        return keys.mapNotNull { key ->
            // Android can hand out an id again: the name and the date tell another file apart.
            rows[key.id]?.takeIf { it.name == key.name && it.addedAtMillis == key.addedAt.toEpochMilli() }?.let { key to Thumbprint(it.colors) }
        }.toMap()
    }

    suspend fun save(prints: Map<MediaKey, Thumbprint>) =
        database.prints().save(prints.map { (key, print) -> PrintRow(key.id, key.name, key.addedAt.toEpochMilli(), print.bytes) })

    fun close() = database.close()
}
