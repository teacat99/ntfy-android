package io.heckel.ntfy.service

import io.heckel.ntfy.db.ConnectionDetails
import io.heckel.ntfy.db.ConnectionState
import io.heckel.ntfy.worker.needsKeepAlive
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReconnectTest {
    @Test
    fun retriesQuicklyThenBacksOffAndCapsTheDelay() {
        assertEquals(listOf(1000L, 1000L, 1000L, 5000L, 10000L), (1..5).map(::retryDelayMillis))
        assertEquals(120000L, retryDelayMillis(1000))
    }

    @Test
    fun retriesWithoutExactAlarmPermission() = runTest {
        awaitReconnect(1000) { null }
        assertEquals(1000L, currentTime)
    }

    @Test
    fun retriesIfPermissionIsRevokedWhileScheduling() = runTest {
        awaitReconnect(5000) { throw SecurityException("Access revoked") }
        assertEquals(5000L, currentTime)
    }

    @Test
    fun lateAlarmCannotTriggerASecondRetry() = runTest {
        var wake: (() -> Unit)? = null
        var cleanups = 0
        var retries = 0
        launch {
            awaitReconnect(1000) { listener ->
                wake = listener
                return@awaitReconnect { cleanups++ }
            }
            retries++
        }
        advanceUntilIdle()
        assertEquals(1000L, currentTime)
        wake!!()
        advanceUntilIdle()
        assertEquals(1, retries)
        assertEquals(1, cleanups)
    }

    @Test
    fun alarmCanWakeTheRetryBeforeTheCoroutineClockCatchesUp() = runTest {
        awaitReconnect(5000) { wake ->
            wake()
            null
        }
        assertEquals(0L, currentTime)
    }

    @Test
    fun cancellingConnectionRemovesAlarmAndDoesNotReconnect() = runTest {
        var cancelled = false
        var retried = false
        val job = launch {
            awaitReconnect(1000) { { cancelled = true } }
            retried = true
        }
        runCurrent()
        job.cancelAndJoin()
        advanceUntilIdle()
        assertTrue(cancelled)
        assertFalse(retried)
    }

    @Test
    fun keepAliveSkipsHealthyConnectionsAndPendingRetries() {
        assertFalse(ConnectionDetails(ConnectionState.CONNECTED).needsKeepAlive(1000))
        val waiting = ConnectionDetails(ConnectionState.CONNECTING, nextRetryTime = 1500)
        assertFalse(waiting.needsKeepAlive(1000))
        assertTrue(waiting.needsKeepAlive(1500))
        assertTrue(ConnectionDetails().needsKeepAlive(1000))
    }
}
