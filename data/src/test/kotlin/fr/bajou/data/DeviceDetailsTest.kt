package fr.bajou.data

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.bajou.core.details.Change
import fr.bajou.core.details.DetailsChange
import fr.bajou.core.details.DetailsFile
import fr.bajou.core.details.FileEdit
import fr.bajou.core.details.KnownPlace
import fr.bajou.core.details.PlaceIndex
import fr.bajou.core.details.SafeWriter
import fr.bajou.core.details.SkipReason
import fr.bajou.core.map.GeoPoint
import fr.bajou.core.media.FilesInUse
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.FakeMediaLibrary
import fr.bajou.core.testing.photo
import java.io.File
import java.io.FileNotFoundException
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** The real reader, writer and database, on real files. Only Android's address book of files is replaced. */
@RunWith(AndroidJUnit4::class)
class DeviceDetailsTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val biarritz = GeoPoint(43.4806, -1.5569)
    private val a = photo(1)
    private val b = photo(2)
    private val broken = photo(3)
    private val received = photo(4, folder = "Pictures/WhatsApp/")
    private val library = FakeMediaLibrary(a, b, broken, received)
    private val opened = ArrayList<Long>()
    private lateinit var details: DeviceDetails

    private fun file(item: MediaItem) = File(folder.root, item.name)
    private fun open(item: MediaItem, write: Boolean): DeviceFile {
        synchronized(opened) { opened += item.id }
        if (!file(item).exists()) throw FileNotFoundException()
        return DeviceFile(ParcelFileDescriptor.open(file(item), if (write) ParcelFileDescriptor.MODE_READ_WRITE else ParcelFileDescriptor.MODE_READ_ONLY))
    }

    @Before fun start() {
        for (item in listOf(a, b, received)) file(item).writeBytes(JPEG)
        file(broken).writeText("not a photo")
        details = DeviceDetails(library, scope, PlaceDatabase.open(context, null), File(folder.root, "edits"), ::open, {}, { ZoneOffset.UTC })
    }

    @After fun stop() { scope.cancel(); details.close() }

    private fun index(until: (PlaceIndex) -> Boolean) = runBlocking { withTimeout(10_000) { details.index.first(until) } }

    @Test fun readsEachCameraFileOnce() {
        val index = index { it.toRead == 0 }
        assertEquals(mapOf(a.key to KnownPlace.None, b.key to KnownPlace.None, broken.key to KnownPlace.Unreadable), index.known)
        library.add(photo(5).also { file(it).writeBytes(JPEG) })
        index { it.known.size == 4 }
        assertEquals("received pictures are not even opened", listOf(1L, 2L, 3L, 5L), synchronized(opened) { opened.sorted() })
    }

    @Test fun writesThePlaceAndPinsTheDate() {
        index { it.toRead == 0 }
        assertNull(runBlocking { details.edit(a, DetailsChange(place = Change.To(biarritz))) })
        val written = open(a, false).use { DetailsFile.read(it, a.kind) }
        assertEquals(a.takenAt, written.date!!.exact)
        assertEquals(written.place, index { it.place(a) != null }.place(a))
        assertArrayEquals("the others are untouched", JPEG, file(b).readBytes())
    }

    @Test fun saysWhyAFileIsSkipped() = runBlocking {
        val change = DetailsChange(date = Change.To(OffsetDateTime.parse("2020-01-01T00:00Z")))
        assertEquals(SkipReason.Unsupported, details.edit(broken, change))
        assertEquals("not a photo", file(broken).readText())
        file(b).delete()
        assertEquals(SkipReason.Unreachable, details.edit(b, change))
    }

    @Test fun leavesAloneAFileBeingCompressed() = runBlocking {
        val inUse = FilesInUse()
        val busy = DeviceDetails(library, scope, PlaceDatabase.open(context, null), File(folder.root, "edits"), ::open, {}, { ZoneOffset.UTC }, inUse)
        assertEquals(SkipReason.Busy, inUse.use(a.key) { busy.edit(a, DetailsChange(place = Change.To(biarritz)))!! })
        assertArrayEquals(JPEG, file(a).readBytes())
        assertNull(busy.edit(a, DetailsChange(place = Change.To(biarritz))))
        busy.close()
    }

    @Test fun neverWritesFromACopyWhosePlaceIsHidden() = runBlocking {
        details.edit(a, DetailsChange(place = Change.To(biarritz)))
        val located = file(a).readBytes()
        // Reading sees the place, but the file open for writing hides it, as Android does without the permission.
        val hiding = DeviceDetails(library, scope, PlaceDatabase.open(context, null), File(folder.root, "edits"), { item, write ->
            open(if (write) b else item, write)
        }, {}, { ZoneOffset.UTC })
        assertEquals(SkipReason.CheckFailed, hiding.edit(a, DetailsChange(date = Change.To(OffsetDateTime.parse("2020-01-01T00:00Z")))))
        assertArrayEquals(located, file(a).readBytes())
        assertArrayEquals(JPEG, file(b).readBytes())
        hiding.close()
    }

    @Test fun repairsAFileAfterACrash() = runBlocking {
        val edit = FileEdit(listOf(FileEdit.Write(0, ByteArray(20))), JPEG.size.toLong())
        class Crash : Error()
        try {
            open(a, true).use { real ->
                val dying = object : fr.bajou.core.details.EditableFile by real { override fun sync() = throw Crash() }
                SafeWriter(File(folder.root, "edits")).apply("${a.id}/${a.kind}/${a.addedAt.toEpochMilli()}/${a.name}", dying, edit)
            }
        } catch (_: Crash) {}
        assertEquals(0, file(a).readBytes()[0].toInt())
        assertEquals(listOf(a.key), details.interrupted().map { it.key })
        assertEquals(1, details.restore())
        assertArrayEquals(JPEG, file(a).readBytes())
        assertEquals(emptyList<MediaItem>(), details.interrupted())
    }

    private companion object {
        val JPEG: ByteArray = Base64.getDecoder().decode("/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAFA3PEY8MlBGQUZaVVBfeMiCeG5uePWvuZHI////////////////////////////////////////////////////wAALCAAIAAgBAREA/8QAFAABAAAAAAAAAAAAAAAAAAAAAv/EABQQAQAAAAAAAAAAAAAAAAAAAAD/2gAIAQEAAD8AD//Z")
    }
}
