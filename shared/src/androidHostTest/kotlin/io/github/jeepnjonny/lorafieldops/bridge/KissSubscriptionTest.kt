package io.github.jeepnjonny.lorafieldops.bridge

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class KissSubscriptionTest {

    @Test
    fun firstAcquireSubscribesAndLastReleaseUnsubscribes() = runBlocking {
        val calls = mutableListOf<Boolean>()
        val sub = KissSubscription({ calls += it }, { true })
        sub.acquire()          // logger
        sub.acquire()          // bridge
        sub.release()          // logger off: bridge still listening
        assertEquals(listOf(true), calls)
        sub.release()
        assertEquals(listOf(true, false), calls)
        sub.release()          // unbalanced: ignored
        assertEquals(listOf(true, false), calls)
    }

    @Test
    fun failedSubscribeCountsNothing() = runBlocking {
        var fail = true
        val calls = mutableListOf<Boolean>()
        val sub = KissSubscription({ if (fail) error("no KISS service") else calls += it }, { true })
        assertFailsWith<IllegalStateException> { sub.acquire() }
        fail = false
        sub.acquire()
        assertEquals(listOf(true), calls)
    }

    @Test
    fun closedLinkIsNotUnsubscribed() = runBlocking {
        val calls = mutableListOf<Boolean>()
        val sub = KissSubscription({ calls += it }, { false })
        sub.acquire()
        sub.release()
        assertEquals(listOf(true), calls)
    }
}
