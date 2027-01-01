package fr.bajou.core.routines

import fr.bajou.core.compress.CompressionJob
import fr.bajou.core.compress.CompressionPlan
import fr.bajou.core.compress.CompressionSettings
import fr.bajou.core.compress.CompressionStore
import fr.bajou.core.compress.Originals
import fr.bajou.core.compress.compressible
import fr.bajou.core.compress.settled
import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.media.MediaLibrary
import fr.bajou.core.media.PhoneStorage
import fr.bajou.core.triage.Triage
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

data class NightReport(val endedAt: Instant, val compressed: Int, val gained: Long)

/** Why nights do nothing although there is work. */
enum class NightBlock {
    /** The phone restarted, or the app was not opened for long: Android wants to see it again. */
    NoAccess,

    /** The originals kept in the trash would fill the phone. */
    NoSpace,
}

data class RoutineMemory(
    val active: Set<Routine> = emptySet(),
    val lastNight: NightReport? = null,
    val block: NightBlock? = null,
    val lastNudge: Instant = Instant.EPOCH,
    /** When [Routine.RightAfter] was switched on: older files are not its business. */
    val offerSince: Instant = Instant.EPOCH,
    /** The latest file already offered by [Routine.RightAfter]. */
    val offeredUntil: Instant = Instant.EPOCH,
    val weeklyAt: WeeklyTime = WeeklyTime(),
)

interface RoutineStore {
    val memory: StateFlow<RoutineMemory>
    fun update(change: (RoutineMemory) -> RoutineMemory)
}

/** What Android lets the app rewrite right now. The answer is forgotten when the phone restarts. */
interface WriteAccess {
    /** The person lets the app manage photos and videos: a request made while the app is on screen is accepted without any question. */
    val silent: Boolean

    suspend fun allowed(items: List<MediaItem>): Set<MediaKey>
}

/** Notifications. A new one replaces the previous one of the same kind. */
interface Notices {
    fun somethingToSort(count: Int)
    /** [gain] is null when lighter copies would be added, since that frees nothing. */
    fun freshFiles(count: Int, gain: Long?)
    fun nightBlocked(block: NightBlock, count: Int)
}

/** What each routine does when its time comes. Deciding when is up to Android. */
class Routines(
    private val library: MediaLibrary,
    private val triage: Triage,
    private val compression: CompressionStore,
    private val job: CompressionJob,
    private val storage: PhoneStorage,
    val access: WriteAccess,
    private val store: RoutineStore,
    private val notices: Notices,
    private val now: () -> Instant = Instant::now,
) {
    val memory get() = store.memory

    /** Files of a request that was already made, so that a refusal is not followed by the same request. */
    private val requested = HashSet<MediaKey>()

    fun turn(routine: Routine, on: Boolean) = store.update {
        val active = if (on) it.active + routine else it.active - routine
        when (routine) {
            Routine.Night -> it.copy(active = active, block = null, lastNudge = Instant.EPOCH)
            Routine.RightAfter -> it.copy(active = active, offerSince = now(), offeredUntil = Instant.EPOCH)
            Routine.Weekly -> it.copy(active = active)
        }
    }

    fun remindAt(at: WeeklyTime) = store.update { it.copy(weeklyAt = at) }

    /** Nights are there to free space. When the originals stay, they would only fill the phone while nobody looks. */
    private suspend fun keepsOriginals() = compression.originals.first() == Originals.Keep

    private suspend fun settings() = compression.chosen.first().settings

    private suspend fun candidates() =
        compressible(library.items.first(), compression.settled.first(), triage.overview.first().verdicts)

    /**
     * Files to ask Android about while the app is on screen, so that the coming nights can work alone.
     * Empty unless the request goes unnoticed.
     */
    suspend fun toUnlock(max: Int): List<MediaItem> {
        if (Routine.Night !in memory.value.active || !access.silent || keepsOriginals()) return emptyList()
        val wanted = filesForNights(candidates(), settings(), now()).take(max)
        val missing = wanted - access.allowed(wanted).let { allowed -> wanted.filter { it.key in allowed }.toSet() }
        return missing.filter { requested.add(it.key) }
    }

    /** Returns once the work is over, or stopped by `CompressionJob.stop`. */
    suspend fun night() {
        if (Routine.Night !in memory.value.active || job.state.value?.running == true || keepsOriginals()) return
        val settings = settings()
        val ready = nightPlan(candidates(), settings, now()).items
        if (ready.isEmpty()) return store.update { it.copy(block = null) }
        val allowed = access.allowed(ready)
        val open = ready.filter { it.key in allowed }
        if (open.isEmpty()) return blocked(NightBlock.NoAccess, ready.size)
        val plan = nightPlan(open, settings, now()).within(storage.read(), settings)
        if (plan.items.isEmpty()) return blocked(NightBlock.NoSpace, ready.size)

        job.start(plan, settings)
        val end = job.state.first { it?.running != true }
        store.update { it.copy(block = null, lastNight = if (end != null && end.compressed > 0) NightReport(now(), end.compressed, end.gained) else it.lastNight) }
        // Nobody asked to see a result in the morning. The routines screen tells it.
        job.clear()
    }

    private fun blocked(block: NightBlock, count: Int) {
        val nudge = now() >= memory.value.lastNudge + NUDGE_EVERY
        store.update { it.copy(block = block, lastNudge = if (nudge) now() else it.lastNudge) }
        if (nudge) notices.nightBlocked(block, count)
    }

    suspend fun weekly() {
        if (Routine.Weekly !in memory.value.active) return
        val count = triage.overview.first().pendingCount
        if (count > 0) notices.somethingToSort(count)
    }

    /** Files changed on the phone. Speaks only when one of them is new. */
    suspend fun filesChanged() {
        if (Routine.RightAfter !in memory.value.active) return
        val (plan) = fresh()
        val latest = plan.items.maxOfOrNull { it.addedAt } ?: return
        if (latest <= memory.value.offeredUntil) return
        store.update { it.copy(offeredUntil = latest) }
        notices.freshFiles(plan.items.size, plan.gain.takeUnless { keepsOriginals() })
    }

    /** What the notification offers, and the setting to use. */
    suspend fun fresh(): Pair<CompressionPlan, CompressionSettings> {
        val settings = settings()
        return freshPlan(candidates(), settings, maxOf(memory.value.offerSince, now() - FRESH_FOR)) to settings
    }

    private companion object {
        val NUDGE_EVERY: Duration = Duration.ofDays(7)
    }
}
