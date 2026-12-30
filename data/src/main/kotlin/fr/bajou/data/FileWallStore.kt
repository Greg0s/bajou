package fr.bajou.data

import android.content.Context
import fr.bajou.core.media.MediaKey
import fr.bajou.core.triage.WallStore
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow

/** Three keys at most: a preference file is enough, and a loss would only empty the frames. */
class FileWallStore(context: Context) : WallStore {
    private val file = context.getSharedPreferences("wall", Context.MODE_PRIVATE)
    override val hung = MutableStateFlow(file.getString(KEY, null).orEmpty().lines().mapNotNull(::parse))

    override suspend fun save(hung: List<MediaKey>) {
        // The name comes last: it is the only part that can hold any character.
        file.edit().putString(KEY, hung.joinToString("\n") { "${it.id} ${it.addedAt.epochSecond} ${it.addedAt.nano} ${it.name.replace('\n', ' ')}" }).apply()
        this.hung.value = hung
    }

    private fun parse(line: String): MediaKey? {
        val parts = line.split(' ', limit = 4)
        if (parts.size < 4) return null
        return MediaKey(parts[0].toLongOrNull() ?: return null, parts[3], Instant.ofEpochSecond(parts[1].toLongOrNull() ?: return null, parts[2].toLongOrNull() ?: 0))
    }

    private companion object { const val KEY = "hung" }
}
