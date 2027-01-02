package fr.bajou.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.copies.Fingerprint
import fr.bajou.core.details.ArraySource
import fr.bajou.core.testing.photo
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceCopyReaderTest {
    private val store = RoomCopyStore(ApplicationProvider.getApplicationContext<Context>(), name = null)
    private val files = hashMapOf(1L to "beach", 2L to "beach", 3L to "bench")
    private val opened = mutableListOf<Long>()
    private var stillOpen = 0
    private val reader = DeviceCopyReader(store) { item ->
        synchronized(opened) { opened += item.id; stillOpen++ }
        val bytes = files[item.id]?.encodeToByteArray() ?: run { stillOpen--; throw IOException("gone") }
        DeviceCopyReader.OpenFile(ArraySource(bytes)) { synchronized(opened) { stillOpen-- } }
    }
    private val items = (1L..4L).map { photo(it, bytes = 5) }

    @After fun tearDown() = store.close()

    @Test fun filesAreReadOnceUntilTheyChange() = runBlocking {
        val prints = reader.fingerprints(items)
        assertEquals("the unreadable one is missing", items.take(3).map { it.key }.toSet(), prints.keys)
        assertEquals(prints[items[0].key], prints[items[1].key])
        assertNotEquals(prints[items[0].key], prints[items[2].key])
        opened.clear()
        assertEquals(prints, reader.fingerprints(items.take(3)))
        assertEquals(emptyList<Long>(), opened)

        // Editing a date rewrites a file without changing its size.
        files[2] = "beech"
        val edited = items[1].copy(modifiedAt = items[1].modifiedAt.plusSeconds(60))
        assertNotEquals(prints[items[0].key], reader.fingerprints(listOf(items[0], edited))[edited.key])
        assertEquals(listOf(2L), opened)
        assertEquals("every file is closed", 0, stillOpen)
    }

    @Test fun filesAreReadWholeOnceUntilTheyChange() = runBlocking {
        reader.fingerprints(items)
        val whole = reader.wholePrints(items)
        assertEquals(items.take(3).map { it.key }.toSet(), whole.keys)
        assertEquals(whole[items[0].key], whole[items[1].key])
        assertNotEquals(whole[items[0].key], whole[items[2].key])
        opened.clear()
        assertEquals(whole, reader.wholePrints(items.take(3)))
        assertEquals(emptyList<Long>(), opened)
        val edited = items[1].copy(modifiedAt = items[1].modifiedAt.plusSeconds(60))
        files[2] = "beech"
        reader.fingerprints(listOf(edited))
        assertNotEquals(whole[items[0].key], reader.wholePrints(listOf(edited))[edited.key])
        assertEquals(0, stillOpen)
    }

    @Test fun onlyWholeReadableFilesAreIdentical() = runBlocking {
        assertTrue(reader.identical(items[0], items[1]))
        assertFalse(reader.identical(items[0], items[2]))
        assertFalse("unreadable", reader.identical(items[0], items[3]))
        assertFalse("a file is no copy of itself", reader.identical(items[0], items[0]))
        assertEquals(0, stillOpen)
    }

    @Test fun remembersCopiesKeptOnPurpose() = runBlocking {
        store.accept(mapOf(Fingerprint("a") to 2, Fingerprint("b") to 3))
        store.accept(mapOf(Fingerprint("a") to 4))
        assertEquals(mapOf(Fingerprint("a") to 4, Fingerprint("b") to 3), store.accepted.first())
    }
}
