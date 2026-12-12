package com.rkbuy.engine

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import com.rkbuy.flow.MenuOption
import com.rkbuy.log.AppLog
import com.rkbuy.ui.MainActivity
import com.rkbuy.ussd.DialMethod
import com.rkbuy.ussd.Dialer
import com.rkbuy.ussd.UssdAccessibilityService
import com.rkbuy.ussd.UssdBus
import com.rkbuy.ussd.UssdDriver
import com.rkbuy.ussd.UssdScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Foreground service (`foregroundServiceType="specialUse"`) that hosts the active [RunEngine] run.
 *
 * Responsibilities:
 * - Enforces one run at a time (Section 10).
 * - Keeps the run alive with an ongoing progress notification (`"1 of 2 confirmed"` / `"Dry run"`).
 * - Posts a completion or stopped notification when the run finishes (`POST_NOTIFICATIONS`).
 * - Exposes [snapshot] and [discoveredOffersByFlow] to the Compose UI, plus [stopRun] (`USER_STOPPED`).
 */
class RunService : Service() {

    companion object {
        const val SCREEN_OFF_DELAY_SECONDS = 15

        private const val PROGRESS_CHANNEL_ID = "rkbuy_run_progress"
        private const val RESULT_CHANNEL_ID = "rkbuy_run_result"
        private const val PROGRESS_NOTIFICATION_ID = 704
        private const val RESULT_NOTIFICATION_ID = 705
        private const val MAX_WAKELOCK_PER_PURCHASE_MS = 120_000L

        private const val ACTION_EXECUTE = "com.rkbuy.action.EXECUTE_RUN"
        private const val ACTION_STOP = "com.rkbuy.action.STOP_RUN"

        private val _snapshot = MutableStateFlow(RunSnapshot())
        val snapshot: StateFlow<RunSnapshot> = _snapshot.asStateFlow()

        /** Preserves discovered dynamic offers (e.g. M4M) keyed by `"$networkId/$flowId"`. */
        private val _discoveredOffersByFlow = MutableStateFlow<Map<String, List<MenuOption>>>(emptyMap())
        val discoveredOffersByFlow: StateFlow<Map<String, List<MenuOption>>> = _discoveredOffersByFlow.asStateFlow()

        private val _isScreenOffRun = MutableStateFlow(false)
        val isScreenOffRun: StateFlow<Boolean> = _isScreenOffRun.asStateFlow()

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var activeJob: Job? = null

        @Volatile
        private var pendingJobConfig: PendingRunConfig? = null

        @Volatile
        private var serviceActive = false

        private data class PendingRunConfig(
            val request: RunRequest,
            val sim: SimRef,
            val dialMethod: DialMethod,
            val delaySeconds: Int,
            val isScreenOffTest: Boolean,
        )

        fun flowKey(networkId: String, flowId: String): String = "$networkId/$flowId"

        /** Marks [RunPhase.CONFIRMING] while the owner reviews the real-money confirmation sheet. */
        fun enterConfirming(request: RunRequest) {
            if (activeJob?.isActive == true || _snapshot.value.isRunning) return
            _snapshot.value = RunSnapshot(
                isRunning = false,
                dryRun = false,
                phase = RunPhase.CONFIRMING,
                networkId = request.network.id,
                flowId = request.flow.id,
                flowTitle = request.flow.title,
                bundleLabel = request.effectiveBundleLabel,
                paymentMethod = request.paymentMethod,
                confirmedCount = 0,
                targetCount = request.repeatCount,
                totalPrice = request.computeTotalPrice(),
                statusMessage = "Confirm real purchase to start",
            )
        }

        fun cancelConfirming() {
            if (_snapshot.value.phase == RunPhase.CONFIRMING && !_snapshot.value.isRunning) {
                _snapshot.value = RunSnapshot()
            }
        }

        fun startRun(
            context: Context,
            request: RunRequest,
            sim: SimRef,
            dialMethod: DialMethod = DialMethod.ACTION_CALL,
            delaySeconds: Int = 0,
            isScreenOffTest: Boolean = false,
        ): Boolean {
            if (activeJob?.isActive == true || _snapshot.value.isRunning) {
                AppLog.log("RUN IGNORED: another run is already active (one run at a time)")
                return false
            }
            val appCtx = context.applicationContext
            if (!UssdAccessibilityService.connected.value || UssdAccessibilityService.instance == null) {
                val msg = "Enable 'RK Buy USSD service (Phase 4)' in Accessibility settings first."
                AppLog.log("RUN BLOCKED: $msg")
                _snapshot.value = RunSnapshot(
                    isRunning = false,
                    dryRun = request.dryRun,
                    phase = RunPhase.STOPPED,
                    networkId = request.network.id,
                    flowId = request.flow.id,
                    flowTitle = request.flow.title,
                    statusMessage = msg,
                    stopReason = StopReason.SESSION_DROPPED,
                )
                return false
            }
            if (!Dialer.hasCallPermission(appCtx)) {
                val msg = "CALL_PHONE permission is not granted."
                AppLog.log("RUN BLOCKED: $msg")
                _snapshot.value = RunSnapshot(
                    isRunning = false,
                    dryRun = request.dryRun,
                    phase = RunPhase.STOPPED,
                    networkId = request.network.id,
                    flowId = request.flow.id,
                    flowTitle = request.flow.title,
                    statusMessage = msg,
                    stopReason = StopReason.SESSION_DROPPED,
                )
                return false
            }
            if (Dialer.findSim(appCtx, sim) == null) {
                val msg = "${request.network.displayName} SIM is not available. Re-map it in section 2."
                AppLog.log("RUN BLOCKED: $msg")
                _snapshot.value = RunSnapshot(
                    isRunning = false,
                    dryRun = request.dryRun,
                    phase = RunPhase.STOPPED,
                    networkId = request.network.id,
                    flowId = request.flow.id,
                    flowTitle = request.flow.title,
                    statusMessage = msg,
                    stopReason = StopReason.SESSION_DROPPED,
                )
                return false
            }

            pendingJobConfig = PendingRunConfig(
                request = request,
                sim = sim,
                dialMethod = dialMethod,
                delaySeconds = delaySeconds,
                isScreenOffTest = isScreenOffTest,
            )
            _isScreenOffRun.value = isScreenOffTest
            val intent = Intent(appCtx, RunService::class.java).setAction(ACTION_EXECUTE)
            ContextCompat.startForegroundService(appCtx, intent)
            return true
        }

        fun stopRun(context: Context, reason: String = "Stop tapped by owner") {
            val job = activeJob
            activeJob = null
            pendingJobConfig = null
            _isScreenOffRun.value = false

            if (job?.isActive == true) {
                job.cancel(CancellationException(reason))
            } else {
                val dismissed = UssdAccessibilityService.instance?.dismiss() == true
                AppLog.log("RUN STOPPED BY OWNER: $reason (dismiss()=$dismissed)")
                val cur = _snapshot.value
                if (cur.isRunning || cur.phase == RunPhase.CONFIRMING) {
                    _snapshot.value = cur.copy(
                        isRunning = false,
                        phase = RunPhase.STOPPED,
                        stopReason = StopReason.USER_STOPPED,
                        statusMessage = "Stopped: $reason",
                    )
                }
            }
            if (serviceActive) {
                try {
                    context.applicationContext.stopService(Intent(context.applicationContext, RunService::class.java))
                } catch (_: Exception) {
                }
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var currentForegroundText = "Starting RK Buy run..."

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        serviceActive = true
        ensureChannels()
        startInForeground(
            title = "RK Buy",
            text = currentForegroundText,
        )

        if (intent?.action == ACTION_STOP) {
            stopRun(this, "Stopped from notification")
            finishService()
            return START_NOT_STICKY
        }

        if (intent?.action != ACTION_EXECUTE) {
            if (activeJob?.isActive != true) finishService()
            return START_NOT_STICKY
        }

        if (activeJob?.isActive == true) {
            AppLog.log("RunService: ignored duplicate start while a run is active")
            return START_NOT_STICKY
        }

        val config = pendingJobConfig
        pendingJobConfig = null
        if (config == null) {
            finishService()
            return START_NOT_STICKY
        }

        val catalog = runCatching { Catalog.loadFromAssets(applicationContext) }.getOrNull()
        if (catalog == null) {
            AppLog.log("RunService: could not load catalog.json")
            finishService()
            return START_NOT_STICKY
        }

        val maxDurationMs =
            (config.request.repeatCount.coerceAtLeast(1) + 1L) * MAX_WAKELOCK_PER_PURCHASE_MS
        acquireWakeLock(maxDurationMs)

        activeJob = scope.launch {
            try {
                if (config.delaySeconds > 0) {
                    AppLog.log(
                        "SCREEN-OFF RUN: ${config.delaySeconds} s countdown for " +
                            "${config.request.network.displayName} '${config.request.flow.title}'. Lock screen now."
                    )
                    for (remaining in config.delaySeconds downTo 1) {
                        val msg = "Lock screen now — starting in ${remaining} s..."
                        _snapshot.value = RunSnapshot(
                            isRunning = true,
                            dryRun = config.request.dryRun,
                            phase = RunPhase.DIALING,
                            networkId = config.request.network.id,
                            flowId = config.request.flow.id,
                            flowTitle = config.request.flow.title,
                            bundleLabel = config.request.effectiveBundleLabel,
                            paymentMethod = config.request.paymentMethod,
                            confirmedCount = 0,
                            targetCount = if (config.request.dryRun) 1 else config.request.repeatCount,
                            totalPrice = if (config.request.dryRun) null else config.request.computeTotalPrice(),
                            statusMessage = msg,
                        )
                        updateProgressNotification(_snapshot.value)
                        delay(1_000L)
                    }
                    AppLog.log(
                        "SCREEN-OFF RUN: countdown finished. Screen is " +
                            "${if (AppLog.isScreenOn()) "ON" else "OFF"} (${AppLog.screenState()})."
                    )
                }

                val driver = AndroidUssdDriver(
                    appContext = applicationContext,
                    catalog = catalog,
                    sim = config.sim,
                    method = config.dialMethod,
                    reason = if (config.request.dryRun) {
                        "Phase 4 dry run (${config.request.network.id}/${config.request.flow.id})"
                    } else {
                        "Phase 4 live purchase (${config.request.network.id}/${config.request.flow.id})"
                    },
                )

                val engine = RunEngine(
                    driver = driver,
                    onSnapshot = { snap ->
                        _snapshot.value = snap
                        if (snap.discoveredOffers.isNotEmpty() &&
                            snap.networkId != null &&
                            snap.flowId != null
                        ) {
                            val key = flowKey(snap.networkId, snap.flowId)
                            _discoveredOffersByFlow.value =
                                _discoveredOffersByFlow.value + (key to snap.discoveredOffers)
                        }
                        if (snap.isRunning) {
                            updateProgressNotification(snap)
                        }
                    },
                )

                val finalSnap = engine.run(
                    request = config.request,
                    allowedDialCodes = catalog.allowedDialCodes,
                )
                _snapshot.value = finalSnap
                postTerminalNotification(finalSnap)
            } catch (ce: CancellationException) {
                postTerminalNotification(_snapshot.value)
                throw ce
            } catch (e: Exception) {
                AppLog.log("RunService unexpected error: ${e.javaClass.simpleName}: ${e.message}")
                UssdAccessibilityService.instance?.dismiss()
                val cur = _snapshot.value
                val errSnap = cur.copy(
                    isRunning = false,
                    phase = RunPhase.STOPPED,
                    stopReason = cur.stopReason ?: StopReason.UNKNOWN_SCREEN,
                    statusMessage = "Error: ${e.message ?: e.javaClass.simpleName}",
                )
                _snapshot.value = errSnap
                postTerminalNotification(errSnap)
            } finally {
                _isScreenOffRun.value = false
                activeJob = null
                finishService()
            }
        }

        return START_NOT_STICKY
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RKBuy:runService").apply {
                acquire(timeoutMs)
            }
        } catch (e: Exception) {
            AppLog.log("Could not acquire wake lock: ${e.message}")
        }
    }

