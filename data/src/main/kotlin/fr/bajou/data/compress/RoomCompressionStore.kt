package fr.bajou.data.compress

import android.content.Context
import androidx.room3.AutoMigration
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.CompressionStore
import fr.bajou.core.compress.Metadata
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.Outputs
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.Preset
import fr.bajou.core.compress.QualityLevel
import fr.bajou.core.compress.Sound
import fr.bajou.core.compress.VideoCodec
import fr.bajou.core.compress.VideoGoal
import fr.bajou.core.compress.VideoSettings
import fr.bajou.core.media.MediaKey
import fr.bajou.data.RoomSetAsideStore
import fr.bajou.data.databaseBuilder
import fr.bajou.data.mediaKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

@Entity(tableName = "handled", primaryKeys = ["mediaId", "name", "addedAtMillis"])
internal data class HandledRow(val mediaId: Long, val name: String, val addedAtMillis: Long)

/** One goal column is filled for photos, and one for videos. */
internal data class SettingsColumns(
    val photoLevel: String?, val photoBytes: Long?, val photoJpeg: Int?,
    val maxMegapixels: Int?, val keepHdr: Boolean, val keepMotion: Boolean, val metadata: String,
    val videoLevel: String?, val videoBytes: Long?, val videoBitrate: Int?,
    val maxShortSide: Int?, val maxFps: Int?, val codec: String, val sound: String,
)

@Entity(tableName = "preset")
internal data class PresetRow(@PrimaryKey(autoGenerate = true) val id: Long, val name: String, @Embedded val settings: SettingsColumns)

/** A single row. A built-in preset has a negative id. */
@Entity(tableName = "choice")
internal data class ChoiceRow(@PrimaryKey val only: Int, val presetId: Long)

/** A single row. */
@Entity(tableName = "effort")
internal data class EffortRow(@PrimaryKey val only: Int, val effort: String)

/** A single row. */
@Entity(tableName = "originals")
internal data class OriginalsRow(@PrimaryKey val only: Int, val originals: String)

/** A single row. Null means the folder of the original. */
@Entity(tableName = "outputs")
internal data class OutputsRow(@PrimaryKey val only: Int, val photos: String?, val videos: String?)

private fun CompressionSettings.columns() = SettingsColumns(
    (photo.goal as? PhotoGoal.Quality)?.level?.name, (photo.goal as? PhotoGoal.Weight)?.bytes, (photo.goal as? PhotoGoal.Jpeg)?.value,
    photo.maxMegapixels, photo.keepHdr, photo.keepMotion, photo.metadata.name,
    (video.goal as? VideoGoal.Quality)?.level?.name, (video.goal as? VideoGoal.Weight)?.bytes, (video.goal as? VideoGoal.Bitrate)?.bitsPerSecond,
    video.maxShortSide, video.maxFps, video.codec.name, video.sound.name,
)

private fun SettingsColumns.settings() = CompressionSettings(
    PhotoSettings(
        photoLevel?.let { PhotoGoal.Quality(QualityLevel.valueOf(it)) } ?: photoBytes?.let(PhotoGoal::Weight) ?: PhotoGoal.Jpeg(photoJpeg!!),
        maxMegapixels, keepHdr, keepMotion, Metadata.valueOf(metadata),
    ),
    VideoSettings(
        videoLevel?.let { VideoGoal.Quality(QualityLevel.valueOf(it)) } ?: videoBytes?.let(VideoGoal::Weight) ?: VideoGoal.Bitrate(videoBitrate!!),
        maxShortSide, maxFps, VideoCodec.valueOf(codec), Sound.valueOf(sound),
    ),
)

@Dao
internal interface CompressionDao {
    @Query("SELECT * FROM handled") fun handled(): Flow<List<HandledRow>>
    /** In one transaction, like any insert of several rows. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun markHandled(rows: List<HandledRow>)
    @Query("SELECT * FROM preset ORDER BY id") fun presets(): Flow<List<PresetRow>>
    @Insert suspend fun save(row: PresetRow): Long
    @Query("DELETE FROM preset WHERE id = :id") suspend fun deletePreset(id: Long)
    @Query("SELECT presetId FROM choice") fun choice(): Flow<List<Long>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun choose(row: ChoiceRow)
    @Query("SELECT effort FROM effort") fun effort(): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun setEffort(row: EffortRow)
    @Query("SELECT originals FROM originals") fun originals(): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun setOriginals(row: OriginalsRow)
    @Query("SELECT * FROM outputs") fun outputs(): Flow<List<OutputsRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun setOutputs(row: OutputsRow)
}

@Database(
    entities = [HandledRow::class, PresetRow::class, ChoiceRow::class, EffortRow::class, OriginalsRow::class, OutputsRow::class], version = 4,
    autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3), AutoMigration(3, 4)],
)
internal abstract class CompressionDatabase : RoomDatabase() {
    abstract fun compression(): CompressionDao
}

/** [name] is null for a database that lives in memory. */
class RoomCompressionStore(context: Context, name: String? = "compression.db") : CompressionStore {
    private val database = databaseBuilder<CompressionDatabase>(context, name).build()
    private val dao = database.compression()

    override val handled = dao.handled().map { rows -> rows.mapTo(HashSet()) { mediaKey(it.mediaId, it.name, it.addedAtMillis) } }
        .flowOn(Dispatchers.Default)
    override suspend fun markHandled(key: MediaKey) = markHandled(setOf(key))
    override suspend fun markHandled(keys: Set<MediaKey>) = dao.markHandled(keys.map { HandledRow(it.id, it.name, it.addedAt.toEpochMilli()) })

    override val leftAlone = RoomSetAsideStore(context, name?.let { "left-alone-$it" })

    override val effort = dao.effort().map { rows -> rows.firstOrNull()?.let(PhotoEffort::valueOf) ?: PhotoEffort.Thorough }
    override suspend fun setEffort(effort: PhotoEffort) = dao.setEffort(EffortRow(0, effort.name))

    override val originals = dao.originals().map { rows -> rows.firstOrNull()?.let(Originals::valueOf) ?: Originals.Remove }
    override suspend fun setOriginals(originals: Originals) = dao.setOriginals(OriginalsRow(0, originals.name))

    override val outputs = dao.outputs().map { rows -> rows.firstOrNull()?.let { Outputs(it.photos, it.videos) } ?: Outputs() }
    override suspend fun setOutputs(outputs: Outputs) = dao.setOutputs(OutputsRow(0, outputs.photos, outputs.videos))

    override val presets = combine(dao.presets(), effort) { rows, effort ->
        (Preset.builtIn + rows.map { Preset(it.id, it.name, it.settings.settings()) }).map { it.with(effort) }
    }
    override suspend fun savePreset(name: String, settings: CompressionSettings) = dao.save(PresetRow(0, name, settings.columns()))
    override suspend fun deletePreset(id: Long) = dao.deletePreset(id)

    override val chosen = combine(presets, dao.choice()) { all, choice ->
        all.firstOrNull { it.id == choice.firstOrNull() } ?: all.first()
    }
    override suspend fun choose(id: Long) = dao.choose(ChoiceRow(0, id))

    fun close() { database.close(); leftAlone.close() }
}
