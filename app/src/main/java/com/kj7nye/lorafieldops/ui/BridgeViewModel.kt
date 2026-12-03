package com.kj7nye.lorafieldops.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.kj7nye.lorafieldops.bridge.BridgeRuntime
import com.kj7nye.lorafieldops.bridge.BridgeSettings
import com.kj7nye.lorafieldops.bridge.KissBridge
import com.kj7nye.lorafieldops.bridge.bridgePortError
import kotlinx.coroutines.flow.StateFlow

/** State and actions for [AprsdroidBridgeCard]; a thin view over [KissBridge]. */
class BridgeViewModel(app: Application) : AndroidViewModel(app) {
    private val bridge = KissBridge.get(app)

    val settings: StateFlow<BridgeSettings> = bridge.settingsStore.settings
    val runtime: StateFlow<BridgeRuntime> = bridge.runtime

    fun setEnabled(on: Boolean) = bridge.setEnabled(on)

    /** The caller has checked [bridgePortError]. */
    fun savePort(text: String) {
        if (bridgePortError(text) == null) bridge.setPort(text.trim().toInt())
    }
}
