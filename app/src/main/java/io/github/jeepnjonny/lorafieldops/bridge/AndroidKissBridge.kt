package io.github.jeepnjonny.lorafieldops.bridge

import android.content.Context
import android.util.Log
import io.github.jeepnjonny.lorafieldops.logger.KeepAliveUser
import io.github.jeepnjonny.lorafieldops.logger.LoggerService
import io.github.jeepnjonny.lorafieldops.platform.BleLink
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "KissBridge"
/** APRSdroid needs one connection; a few more allow e.g. a reconnect overlapping a stale socket. */
private const val MAX_CLIENTS = 4
private const val READ_BUFFER_BYTES = 1024
private val IPV4_LOOPBACK: InetAddress = InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1))

/**
 * The Android [KissBridge]: a KISS-over-TCP server for APRSdroid's "TCP/IP TNC" (KISS
 * protocol), relaying to the tracker's Bluetooth KISS service.
 *
 * Listens on 127.0.0.1 only, so nothing off the phone can reach it, while it is switched
 * on and a tracker is connected over Bluetooth (or being reconnected). Data frames heard
 * or sent by the tracker go to every client; data frames from a client go to the tracker,
 * which transmits them. One per process, owned by AndroidPlatform.
 */
class AndroidKissBridge(context: Context) : KissBridge {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO +
        CoroutineExceptionHandler { _, e ->
            // A bridge bug must never take the app (and the user's config session) down.
            Log.e(TAG, "bridge error", e)
            _runtime.update { it.copy(error = "Bridge error: ${e.message ?: e.javaClass.simpleName}") }
        })

    private val settingsStore = BridgeSettingsStore(app)
    override val settings: StateFlow<BridgeSettings> = settingsStore.settings

    private val _runtime = MutableStateFlow(BridgeRuntime(port = settings.value.port))
    override val runtime: StateFlow<BridgeRuntime> = _runtime.asStateFlow()

    @Volatile private var transport: BleLink? = null

    // Link side: subscription to the tracker's KISS traffic, and the link it is on.
    private var linkJob: Job? = null
    private var linkedTo: BleLink? = null

    // Server side: the listening socket and its clients.
    private var serverJob: Job? = null
    private var serverSocket: ServerSocket? = null
    private var serverPort = 0
    private val clients = CopyOnWriteArrayList<Client>()

    /** Frames (already KISS-encoded) from clients, sent to the tracker one at a time. */
    private val toTracker = Channel<ByteArray>(capacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    init {
        scope.launch { for (frame in toTracker) sendToTracker(frame) }
        scope.launch { settings.collect { reconcile() } }
    }

    // -------------------------------------------------------------------------
    // Session (BLE link) lifecycle, called by the ViewModel
    // -------------------------------------------------------------------------

    override fun attach(link: BleLink) {
        transport = link
        _runtime.update { it.copy(reconnecting = false) }
        reconcile()
    }

    override fun detach(reconnecting: Boolean) {
        transport = null
        _runtime.update { it.copy(reconnecting = reconnecting && isEnabled) }
        reconcile()
    }

    override fun setReconnecting(on: Boolean) {
        _runtime.update { it.copy(reconnecting = on && isEnabled) }
        reconcile()
    }

    override fun setEnabled(on: Boolean) = settingsStore.update { it.copy(enabled = on) }
    override fun setPort(port: Int) = settingsStore.update { it.copy(port = port) }

    /**
     * The foreground service runs while the bridge is on and a tracker is connected (or
     * being reconnected), so APRSdroid keeps working with the screen off.
     */
    private val serviceWanted: Boolean
        get() = isEnabled && (transport != null || _runtime.value.reconnecting)

    // -------------------------------------------------------------------------
    // Reconciling what runs with what is wanted
    // -------------------------------------------------------------------------

    @Synchronized
    private fun reconcile() {
        val s = settings.value
        val link = transport
        val serve = s.enabled && (link != null || _runtime.value.reconnecting)

        if (!serve || serverPort != s.port) stopServer()
        // Not running (or failed to bind, e.g. port in use): try again on this change.
        if (serve && serverJob?.isActive != true) startServer(s.port)
        if (!serve) _runtime.update { it.copy(port = s.port, error = null) }

        restartLink(if (s.enabled) link else null)
        LoggerService.setWanted(app, KeepAliveUser.BRIDGE, serviceWanted)
    }

    // -------------------------------------------------------------------------
    // Tracker side
    // -------------------------------------------------------------------------

    private fun restartLink(link: BleLink?) {
        if (link === linkedTo && (link == null || linkJob?.isActive == true)) return
        val previous = linkJob
        linkedTo = link
        linkJob = scope.launch {
            // Let the old session hand back its subscription before this one takes one.
            withContext(NonCancellable) { previous?.cancelAndJoin() }
            if (link == null) return@launch
            try {
                link.kissSubscription.acquire()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _runtime.update { it.copy(trackerLinked = false, error = e.message ?: "Couldn't subscribe to the tracker's KISS traffic") }
                return@launch
            }
            val relay = KissRelay()
            try {
                _runtime.update { it.copy(trackerLinked = true, toTracker = 0, fromTracker = 0, error = null) }
                link.kissFlow.collect { bytes ->
                    val frames = relay.fromTracker(bytes)
                    if (frames.isEmpty()) return@collect
                    _runtime.update { it.copy(fromTracker = it.fromTracker + frames.size) }
                    for (frame in frames) clients.forEach { it.outbox.trySend(frame) }
                }
            } finally {
                _runtime.update { it.copy(trackerLinked = false) }
                withContext(NonCancellable) { link.kissSubscription.release() }
            }
        }
    }

    private suspend fun sendToTracker(frame: ByteArray) {
        val link = transport
        if (link == null || !_runtime.value.trackerLinked) {
            // Nothing to send it with; APRSdroid retries messages that aren't acked.
            return
        }
        try {
            link.writeKiss(frame)
            _runtime.update { it.copy(toTracker = it.toTracker + 1) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "write to tracker failed: ${e.message}")
            _runtime.update { it.copy(error = "Couldn't pass a packet to the tracker: ${e.message ?: e.javaClass.simpleName}") }
        }
    }

    // -------------------------------------------------------------------------
    // Client side (TCP on 127.0.0.1)
    // -------------------------------------------------------------------------

    private class Client(val socket: Socket) {
        /** Frames for this client. A client that stops reading loses the oldest, not the others' traffic. */
        val outbox = Channel<ByteArray>(capacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        fun close() {
            outbox.close()
            runCatching { socket.close() }
        }
    }

    /** Called under the [reconcile] lock. The bind happens on the IO dispatcher, not the caller's thread. */
    private fun startServer(port: Int) {
        val server = ServerSocket()
        serverSocket = server
        serverPort = port
        serverJob = scope.launch {
            try {
                try {
                    server.reuseAddress = true
                    // Loopback only: other apps on this phone can connect, nothing off it can.
                    // IPv4 127.0.0.1 explicitly: getLoopbackAddress() is ::1 on Android, and
                    // APRSdroid connects to 127.0.0.1, which a ::1 socket doesn't accept.
                    server.bind(InetSocketAddress(IPV4_LOOPBACK, port), MAX_CLIENTS)
                } catch (e: IOException) {
                    // Closed by stopServer while binding is not an error worth showing.
                    if (!server.isClosed) _runtime.update {
                        it.copy(listening = false, port = port, error = "Port $port is in use by another app. Choose a different port.")
                    }
                    return@launch
                }
                _runtime.update { it.copy(listening = true, port = port, clients = 0, error = null) }
                while (isActive) {
                    val socket = try { server.accept() } catch (e: IOException) { break }   // closed by stopServer
                    if (clients.size >= MAX_CLIENTS) { runCatching { socket.close() }; continue }
                    socket.tcpNoDelay = true
                    val client = Client(socket)
                    clients += client
                    _runtime.update { it.copy(clients = clients.size) }
                    launch { writeLoop(client) }
                    launch { readLoop(client) }
                }
            } finally {
                runCatching { server.close() }
            }
        }
    }

    @Synchronized
    private fun stopServer() {
        serverJob?.cancel()
        serverJob = null
        // Closing the sockets is what unblocks bind/accept() and the clients' read().
        serverSocket?.let { runCatching { it.close() } }
        serverSocket = null
        serverPort = 0
        clients.forEach { it.close() }
        clients.clear()
        _runtime.update { it.copy(listening = false, clients = 0) }
    }

    // Both loops block on the socket; they run on Dispatchers.IO, and closing the socket
    // (client gone, or [stopServer]) is what ends them.
    private suspend fun writeLoop(client: Client) {
        try {
            val out = client.socket.getOutputStream()
            for (frame in client.outbox) {
                out.write(frame)
                out.flush()
            }
        } catch (_: IOException) {
            // Client went away.
        } finally {
            drop(client)
        }
    }

    private fun readLoop(client: Client) {
        val relay = KissRelay()
        val buf = ByteArray(READ_BUFFER_BYTES)
        try {
            val input = client.socket.getInputStream()
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                relay.fromClient(buf.copyOf(n)).forEach { toTracker.trySend(it) }
            }
        } catch (_: IOException) {
            // Client went away, or the server closed it.
        } finally {
            drop(client)
        }
    }

    private fun drop(client: Client) {
        client.close()
        if (clients.remove(client)) _runtime.update { it.copy(clients = clients.size) }
    }
}
