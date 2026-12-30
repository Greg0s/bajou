package fr.bajou.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.testing.photo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileWallStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun theWallSurvivesARestart() = runBlocking {
        assertEquals(emptyList<Any>(), FileWallStore(context).hung.value)
        val keys = listOf(photo(1).copy(name = "Mamie à la plage 2.jpg").key, photo(2).key)
        FileWallStore(context).save(keys)
        assertEquals(keys, FileWallStore(context).hung.value)
        FileWallStore(context).save(emptyList())
        assertEquals(emptyList<Any>(), FileWallStore(context).hung.value)
    }
}
