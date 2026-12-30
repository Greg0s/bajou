package fr.bajou.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.compress.*
import fr.bajou.core.testing.FakeCompressionStore
import fr.bajou.core.testing.photo
import fr.bajou.data.compress.RoomCompressionStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

    private suspend fun CompressionStore.all() = Triple(handled.first(), presets.first(), chosen.first())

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

    @Test fun startsWithOptimal() = assertEquals(Triple(emptySet<Any>(), emptyList<Any>(), Preset.Optimal), both {})

    @Test fun everySettingSurvives() {
        val (_, presets, chosen) = both { it.savePreset("Voyage", pro); it.choose(it.savePreset("Famille", other)) }
        assertEquals(listOf(pro, other), presets.map { it.settings })
        assertEquals("Famille", chosen.name)
    }

    @Test fun deletingTheChosenPresetFallsBackToOptimal() {
        assertEquals(Preset.Optimal, both { val id = it.savePreset("Voyage", pro); it.choose(id); it.deletePreset(id) }.third)
        assertEquals(Preset.Light, both { it.choose(Preset.Light.id) }.third)
    }

    @Test fun handledFilesAreRememberedOnce() {
        assertEquals(setOf(photo(1).key), both { it.markHandled(photo(1).key); it.markHandled(photo(1).key) }.first)
    }
}
