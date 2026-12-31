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
import fr.bajou.core.copies.CopyStore
import fr.bajou.core.copies.Fingerprint
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** What was read in a file. It counts only while the file keeps its size and its date of change. */
@Entity(tableName = "fingerprint")
internal data class FingerprintRow(
    @PrimaryKey val mediaId: Long, val name: String, val addedAtMillis: Long, val sizeBytes: Long, val modifiedAtMillis: Long, val hex: String,
)

@Entity(tableName = "accepted")
internal data class AcceptedRow(@PrimaryKey val hex: String, val copies: Int)

@Dao
internal interface CopyDao {
    @Query("SELECT * FROM fingerprint WHERE mediaId IN (:ids)") suspend fun find(ids: List<Long>): List<FingerprintRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(rows: List<FingerprintRow>)
    @Query("SELECT * FROM accepted") fun accepted(): Flow<List<AcceptedRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun accept(rows: List<AcceptedRow>)
}

@Database(entities = [FingerprintRow::class, AcceptedRow::class], version = 1)
internal abstract class CopyDatabase : RoomDatabase() {
    abstract fun copies(): CopyDao
}

/** Remembers what was read in files that weigh the same, and the copies kept on purpose. */
class RoomCopyStore(context: Context, name: String? = "copies.db") : CopyStore {
    private val database = databaseBuilder<CopyDatabase>(context, name).build()
    private val dao = database.copies()

    override val accepted = dao.accepted().map { rows -> rows.associate { Fingerprint(it.hex) to it.copies } }
    override suspend fun accept(groups: Map<Fingerprint, Int>) = dao.accept(groups.map { (print, copies) -> AcceptedRow(print.hex, copies) })

    suspend fun find(items: List<MediaItem>): Map<MediaKey, Fingerprint> {
        val rows = items.chunked(500).flatMap { part -> dao.find(part.map { it.id }) }.associateBy { it.mediaId }
        return items.mapNotNull { item -> rows[item.id]?.takeIf { it == row(item, it.hex) }?.let { item.key to Fingerprint(it.hex) } }.toMap()
    }

    suspend fun save(prints: Map<MediaItem, Fingerprint>) = dao.save(prints.map { (item, print) -> row(item, print.hex) })

    private fun row(item: MediaItem, hex: String) =
        FingerprintRow(item.id, item.name, item.addedAt.toEpochMilli(), item.sizeBytes, item.modifiedAt.toEpochMilli(), hex)

    fun close() = database.close()
}
