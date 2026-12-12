package io.heckel.ntfy.service

import android.app.AlarmManager
import android.os.Build
import android.os.SystemClock
import io.heckel.ntfy.db.ConnectionState
import io.heckel.ntfy.db.CustomHeader
import io.heckel.ntfy.db.Notification
import io.heckel.ntfy.db.Repository
import io.heckel.ntfy.db.Subscription
import io.heckel.ntfy.db.User
import io.heckel.ntfy.msg.ApiService
import io.heckel.ntfy.msg.NotificationParser
import io.heckel.ntfy.util.HttpUtil
import io.heckel.ntfy.util.Log
import io.heckel.ntfy.util.topicShortUrl
import io.heckel.ntfy.util.topicUrlWs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.atomic.AtomicLong

/**
 * Connect to ntfy server via WebSockets. This connection represents a single connection to a server, with
 * one or more topics. When the topics are changed, the connection is recreated by the service.
 *
 * The connection re-connects on failure, indefinitely. It reports limited status via the stateChangeListener,
 * and forwards incoming messages via the notificationListener.
 *
 * The original class is taken from the fantastic Gotify project (MIT). Thank you:
 * https://github.com/gotify/android/blob/master/app/src/main/java/com/github/gotify/service/WebSocketConnection.java
 */
class WsConnection(
    private val connectionId: ConnectionId,
    private val repository: Repository,
    private val httpClient: OkHttpClient,
    private val user: User?,
    private val customHeaders: List<CustomHeader>,
    private val connectionDetailsListener: (String, ConnectionState, Throwable?, Long) -> Unit,
    private val notificationListener: (Subscription, Notification) -> Unit,
    private val alarmManager: AlarmManager
) : Connection {
    private val parser = NotificationParser()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var errorCount = 0
    private var webSocket: WebSocket? = null
    private var state: State? = null
    private var closed = false
    private var retryJob: Job? = null
    private var retryAt = 0L

    private val globalId = GLOBAL_ID.incrementAndGet()
    private val listenerId = AtomicLong(0)

    private val baseUrl = connectionId.baseUrl
    private val topicsToSubscriptionIds = connectionId.topicsToSubscriptionIds
    private val topicsStr = topicsToSubscriptionIds.keys.joinToString(separator = ",")
    private val shortUrl = topicShortUrl(baseUrl, topicsStr)

    init {
        Log.d(TAG, "$shortUrl (gid=$globalId): New connection with global ID $globalId")
    }

    @Synchronized
    override fun start() {
        if (closed || state == State.Connecting || state == State.Connected) {
            Log.d(TAG,"$shortUrl (gid=$globalId): Not (re-)starting, because connection is marked closed/connecting/connected")
            return
        }
        val nextListenerId = listenerId.incrementAndGet()
        retryJob?.cancel()
        retryJob = null
        webSocket?.close(WS_CLOSE_NORMAL, "")
        state = State.Connecting
        val since = repository.getLastNotificationId(topicsToSubscriptionIds.values) ?: ApiService.SINCE_NONE
        val urlWithSince = topicUrlWs(baseUrl, topicsStr, since)
        val request = HttpUtil.requestBuilder(urlWithSince, user, customHeaders).build()
        Log.d(TAG, "$shortUrl (gid=$globalId): Opening $urlWithSince with listener ID $nextListenerId ...")
        webSocket = httpClient.newWebSocket(request, Listener(nextListenerId))
    }

    @Synchronized
    override fun close() {
        closed = true
        listenerId.incrementAndGet()
        scope.cancel()
        if (webSocket == null) {
            Log.d(TAG,"$shortUrl (gid=$globalId): Not closing existing connection, because there is no active web socket")
            return
        }
        Log.d(TAG, "$shortUrl (gid=$globalId): Closing connection")
        state = State.Disconnected
        webSocket!!.close(WS_CLOSE_NORMAL, "")
        webSocket = null
    }

    @Synchronized
    override fun retryIfOverdue() {
        if (state == State.Scheduled && SystemClock.elapsedRealtime() >= retryAt) {
            start()
        }
    }

    // Called with the connection lock held. A stale callback must never start a
    // second connection after a service refresh or an explicit unsubscribe.
    private fun scheduleReconnect(error: Throwable?) {
        if (closed || state == State.Scheduled) return
        state = State.Scheduled
        val delayMillis = retryDelayMillis(++errorCount)
        retryAt = SystemClock.elapsedRealtime() + delayMillis
        val id = listenerId.get()
        connectionDetailsListener(baseUrl, ConnectionState.CONNECTING, error, System.currentTimeMillis() + delayMillis)
        Log.d(TAG, "$shortUrl (gid=$globalId): Retrying WebSocket in ${delayMillis}ms")
        retryJob = scope.launch {
            awaitReconnect(delayMillis) { wake ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                    Log.d(TAG, "Exact alarms unavailable, using the coroutine timer")
                    return@awaitReconnect null
                }
                val alarm = AlarmManager.OnAlarmListener { wake() }
                alarmManager.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, retryAt, RECONNECT_TAG, alarm, null)
                return@awaitReconnect { alarmManager.cancel(alarm) }
            }
            synchronized(this@WsConnection) {
                if (!closed && listenerId.get() == id && state == State.Scheduled) {
                    retryJob = null
                    start()
                }
            }
        }
    }

    private inner class Listener(private val id: Long) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronize("onOpen") {
                Log.d(TAG, "$shortUrl (gid=$globalId, lid=$id): Opened connection")
                state = State.Connected
                if (errorCount > 0) {
                    errorCount = 0
                }
                connectionDetailsListener(baseUrl, ConnectionState.CONNECTED, null, 0L)
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            synchronize("onMessage") {
                Log.d(TAG, "$shortUrl (gid=$globalId, lid=$id): Received message: $text")
                val notificationWithTopic = parser.parseWithTopic(text, subscriptionId = 0, baseUrl = baseUrl)
                if (notificationWithTopic == null) {
                    Log.d(TAG, "$shortUrl (gid=$globalId, lid=$id): Irrelevant or unknown message. Discarding.")
                    return@synchronize
                }
                val topic = notificationWithTopic.topic
                val notification = notificationWithTopic.notification
                val subscriptionId = topicsToSubscriptionIds[topic] ?: return@synchronize
                val subscription = repository.getSubscription(subscriptionId) ?: return@synchronize
                val notificationWithSubscriptionId = notification.copy(subscriptionId = subscription.id)
                notificationListener(subscription, notificationWithSubscriptionId)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            // Acknowledge the server's close frame so OkHttp can finish the handshake.
            webSocket.close(WS_CLOSE_NORMAL, "")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            synchronize("onClosed") {
                Log.w(TAG, "$shortUrl (gid=$globalId, lid=$id): Closed connection")
                scheduleReconnect(null)
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            synchronize("onFailure") {
                if (response == null) {
                    Log.e(TAG, "$shortUrl (gid=$globalId, lid=$id): Connection failed (response is null): ${t.message}", t)
                } else {
                    Log.e(TAG, "$shortUrl (gid=$globalId, lid=$id): Connection failed (response code ${response.code}, message: ${response.message}): ${t.message}", t)
                }
                // Special cases:
                // - Ignore broken connections in the UI, we don't want to show warning icons
                // - Handle authentication errors
                // - Handle servers that do not support WebSockets
                val error = when {
                    isConnectionBrokenException(t) -> null
                    isProtocolException(t) && response != null -> WebSocketNotSupportedException(response.code, response.message, t)
                    isResponseCode(response, 401, 403) && response != null -> NotAuthorizedException(response.code, response.message, t)
                    else -> t
                }
                scheduleReconnect(error)
            }
        }

        private fun synchronize(tag: String, fn: () -> Unit) {
            synchronized(this@WsConnection) {
                if (!closed && listenerId.get() == id) {
                    fn()
                } else {
                    Log.w(TAG, "$shortUrl (gid=$globalId, lid=$id): Skipping synchronized block '$tag', because listener ID does not match ${listenerId.get()}")
                }
            }
        }
    }

    internal enum class State {
        Scheduled, Connecting, Connected, Disconnected
    }

    companion object {
        private const val TAG = "NtfyWsConnection"
        private const val RECONNECT_TAG = "WsReconnect"
        private const val WS_CLOSE_NORMAL = 1000
        private val GLOBAL_ID = AtomicLong(0)
    }
}
