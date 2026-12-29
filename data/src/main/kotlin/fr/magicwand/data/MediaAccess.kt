package fr.magicwand.data

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** What the person lets the app see. [Partial] is the "selected photos" choice of Android 14. */
enum class MediaAccess {
    None, Partial, Full;

    companion object {
        fun permissions(sdk: Int = Build.VERSION.SDK_INT): List<String> = when {
            sdk >= 34 -> listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, ACCESS_MEDIA_LOCATION)
            sdk >= 33 -> listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION)
            else -> listOf(READ_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION)
        }

        fun current(context: Context) = of { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        fun of(sdk: Int = Build.VERSION.SDK_INT, granted: (String) -> Boolean): MediaAccess = when {
            sdk < 33 -> if (granted(READ_EXTERNAL_STORAGE)) Full else None
            granted(READ_MEDIA_IMAGES) && granted(READ_MEDIA_VIDEO) -> Full
            granted(READ_MEDIA_IMAGES) || granted(READ_MEDIA_VIDEO) -> Partial
            sdk >= 34 && granted(READ_MEDIA_VISUAL_USER_SELECTED) -> Partial
            else -> None
        }
    }
}
