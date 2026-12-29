package fr.bajou.data

import android.content.Context
import android.content.IntentSender
import android.provider.MediaStore
import fr.bajou.core.media.MediaItem

/**
 * Builds the questions Android asks the person before the app may touch files it did not create.
 * Nothing changes unless the person accepts.
 */
interface MediaRequests {
    /** Moves files to the system trash, where they can be restored for 30 days. */
    fun trash(items: List<MediaItem>): IntentSender

    /** Lets the app rewrite or move these files, until the app is closed. */
    fun edit(items: List<MediaItem>): IntentSender

    companion object {
        /** Android rejects requests about too many files. */
        const val MAX_ITEMS = 1_000
    }
}

class DeviceMediaRequests(context: Context) : MediaRequests {
    private val resolver = context.contentResolver

    override fun trash(items: List<MediaItem>) = MediaStore.createTrashRequest(resolver, uris(items), true).intentSender

    override fun edit(items: List<MediaItem>) = MediaStore.createWriteRequest(resolver, uris(items)).intentSender

    private fun uris(items: List<MediaItem>) = items.also { require(it.size in 1..MediaRequests.MAX_ITEMS) }.map { it.uri() }
}
