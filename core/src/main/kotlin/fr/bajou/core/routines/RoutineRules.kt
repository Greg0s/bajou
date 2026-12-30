package fr.bajou.core.routines

import fr.bajou.core.compress.CompressionPlan
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.estimate
import fr.bajou.core.compress.plan
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.StorageSpace
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/** What the app may do on its own. None of them throws anything away. */
enum class Routine {
    /** Compresses files older than [NIGHT_AGE] while the phone charges and nobody uses it. */
    Night,

    /** Reminds the person to sort, once a week at the moment of their choice, only when something is left to sort. */
    Weekly,

    /** Offers to compress what was just shot. Android wants a tap before the app may rewrite a file it has never been allowed to touch. */
    RightAfter,
}

/** Recent files are still being looked at, shared and edited. */
val NIGHT_AGE: Duration = Duration.ofDays(30)

/** Android can stop night work after ten minutes: a longer video might start again every night and never end. */
val NIGHT_VIDEO_LIMIT: Duration = Duration.ofMinutes(5)

/** How long a new file is offered by [Routine.RightAfter]. */
val FRESH_FOR: Duration = Duration.ofHours(24)

/** An old photo that was just copied to the phone is recent too. */
private val MediaItem.settledAt get() = maxOf(takenAt, addedAt)

private fun MediaItem.fitsANight() = duration <= NIGHT_VIDEO_LIMIT

/** What a night may compress, best gain first. [items] are the files that may be compressed at all. */
fun nightPlan(items: List<MediaItem>, settings: CompressionSettings, now: Instant): CompressionPlan =
    plan(items.filter { it.fitsANight() && it.settledAt <= now - NIGHT_AGE }, settings, emptySet())

/**
 * Keeps the part of the plan that leaves a tenth of the phone free. Originals wait 30 days in the trash,
 * so each compressed file first takes more room, and nobody is there to notice.
 */
fun CompressionPlan.within(space: StorageSpace?, settings: CompressionSettings): CompressionPlan {
    if (space == null) return CompressionPlan(emptyList(), 0, 0)
    var room = space.total - space.used - space.total / 10
    val fitting = items.filter { item ->
        val more = estimate(item, settings).bytes
        (more <= room).also { if (it) room -= more }
    }
    return plan(fitting, settings, emptySet())
}

/** Files to have ready for the coming nights: the ones a night could take now, then the next ones to be old enough. */
fun filesForNights(items: List<MediaItem>, settings: CompressionSettings, now: Instant): List<MediaItem> {
    val ready = nightPlan(items, settings, now).items
    val later = plan(items.filter { it.fitsANight() && it.settledAt > now - NIGHT_AGE }, settings, emptySet()).items
    return ready + later.sortedBy { it.settledAt }
}

/** Photos and videos taken after [since]. Received pictures are left out: they are light, and come at any time. */
fun freshPlan(items: List<MediaItem>, settings: CompressionSettings, since: Instant): CompressionPlan =
    plan(items.filter { it.folder.startsWith("DCIM/") && it.addedAt > since }, settings, emptySet())

/** When [Routine.Weekly] speaks. */
data class WeeklyTime(val day: DayOfWeek = DayOfWeek.SUNDAY, val time: LocalTime = LocalTime.of(21, 0))

fun nextReminder(now: ZonedDateTime, at: WeeklyTime): ZonedDateTime {
    val next = now.with(TemporalAdjusters.nextOrSame(at.day)).with(at.time)
    return if (next > now) next else next.plusWeeks(1)
}
