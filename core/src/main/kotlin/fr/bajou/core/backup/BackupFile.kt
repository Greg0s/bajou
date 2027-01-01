package fr.bajou.core.backup

import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.Metadata
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.PhotoEffort
import fr.bajou.core.compress.PhotoGoal
import fr.bajou.core.compress.PhotoSettings
import fr.bajou.core.compress.QualityLevel
import fr.bajou.core.compress.Sound
import fr.bajou.core.compress.VideoCodec
import fr.bajou.core.compress.VideoGoal
import fr.bajou.core.compress.VideoSettings
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaKind
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.WeeklyTime
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.Verdict
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.YearMonth
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * A backup as a file: compressed text, one line per thing, fields separated by tabs. The first field says what the line is.
 * A version of the app skips the lines it does not know, and [VERSION] only goes up when that would not be enough.
 */
object BackupFile {
    enum class Problem { NotABackup, Damaged, TooRecent }
    class Unreadable(val problem: Problem, cause: Throwable? = null) : IOException(problem.name, cause)

    private const val NAME = "bajou-backup"
    private const val VERSION = 1

    /** Far above any real library. A small file can unpack into something that would fill the memory. */
    private const val MAX_CHARS = 200_000_000L

    fun write(backup: Backup): ByteArray {
        val lines = buildList {
            add(listOf("made", backup.madeAt.toEpochMilli()))
            backup.sortedMonths.sorted().forEach { add(listOf("month", it)) }
            backup.folders.sorted().forEach { add(listOf("folder", it)) }
            backup.presets.forEach { add(listOf("preset", it.name) + fields(it.settings)) }
            add(listOf("chosen", backup.chosen))
            add(listOf("effort", backup.effort.name))
            add(listOf("originals", backup.originals.name))
            MediaKind.entries.forEach { kind -> backup.outputs.of(kind)?.let { add(listOf("output", kind.name, it)) } }
            add(listOf("sorting", backup.sortMode.name))
            backup.routines.sorted().forEach { add(listOf("routine", it.name)) }
            add(listOf("weekly", backup.weeklyAt.day.value, backup.weeklyAt.time.toSecondOfDay() / 60))
            backup.files.forEach {
                add(listOf(
                    "file", it.key.id, it.key.name, it.key.addedAt.toEpochMilli(), it.takenAt.toEpochMilli(), it.sizeBytes,
                    it.verdict?.name.orEmpty(), if (it.handled) "handled" else "", it.plan.orEmpty(), it.frame ?: "",
                    if (it.placeless) "placeless" else "", if (it.leftAlone) "left alone" else "",
                ))
            }
        }
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).bufferedWriter().use { out ->
            out.append("$NAME\t$VERSION\n")
            for (line in lines) out.append(line.joinToString("\t") { escape(it.toString()) }).append('\n')
            // A file cut short, by a full phone or a lost connection, lacks this line.
            out.append("end\t${lines.size}\n")
        }
        return bytes.toByteArray()
    }

    /** @throws Unreadable rather than giving half of a backup. */
    fun read(input: InputStream): Backup {
        val text = try { GZIPInputStream(input).bufferedReader() } catch (e: IOException) { throw Unreadable(Problem.NotABackup, e) }
        try {
            val start = text.readLine().orEmpty().split('\t')
            if (start[0] != NAME) throw Unreadable(Problem.NotABackup)
            if (start[1].toInt() > VERSION) throw Unreadable(Problem.TooRecent)
            var chars = 0L
            var count = 0
            var backup = Backup(Instant.EPOCH)
            val files = ArrayList<SavedFile>()
            val months = HashSet<YearMonth>()
            val folders = HashSet<String>()
            val presets = ArrayList<SavedPreset>()
            val routines = HashSet<Routine>()
            while (true) {
                val line = text.readLine() ?: throw Unreadable(Problem.Damaged)
                chars += line.length
                if (chars > MAX_CHARS) throw Unreadable(Problem.Damaged)
                val f = line.split('\t').map(::unescape)
                if (f[0] == "end") {
                    if (f[1].toInt() != count || text.readLine() != null) throw Unreadable(Problem.Damaged)
                    return backup.copy(files = files, sortedMonths = months, folders = folders, presets = presets, routines = routines)
                }
                count++
                when (f[0]) {
                    "made" -> backup = backup.copy(madeAt = Instant.ofEpochMilli(f[1].toLong()))
                    "month" -> months += YearMonth.parse(f[1])
                    "folder" -> folders += f[1]
                    "preset" -> presets += SavedPreset(f[1], settings(f.drop(2)))
                    "chosen" -> backup = backup.copy(chosen = f[1].toInt())
                    "effort" -> backup = backup.copy(effort = PhotoEffort.valueOf(f[1]))
                    "originals" -> backup = backup.copy(originals = Originals.valueOf(f[1]))
                    "output" -> backup = backup.copy(outputs = backup.outputs.with(MediaKind.valueOf(f[1]), f[2]))
                    "sorting" -> SortMode.entries.firstOrNull { it.name == f[1] }?.let { backup = backup.copy(sortMode = it) }
                    "routine" -> Routine.entries.firstOrNull { it.name == f[1] }?.let { routines += it }
                    "weekly" -> backup = backup.copy(weeklyAt = WeeklyTime(DayOfWeek.of(f[1].toInt()), LocalTime.ofSecondOfDay(f[2].toLong() * 60)))
                    "file" -> files += SavedFile(
                        MediaKey(f[1].toLong(), f[2], Instant.ofEpochMilli(f[3].toLong())), Instant.ofEpochMilli(f[4].toLong()), f[5].toLong(),
                        f[6].ifEmpty { null }?.let(Verdict::valueOf), f[7] == "handled", f[8].ifEmpty { null }, f[9].ifEmpty { null }?.toInt(),
                        // Missing from the backups of the first versions.
                        f.getOrNull(10) == "placeless", f.getOrNull(11) == "left alone",
                    )
                }
            }
        } catch (e: Unreadable) {
            throw e
        } catch (e: IOException) {
            throw Unreadable(Problem.Damaged, e)
        } catch (e: RuntimeException) {
            // A field that is missing, or is not what it should be.
            throw Unreadable(Problem.Damaged, e)
        }
    }

    private fun fields(settings: CompressionSettings): List<Any> = settings.run {
        listOf(
            when (val goal = photo.goal) { is PhotoGoal.Quality -> "quality ${goal.level.name}"; is PhotoGoal.Weight -> "weight ${goal.bytes}"; is PhotoGoal.Jpeg -> "jpeg ${goal.value}" },
            photo.maxMegapixels ?: "", photo.keepHdr, photo.keepMotion, photo.metadata.name,
            when (val goal = video.goal) { is VideoGoal.Quality -> "quality ${goal.level.name}"; is VideoGoal.Weight -> "weight ${goal.bytes}"; is VideoGoal.Bitrate -> "bitrate ${goal.bitsPerSecond}" },
            video.maxShortSide ?: "", video.maxFps ?: "", video.codec.name, video.sound.name,
        )
    }

    private fun settings(f: List<String>): CompressionSettings {
        val (photo, photoValue) = f[0].split(' ')
        val (video, videoValue) = f[5].split(' ')
        return CompressionSettings(
            PhotoSettings(
                when (photo) { "quality" -> PhotoGoal.Quality(QualityLevel.valueOf(photoValue)); "weight" -> PhotoGoal.Weight(photoValue.toLong()); else -> PhotoGoal.Jpeg(photoValue.toInt()) },
                f[1].ifEmpty { null }?.toInt(), f[2].toBooleanStrict(), f[3].toBooleanStrict(), Metadata.valueOf(f[4]),
            ),
            VideoSettings(
                when (video) { "quality" -> VideoGoal.Quality(QualityLevel.valueOf(videoValue)); "weight" -> VideoGoal.Weight(videoValue.toLong()); else -> VideoGoal.Bitrate(videoValue.toInt()) },
                f[6].ifEmpty { null }?.toInt(), f[7].ifEmpty { null }?.toInt(), VideoCodec.valueOf(f[8]), Sound.valueOf(f[9]),
            ),
        )
    }

    /** A file name can hold anything but a slash, tabs and line breaks included. */
    private fun escape(text: String) = text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unescape(text: String): String {
        if ('\\' !in text) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            out.append(if (c != '\\') c else when (text[i++]) { 't' -> '\t'; 'n' -> '\n'; 'r' -> '\r'; else -> '\\' })
        }
        return out.toString()
    }
}
