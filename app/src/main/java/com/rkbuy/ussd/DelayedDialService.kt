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
import com.rkbuy.flow.Catalog
import com.rkbuy.log.AppLog
import com.rkbuy.ui.MainActivity

/**
 * Hosts an optional 15 s delayed screen-off Phase 3 catalog dry run inside a short `specialUse`
 * foreground service with a partial wake lock (without FLAG_KEEP_SCREEN_ON).
 */
class DelayedDialService : Service() {

    companion object {
        const val DELAY_SECONDS = 15
        private const val MAX_WAKELOCK_MS = 120_000L
        private const val CHANNEL_ID = "phase3_dry_run"
        private const val NOTIFICATION_ID = 703

        private const val ACTION_START = "com.rkbuy.action.DELAYED_PHASE3_DRY_RUN"
        private const val ACTION_CANCEL = "com.rkbuy.action.CANCEL_DELAYED_PHASE3_DRY_RUN"
        private const val EXTRA_NETWORK_ID = "network_id"
        private const val EXTRA_FLOW_ID = "flow_id"
        private const val EXTRA_BUNDLE_INDEX = "bundle_index"
        private const val EXTRA_AMOUNT = "amount"
        private const val EXTRA_SIM_ID = "sim_id"
        private const val EXTRA_SIM_COMPONENT = "sim_component"
        private const val EXTRA_METHOD = "method"

        @Volatile
        private var serviceRunning = false

        fun startDelayedDryRun(
            context: Context,
            networkId: String,
            flowId: String,
            bundleIndex: Int,
            amountInput: String?,
            sim: SimRef,
            method: DialMethod,
        ) {
            val intent = Intent(context, DelayedDialService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_NETWORK_ID, networkId)
                putExtra(EXTRA_FLOW_ID, flowId)
                putExtra(EXTRA_BUNDLE_INDEX, bundleIndex)
                if (amountInput != null) putExtra(EXTRA_AMOUNT, amountInput)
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
    private var currentNotificationText = "Preparing 15 s delayed dry run"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        serviceRunning = true
        startInForeground(currentNotificationText)

        if (intent?.action == ACTION_CANCEL) {
            DryRunController.stopNow(this, "Cancelled from notification")
            finish()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) {
            if (!busy) finish()
            return START_NOT_STICKY
        }
        if (busy) {
            AppLog.log("Delayed dry run ignored: a dry run is already active")
            return START_NOT_STICKY
        }

        val networkId = intent.getStringExtra(EXTRA_NETWORK_ID)
        val flowId = intent.getStringExtra(EXTRA_FLOW_ID)
        val bundleIndex = intent.getIntExtra(EXTRA_BUNDLE_INDEX, -1)
        val amount = intent.getStringExtra(EXTRA_AMOUNT)
        val simId = intent.getStringExtra(EXTRA_SIM_ID)
        val simComponent = intent.getStringExtra(EXTRA_SIM_COMPONENT)
        val method = runCatching {
            DialMethod.valueOf(intent.getStringExtra(EXTRA_METHOD)!!)
        }.getOrDefault(DialMethod.ACTION_CALL)

        val catalog = runCatching { Catalog.loadFromAssets(this) }.getOrNull()
        val found = if (catalog != null && networkId != null && flowId != null) {
            catalog.findFlow(networkId, flowId)
        } else {
            null
        }

        if (catalog == null || found == null || simId == null || simComponent == null) {
            AppLog.log("Delayed dry run: invalid catalog flow or SIM parameters, nothing started")
            finish()
            return START_NOT_STICKY
        }

        val (network, flow) = found
        val selectedBundle = flow.bundles.getOrNull(bundleIndex)
        busy = true
        acquireWakeLock()

        val started = DryRunController.startFromDelayedService(
            context = this,
            catalog = catalog,
            network = network,
            flow = flow,
            sim = SimRef(simId, simComponent),
            selectedBundle = selectedBundle,
            amountInput = amount,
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
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RKBuy:phase3DelayedDryRun").apply {
                acquire(MAX_WAKELOCK_MS)
            }
        } catch (e: Exception) {
            AppLog.log("Could not take wake lock: ${e.message}")
        }
    }

    private fun finish() {
        busy = false
        serviceRunning = false
        currentNotificationText = "Preparing 15 s delayed dry run"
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
            .setContentTitle("RK Buy Dry Run · No payment will be made")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Stop / Cancel", cancel)
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Dry run tests", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }
}
