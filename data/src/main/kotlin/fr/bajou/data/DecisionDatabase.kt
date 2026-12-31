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
import fr.bajou.core.triage.DecisionStore
import fr.bajou.core.triage.TriageHistory
import fr.bajou.core.triage.Verdict
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn

@Entity(tableName = "decision")
internal data class DecisionRow(@PrimaryKey val mediaId: Long, val name: String, val addedAtMillis: Long, val verdict: String)

/** [completedBy] is the file whose decision finished the month, so that undoing it reopens the month. [NOBODY] for a month that was restored. */
@Entity(tableName = "sorted_month")
internal data class SortedMonthRow(@PrimaryKey val month: String, val completedBy: Long)

private const val NOBODY = -1L

@Dao
internal abstract class DecisionDao {
    @Query("SELECT * FROM decision") abstract fun decisions(): Flow<List<DecisionRow>>
    @Query("SELECT month FROM sorted_month") abstract fun sortedMonths(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun save(rows: List<DecisionRow>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) protected abstract suspend fun saveMonths(rows: List<SortedMonthRow>)
    @Query("DELETE FROM decision WHERE mediaId = :id AND name = :name AND addedAtMillis = :addedAt")
    protected abstract suspend fun delete(id: Long, name: String, addedAt: Long)
    @Query("DELETE FROM sorted_month WHERE completedBy = :id") protected abstract suspend fun reopenMonths(id: Long)

    @Transaction
    open suspend fun decide(rows: List<DecisionRow>, months: List<SortedMonthRow>) {
        save(rows)
        saveMonths(months)
    }

    @Transaction
    open suspend fun undo(keys: Collection<MediaKey>) = keys.forEach {
        delete(it.id, it.name, it.addedAt.toEpochMilli())
        reopenMonths(it.id)
    }

    @Transaction
    open suspend fun forget(keys: Set<MediaKey>) = keys.forEach { delete(it.id, it.name, it.addedAt.toEpochMilli()) }
}

@Database(entities = [DecisionRow::class, SortedMonthRow::class], version = 1)
internal abstract class DecisionDatabase : RoomDatabase() {
    abstract fun decisions(): DecisionDao
}

/** Decisions saved in the app's private storage. [name] is null for a database that lives in memory. */
class RoomDecisionStore(context: Context, name: String? = "decisions.db") : DecisionStore {
    private val database = databaseBuilder<DecisionDatabase>(context, name).build()
    private val dao = database.decisions()

    override val history = combine(dao.decisions(), dao.sortedMonths()) { decisions, months ->
        TriageHistory(
            decisions.associate { mediaKey(it.mediaId, it.name, it.addedAtMillis) to Verdict.valueOf(it.verdict) },
            months.mapTo(HashSet(), YearMonth::parse),
        )
    }.flowOn(Dispatchers.Default)

    override suspend fun decide(keys: Collection<MediaKey>, verdict: Verdict, completes: Map<YearMonth, MediaKey>) = dao.decide(
        keys.map { row(it, verdict) },
        completes.map { (month, key) -> SortedMonthRow(month.toString(), key.id) },
    )

    override suspend fun restore(verdicts: Map<MediaKey, Verdict>, months: Set<YearMonth>) =
        dao.decide(verdicts.map { (key, verdict) -> row(key, verdict) }, months.map { SortedMonthRow(it.toString(), NOBODY) })

    private fun row(key: MediaKey, verdict: Verdict) = DecisionRow(key.id, key.name, key.addedAt.toEpochMilli(), verdict.name)

    override suspend fun undo(keys: Collection<MediaKey>) = dao.undo(keys)
    override suspend fun forget(keys: Set<MediaKey>) = dao.forget(keys)

    fun close() = database.close()
}
