package fr.bajou.app

import android.content.IntentSender
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.compress.compressionGain
import fr.bajou.app.ui.dates.missingPlaces
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.WatchedList
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.Verdict
import fr.bajou.data.MediaRequests
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Going through 20,000 files takes many frames: the main thread, which collects what the home screen shows, must never do it. */
@RunWith(AndroidJUnit4::class)
class MainThreadTest {
    private val photos = WatchedList(List(50) { photo(it + 1L) })
    private val services = testServices(
        object : MediaLibrary {
            override val items: Flow<List<MediaItem>> = flowOf(photos)
            override fun refresh() = Unit
            override suspend fun stillPresent(keys: Set<MediaKey>) = keys
        },
        FakeDecisionStore(),
        object : MediaRequests {
            override fun trash(items: List<MediaItem>): IntentSender = error("Nothing to ask here")
            override fun edit(items: List<MediaItem>): IntentSender = error("Nothing to ask here")
        },
    )

    private fun check(work: suspend () -> Unit) {
        runBlocking { work() }
        assertTrue("the library was read", photos.readers.isNotEmpty())
        assertFalse("read on the main thread", Thread.currentThread() in photos.readers)
    }

    @Test fun placesAreCountedElsewhere() = check { missingPlaces(services.library, services.details).filterNotNull().first() }
    @Test fun theGainIsEstimatedElsewhere() = check { compressionGain(services).filterNotNull().first() }
    @Test fun theWallIsFilledElsewhere() = check { services.wall.photos.first(); services.wall.hasRoom.first(); services.wall.choices(0).first() }
    @Test fun aDecisionLooksForTheEndOfTheMonthElsewhere() = check { services.triage.decide(photo(1), Verdict.Keep) }
}
