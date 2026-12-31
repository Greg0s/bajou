package fr.bajou.core.compress

import fr.bajou.core.media.MediaKind
import fr.bajou.core.testing.photo
import fr.bajou.core.testing.video
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test

class CompressionMathTest {
    private val optimal = VideoGoal.Quality(QualityLevel.Optimal)
    private fun bitrate(goal: VideoGoal, codec: VideoCodec = VideoCodec.Hevc, sound: Int = 0) = videoBitrate(goal, codec, 1920, 1080, 30.0, 30.0, sound)

    @Test fun `reference bitrates are the measured ones`() {
        assertEquals(8_000_000, bitrate(optimal))
        assertEquals(6_000_000, bitrate(optimal, VideoCodec.Av1))
        assertEquals(16_000_000, videoBitrate(optimal, VideoCodec.Hevc, 2160, 3840, 30.0, 5.0, 0))
    }

    @Test fun `a wanted weight counts the sound, and is refused when hopeless`() {
        val rate = bitrate(VideoGoal.Weight(25_000_000), sound = 192_000)
        assertTrue((rate + 192_000) * 30L / 8 in 24_000_000..25_000_000)
        val refused = assertThrows(SkippedException::class.java) { bitrate(VideoGoal.Weight(500_000)) }
        assertEquals(SkipReason.WeightTooLow, refused.reason)
    }

    @Test fun `limits never enlarge and keep the shape`() {
        assertNull(limitPhoto(4080, 3072, null))
        assertNull("12.5 megapixels are 12 on the box", limitPhoto(4080, 3072, 12))
        val (w, h) = limitPhoto(4080, 3072, 4)!!
        assertEquals(4e6, w.toDouble() * h, 5e3)
        assertEquals(4080.0 / 3072, w.toDouble() / h, 0.01)
        assertEquals(1080 to 1920, limitVideo(2160, 3840, 1080))
        assertEquals(1280 to 720, limitVideo(1280, 720, 1080))
        assertEquals(960 to 720, limitVideo(1441, 1081, 720))
    }

    @Test fun `estimates follow the settings and never promise a useless gain`() {
        val item = photo(1, bytes = 4_000_000)
        val best = estimate(item, CompressionSettings.Optimal)
        val light = estimate(item, CompressionSettings.Light)
        assertEquals(ExpectedLoss.None, best.loss)
        assertEquals(ExpectedLoss.Slight, light.loss)
        assertTrue(light.bytes < best.bytes && best.bytes < 2_000_000)
        val fast = estimate(item, CompressionSettings.Optimal.with(PhotoEffort.Fast))
        assertEquals(ExpectedLoss.None, fast.loss)
        assertEquals(0.87, best.bytes.toDouble() / fast.bytes, 0.001)
        assertEquals(1_300_000L, estimate(photo(1, bytes = 1_300_000), CompressionSettings.Optimal).bytes)
        val pro = CompressionSettings(PhotoSettings(PhotoGoal.Weight(300_000)))
        assertEquals(300_000L, estimate(item, pro).bytes)
        assertEquals(ExpectedLoss.Strong, estimate(item, pro).loss)
    }

    @Test fun `a screenshot follows its own estimate`() {
        val item = photo(1, bytes = 1_000_000).copy(name = "Screenshot_1.PNG", width = 1080, height = 2424)
        assertEquals(650_000L, estimate(item, CompressionSettings.Optimal).bytes)
        assertEquals(850_000L, estimate(item, CompressionSettings(PhotoSettings(PhotoGoal.Quality(QualityLevel.Max)))).bytes)
        assertEquals(500_000L, estimate(item, CompressionSettings(PhotoSettings(PhotoGoal.Weight(500_000)))).bytes)
        assertEquals("already light enough", 1_000_000L, estimate(item, CompressionSettings(PhotoSettings(PhotoGoal.Weight(2_000_000)))).bytes)
    }

    @Test fun `a video estimate uses its duration`() {
        val item = video(1, bytes = 73_000_000).copy(width = 3840, height = 2160, duration = Duration.ofSeconds(13))
        assertEquals(20_000_000.0, estimate(item, CompressionSettings.Optimal).bytes.toDouble(), 2e6)
        val hopeless = CompressionSettings(video = VideoSettings(VideoGoal.Weight(100_000)))
        assertEquals(73_000_000L, estimate(item, hopeless).bytes)
    }

    @Test fun `examples are files worth compressing, photos first`() {
        val light = photo(9, bytes = 500_000)
        val photos = List(4) { photo(it + 1L, bytes = 9_000_000L - it * 1_000_000) }
        val film = video(20).copy(duration = Duration.ofSeconds(20))
        val files = listOf(light, film) + photos.reversed()
        assertEquals(listOf(1L, 2, 3, 20, 4), examples(files, CompressionSettings.Optimal).map { it.id })
        assertEquals(listOf(20L), examples(files, CompressionSettings.Optimal, MediaKind.Video).map { it.id })
        assertEquals(emptyList<Any>(), examples(listOf(light), CompressionSettings.Optimal))
    }
}
