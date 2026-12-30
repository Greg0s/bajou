package fr.bajou.data

import android.content.Context
import android.content.SharedPreferences
import fr.bajou.core.routines.NightBlock
import fr.bajou.core.routines.NightReport
import fr.bajou.core.routines.Routine
import fr.bajou.core.routines.RoutineMemory
import fr.bajou.core.routines.RoutineStore
import java.time.Instant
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
            val night = next.lastNight
            if (night != null) putInstant("night", night.endedAt).putInt("compressed", night.compressed).putLong("gained", night.gained)
            apply()
        }
        memory.value = next
    }

    private fun read() = RoutineMemory(
        active = Routine.entries.filterTo(HashSet()) { it.name in file.getStringSet("active", null).orEmpty() },
        lastNight = if (file.contains("night")) NightReport(instant("night"), file.getInt("compressed", 0), file.getLong("gained", 0)) else null,
        block = NightBlock.entries.firstOrNull { it.name == file.getString("block", null) },
        lastNudge = instant("nudge"), offerSince = instant("since"), offeredUntil = instant("offered"),
    )

    private fun instant(key: String) = Instant.ofEpochMilli(file.getLong(key, 0))
    private fun SharedPreferences.Editor.putInstant(key: String, value: Instant) = putLong(key, value.toEpochMilli())
}
