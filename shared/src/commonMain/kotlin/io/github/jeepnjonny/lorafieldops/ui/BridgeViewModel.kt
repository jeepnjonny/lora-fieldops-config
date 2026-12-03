package io.github.jeepnjonny.lorafieldops.ui

import androidx.lifecycle.ViewModel
import io.github.jeepnjonny.lorafieldops.bridge.BridgeRuntime
import io.github.jeepnjonny.lorafieldops.bridge.BridgeSettings
import io.github.jeepnjonny.lorafieldops.bridge.KissBridge
import io.github.jeepnjonny.lorafieldops.bridge.bridgePortError
import kotlinx.coroutines.flow.StateFlow

/** State and actions for [AprsdroidBridgeCard]; a thin view over [KissBridge]. */
class BridgeViewModel(private val bridge: KissBridge) : ViewModel() {
    val settings: StateFlow<BridgeSettings> = bridge.settings
    val runtime: StateFlow<BridgeRuntime> = bridge.runtime

    fun setEnabled(on: Boolean) = bridge.setEnabled(on)

    /** The caller has checked [bridgePortError]. */
    fun savePort(text: String) {
        if (bridgePortError(text) == null) bridge.setPort(text.trim().toInt())
    }
}
