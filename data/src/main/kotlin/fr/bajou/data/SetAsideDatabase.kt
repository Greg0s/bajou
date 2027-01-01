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
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.SetAsideStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

@Entity(tableName = "set_aside")
internal data class SetAsideRow(@PrimaryKey val mediaId: Long, val name: String, val addedAtMillis: Long)

@Dao
internal abstract class SetAsideDao {
    @Query("SELECT * FROM set_aside") abstract fun all(): Flow<List<SetAsideRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun add(rows: List<SetAsideRow>)
    @Query("DELETE FROM set_aside WHERE mediaId = :id AND name = :name AND addedAtMillis = :addedAt")
    protected abstract suspend fun delete(id: Long, name: String, addedAt: Long)

    @Transaction
    open suspend fun remove(keys: Collection<MediaKey>) = keys.forEach { delete(it.id, it.name, it.addedAt.toEpochMilli()) }
}

/** One small database per subject, named by [RoomSetAsideStore]. */
@Database(entities = [SetAsideRow::class], version = 1)
internal abstract class SetAsideDatabase : RoomDatabase() {
    abstract fun files(): SetAsideDao
}

/** [name] tells which choice these files are about. Null for a database that lives in memory. */
class RoomSetAsideStore(context: Context, name: String?) : SetAsideStore {
    private val database = databaseBuilder<SetAsideDatabase>(context, name).build()
    private val dao = database.files()

    override val keys = dao.all().map { rows -> rows.mapTo(HashSet()) { mediaKey(it.mediaId, it.name, it.addedAtMillis) }.toSet() }.flowOn(Dispatchers.Default)
    override suspend fun add(keys: Collection<MediaKey>) = dao.add(keys.map { SetAsideRow(it.id, it.name, it.addedAt.toEpochMilli()) })
    override suspend fun remove(keys: Collection<MediaKey>) = dao.remove(keys)

    fun close() = database.close()
}
