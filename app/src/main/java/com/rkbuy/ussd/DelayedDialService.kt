package com.rkbuy.ussd

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.rkbuy.R
import com.rkbuy.data.Network
import com.rkbuy.data.SimRef
import com.rkbuy.log.AppLog
import com.rkbuy.ui.MainActivity

/**
 * Phase 0 screen-off test. A short foreground service (type specialUse) that waits [DELAY_SECONDS],
 * dials the network's test code once on the chosen SIM, keeps running for [WATCH_SECONDS] so the log
 * keeps going while the screen is off, then stops itself. It never retries.
 */
class DelayedDialService : Service() {

    companion object {
        const val DELAY_SECONDS = 15
        private const val WATCH_SECONDS = 45
        private const val CHANNEL_ID = "phase0_test"
        private const val NOTIFICATION_ID = 700

        private const val ACTION_START = "com.rkbuy.action.DELAYED_DIAL"
        private const val ACTION_CANCEL = "com.rkbuy.action.CANCEL_DELAYED_DIAL"
        private const val EXTRA_NETWORK = "network"
        private const val EXTRA_SIM_ID = "sim_id"
        private const val EXTRA_SIM_COMPONENT = "sim_component"
        private const val EXTRA_METHOD = "method"

        fun start(context: Context, network: Network, sim: SimRef, method: DialMethod) {
            val intent = Intent(context, DelayedDialService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_NETWORK, network.name)
                putExtra(EXTRA_SIM_ID, sim.id)
                putExtra(EXTRA_SIM_COMPONENT, sim.component)
                putExtra(EXTRA_METHOD, method.name)
            }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var busy = false
    private var currentNotificationText = "Preparing delayed dial test"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always enter the foreground first (required after startForegroundService).
        startInForeground(currentNotificationText)

        if (intent?.action == ACTION_CANCEL) {
            AppLog.log("Delayed dial CANCELLED by owner (notification button)")
            finish()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) {
            if (!busy) finish()
            return START_NOT_STICKY
        }
        if (busy) {
            AppLog.log("Delayed dial ignored: a delayed test is already running (one at a time)")
            return START_NOT_STICKY
        }

        val network = runCatching { Network.valueOf(intent.getStringExtra(EXTRA_NETWORK)!!) }.getOrNull()
        val simId = intent.getStringExtra(EXTRA_SIM_ID)
        val simComponent = intent.getStringExtra(EXTRA_SIM_COMPONENT)
        val method = runCatching { DialMethod.valueOf(intent.getStringExtra(EXTRA_METHOD)!!) }
            .getOrDefault(DialMethod.ACTION_CALL)
        if (network == null || simId == null || simComponent == null) {
            AppLog.log("Delayed dial: missing data, nothing dialed")
            finish()
            return START_NOT_STICKY
        }
        busy = true
        acquireWakeLock()

        val sim = SimRef(simId, simComponent)
        AppLog.log(
            "SCREEN-OFF TEST: countdown $DELAY_SECONDS s for ${network.displayName} ${network.testCode} " +
                "via ${method.displayName}. Lock the screen now (press the side key)."
        )
        updateNotification("Dialing ${network.testCode} on ${network.displayName} SIM in $DELAY_SECONDS s. Lock the screen now.")

        handler.postDelayed({ doDial(network, sim, method) }, DELAY_SECONDS * 1000L)
        return START_NOT_STICKY
    }

    private fun doDial(network: Network, sim: SimRef, method: DialMethod) {
        val screenOn = AppLog.isScreenOn()
        AppLog.log(
            "SCREEN-OFF TEST: countdown finished. Screen is ${if (screenOn) "ON" else "OFF"} at dial time " +
                "(${AppLog.screenState()}). Dialing ${network.testCode} once."
        )
        val simInfo = Dialer.findSim(this, sim)
        if (simInfo == null) {
            AppLog.log("SCREEN-OFF TEST: the ${network.displayName} SIM is not available any more. Nothing dialed.")
        } else {
            val reason = "delayed screen-off test, screen ${if (screenOn) "ON" else "OFF"} at dial time"
            Dialer.dial(this, network, simInfo.handle, method, reason)
        }
        updateNotification("Dialed ${network.testCode}. Logging for $WATCH_SECONDS s. Cancel the USSD dialog by hand.")
        handler.postDelayed({
            AppLog.log("SCREEN-OFF TEST: watch window over (+$WATCH_SECONDS s after dial). Test service stopping.")
            finish()
        }, WATCH_SECONDS * 1000L)
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RKBuy:phase0DelayedDial").apply {
                acquire((DELAY_SECONDS + WATCH_SECONDS + 15) * 1000L)
            }
        } catch (e: Exception) {
            AppLog.log("Could not take wake lock: ${e.message}")
        }
    }

    private fun finish() {
        handler.removeCallbacksAndMessages(null)
        busy = false
        currentNotificationText = "Preparing delayed dial test"
        try { wakeLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { wakeLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun startInForeground(text: String) {
        ensureChannel()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(text), type)
    }

    private fun updateNotification(text: String) {
        currentNotificationText = text
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try { nm.notify(NOTIFICATION_ID, buildNotification(text)) } catch (_: SecurityException) {}
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, DelayedDialService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rkbuy)
            .setContentTitle("RK Buy screen-off test")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Cancel", cancel)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Phase 0 tests", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }
}
