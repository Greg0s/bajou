package fr.bajou.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.routines.NightBlock
import fr.bajou.core.routines.NightReport
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.RoutineMemory
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileRoutineStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun routinesSurviveARestart() {
        assertEquals(RoutineMemory(), FileRoutineStore(context).memory.value)
        val all = RoutineMemory(
            setOf(Routine.Night, Routine.Sunday), NightReport(Instant.ofEpochSecond(1_800_000_000), 34, 120_000_000), NightBlock.NoSpace,
            Instant.ofEpochSecond(1), Instant.ofEpochSecond(2), Instant.ofEpochSecond(3),
        )
        FileRoutineStore(context).update { all }
        assertEquals(all, FileRoutineStore(context).memory.value)
        FileRoutineStore(context).update { it.copy(active = emptySet(), block = null) }
        assertEquals(all.copy(active = emptySet(), block = null), FileRoutineStore(context).memory.value)
    }
}
