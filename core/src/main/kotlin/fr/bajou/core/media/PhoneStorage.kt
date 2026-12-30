package fr.bajou.core.media

/** Space of the phone, in bytes. */
data class StorageSpace(val used: Long, val total: Long)

fun interface PhoneStorage {
    /** Null when Android does not answer. */
    suspend fun read(): StorageSpace?
}
