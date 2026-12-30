package fr.bajou.data

import android.content.Context
import android.content.SharedPreferences
import fr.bajou.core.routines.NightBlock
import fr.bajou.core.routines.NightReport
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.RoutineMemory
import fr.bajou.core.routines.RoutineStore
import fr.bajou.core.routines.WeeklyTime
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableStateFlow

/** A handful of values: a preference file is enough. */
class FileRoutineStore(context: Context) : RoutineStore {
    private val file = context.getSharedPreferences("routines", Context.MODE_PRIVATE)
    override val memory = MutableStateFlow(read())

    @Synchronized override fun update(change: (RoutineMemory) -> RoutineMemory) {
        val next = change(memory.value)
        file.edit().run {
            putStringSet("active", next.active.mapTo(HashSet()) { it.name })
            putString("block", next.block?.name)
            putInstant("nudge", next.lastNudge)
            putInstant("since", next.offerSince)
            putInstant("offered", next.offeredUntil)
            putInt("day", next.weeklyAt.day.value)
            putInt("minute", next.weeklyAt.time.toSecondOfDay() / 60)
            val night = next.lastNight
            if (night != null) putInstant("night", night.endedAt).putInt("compressed", night.compressed).putLong("gained", night.gained)
            apply()
        }
        memory.value = next
    }

    private fun read() = RoutineMemory(
        active = file.getStringSet("active", null).orEmpty().let { saved ->
            // The weekly reminder was called "Sunday" before its day could be chosen.
            Routine.entries.filterTo(HashSet()) { it.name in saved || it == Routine.Weekly && "Sunday" in saved }
        },
        lastNight = if (file.contains("night")) NightReport(instant("night"), file.getInt("compressed", 0), file.getLong("gained", 0)) else null,
        block = NightBlock.entries.firstOrNull { it.name == file.getString("block", null) },
        lastNudge = instant("nudge"), offerSince = instant("since"), offeredUntil = instant("offered"),
        weeklyAt = if (file.contains("day")) WeeklyTime(DayOfWeek.of(file.getInt("day", 7)), LocalTime.ofSecondOfDay(file.getInt("minute", 0) * 60L)) else WeeklyTime(),
    )

    private fun instant(key: String) = Instant.ofEpochMilli(file.getLong(key, 0))
    private fun SharedPreferences.Editor.putInstant(key: String, value: Instant) = putLong(key, value.toEpochMilli())
}
