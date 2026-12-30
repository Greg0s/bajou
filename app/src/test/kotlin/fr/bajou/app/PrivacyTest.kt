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
            // Comes with Media3. Shown to nobody, gives access to nothing: it keeps a long compression running.
            "WAKE_LOCK",
        )
        assertEquals(allowed, asked.map { it.removePrefix("android.permission.") }.toSet())
    }
}
