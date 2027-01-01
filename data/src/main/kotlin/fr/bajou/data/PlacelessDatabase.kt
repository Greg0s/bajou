package fr.bajou.data

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import fr.bajou.core.details.PlacelessStore
import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

@Entity(tableName = "placeless")
internal data class PlacelessRow(@PrimaryKey val mediaId: Long, val name: String, val addedAtMillis: Long)

@Dao
internal abstract class PlacelessDao {
    @Query("SELECT * FROM placeless") abstract fun all(): Flow<List<PlacelessRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun add(rows: List<PlacelessRow>)
    @Query("DELETE FROM placeless WHERE mediaId = :id AND name = :name AND addedAtMillis = :addedAt")
    protected abstract suspend fun delete(id: Long, name: String, addedAt: Long)

    @Transaction
    open suspend fun remove(keys: Collection<MediaKey>) = keys.forEach { delete(it.id, it.name, it.addedAt.toEpochMilli()) }
}

/** Apart from [PlaceDatabase], which can be thrown away and read again: this is a choice of the person. */
@Database(entities = [PlacelessRow::class], version = 1)
internal abstract class PlacelessDatabase : RoomDatabase() {
    abstract fun placeless(): PlacelessDao
}

/** [name] is null for a database that lives in memory. */
class RoomPlacelessStore(context: Context, name: String? = "placeless.db") : PlacelessStore {
    private val database = databaseBuilder<PlacelessDatabase>(context, name).build()
    private val dao = database.placeless()

    override val keys = dao.all().map { rows -> rows.mapTo(HashSet()) { mediaKey(it.mediaId, it.name, it.addedAtMillis) }.toSet() }.flowOn(Dispatchers.Default)
    override suspend fun add(keys: Collection<MediaKey>) = dao.add(keys.map { PlacelessRow(it.id, it.name, it.addedAt.toEpochMilli()) })
    override suspend fun remove(keys: Collection<MediaKey>) = dao.remove(keys)

    fun close() = database.close()
}
