package fr.bajou.app.routines

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import fr.bajou.app.MainApplication
import fr.bajou.core.routines.Routine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Where Android wakes the app up. The rules are in `Routines`.

/** A routine that fails must not show a crash to someone who is not even using the app. */
private inline fun quietly(work: () -> Unit) = try {
    work()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w("Bajou", "routine failed", e)
    Unit
}

class NightJobService : JobService() {
    private val app get() = application as MainApplication
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = app.scope.launch {
            quietly { app.services.routines.night() }
            jobFinished(params, false)
        }
        return true
    }

    /** The phone was picked up or unplugged, or the time is over. The file being compressed stays as it was. */
    override fun onStopJob(params: JobParameters): Boolean {
        // Work the person started is not ours to stop: in that case `night` returned at once.
        if (work?.isActive == true) app.scope.launch { app.services.compression.job.stop() }
        return true
    }
}

class FilesJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as MainApplication
        app.scope.launch {
            quietly { app.services.routines.filesChanged() }
            // Before the end of this job, so that no change is missed in between.
            if (Routine.RightAfter in app.services.routines.memory.value.active) app.scheduler.watchFiles()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}

/** The weekly reminder, and the moments when Android has forgotten the plan or the time has changed. */
class RoutineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Starting the app is enough after a restart of the phone: it plans what is missing.
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as MainApplication
        val routines = app.services.routines
        if (Routine.Weekly !in routines.memory.value.active) return
        app.scheduler.planReminder(routines.memory.value.weeklyAt)
        if (intent.action != RoutineScheduler.REMIND) return
        val pending = goAsync()
        app.scope.launch {
            try { quietly { routines.weekly() } } finally { pending.finish() }
        }
    }
}
