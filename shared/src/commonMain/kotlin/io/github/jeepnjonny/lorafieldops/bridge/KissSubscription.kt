package io.github.jeepnjonny.lorafieldops.bridge

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Reference count on one link's KISS notifications, so the coverage logger and the
 * APRSdroid bridge can share them: the first [acquire] turns them on, the last [release]
 * turns them off again. [setNotifications] is the link's own on/off switch; [isOpen]
 * says whether the link is still up to be switched off.
 */
class KissSubscription(
    private val setNotifications: suspend (Boolean) -> Unit,
    private val isOpen: () -> Boolean,
) {
    private val mutex = Mutex()
    private var users = 0

    /**
     * Starts receiving the tracker's KISS traffic for one user. Throws (and counts
     * nothing) if the tracker has no KISS service or subscribing fails. Each successful
     * call needs one [release].
     */
    suspend fun acquire() = mutex.withLock {
        if (users == 0) setNotifications(true)
        users++
    }

    /** Ends one [acquire]. The last user turns the subscription off, if the link is still up. */
    suspend fun release() = mutex.withLock {
        if (users == 0) return@withLock
        users--
        if (users == 0 && isOpen()) runCatching { setNotifications(false) }
    }
}
