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
import kotlinx.coroutines.flow.Flow

/** What was read in a file. It can always be read again: this is only a memory, not the reference. */
@Entity(tableName = "place")
internal data class PlaceRow(
    @PrimaryKey val mediaId: Long, val name: String, val addedAtMillis: Long, val sizeBytes: Long,
    val readable: Boolean, val latitude: Double?, val longitude: Double?,
)

@Dao
internal interface PlaceDao {
    @Query("SELECT * FROM place") fun all(): Flow<List<PlaceRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(rows: List<PlaceRow>)
}

@Database(entities = [PlaceRow::class], version = 1)
internal abstract class PlaceDatabase : RoomDatabase() {
    abstract fun places(): PlaceDao

    companion object {
        fun open(context: Context, name: String? = "places.db"): PlaceDatabase =
            (if (name == null) Room.inMemoryDatabaseBuilder<PlaceDatabase>(context) else Room.databaseBuilder<PlaceDatabase>(context, name))
                .setDriver(AndroidSQLiteDriver()).build()
    }
}
