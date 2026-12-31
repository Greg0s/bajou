package fr.bajou.data

import android.content.Context
import fr.bajou.core.triage.SortMode
import fr.bajou.core.triage.SortModeStore
import kotlinx.coroutines.flow.MutableStateFlow

/** One word in a preference file. The grid comes first: it is the quickest way through a large library. */
class FileSortModeStore(context: Context) : SortModeStore {
    private val file = context.getSharedPreferences("sorting", Context.MODE_PRIVATE)
    override val mode = MutableStateFlow(SortMode.entries.firstOrNull { it.name == file.getString(KEY, null) } ?: SortMode.Grid)

    override suspend fun save(mode: SortMode) {
        file.edit().putString(KEY, mode.name).apply()
        this.mode.value = mode
    }

    private companion object { const val KEY = "mode" }
}
