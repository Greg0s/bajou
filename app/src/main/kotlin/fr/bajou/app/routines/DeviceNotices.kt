package fr.bajou.app.routines

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import fr.bajou.app.MainActivity
import fr.bajou.app.R
import fr.bajou.app.inAppLanguage
import fr.bajou.app.locale
import fr.bajou.app.ui.formatCount
import fr.bajou.app.ui.formatSize
import fr.bajou.core.routines.NightBlock
import fr.bajou.core.routines.Notices

class DeviceNotices(private val context: Context) : Notices {
    private val texts get() = context.inAppLanguage()
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** Without the permission, or once the person has cut them in the settings, Android shows nothing. */
    val allowed get() = manager.areNotificationsEnabled()

    override fun somethingToSort(count: Int) =
        show(SORT, R.string.notice_sort_title, plural(R.plurals.notice_sort, count), MainActivity::class.java, NotificationManager.IMPORTANCE_DEFAULT)

    override fun freshFiles(count: Int, gain: Long?) = show(
        FRESH, R.string.notice_fresh_title,
        if (gain == null) plural(R.plurals.notice_fresh_copies, count) else plural(R.plurals.notice_fresh, count, formatSize(gain, texts.locale)), LightenActivity::class.java,
    )

    override fun nightBlocked(block: NightBlock, count: Int) = show(
        NIGHT, R.string.notice_night_title,
        if (block == NightBlock.NoAccess) plural(R.plurals.notice_night_access, count) else texts.getString(R.string.notice_night_space), MainActivity::class.java,
    )

    fun clearFresh() = manager.cancel(FRESH)

    private fun plural(@PluralsRes id: Int, count: Int, vararg more: Any) = texts.resources.getQuantityString(id, count, formatCount(count, texts.locale), *more)

    private fun show(id: Int, @StringRes title: Int, text: String, target: Class<out Activity>, importance: Int = NotificationManager.IMPORTANCE_LOW) {
        // One channel per kind, so that the person can cut a single one in Android's settings. It has the name of its routine.
        val name = when (id) { SORT -> R.string.routine_weekly; FRESH -> R.string.routine_right_after; else -> R.string.routine_night }
        manager.createNotificationChannel(NotificationChannel("routine-$id", texts.getString(name), importance))
        val open = Intent(context, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        manager.notify(
            id,
            Notification.Builder(context, "routine-$id")
                .setSmallIcon(if (id == SORT) R.drawable.ic_cards else R.drawable.ic_shrink)
                .setContentTitle(texts.getString(title)).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build(),
        )
    }

    /** 1 is taken by `CompressionService`. */
    private companion object {
        const val SORT = 2
        const val FRESH = 3
        const val NIGHT = 4
    }
}
