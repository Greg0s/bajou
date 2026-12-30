package fr.bajou.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.app.ui.compress.EffectRoute
import fr.bajou.app.ui.compress.EffectState.Result
import fr.bajou.app.ui.compress.EffectViewModel
import fr.bajou.core.compress.SkipReason
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeCompressionEngine
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import fr.bajou.data.MediaRequests
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class EffectViewModelTest {
    private val engine = FakeCompressionEngine().apply { for (id in 1L..2L) refused[id] = SkipReason.AlreadyLight }

    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun model(patience: Duration): EffectViewModel {
        val requests = object : MediaRequests {
            override fun trash(items: List<MediaItem>) = error("Looking never changes a file")
            override fun edit(items: List<MediaItem>) = error("Looking never changes a file")
        }
        // The heaviest is tried first.
        val library = FakeMediaLibrary(photo(1, bytes = 9_000_000), photo(2, bytes = 8_000_000), photo(3, bytes = 7_000_000))
        return EffectViewModel(testServices(library, FakeDecisionStore(), requests, engine = engine), EffectRoute(draft = false), patience)
    }

    @Test fun aLongSearchSaysSo() = runBlocking {
        val answer = CompletableDeferred<Unit>().also { engine.held[2] = it }
        val model = model(1.minutes)
        withTimeout(PATIENCE) {
            model.state.first { it.result == Result.Searching }
            answer.complete(Unit)
            assertEquals(3L, model.state.first { it.result is Result.Ready }.item?.id)
        }
    }

    @Test fun theSearchStopsAndCanGoOn() = runBlocking {
        val model = model(Duration.ZERO)
        withTimeout(PATIENCE) {
            assertTrue(model.state.first { it.result == Result.NothingYet }.canChange)
            model.other()
            model.state.first { it.result == Result.NothingYet }
            model.other()
            assertEquals(3L, model.state.first { it.result is Result.Ready }.item?.id)
        }
    }
}
