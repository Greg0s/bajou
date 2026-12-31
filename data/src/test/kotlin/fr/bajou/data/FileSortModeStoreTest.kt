package fr.bajou.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.triage.SortMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileSortModeStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun startsWithTheGridThenKeepsTheLastWayUsed() = runBlocking {
        assertEquals(SortMode.Grid, FileSortModeStore(context).mode.value)
        FileSortModeStore(context).save(SortMode.OneByOne)
        assertEquals(SortMode.OneByOne, FileSortModeStore(context).mode.value)
    }
}
