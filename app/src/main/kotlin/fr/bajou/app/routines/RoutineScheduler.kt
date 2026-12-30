package fr.bajou.app.routines

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.WeeklyTime
import fr.bajou.core.routines.nextReminder
import java.time.Duration
import java.time.ZonedDateTime

/** Tells Android when to wake each routine up. */
class RoutineScheduler(private val context: Context) {
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** The moment of the reminder at the last [match]. Null when the app has just started: what Android has planned is then right. */
    private var weeklyAt: WeeklyTime? = null

    /**
     * Makes Android's plan match [active] and [at]. What is already planned stays as it is: planning a job again would stop it,
     * and planning the reminder again could skip one that is a few minutes late.
     * Only a new moment replaces it.
     */
    fun match(active: Set<Routine>, at: WeeklyTime) {
        if (Routine.Night !in active) jobs.cancel(NIGHT) else if (jobs.getPendingJob(NIGHT) == null) planNight()
        if (Routine.RightAfter !in active) jobs.cancel(FILES) else if (jobs.getPendingJob(FILES) == null) watchFiles()
        val reminder = reminder(PendingIntent.FLAG_NO_CREATE)
        if (Routine.Weekly !in active) reminder?.let { alarms.cancel(it); it.cancel() }
        else if (reminder == null || (weeklyAt != null && weeklyAt != at)) planReminder(at)
        weeklyAt = at
    }

    private fun planNight() {
        jobs.schedule(
            JobInfo.Builder(NIGHT, ComponentName(context, NightJobService::class.java))
                .setPeriodic(Duration.ofDays(1).toMillis()).setPersisted(true)
                .setRequiresCharging(true).setRequiresDeviceIdle(true)
                .build(),
        )
    }

    /** Works once: the job plans itself again. Android cannot keep it across a restart of the phone. */
    fun watchFiles() {
        fun trigger(uri: android.net.Uri) = JobInfo.TriggerContentUri(uri, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)
        jobs.schedule(
            JobInfo.Builder(FILES, ComponentName(context, FilesJobService::class.java))
                .addTriggerContentUri(trigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI))
                .addTriggerContentUri(trigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI))
                // One notification for a whole series: wait for a calm minute, ten minutes at most.
                .setTriggerContentUpdateDelay(Duration.ofMinutes(1).toMillis()).setTriggerContentMaxDelay(Duration.ofMinutes(10).toMillis())
                .build(),
        )
    }

    /** Around the chosen time: the exact minute would need one more permission. */
    fun planReminder(at: WeeklyTime) =
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextReminder(ZonedDateTime.now(), at).toInstant().toEpochMilli(), reminder(0)!!)

    private fun reminder(flag: Int): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, Intent(context, RoutineReceiver::class.java).setAction(REMIND), flag or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val NIGHT = 1
        const val FILES = 2
        const val REMIND = "fr.bajou.app.REMIND"
    }
}
