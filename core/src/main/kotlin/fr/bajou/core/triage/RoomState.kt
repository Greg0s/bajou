package fr.bajou.core.triage

import java.time.YearMonth

/** What is left to sort shows in Bajou's cheeks. */
enum class Cheeks { Full, Half, Light }

/**
 * The room mirrors the phone. What was sorted stays visible for good, and new files only add their own boxes:
 * nothing here can go back because photos were taken.
 */
data class RoomState(
    /** One book per sorted month. */
    val books: Int,
    /** One box per lot still to sort. */
    val boxes: Int,
    /** Photos on the floor: files that arrived after the last sort. */
    val arrivals: Int,
    /** The lamp and the string lights are on once everything older than the arrivals is sorted. */
    val lit: Boolean,
    val cheeks: Cheeks,
) {
    val tidy get() = boxes == 0
}

/** [pending] has the month of each file still to sort. */
internal fun roomState(itemCount: Int, pending: List<YearMonth>, sortedMonths: List<YearMonth>, lots: Int): RoomState {
    val latest = sortedMonths.maxOrNull()
    val newest = pending.maxOrNull()
    // Before any month is sorted, the latest one plays the part of what just arrived.
    val arrivals = if (latest == null) pending.count { it == newest } else pending.count { it > latest || it in sortedMonths }
    // Someone who starts with an old month has only "new" files after it: that is still the bulk of the work.
    val mostlyDone = pending.size * 2 <= itemCount
    return RoomState(
        books = sortedMonths.size,
        boxes = lots,
        arrivals = arrivals,
        lit = pending.isEmpty() || (latest != null && arrivals == pending.size && mostlyDone),
        cheeks = when {
            pending.isEmpty() -> Cheeks.Light
            !mostlyDone -> Cheeks.Full
            else -> Cheeks.Half
        },
    )
}
