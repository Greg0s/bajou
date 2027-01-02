package fr.bajou.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import fr.bajou.app.routines.RoutineScheduler
import fr.bajou.app.ui.AppTheme
import fr.bajou.app.ui.EveningTheme
import fr.bajou.app.ui.LocalEmptyFrame
import fr.bajou.app.ui.LocalMediaImages
import fr.bajou.app.ui.Navigation
import fr.bajou.app.ui.routines.RoutinesScreen
import fr.bajou.app.ui.routines.RoutinesState
import fr.bajou.core.media.MediaItem
import fr.bajou.core.routines.NightReport
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.WeeklyTime
import fr.bajou.core.testing.FakeDecisionStore
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.FakeRoutineStore
import fr.bajou.core.testing.FakeWriteAccess
import fr.bajou.core.testing.photo
import fr.bajou.core.triage.Cheeks
import fr.bajou.core.triage.RoomState
import fr.bajou.data.MediaRequests
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "fr-w412dp-h915dp-420dpi")
class RoutinesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val store = FakeRoutineStore()
    private val access = FakeWriteAccess(silent = false)
    private val noRequest = object : MediaRequests {
        override fun trash(items: List<MediaItem>) = error("Routines never throw a file away")
        override fun edit(items: List<MediaItem>) = error("No question without the person's agreement")
    }

    private fun open() {
        val services = testServices(FakeMediaLibrary(photo(1)), FakeDecisionStore(), noRequest, routines = store, access = access)
        compose.setContent { AppTheme { Navigation(services, false) {} } }
        waitFor("Aucune active")
        compose.onNodeWithText("Routines").performScrollTo().performClick()
        waitFor("Pendant que tu dors")
    }

    private fun waitFor(text: String) = compose.waitUntil(PATIENCE) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun row(name: String) = compose.onNodeWithText(name)

    @Test fun theNightRoutineWaitsForTheAccessInTheSettings() {
        open()
        row("Alléger la nuit").performClick()
        compose.onNodeWithText("Laisser Bajou travailler seul ?").assertExists()
        assertEquals(emptySet<Routine>(), store.memory.value.active)
        compose.onNodeWithText("Ouvrir les réglages").performClick()
        assertEquals(Settings.ACTION_REQUEST_MANAGE_MEDIA, shadowOf(compose.activity).nextStartedActivity.action)

        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        row("Alléger la nuit").assertIsOff()
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        access.silent = true
        access.open += 1
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        row("Alléger la nuit").assertIsOn()
        assertEquals(setOf(Routine.Night), store.memory.value.active)
        row("Alléger la nuit").performClick()
        row("Alléger la nuit").assertIsOff()
        assertEquals(emptySet<Routine>(), store.memory.value.active)
    }

    @Test fun aReminderNeedsNotifications() {
        val manager = compose.activity.getSystemService(NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(true)
        store.update { it.copy(active = emptySet()) }
        open()
        row("Le petit tri de la semaine").performClick()
        row("Le petit tri de la semaine").assertIsOn()
        // Cut later in the settings: the switch must not pretend.
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        shadowOf(manager).setNotificationsEnabled(false)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        row("Le petit tri de la semaine").assertIsOff()
    }

    @Test fun theReminderComesWhenThePersonWants() {
        shadowOf(compose.activity.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(true)
        open()
        compose.onNodeWithText("Dimanche vers", substring = true).assertDoesNotExist()
        row("Le petit tri de la semaine").performClick()
        compose.onNodeWithText("Dimanche vers", substring = true).performScrollTo().performClick()
        compose.onNodeWithContentDescription("Mercredi").performClick()
        compose.onNodeWithText("Annuler").performClick()
        assertEquals("nothing kept", WeeklyTime(), store.memory.value.weeklyAt)
        compose.onNodeWithText("Dimanche vers", substring = true).performClick()
        compose.onNodeWithContentDescription("Mercredi").performClick()
        compose.onNodeWithText("Enregistrer").performClick()
        assertEquals(WeeklyTime(DayOfWeek.WEDNESDAY, LocalTime.of(21, 0)), store.memory.value.weeklyAt)
        compose.onNodeWithText("Mercredi vers", substring = true).assertExists()
        row("Le petit tri de la semaine").assertIsOn()
    }

    @Test fun androidIsToldOnlyWhatIsSwitchedOn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val jobs = context.getSystemService(JobScheduler::class.java)
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        val scheduler = RoutineScheduler(context)
        scheduler.match(Routine.entries.toSet(), WeeklyTime())
        val night = jobs.getPendingJob(RoutineScheduler.NIGHT)!!
        assertTrue(night.isRequireCharging && night.isRequireDeviceIdle && night.isPersisted && night.isPeriodic)
        assertNotNull(jobs.getPendingJob(RoutineScheduler.FILES)!!.triggerContentUris)
        val reminder = Instant.ofEpochMilli(alarms.scheduledAlarms.single().triggerAtMs).atZone(ZoneId.systemDefault())
        assertEquals(DayOfWeek.SUNDAY to 21, reminder.dayOfWeek to reminder.hour)
        scheduler.match(Routine.entries.toSet(), WeeklyTime())
        assertEquals("planned once", 1, alarms.scheduledAlarms.size)
        scheduler.match(emptySet(), WeeklyTime())
        assertNull(jobs.getPendingJob(RoutineScheduler.NIGHT))
        assertNull(jobs.getPendingJob(RoutineScheduler.FILES))
        assertEquals(0, alarms.scheduledAlarms.size)
        scheduler.match(setOf(Routine.Weekly), WeeklyTime())
        assertEquals("switched on again", 1, alarms.scheduledAlarms.size)
        scheduler.match(setOf(Routine.Weekly), WeeklyTime(DayOfWeek.WEDNESDAY, LocalTime.of(18, 30)))
        val moved = Instant.ofEpochMilli(alarms.scheduledAlarms.single().triggerAtMs).atZone(ZoneId.systemDefault())
        assertEquals("the old moment is forgotten", DayOfWeek.WEDNESDAY to LocalTime.of(18, 30), moved.dayOfWeek to moved.toLocalTime())
    }

    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.002f))

    private fun show(fontScale: Float, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalMediaImages provides drawnImages, LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                EveningTheme { Surface(Modifier.fillMaxSize(), content = content) }
            }
        }
        compose.waitForIdle()
    }

    private fun check(name: String, fontScale: Float = 1f, content: @Composable () -> Unit) {
        show(fontScale, content)
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", options)
    }

    private val state = RoutinesState(
        RoomState(5, 0, 0, lit = true, Cheeks.Light), List(3) { photo(it + 1L) }, setOf(Routine.Night, Routine.Weekly),
        NightReport(Instant.EPOCH, 34, 120_000_000), noSpace = false,
    )

    @Test fun screen() = check("routines") { RoutinesScreen(state, { _, _ -> }, {}, {}) }
    @Test fun screenShowsTheSameRoomAsHome() = check("routines-messy") {
        CompositionLocalProvider(LocalEmptyFrame provides true) {
            RoutinesScreen(state.copy(room = RoomState(books = 2, boxes = 5, arrivals = 4, lit = false, Cheeks.Full), wall = listOf(photo(1))), { _, _ -> }, {}, {})
        }
    }
    @Test fun screenWhileTheOriginalsAreKept() = check("routines-keeping") { RoutinesScreen(state.copy(keepsOriginals = true), { _, _ -> }, {}, {}) }
    @Test fun screenWithNightsOff() = check("routines-awake") { RoutinesScreen(state.copy(on = emptySet()), { _, _ -> }, {}, {}) }
    @Test fun screenLargeText() = check("routines-large-text", 2f) { RoutinesScreen(state.copy(on = emptySet(), noSpace = true), { _, _ -> }, {}, {}) }

    private fun checkTimeDialog(name: String) {
        show(RuntimeEnvironment.getFontScale()) { RoutinesScreen(state, { _, _ -> }, {}, {}) }
        compose.onNodeWithText("Dimanche vers", substring = true).performScrollTo().performClick()
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/$name.png", options)
    }

    @Test fun timeDialog() = checkTimeDialog("routines-time")
    @Test fun timeDialogLargeText() {
        // A dialog takes the text size of the phone, not the one of the screen below.
        RuntimeEnvironment.setFontScale(2f)
        checkTimeDialog("routines-time-large-text")
    }
}