    private fun finishService() {
        serviceActive = false
        currentForegroundText = "Starting RK Buy run..."
        try { wakeLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        serviceActive = false
        try { wakeLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun startInForeground(title: String, text: String) {
        currentForegroundText = text
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            PROGRESS_NOTIFICATION_ID,
            buildProgressNotification(title, text),
            type,
        )
    }

    private fun updateProgressNotification(snap: RunSnapshot) {
        val title = if (snap.dryRun) {
            "Dry run · ${snap.flowTitle ?: "RK Buy"}"
        } else {
            "${snap.confirmedCount} of ${snap.targetCount} confirmed · ${snap.flowTitle ?: "RK Buy"}"
        }
        val body = "${snap.phase.plainLabel} — ${snap.statusMessage}"
        currentForegroundText = body
        if (!canPostNotifications()) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(PROGRESS_NOTIFICATION_ID, buildProgressNotification(title, body))
        } catch (_: SecurityException) {
        }
    }

    private fun postTerminalNotification(snap: RunSnapshot) {
        if (!canPostNotifications()) return
        val title = when {
            snap.phase == RunPhase.DONE && snap.dryRun ->
                "Dry run complete · ${snap.flowTitle.orEmpty()}"
            snap.phase == RunPhase.DONE ->
                "Purchase complete: ${snap.confirmedCount} of ${snap.targetCount} confirmed"
            snap.stopReason == StopReason.UNCONFIRMED ->
                "Purchase UNCONFIRMED · Check SMS & balance"
            else ->
                "Run stopped (${snap.stopReason ?: snap.phase}) · ${snap.confirmedCount}/${snap.targetCount} confirmed"
        }
        val body = if (snap.stopReason == StopReason.UNCONFIRMED) {
            UNCONFIRMED_WARNING_MESSAGE
        } else {
            snap.statusMessage
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rkbuy)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(RESULT_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun buildProgressNotification(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, RunService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rkbuy)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(PROGRESS_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    PROGRESS_CHANNEL_ID,
                    "Run progress",
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
        }
        if (nm.getNotificationChannel(RESULT_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    RESULT_CHANNEL_ID,
                    "Run outcomes",
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
        }
    }

    private class AndroidUssdDriver(
        private val appContext: Context,
        private val catalog: Catalog,
        private val sim: SimRef,
        private val method: DialMethod,
        private val reason: String,
    ) : UssdDriver {
        override val screens: Flow<UssdScreen> get() = UssdBus.screens

        override suspend fun dial(dialCode: String): Boolean {
            val simInfo = Dialer.findSim(appContext, sim)
            if (simInfo == null) {
                AppLog.log("DIAL FAILED: mapped SIM (id=${sim.id}) is not available")
                return false
            }
            return Dialer.dial(
                context = appContext,
                code = dialCode,
                sim = simInfo.handle,
                method = method,
                reason = reason,
                catalog = catalog,
            )
        }

        override suspend fun reply(text: String): Boolean {
            val service = UssdAccessibilityService.instance
            if (service == null) {
                AppLog.log("DRIVER reply() failed: UssdAccessibilityService disconnected")
                return false
            }
            return service.reply(text)
        }

        override suspend fun dismiss(): Boolean =
            UssdAccessibilityService.instance?.dismiss() == true

        override suspend fun isDialogOpen(): Boolean =
            UssdAccessibilityService.instance?.isUssdWindowOpen() == true

        override fun log(message: String) {
            AppLog.log(message)
        }
    }
}
