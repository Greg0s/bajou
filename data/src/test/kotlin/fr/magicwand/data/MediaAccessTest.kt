package fr.magicwand.data

import android.Manifest.permission.*
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaAccessTest {
    private fun access(sdk: Int, vararg granted: String) = MediaAccess.of(sdk) { it in granted }

    @Test fun readsWhatThePersonAllowed() {
        assertEquals(MediaAccess.None, access(34))
        assertEquals(MediaAccess.Partial, access(34, READ_MEDIA_VISUAL_USER_SELECTED))
        assertEquals(MediaAccess.Partial, access(33, READ_MEDIA_IMAGES))
        assertEquals(MediaAccess.Full, access(34, READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED))
        assertEquals(MediaAccess.Full, access(32, READ_EXTERNAL_STORAGE))
    }
}
