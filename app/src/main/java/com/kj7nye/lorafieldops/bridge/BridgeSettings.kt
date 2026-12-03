package com.kj7nye.lorafieldops.bridge

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

/** Stores [BridgeSettings] in plain SharedPreferences (nothing secret) and exposes them as a flow. */
class BridgeSettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<BridgeSettings> = _settings.asStateFlow()

    @Synchronized
    fun update(change: (BridgeSettings) -> BridgeSettings) {
        val new = change(_settings.value)
        if (new == _settings.value) return
        prefs.edit {
            putBoolean(K_ENABLED, new.enabled)
            putInt(K_PORT, new.port)
        }
        _settings.value = new
    }

    private fun read() = BridgeSettings(
        enabled = prefs.getBoolean(K_ENABLED, false),
        port = prefs.getInt(K_PORT, DEFAULT_BRIDGE_PORT).takeIf { it in MIN_BRIDGE_PORT..MAX_BRIDGE_PORT }
            ?: DEFAULT_BRIDGE_PORT,
    )

    private companion object {
        const val PREFS = "kiss_bridge"
        const val K_ENABLED = "enabled"
        const val K_PORT = "port"
    }
}
