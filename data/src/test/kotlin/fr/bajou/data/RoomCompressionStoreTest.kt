package fr.bajou.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.compress.*
import fr.bajou.core.compress.settled
import fr.bajou.core.testing.FakeCompressionStore
import fr.bajou.core.testing.photo
import fr.bajou.data.compress.RoomCompressionStore
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomCompressionStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val pro = CompressionSettings(
        PhotoSettings(PhotoGoal.Weight(1_000_000), 8, keepHdr = false, keepMotion = false, metadata = Metadata.NoPlace),
        VideoSettings(VideoGoal.Bitrate(12_000_000), 1080, 30, VideoCodec.H264, Sound.Lighter),
    )
    private val other = CompressionSettings(PhotoSettings(PhotoGoal.Jpeg(85)), VideoSettings(VideoGoal.Weight(25_000_000)))

    private suspend fun CompressionStore.all() = Triple(handled.first(), presets.first(), chosen.first()).also { assertEquals(effort.first(), chosen.first().settings.photo.effort) }

    /** The same steps on the real store and on the fake used by every other test: the fake must not lie. */
    private fun both(steps: suspend (CompressionStore) -> Unit) = runBlocking {
        val room = RoomCompressionStore(context, name = null)
        val fake = FakeCompressionStore()
        steps(room); steps(fake)
        val result = room.all()
        assertEquals(fake.all(), result)
        room.close()
        result
    }

    @Test fun startsWithOptimal() = assertEquals(Triple(emptySet<Any>(), Preset.builtIn, Preset.Optimal), both {})

    @Test fun everySettingSurvives() {
        val (_, presets, chosen) = both { it.savePreset("Voyage", pro); it.choose(it.savePreset("Famille", other)) }
        assertEquals(listOf(CompressionSettings.Optimal, CompressionSettings.Light, pro, other), presets.map { it.settings })
        assertEquals("Famille", chosen.name)
    }

    @Test fun deletingTheChosenPresetFallsBackToOptimal() {
        assertEquals(Preset.Optimal, both { val id = it.savePreset("Voyage", pro); it.choose(id); it.deletePreset(id) }.third)
        assertEquals(Preset.Light, both { it.choose(Preset.Light.id) }.third)
    }

    @Test fun handledFilesAreRememberedOnce() {
        assertEquals(setOf(photo(1).key), both { it.markHandled(photo(1).key); it.markHandled(photo(1).key) }.first)
        val two = setOf(photo(1).key, photo(2).key)
        assertEquals(two, both { it.markHandled(photo(1).key); it.markHandled(two) }.first)
    }

    @Test fun filesLeftAloneAreNotHandled() {
        both {
            it.leftAlone.add(listOf(photo(1).key, photo(2).key)); it.leftAlone.remove(listOf(photo(2).key)); it.markHandled(photo(3).key)
            assertEquals(setOf(photo(3).key), it.handled.first())
            assertEquals(setOf(photo(1).key, photo(3).key), it.settled.first())
        }
    }

    @Test fun theEffortAppliesToEveryPreset() {
        val (_, presets, chosen) = both { it.savePreset("Voyage", pro); it.choose(Preset.Light.id); it.setEffort(PhotoEffort.Fast) }
        assertEquals(listOf(PhotoEffort.Fast), presets.map { it.settings.photo.effort }.distinct())
        assertEquals(Preset.Light.with(PhotoEffort.Fast), chosen)
    }

    @Test fun theOriginalsGoUnlessToldOtherwise() {
        both { assertEquals(Originals.Remove, it.originals.first()); it.setOriginals(Originals.Keep); assertEquals(Originals.Keep, it.originals.first()) }
    }

    @Test fun theOutputFoldersAreRemembered() {
        both {
            assertEquals(Outputs(), it.outputs.first())
            it.setOutputs(Outputs(videos = "Pictures/Films/")); assertEquals(Outputs(videos = "Pictures/Films/"), it.outputs.first())
            it.setOutputs(Outputs()); assertEquals(Outputs(), it.outputs.first())
        }
    }

    /** A database written by version 0.3 of the app. */
    @Test fun theFirstDatabaseKeepsItsPresets() = runBlocking {
        val schema = JSONObject(File("schemas/fr.bajou.data.compress.CompressionDatabase/1.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath("old.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val tables = schema.getJSONArray("entities")
            for (i in 0 until tables.length()) tables.getJSONObject(i).run { db.execSQL(getString("createSql").replace("\${TABLE_NAME}", getString("tableName"))) }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL("INSERT INTO preset (name, photoLevel, keepHdr, keepMotion, metadata, videoLevel, codec, sound) VALUES ('Voyage', 'Light', 1, 1, 'Keep', 'Light', 'Av1', 'Intact')")
            db.execSQL("INSERT INTO choice VALUES (0, 1)")
            db.version = 1
        }
        val store = RoomCompressionStore(context, "old.db")
        assertEquals(Preset(1, "Voyage", CompressionSettings.Light), store.chosen.first())
        store.close()
    }
}
