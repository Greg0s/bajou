package fr.bajou.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.folders.FolderStore
import fr.bajou.core.testing.FakeFolderStore
import fr.bajou.core.testing.photo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomFolderStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val a = photo(1).key
    private val b = photo(2).key
    private val family = "Pictures/Famille/"
    private val trips = "Pictures/Voyages/"

    /** The same steps on the real store and on the fake used by every other test: the fake must not lie. */
    private fun both(steps: suspend (FolderStore) -> Unit) = runBlocking {
        val room = RoomFolderStore(context, name = null)
        val fake = FakeFolderStore()
        steps(room); steps(fake)
        val result = room.folders.first() to room.plans.first()
        assertEquals(fake.folders.first() to fake.plans.first(), result)
        room.close()
        result
    }

    @Test fun addsOnceAndReplacesPlans() = assertEquals(
        setOf(family, trips) to mapOf(a to trips),
        both { it.add(family); it.add(family); it.add(trips); it.plan(a, family); it.plan(a, trips) },
    )

    @Test fun removingAFolderDropsItsPlansOnly() = assertEquals(
        setOf(trips) to mapOf(b to trips),
        both { it.add(family); it.add(trips); it.plan(a, family); it.plan(b, trips); it.remove(family) },
    )

    @Test fun unplans() = assertEquals(emptySet<String>() to mapOf(b to trips), both { it.plan(a, family); it.plan(b, trips); it.unplan(setOf(a)) })

    @Test fun restoringAddsToWhatIsThere() = assertEquals(
        setOf(family, trips) to mapOf(a to family, b to trips),
        both { it.add(family); it.plan(a, family); it.restore(setOf(family, trips), mapOf(b to trips)) },
    )

    @Test fun foldersSurviveARestart() = runBlocking {
        RoomFolderStore(context).run { add(family); plan(a, family); close() }
        val reopened = RoomFolderStore(context)
        assertEquals(setOf(family) to mapOf(a to family), reopened.folders.first() to reopened.plans.first())
        reopened.close()
    }
}
