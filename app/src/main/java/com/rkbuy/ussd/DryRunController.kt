package com.rkbuy.ussd

import android.content.Context
import com.rkbuy.data.SimRef
import com.rkbuy.flow.BundleOption
import com.rkbuy.flow.Catalog
import com.rkbuy.flow.DryRunOutcome
import com.rkbuy.flow.DryRunRunner
import com.rkbuy.flow.DryRunStopReason
import com.rkbuy.flow.FlowDefinition
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.flow.UssdDriver
import com.rkbuy.log.AppLog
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

data class DryRunStatus(
    val running: Boolean = false,
    val isScreenOffTest: Boolean = false,
    val activeNetworkId: String? = null,
    val activeFlowTitle: String? = null,
    val stepText: String = "Idle",
    val lastOutcome: DryRunOutcome? = null,
) {
    /** Per Section 15: keep screen awake during active foreground dry runs, clear for screen-off tests. */
    val keepScreenAwake: Boolean
        get() = running && !isScreenOffTest
}

/**
 * Connects [DryRunRunner] to Android's [Dialer], [UssdBus], and [UssdAccessibilityService].
 * Enforces one run at a time and provides immediate cancellation (`Stop / Cancel Now`).
 */
object DryRunController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    private val _status = MutableStateFlow(DryRunStatus())
    val status: StateFlow<DryRunStatus> = _status.asStateFlow()

    fun startImmediate(
        context: Context,
        catalog: Catalog,
        network: NetworkCatalog,
        flow: FlowDefinition,
        sim: SimRef,
        selectedBundle: BundleOption?,
        amountInput: String?,
    ): Boolean = launchDryRun(
        appContext = context.applicationContext,
        catalog = catalog,
        network = network,
        flow = flow,
        sim = sim,
        selectedBundle = selectedBundle,
        amountInput = amountInput,
        method = DialMethod.ACTION_CALL,
        delaySeconds = 0,
        isScreenOffTest = false,
        onNotificationUpdate = null,
        onFinished = null,
    )

    internal fun startFromDelayedService(
        context: Context,
        catalog: Catalog,
        network: NetworkCatalog,
        flow: FlowDefinition,
        sim: SimRef,
        selectedBundle: BundleOption?,
        amountInput: String?,
        method: DialMethod,
        delaySeconds: Int,
        onNotificationUpdate: (String) -> Unit,
        onFinished: () -> Unit,
    ): Boolean = launchDryRun(
        appContext = context.applicationContext,
        catalog = catalog,
        network = network,
        flow = flow,
        sim = sim,
        selectedBundle = selectedBundle,
        amountInput = amountInput,
        method = method,
        delaySeconds = delaySeconds,
        isScreenOffTest = true,
        onNotificationUpdate = onNotificationUpdate,
        onFinished = onFinished,
    )

    fun stopNow(context: Context, reason: String = "Stop / Cancel Now tapped by owner") {
        val wasRunning = activeJob?.isActive == true || _status.value.running
        val wasScreenOff = _status.value.isScreenOffTest
        activeJob?.cancel()
        activeJob = null

        val dismissed = UssdAccessibilityService.instance?.dismiss() == true
        AppLog.log("DRY RUN STOPPED BY OWNER: $reason (dismiss()=$dismissed)")
        _status.value = DryRunStatus(
            running = false,
            stepText = "Stopped: $reason",
            lastOutcome = DryRunOutcome.Stopped(DryRunStopReason.USER_STOPPED, reason),
        )
        if (wasRunning && wasScreenOff) {
            DelayedDialService.stopIfRunning(context.applicationContext)
        }
    }

    private fun launchDryRun(
        appContext: Context,
        catalog: Catalog,
        network: NetworkCatalog,
        flow: FlowDefinition,
        sim: SimRef,
        selectedBundle: BundleOption?,
        amountInput: String?,
        method: DialMethod,
        delaySeconds: Int,
        isScreenOffTest: Boolean,
        onNotificationUpdate: ((String) -> Unit)?,
        onFinished: (() -> Unit)?,
    ): Boolean {
        if (activeJob?.isActive == true) {
            AppLog.log("DRY RUN IGNORED: another dry run is already active (one run at a time)")
            return false
        }
        val service = UssdAccessibilityService.instance
        if (service == null || !UssdAccessibilityService.connected.value) {
            val msg = "Accessibility service is not connected. Enable 'RK Buy USSD service (Phase 3)' first."
            AppLog.log("DRY RUN BLOCKED: $msg")
            _status.value = DryRunStatus(
                running = false,
                stepText = msg,
                lastOutcome = DryRunOutcome.Stopped(DryRunStopReason.DIAL_FAILED, msg),
            )
            onFinished?.invoke()
            return false
        }
        if (!Dialer.hasCallPermission(appContext)) {
            val msg = "CALL_PHONE permission is not granted."
            AppLog.log("DRY RUN BLOCKED: $msg")
            _status.value = DryRunStatus(
                running = false,
                stepText = msg,
                lastOutcome = DryRunOutcome.Stopped(DryRunStopReason.DIAL_FAILED, msg),
            )
            onFinished?.invoke()
            return false
        }
        if (Dialer.findSim(appContext, sim) == null) {
            val msg = "${network.displayName} SIM is not available. Re-map it in section 2."
            AppLog.log("DRY RUN BLOCKED: $msg")
            _status.value = DryRunStatus(
                running = false,
                stepText = msg,
                lastOutcome = DryRunOutcome.Stopped(DryRunStopReason.DIAL_FAILED, msg),
            )
            onFinished?.invoke()
            return false
        }

        // Pre-check amount range before starting any countdown.
        if (flow.amountInput != null && flow.amountInput.validate(amountInput) == null) {
            val msg = "Enter an amount between ${flow.amountInput.minDisplay} and ${flow.amountInput.maxDisplay}"
            AppLog.log("DRY RUN BLOCKED (${flow.id}): $msg")
            _status.value = DryRunStatus(
                running = false,
                stepText = msg,
                lastOutcome = DryRunOutcome.Stopped(DryRunStopReason.INVALID_AMOUNT, msg),
            )
            onFinished?.invoke()
            return false
        }

        activeJob = scope.launch {
            try {
                if (delaySeconds > 0) {
                    AppLog.log(
                        "DRY RUN (SCREEN-OFF DELAYED): ${delaySeconds} s countdown for " +
                            "${network.displayName} '${flow.title}' (${flow.dial}) via ${method.displayName}. " +
                            "Lock the screen now."
                    )
                    onNotificationUpdate?.invoke(
                        "Starting ${network.displayName} '${flow.title}' dry run in ${delaySeconds} s. Lock screen now."
                    )
                    for (remaining in delaySeconds downTo 1) {
                        _status.value = DryRunStatus(
                            running = true,
                            isScreenOffTest = isScreenOffTest,
                            activeNetworkId = network.id,
                            activeFlowTitle = flow.title,
                            stepText = "Lock screen now — dialing ${flow.dial} in ${remaining} s...",
                        )
                        delay(1_000L)
                    }
                    val screenOnAtDial = AppLog.isScreenOn()
                    AppLog.log(
                        "DRY RUN (SCREEN-OFF DELAYED): countdown finished. Screen is " +
                            "${if (screenOnAtDial) "ON" else "OFF"} (${AppLog.screenState()})."
                    )
                }

                val driver = AndroidUssdDriver(
                    appContext = appContext,
                    catalog = catalog,
                    sim = sim,
                    method = method,
                    reason = if (isScreenOffTest) {
                        "Phase 3 screen-off dry run (${network.id}/${flow.id}), ${AppLog.screenState()}"
                    } else {
                        "Phase 3 dry run (${network.id}/${flow.id})"
                    },
                )
                val runner = DryRunRunner(driver)
                val outcome = runner.run(
                    flow = flow,
                    patterns = network.patterns,
                    allowedDialCodes = catalog.allowedDialCodes,
                    selectedBundle = selectedBundle,
                    amountInput = amountInput,
                    onProgress = { progressText ->
                        _status.value = DryRunStatus(
                            running = true,
                            isScreenOffTest = isScreenOffTest,
                            activeNetworkId = network.id,
                            activeFlowTitle = flow.title,
                            stepText = "${network.displayName} · ${flow.title}: $progressText",
                        )
                        onNotificationUpdate?.invoke(progressText)
                    },
                )

                val summary = when (outcome) {
                    is DryRunOutcome.ReachedPaymentAndCancelled ->
                        "DRY RUN PASSED (${network.displayName} · ${flow.title}): reached payment screen & cancelled"
                    is DryRunOutcome.Stopped ->
                        "DRY RUN STOPPED (${network.displayName} · ${flow.title}): ${outcome.reason} — ${outcome.detail}"
                }
                _status.value = DryRunStatus(
                    running = false,
                    stepText = summary,
                    lastOutcome = outcome,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppLog.log("DRY RUN ERROR: ${e.javaClass.simpleName}: ${e.message}")
                UssdAccessibilityService.instance?.dismiss()
                val msg = "Error: ${e.message ?: e.javaClass.simpleName}"
                _status.value = DryRunStatus(
                    running = false,
                    stepText = msg,
                    lastOutcome = DryRunOutcome.Stopped(DryRunStopReason.UNEXPECTED_SCREEN, msg),
                )
            } finally {
                onFinished?.invoke()
            }
        }
        return true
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
                AppLog.log("DIAL FAILED: mapped SIM (id=${sim.id}) is no longer available")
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

        override suspend fun dismiss(): Boolean {
            val service = UssdAccessibilityService.instance ?: return false
            return service.dismiss()
        }

        override suspend fun isDialogOpen(): Boolean =
            UssdAccessibilityService.instance?.isUssdWindowOpen() == true

        override fun log(message: String) {
            AppLog.log(message)
        }
    }
}
