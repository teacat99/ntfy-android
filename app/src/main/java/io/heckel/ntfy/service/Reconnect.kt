package io.heckel.ntfy.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

private val retryIntervals = listOf(1, 1, 1, 5, 10, 15, 20, 30, 45, 60, 120)

internal fun retryDelayMillis(failures: Int): Long =
    retryIntervals[(failures - 1).coerceIn(retryIntervals.indices)] * 1000L

/**
 * A wake-up alarm can help while the device is asleep. Always keep a coroutine
 * timeout as well, since Android can deny, delay or drop the alarm callback.
 * The returned cleanup function unregisters the listener even on cancellation.
 */
internal suspend fun awaitReconnect(
    delayMillis: Long,
    scheduleWakeup: (wake: () -> Unit) -> (() -> Unit)?
) {
    val alarm = CompletableDeferred<Unit>()
    val cancelAlarm = try {
        scheduleWakeup { alarm.complete(Unit) }
    } catch (_: SecurityException) {
        // Access can change between checking the permission and setting the alarm.
        null
    }
    try {
        withTimeoutOrNull(delayMillis) { alarm.await() }
    } finally {
        cancelAlarm?.invoke()
    }
}
