package io.github.jeepnjonny.lorafieldops.logger

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.jeepnjonny.lorafieldops.AndroidPlatform
import io.github.jeepnjonny.lorafieldops.MainActivity
import io.github.jeepnjonny.lorafieldops.R
import io.github.jeepnjonny.lorafieldops.bridge.BridgeRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val CHANNEL_ID = "coverage_logger"
private const val NOTIFICATION_ID = 0x4C47   // "LG"
private const val TAG = "LoggerService"

/** Features that keep the tracker link (and so this service) running in the background. */
enum class KeepAliveUser { LOGGER, BRIDGE }

/**
 * Foreground service (type connectedDevice) that keeps the app process alive while a
 * Bluetooth link feature is on and a tracker is connected: the coverage logger, the
 * APRSdroid bridge, or both. Logging and the APRSdroid link then keep working with the
 * screen off during a drive. The work itself lives in [CoverageLogger] and the bridge;
 * this only holds the process and shows what they are doing, e.g.
 * "Logging K7ABC-9: N sent, M heard, Q queued · APRSdroid connected".
 */
class LoggerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        createChannel()
        val platform = AndroidPlatform.get(this)
        val logger = platform.coverageLogger
        val bridge = platform.kissBridge
        if (!goForeground(text(logger.isEnabled, logger.runtime.value, 0, bridge.isEnabled, bridge.runtime.value))) return
        scope.launch {
            combine(
                logger.settingsStore.settings, logger.runtime, logger.queuedCount,
                bridge.settings, bridge.runtime,
            ) { ls, rt, q, bs, br -> text(ls.enabled, rt, q, bs.enabled, br) }
                .distinctUntilChanged()
                .collect { t ->
                    if (!wanted) { stopSelf(); return@collect }
                    getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(t))
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!wanted) stopSelf()
        // Not sticky: after the process dies there is no BLE link to log from.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    private fun goForeground(text: String): Boolean = try {
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, build(text),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
        )
        true
    } catch (e: Exception) {
        // E.g. Android 14 refusing connectedDevice without a Bluetooth permission.
        stopSelf()
        false
    }

    private fun text(loggerOn: Boolean, rt: LoggerRuntime, queued: Int, bridgeOn: Boolean, br: BridgeRuntime): String {
        val parts = mutableListOf<String>()
        if (loggerOn) parts += when {
            rt.logging -> "Logging ${rt.device}: ${rt.sent} sent, ${rt.heard} heard, $queued queued"
            rt.reconnecting -> "Logger: $queued queued"
            else -> "Coverage logger: $queued queued"
        }
        if (bridgeOn) parts += when {
            br.clients > 0 -> "APRSdroid connected"
            br.listening -> "Waiting for APRSdroid"
            else -> "APRSdroid link off"
        }
        val reconnecting = rt.reconnecting || br.reconnecting
        return (if (reconnecting) "Reconnecting to tracker… " else "") + parts.joinToString(" · ")
    }

    private fun build(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_logger)
            .setContentTitle("Tracker link")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Tracker link", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while the coverage logger or the APRSdroid link uses a connected tracker"
            }
        )
    }

    companion object {
        @Volatile var running: Boolean = false
            private set

        private val wantedBy = mutableSetOf<KeepAliveUser>()
        /** We asked the service to stop and it may not have finished ([running] still true). */
        private var stopRequested = false

        /** True while the coverage logger or the APRSdroid bridge needs the process kept alive. */
        val wanted: Boolean get() = synchronized(wantedBy) { wantedBy.isNotEmpty() }

        /**
         * Records whether [user] needs the service, then starts or stops it to match. The
         * service stays up while either user wants it: Android 12+ won't let it start
         * again from the background.
         */
        fun setWanted(context: Context, user: KeepAliveUser, on: Boolean): Unit = synchronized(wantedBy) {
            if (on) wantedBy += user else wantedBy -= user
            val app = context.applicationContext
            if (wantedBy.isNotEmpty()) {
                if (!running || stopRequested) {
                    stopRequested = false
                    try {
                        ContextCompat.startForegroundService(app, Intent(app, LoggerService::class.java))
                    } catch (e: Exception) {
                        // Android 12+ refuses to start a foreground service from the background.
                        // Everything still runs while the app is alive; the next foreground start retries.
                        Log.w(TAG, "couldn't start link service: ${e.javaClass.simpleName}")
                    }
                }
            } else if (running && !stopRequested) {
                stopRequested = true
                app.stopService(Intent(app, LoggerService::class.java))
            }
        }
    }
}
