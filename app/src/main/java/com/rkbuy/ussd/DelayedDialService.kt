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
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.rkbuy.R
import com.rkbuy.data.SimRef
import com.rkbuy.log.AppLog
import com.rkbuy.ui.MainActivity

/**
 * Hosts the optional 15 s delayed screen-off Phase 1 driver test inside a short `specialUse`
 * foreground service with a partial wake lock (no FLAG_KEEP_SCREEN_ON) so the owner can lock
 * the screen first and test whether dialing, reading, replying, and dismissing work while locked.
 */
class DelayedDialService : Service() {

    companion object {
        const val DELAY_SECONDS = 15
        private const val MAX_WAKELOCK_MS = 90_000L
        private const val CHANNEL_ID = "phase1_driver_test"
        private const val NOTIFICATION_ID = 701

        private const val ACTION_START = "com.rkbuy.action.DELAYED_PHASE1_TEST"
        private const val ACTION_CANCEL = "com.rkbuy.action.CANCEL_DELAYED_PHASE1_TEST"
        private const val EXTRA_TARGET = "target"
        private const val EXTRA_SIM_ID = "sim_id"
        private const val EXTRA_SIM_COMPONENT = "sim_component"
        private const val EXTRA_METHOD = "method"

        @Volatile
        private var serviceRunning = false

        fun startPhase1ScreenOffTest(
            context: Context,
            target: Phase1Target,
            sim: SimRef,
            method: DialMethod,
        ) {
            val intent = Intent(context, DelayedDialService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TARGET, target.name)
                putExtra(EXTRA_SIM_ID, sim.id)
                putExtra(EXTRA_SIM_COMPONENT, sim.component)
                putExtra(EXTRA_METHOD, method.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopIfRunning(context: Context) {
            if (!serviceRunning) return
            try {
                context.stopService(Intent(context, DelayedDialService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var busy = false
    private var currentNotificationText = "Preparing 15 s delayed screen-off Phase 1 test"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        serviceRunning = true
        startInForeground(currentNotificationText)

        if (intent?.action == ACTION_CANCEL) {
            Phase1DriverTest.stopNow(this, "Cancelled from notification")
            finish()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) {
            if (!busy) finish()
            return START_NOT_STICKY
        }
        if (busy) {
            AppLog.log("Delayed Phase 1 test ignored: a test is already running")
            return START_NOT_STICKY
        }

        val target = runCatching {
            Phase1Target.valueOf(intent.getStringExtra(EXTRA_TARGET)!!)
        }.getOrNull()
        val simId = intent.getStringExtra(EXTRA_SIM_ID)
        val simComponent = intent.getStringExtra(EXTRA_SIM_COMPONENT)
        val method = runCatching {
            DialMethod.valueOf(intent.getStringExtra(EXTRA_METHOD)!!)
        }.getOrDefault(DialMethod.ACTION_CALL)

        if (target == null || simId == null || simComponent == null) {
            AppLog.log("Delayed Phase 1 test: missing parameters, nothing started")
            finish()
            return START_NOT_STICKY
        }

        busy = true
        acquireWakeLock()

        val started = Phase1DriverTest.startFromDelayedService(
            context = this,
            target = target,
            sim = SimRef(simId, simComponent),
            method = method,
            delaySeconds = DELAY_SECONDS,
            onNotificationUpdate = { text -> updateNotification(text) },
            onFinished = { finish() },
        )
        if (!started) {
            finish()
        }
        return START_NOT_STICKY
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RKBuy:phase1DelayedTest").apply {
                acquire(MAX_WAKELOCK_MS)
            }
        } catch (e: Exception) {
            AppLog.log("Could not take wake lock: ${e.message}")
        }
    }

    private fun finish() {
        busy = false
        serviceRunning = false
        currentNotificationText = "Preparing 15 s delayed screen-off Phase 1 test"
        try { wakeLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        serviceRunning = false
        busy = false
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
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancel = PendingIntent.getService(
            this,
            1,
            Intent(this, DelayedDialService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rkbuy)
            .setContentTitle("RK Buy Phase 1 screen-off test")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Stop / Cancel", cancel)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Phase 1 driver tests", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }
}
