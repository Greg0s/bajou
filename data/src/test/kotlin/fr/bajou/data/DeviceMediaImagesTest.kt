package fr.bajou.data

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.testing.photo
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceMediaImagesTest {
    private val reads = AtomicInteger()
    private val images = DeviceMediaImages { item, side, _ ->
        reads.incrementAndGet()
        Thread.sleep(50)
        if (item.id == 9L) null else Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    }

    @Test fun aPictureWantedTwiceAtOnceIsReadOnce() = runBlocking {
        val both = List(2) { async { images.load(photo(1), 64) } }.awaitAll()
        assertEquals(1, reads.get())
        assertSame(both[0], both[1])
    }

    @Test fun aPictureAlreadyReadIsReadyAtOnce() = runBlocking {
        assertNull(images.ready(photo(1), 64))
        val read = images.load(photo(1), 64)
        assertSame(read, images.ready(photo(1), 64))
        assertNull("another size", images.ready(photo(1), 32))
        assertNull("compressed since", images.ready(photo(1, bytes = 1_000_000), 64))
    }

    @Test fun aFileThatCannotBeReadIsTriedAgain() = runBlocking {
        assertNull(images.load(photo(9), 64))
        assertNull(images.load(photo(9), 64))
        assertEquals(2, reads.get())
    }
}
