package fr.bajou.data

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.bajou.core.JpegContainer
import fr.bajou.core.compress.*
import fr.bajou.core.details.ArraySource
import fr.bajou.core.details.DetailsFile
import fr.bajou.core.details.ExtraTracks
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKind
import fr.bajou.data.compress.DeviceCompressionEngine
import fr.bajou.data.testing.addMedia
import fr.bajou.data.testing.grantMedia
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real files, real MediaStore, real encoders. */
@RunWith(AndroidJUnit4::class)
class CompressionEngineTest {
    @get:Rule val permissions = grantMedia()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = DeviceCompressionEngine(context)
    private lateinit var target: File

    @Before fun before() { target = File.createTempFile("test", null, context.cacheDir) }
    @After fun after() { target.delete() }

    private fun bytes(item: MediaItem) = context.contentResolver.openInputStream(item.uri())!!.use { it.readBytes() }

    /** Compresses, and checks that the original did not move by a byte. */
    private fun compress(item: MediaItem, settings: CompressionSettings): Compressed = runBlocking {
        val original = bytes(item)
        val result = try { engine.compress(item, settings, target) } finally { assertArrayEquals(original, bytes(item)) }
        Log.i("Compression", "${item.name}: ${item.sizeBytes} to $result")
        assertEquals(target.length(), result.bytes)
        assertTrue(result.bytes < item.sizeBytes * 0.9)
        result
    }

    private fun photo(settings: PhotoSettings) = compress(addMedia("photo.jpg", MediaKind.Photo), CompressionSettings(photo = settings))
    private fun video(settings: VideoSettings) = compress(addMedia("video.mp4", MediaKind.Video), CompressionSettings(video = settings))
    private fun exif() = ExifInterface(target)
    private fun assertHdr(expected: Boolean) {
        if (Build.VERSION.SDK_INT >= 34) assertEquals(expected, BitmapFactory.decodeFile(target.path).hasGainmap())
    }

