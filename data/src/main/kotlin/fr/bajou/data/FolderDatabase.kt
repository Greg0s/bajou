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
import fr.bajou.core.folders.FolderStore
import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "folder")
internal data class FolderRow(@PrimaryKey val path: String)

@Entity(tableName = "planned_move")
internal data class PlannedMoveRow(@PrimaryKey val mediaId: Long, val name: String, val addedAtMillis: Long, val folder: String)

@Dao
internal abstract class FolderDao {
    @Query("SELECT path FROM folder") abstract fun folders(): Flow<List<String>>
    @Query("SELECT * FROM planned_move") abstract fun plans(): Flow<List<PlannedMoveRow>>

    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun add(row: FolderRow)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun plan(row: PlannedMoveRow)
    @Query("DELETE FROM folder WHERE path = :path") protected abstract suspend fun deleteFolder(path: String)
    @Query("DELETE FROM planned_move WHERE folder = :path") protected abstract suspend fun deletePlansFor(path: String)
    @Query("DELETE FROM planned_move WHERE mediaId = :id AND name = :name AND addedAtMillis = :addedAt")
    protected abstract suspend fun deletePlan(id: Long, name: String, addedAt: Long)

    @Transaction
    open suspend fun restore(folders: List<FolderRow>, plans: List<PlannedMoveRow>) {
        folders.forEach { add(it) }
        plans.forEach { plan(it) }
    }

    @Transaction
    open suspend fun remove(path: String) {
        deleteFolder(path)
        deletePlansFor(path)
    }

    @Transaction
    open suspend fun unplan(keys: Set<MediaKey>) = keys.forEach { deletePlan(it.id, it.name, it.addedAt.toEpochMilli()) }
}

/** Apart from the decisions, so that each database can change without a migration of the other. */
@Database(entities = [FolderRow::class, PlannedMoveRow::class], version = 1)
internal abstract class FolderDatabase : RoomDatabase() {
    abstract fun folders(): FolderDao
}

/** The person's folders, saved in the app's private storage. [name] is null for a database that lives in memory. */
class RoomFolderStore(context: Context, name: String? = "folders.db") : FolderStore {
    private val database = databaseBuilder<FolderDatabase>(context, name).build()
    private val dao = database.folders()

    override val folders = dao.folders().map { it.toSet() }
    override val plans = dao.plans().map { rows ->
        rows.associate { mediaKey(it.mediaId, it.name, it.addedAtMillis) to it.folder }
    }

    override suspend fun add(folder: String) = dao.add(FolderRow(folder))
    override suspend fun remove(folder: String) = dao.remove(folder)
    override suspend fun restore(folders: Set<String>, plans: Map<MediaKey, String>) =
        dao.restore(folders.map(::FolderRow), plans.map { (key, folder) -> row(key, folder) })
    override suspend fun plan(key: MediaKey, folder: String) = dao.plan(row(key, folder))
    private fun row(key: MediaKey, folder: String) = PlannedMoveRow(key.id, key.name, key.addedAt.toEpochMilli(), folder)
    override suspend fun unplan(keys: Set<MediaKey>) = dao.unplan(keys)

    fun close() = database.close()
}
