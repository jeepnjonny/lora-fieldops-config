package com.kj7nye.lorafieldops.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kj7nye.lorafieldops.bridge.BridgeRuntime
import com.kj7nye.lorafieldops.bridge.BridgeSettings
import com.kj7nye.lorafieldops.bridge.bridgePortError

/**
 * Settings and status for sharing the tracker's Bluetooth KISS link with APRSdroid over
 * a local TCP port, so APRSdroid can message while this app holds the tracker's only
 * Bluetooth connection.
 */
@Composable
fun AprsdroidBridgeCard(vm: BridgeViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val runtime by vm.runtime.collectAsStateWithLifecycle()

    var portText by remember(settings.port) { mutableStateOf(settings.port.toString()) }
    var showSetup by remember { mutableStateOf(false) }

    var notificationsDenied by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsDenied = !granted
    }
    LaunchedEffect(settings.enabled) {
        if (settings.enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Share with APRSdroid", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(
                "The tracker allows one Bluetooth phone at a time. This lets APRSdroid use the tracker " +
                    "through this app's connection, so you can send and receive messages while the " +
                    "logger runs. APRSdroid connects to this phone (127.0.0.1) instead of to the tracker.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SwitchRow("Let APRSdroid use this tracker", settings.enabled, vm::setEnabled)

            InfoRow("Link", bridgeStateText(settings, runtime))
            if (settings.enabled && runtime.trackerLinked) {
                InfoRow("Packets", "${runtime.fromTracker} to APRSdroid, ${runtime.toTracker} from APRSdroid")
            }
            if (settings.enabled) runtime.error?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            if (notificationsDenied) {
                Text(
                    "Notifications are off, so the link notification won't show. The link still works.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            val portError = bridgePortError(portText)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                    label = { Text("Port") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    isError = portError != null,
                    supportingText = { Text(portError ?: "APRSdroid connects to 127.0.0.1 on this port") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { vm.savePort(portText) },
                    enabled = portError == null && portText.trim() != settings.port.toString(),
                ) { Text("Save") }
            }

            TextButton(onClick = { showSetup = !showSetup }) {
                Text(if (showSetup) "Hide APRSdroid setup" else "How to set up APRSdroid")
            }
            if (showSetup) {
                val steps = listOf(
                    "In APRSdroid's preferences, set the connection protocol to TNC (KISS) and the " +
                        "connection type to TCP/IP.",
                    "Set the TNC server to 127.0.0.1 and port ${settings.port}.",
                    "Use the tracker's callsign as APRSdroid's callsign, so replies and acks reach you.",
                    "Turn off APRSdroid's own position reports: the tracker already beacons, and anything " +
                        "APRSdroid sends is transmitted by the tracker.",
                    "Start APRSdroid after this app is connected to the tracker. If the link drops, " +
                        "this app reconnects to the tracker and APRSdroid stays connected meanwhile.",
                )
                steps.forEachIndexed { i, step ->
                    Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                "Only apps on this phone can reach the port, but any of them can send through the " +
                    "tracker while this is on. Works on Bluetooth connections only.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun bridgeStateText(s: BridgeSettings, rt: BridgeRuntime): String = when {
    !s.enabled -> "Off"
    rt.reconnecting -> "Reconnecting to the tracker…"
    !rt.listening -> "Waiting for a Bluetooth tracker connection"
    rt.clients == 1 -> "APRSdroid connected"
    rt.clients > 1 -> "${rt.clients} apps connected"
    else -> "Waiting for APRSdroid on 127.0.0.1:${rt.port}"
}