    @Test fun photoKeepsEverythingByDefault() {
        photo(PhotoSettings())
        assertEquals(6, exif().getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertNotNull(exif().getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertNotNull(exif().latLong)
        assertHdr(true)
        assertTrue(JpegContainer.extras(target.readBytes()).motionVideoBytes > 0)
    }

    @Test fun bothEffortsKeepEverything() {
        for (effort in PhotoEffort.entries) {
            val done = photo(PhotoSettings(effort = effort))
            assertTrue(done.detail, done.detail.startsWith(effort.name))
            assertNotNull(exif().latLong)
            assertHdr(true)
        }
    }

    @Test fun photoSmallerWithoutPlaceNorMotion() {
        val source = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        InstrumentationRegistry.getInstrumentation().context.assets.open("photo.jpg").use { BitmapFactory.decodeStream(it, null, source) }
        val megapixels = (source.outWidth * source.outHeight / 2_000_000).coerceAtLeast(1)
        val result = photo(PhotoSettings(maxMegapixels = megapixels, keepMotion = false, metadata = Metadata.NoPlace))
        val limited = limitPhoto(source.outWidth, source.outHeight, megapixels)
        assertEquals(limited ?: (source.outWidth to source.outHeight), result.width to result.height)
        assertNull(exif().latLong)
        assertNotNull(exif().getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals(0L, JpegContainer.extras(target.readBytes()).motionVideoBytes)
        assertHdr(true)
    }

    @Test fun photoWithoutHdrNorMetadata() {
        photo(PhotoSettings(PhotoGoal.Jpeg(60), keepHdr = false, metadata = Metadata.None))
        assertEquals(6, exif().getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertNull(exif().getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertNull(exif().getAttribute(ExifInterface.TAG_MODEL))
        assertNull(exif().latLong)
        assertHdr(false)
    }

    @Test fun aScreenshotStaysAPngAndLooksTheSame() {
        val item = addMedia("screenshot.png", MediaKind.Photo)
        val before = bytes(item).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        for (effort in PhotoEffort.entries) {
            compress(item, CompressionSettings(PhotoSettings(effort = effort)))
            assertTrue(PngPhoto.isPng(target.readBytes()))
            val after = BitmapFactory.decodeFile(target.path)
            assertEquals(before.width to before.height, after.width to after.height)
            for (y in 0 until before.height step 7) for (x in 0 until before.width step 7) for (shift in listOf(0, 8, 16)) {
                val moved = (before.getPixel(x, y) shr shift and 0xFF) - (after.getPixel(x, y) shr shift and 0xFF)
                assertTrue("$x $y moved by $moved", moved in -2..2)
            }
        }
    }

    @Test fun photoReachesTheWantedWeight() {
        val item = addMedia("photo.jpg", MediaKind.Photo)
        val wanted = item.sizeBytes * 6 / 10
        val result = compress(item, CompressionSettings(PhotoSettings(PhotoGoal.Weight(wanted))))
        assertTrue("${result.bytes} for $wanted", result.bytes in wanted * 8 / 10..wanted)
        assertHdr(true)
    }

    @Test fun anIPhonePhotoKeepsEverythingAndLooksTheSame() {
        val item = addMedia("iphone.heic", MediaKind.Photo)
        val before = bytes(item)
        compress(item, CompressionSettings())
        val after = target.readBytes()
        assertNull(HeicPhoto.read(before).findDifference(HeicPhoto.read(after)))
        assertEquals(DetailsFile.read(ArraySource(before), MediaKind.Photo), DetailsFile.read(ArraySource(after), MediaKind.Photo))
        assertNotNull(exif().latLong)
        fun upright(b: ByteArray) = ImageDecoder.decodeBitmap(ImageDecoder.createSource(b)) { decoder, _, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        val (old, new) = upright(before) to upright(after)
        assertEquals("upright, as the table says", 880 to 1200, new.width to new.height)
        var total = 0L
        for (y in 0 until 1200 step 7) for (x in 0 until 880 step 7) for (shift in listOf(0, 8, 16)) {
            val moved = (old.getPixel(x, y) shr shift and 0xFF) - (new.getPixel(x, y) shr shift and 0xFF)
            total += moved * moved
        }
        val error = total.toDouble() / (172 * 126 * 3)
        assertTrue("mean square error of $error", error < 20)
    }

    @Test fun anIPhonePhotoReachesTheWantedWeight() {
        val item = addMedia("iphone.heic", MediaKind.Photo)
        val wanted = item.sizeBytes / 2
        val result = compress(item, CompressionSettings(PhotoSettings(PhotoGoal.Weight(wanted), metadata = Metadata.NoPlace)))
        assertTrue("${result.bytes} for $wanted", result.bytes in wanted * 7 / 10..wanted)
        assertNull(exif().latLong)
        assertNotNull(exif().getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
    }

    private fun read(key: Int): String? = MediaMetadataRetriever().run {
        try { setDataSource(target.path); extractMetadata(key) } finally { release() }
    }

    @Test fun videoKeepsEverythingByDefault() {
        // The engine itself refuses a result that lost its date, place, sound, size or frame rate.
        video(VideoSettings(codec = VideoCodec.Hevc))
        assertNotNull(read(MediaMetadataRetriever.METADATA_KEY_LOCATION))
        assertEquals("yes", read(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
    }

    @Test fun anIPhoneVideoKeepsWhatItSaysOfItself() {
        compress(addMedia("iphone.mov", MediaKind.Video), CompressionSettings(video = VideoSettings(codec = VideoCodec.Hevc)))
        val labels = DetailsFile.contents(ArraySource(target.readBytes())).labels.associate { it.name to String(it.value) }
        assertEquals("+43.4806-001.5569+012.000/", labels["com.apple.quicktime.location.ISO6709"])
        assertEquals("2026-08-12T12:00:00+0200", labels["com.apple.quicktime.creationdate"])
        assertEquals("iPhone 15", labels["com.apple.quicktime.model"])
        assertNotNull("Android finds the place too", read(MediaMetadataRetriever.METADATA_KEY_LOCATION))
        assertTrue(read(MediaMetadataRetriever.METADATA_KEY_DATE)!!.startsWith("20260812"))
    }

    /** Subtitles and a time code here, the movements of the phone in videos of a Pixel. */
    @Test fun videoKeepsTheTracksThatAreNeitherPictureNorSound() {
        val item = addMedia("video-extras.mp4", MediaKind.Video)
        val before = ArraySource(bytes(item))
        compress(item, CompressionSettings(video = VideoSettings(codec = VideoCodec.Hevc)))
        assertTrue(ExtraTracks.bytes(before) > 0)
        assertTrue(ExtraTracks.same(before, ArraySource(target.readBytes())))
        assertEquals("yes", read(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
    }

    @Test fun videoSmallerSlowerAndSilent() {
        val result = video(VideoSettings(VideoGoal.Quality(QualityLevel.Light), maxShortSide = 180, maxFps = 15, codec = VideoCodec.H264, sound = Sound.Removed))
        assertEquals(180, minOf(result.width, result.height))
        assertNull(read(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
        assertNotNull(read(MediaMetadataRetriever.METADATA_KEY_LOCATION))
    }

    @Test fun videoReachesTheWantedWeight() {
        val item = addMedia("video.mp4", MediaKind.Video)
        val wanted = item.sizeBytes / 2
        val result = compress(item, CompressionSettings(video = VideoSettings(VideoGoal.Weight(wanted), codec = VideoCodec.Hevc, sound = Sound.Lighter)))
        assertTrue("${result.bytes} for $wanted", result.bytes <= wanted)
    }

    @Test fun previewsShowTheSamePictureTwice() = runBlocking {
        for ((asset, kind) in listOf("photo.jpg" to MediaKind.Photo, "screenshot.png" to MediaKind.Photo, "iphone.heic" to MediaKind.Photo, "video.mp4" to MediaKind.Video)) {
            val item = addMedia(asset, kind)
            val settings = CompressionSettings(video = VideoSettings(codec = VideoCodec.Hevc))
            val preview = engine.load(item, settings)
            assertEquals(asset, preview.before.width to preview.before.height, preview.after.width to preview.after.height)
            assertTrue("$asset: ${preview.bytes}", preview.bytes in 1 until item.sizeBytes)
        }
    }

    /** The emulator's encoder cannot do a height of 362: a silent change of size must be refused. */
    @Test fun videoWhoseSizeWouldChangeIsRefused() {
        val error = runCatching { compress(addMedia("video-taille-rare.mp4", MediaKind.Video), CompressionSettings(video = VideoSettings(codec = VideoCodec.Hevc))) }.exceptionOrNull()
        assertTrue("$error", error is SkippedException && error.reason == SkipReason.WouldLose && "size" in error.message!!)
    }
}
