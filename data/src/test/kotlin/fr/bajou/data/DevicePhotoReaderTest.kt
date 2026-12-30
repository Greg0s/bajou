package fr.bajou.data

import android.content.Context
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.choose.Box
import fr.bajou.core.testing.Pictures
import fr.bajou.core.testing.photo
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DevicePhotoReaderTest {
    private val store = PrintStore(ApplicationProvider.getApplicationContext<Context>(), name = null)
    private val names = mapOf(1L to "solo-open", 2L to "solo-laugh", 3L to "fam-0")
    private val loaded = mutableListOf<Long>()
    private val images = MediaImages { item, _ ->
        loaded += item.id
        names[item.id]?.let { name -> Pictures.bytes(name).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
    }
    private val reader = DevicePhotoReader(images, store)

    @After fun tearDown() = store.close()

    @Test fun printsAreReadOnceAndTellScenesApart() = runBlocking {
        val photos = listOf(photo(1), photo(2), photo(3), photo(4))
        val prints = reader.prints(photos)
        assertEquals("the unreadable one is missing", photos.take(3).map { it.key }.toSet(), prints.keys)
        assertTrue(prints.getValue(photos[0].key).likeness(prints.getValue(photos[1].key)) > 0.75f)
        assertTrue(prints.getValue(photos[0].key).likeness(prints.getValue(photos[2].key)) < 0.6f)
        loaded.clear()
        val again = DevicePhotoReader(images, store).prints(photos.take(3))
        assertEquals(emptyList<Long>(), loaded)
        for ((key, print) in again) assertArrayEquals(prints.getValue(key).bytes, print.bytes)
    }

    @Test fun anotherFileWithTheSameIdIsReadAgain() = runBlocking {
        reader.prints(listOf(photo(1)))
        loaded.clear()
        reader.prints(listOf(photo(1).copy(addedAt = Instant.EPOCH)))
        assertEquals(listOf(1L), loaded)
    }

    @Test fun findsFacesAndTheirCloseUps() = runBlocking {
        val faces = reader.faces(photo(3))
        assertEquals(3, faces.size)
        for (part in images.closeUps(photo(3), faces.map { it.closeUp })) assertEquals(part!!.width.toFloat(), part.height.toFloat(), 1f)
        assertEquals(emptyList<Any>(), reader.faces(photo(4)))
        assertEquals(listOf(null), images.closeUps(photo(4), listOf(Box(0f, 0f, 1f, 1f))))
    }
}
