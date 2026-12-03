package io.github.jeepnjonny.lorafieldops.bridge

import io.github.jeepnjonny.lorafieldops.platform.BleLink
import kotlinx.coroutines.flow.StateFlow

/** The usual KISS-over-TCP port; APRSdroid's TCP/IP TNC also defaults to it. */
const val DEFAULT_BRIDGE_PORT = 8001
/** Ports below 1024 can't be opened by an app. */
const val MIN_BRIDGE_PORT = 1024
const val MAX_BRIDGE_PORT = 65535

/** Settings for sharing the tracker's Bluetooth KISS link with APRSdroid. Off by default. */
data class BridgeSettings(
    val enabled: Boolean = false,
    val port: Int = DEFAULT_BRIDGE_PORT,
)

/** Why [text] can't be used as the bridge port, or null if it's fine. */
fun bridgePortError(text: String): String? {
    val port = text.trim().toIntOrNull() ?: return "Enter a number"
    if (port !in MIN_BRIDGE_PORT..MAX_BRIDGE_PORT) return "Use $MIN_BRIDGE_PORT–$MAX_BRIDGE_PORT"
    return null
}

/** What the bridge is doing right now; drives its card on the link screen and the notification. */
data class BridgeRuntime(
    /** Listening on 127.0.0.1 for KISS clients. */
    val listening: Boolean = false,
    val port: Int = DEFAULT_BRIDGE_PORT,
    /** KISS clients (APRSdroid) connected now. */
    val clients: Int = 0,
    /** The tracker's KISS traffic is flowing (a Bluetooth link is up and subscribed). */
    val trackerLinked: Boolean = false,
    /** The link dropped and the app is trying to get it back. */
    val reconnecting: Boolean = false,
    /** Packets passed to the tracker to transmit, and passed from it to clients, this session. */
    val toTracker: Int = 0,
    val fromTracker: Int = 0,
    /** Why the bridge can't do its job (port in use, tracker without KISS…). */
    val error: String? = null,
)

/**
 * Shares the tracker's Bluetooth KISS link with another app on this phone over a local
 * TCP port (APRSdroid's "TCP/IP TNC", KISS protocol), so it can message while this app
 * holds the tracker's only Bluetooth connection. Android only: APRSdroid doesn't exist
 * on iOS, where [io.github.jeepnjonny.lorafieldops.platform.AppPlatform.kissBridge] is null.
 *
 * The ViewModel hands it each Bluetooth session's link ([attach]/[detach]), as it does
 * for the coverage logger. Nothing runs unless [BridgeSettings.enabled] is on.
 */
interface KissBridge {
    val settings: StateFlow<BridgeSettings>
    val runtime: StateFlow<BridgeRuntime>
    val isEnabled: Boolean get() = settings.value.enabled

    /** A Bluetooth session opened. */
    fun attach(link: BleLink)
    /**
     * The session ended. [reconnecting]: the app will try to get the link back, so the
     * server (and APRSdroid's connection to it) stays up meanwhile.
     */
    fun detach(reconnecting: Boolean = false)
    fun setReconnecting(on: Boolean)

    fun setEnabled(on: Boolean)
    /** The caller has checked [bridgePortError]. */
    fun setPort(port: Int)
}
