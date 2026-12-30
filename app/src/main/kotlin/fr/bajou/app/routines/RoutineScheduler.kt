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
import fr.bajou.core.routines.nextReminder
import java.time.Duration
import java.time.ZonedDateTime

/** Tells Android when to wake each routine up. */
class RoutineScheduler(private val context: Context) {
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /**
     * Makes Android's plan match [active]. What is already planned stays as it is: planning a job again would stop it,
     * and planning the reminder again could skip one that is a few minutes late.
     */
    fun match(active: Set<Routine>) {
        if (Routine.Night !in active) jobs.cancel(NIGHT) else if (jobs.getPendingJob(NIGHT) == null) planNight()
        if (Routine.RightAfter !in active) jobs.cancel(FILES) else if (jobs.getPendingJob(FILES) == null) watchFiles()
        val reminder = reminder(PendingIntent.FLAG_NO_CREATE)
        if (Routine.Sunday !in active) reminder?.let { alarms.cancel(it); it.cancel() } else if (reminder == null) planReminder()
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

    /** Around 21:00: the exact minute would need one more permission. */
    fun planReminder() =
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextReminder(ZonedDateTime.now()).toInstant().toEpochMilli(), reminder(0)!!)

    private fun reminder(flag: Int): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, Intent(context, RoutineReceiver::class.java).setAction(REMIND), flag or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val NIGHT = 1
        const val FILES = 2
        const val REMIND = "fr.bajou.app.REMIND"
    }
}
