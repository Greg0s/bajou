package fr.bajou.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.shareIn

/**
 * One computation for all the screens that watch the same thing. It stops soon after the last one leaves, and then keeps nothing:
 * the next reader never gets an old state. Null [scope]: nothing is shared.
 */
internal fun <T> Flow<T>.sharedIn(scope: CoroutineScope?): Flow<T> =
    if (scope == null) this else shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0), replay = 1)
