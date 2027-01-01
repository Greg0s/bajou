package fr.bajou.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.media.SetAsideStore
import fr.bajou.core.media.follow
import fr.bajou.core.testing.FakeSetAsideStore
import fr.bajou.core.testing.photo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomSetAsideStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val keys = List(4) { photo(it + 1L).key }

    /** The same steps on the real store and on the fake used by every other test: the fake must not lie. */
    @Test fun addsRemovesAndFollows() = runBlocking {
        val room = RoomSetAsideStore(context, name = null)
        for (store in listOf<SetAsideStore>(room, FakeSetAsideStore())) {
            store.add(keys.take(2)); store.add(keys.take(1)); store.remove(listOf(keys[1], keys[3]))
            store.follow(keys[0], keys[2]); store.follow(keys[1], keys[3])
            assertEquals(setOf(keys[0], keys[2]), store.keys.first())
        }
        room.close()
    }

    @Test fun survivesARestart() = runBlocking {
        RoomSetAsideStore(context, "test.db").run { add(this@RoomSetAsideStoreTest.keys); close() }
        val reopened = RoomSetAsideStore(context, "test.db")
        assertEquals(keys.toSet(), reopened.keys.first())
        reopened.close()
    }
}
