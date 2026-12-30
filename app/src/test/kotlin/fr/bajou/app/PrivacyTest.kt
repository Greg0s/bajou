package fr.bajou.app

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivacyTest {
    /** Everything stays on the device. A library that adds internet or any other access fails here. */
    @Test fun asksOnlyForPhotosAndVideos() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val asked = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!
            .filter { !it.startsWith(context.packageName) } // Declared by androidx for the app itself.
        val allowed = setOf(
            "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_VISUAL_USER_SELECTED", "ACCESS_MEDIA_LOCATION",
            // They keep a long compression running once the app is closed, and give access to nothing.
            "WAKE_LOCK", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PROCESSING",
            // Routines: rewrite photos and videos without a question each time, which the person turns on in Android's settings,
            // show a reminder, and plan it again after a restart. None of them opens other files.
            "MANAGE_MEDIA", "POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED",
        )
        assertEquals(allowed, asked.map { it.removePrefix("android.permission.") }.toSet())
    }
}
