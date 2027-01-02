package fr.bajou.data

import android.content.Context
import androidx.room3.AutoMigration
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
    /** Once the file was read whole. */
    val whole: String? = null,
)

@Entity(tableName = "accepted")
internal data class AcceptedRow(@PrimaryKey val hex: String, val copies: Int)

@Dao
internal interface CopyDao {
    @Query("SELECT * FROM fingerprint WHERE mediaId IN (:ids)") suspend fun find(ids: List<Long>): List<FingerprintRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(rows: List<FingerprintRow>)
    @Query("UPDATE fingerprint SET whole = :whole WHERE mediaId = :id") suspend fun saveWhole(id: Long, whole: String)
    @Query("SELECT * FROM accepted") fun accepted(): Flow<List<AcceptedRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun accept(rows: List<AcceptedRow>)
}

@Database(entities = [FingerprintRow::class, AcceptedRow::class], version = 2, autoMigrations = [AutoMigration(1, 2)])
internal abstract class CopyDatabase : RoomDatabase() {
    abstract fun copies(): CopyDao
}

/** Remembers what was read in files that weigh the same, and the copies kept on purpose. */
class RoomCopyStore(context: Context, name: String? = "copies.db") : CopyStore {
    private val database = databaseBuilder<CopyDatabase>(context, name).build()
    private val dao = database.copies()

    override val accepted = dao.accepted().map { rows -> rows.associate { Fingerprint(it.hex) to it.copies } }
    override suspend fun accept(groups: Map<Fingerprint, Int>) = dao.accept(groups.map { (print, copies) -> AcceptedRow(print.hex, copies) })

    suspend fun find(items: List<MediaItem>): Map<MediaKey, Fingerprint> = rows(items).mapValues { Fingerprint(it.value.hex) }

    suspend fun findWhole(items: List<MediaItem>): Map<MediaKey, Fingerprint> =
        rows(items).mapNotNull { (key, row) -> row.whole?.let { key to Fingerprint(it) } }.toMap()

    private suspend fun rows(items: List<MediaItem>): Map<MediaKey, FingerprintRow> {
        val rows = items.chunked(500).flatMap { part -> dao.find(part.map { it.id }) }.associateBy { it.mediaId }
        return items.mapNotNull { item -> rows[item.id]?.takeIf { it == row(item, it.hex, it.whole) }?.let { item.key to it } }.toMap()
    }

    suspend fun save(prints: Map<MediaItem, Fingerprint>) = dao.save(prints.map { (item, print) -> row(item, print.hex) })

    /** Of a file whose fingerprint is already saved. */
    suspend fun saveWhole(item: MediaItem, print: Fingerprint) = dao.saveWhole(item.id, print.hex)

    private fun row(item: MediaItem, hex: String, whole: String? = null) =
        FingerprintRow(item.id, item.name, item.addedAt.toEpochMilli(), item.sizeBytes, item.modifiedAt.toEpochMilli(), hex, whole)

    fun close() = database.close()
}
