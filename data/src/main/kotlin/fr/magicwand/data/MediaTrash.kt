package fr.magicwand.data

import android.content.Context
import android.content.IntentSender
import android.provider.MediaStore
import fr.magicwand.core.media.MediaItem

/**
 * Moves files to the system trash, where they can be restored for 30 days.
 * Android shows its own confirmation, and nothing moves unless the person accepts it.
 */
class MediaTrash(context: Context) {
    private val resolver = context.contentResolver

    fun request(items: List<MediaItem>): IntentSender {
        require(items.size in 1..MAX_ITEMS)
        return MediaStore.createTrashRequest(resolver, items.map { it.uri() }, true).intentSender
    }

    companion object {
        /** Android rejects requests about too many files. */
        const val MAX_ITEMS = 1_000
    }
}
