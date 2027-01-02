package fr.bajou.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import fr.bajou.app.ui.formatCount
import fr.bajou.core.compress.CompressionProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** Keeps the phone awake and the app alive while files are compressed. The work itself is in `CompressionJob`. */
class CompressionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val job get() = (application as MainApplication).services.compression.job
    private lateinit var awake: PowerManager.WakeLock

    override fun onBind(intent: Intent?) = null

    /** Without the permission to notify, Android hides the notification and the work goes on: no need to ask for it. */
    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, inAppLanguage().getString(R.string.working_channel), NotificationManager.IMPORTANCE_LOW))
        val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        startForeground(ID, notification(job.state.value), type)
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bajou:compression").apply { acquire(LIMIT_MS) }
        scope.launch { job.state.sample(1_000).takeWhile { it?.running == true }.collect { startForeground(ID, notification(it), type) } }
        scope.launch {
            job.state.takeWhile { it?.running == true }.collect {}
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    /** Android allows six hours a day. The files left are offered again next time. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        (application as MainApplication).scope.launch { job.stop() }
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        awake.release()
        super.onDestroy()
    }

    private fun notification(state: CompressionProgress?): Notification {
        val texts = inAppLanguage()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_shrink)
            .setContentTitle(texts.getString(R.string.working_title))
            .setContentText(state?.let { texts.getString(R.string.working_position, formatCount(it.done, texts.locale), formatCount(it.total, texts.locale)) })
            .setProgress(1_000, ((state?.progress ?: 0f) * 1_000).toInt(), false)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "compression"
        private const val ID = 1
        private const val LIMIT_MS = 6 * 60 * 60 * 1_000L

        fun start(context: Context) { context.startForegroundService(Intent(context, CompressionService::class.java)) }
    }
}
