package com.rkbuy.ussd

import android.content.Context
import com.rkbuy.data.Network
import com.rkbuy.data.SimRef
import com.rkbuy.log.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Phase 1 driver targets.
 * Safety: only dials *700# (Telecel) or *170# (MTN), navigates ONE safe top-level menu step by label,
 * logs Screen 2, and cancels — never buys anything and never replies to a PIN prompt.
 */
enum class Phase1Target(
    val network: Network,
    val menuLabel: String,
    val buttonTitle: String,
) {
    TELECEL_BUY_DATA(
        network = Network.TELECEL,
        menuLabel = "Buy Data",
        buttonTitle = "Test Phase 1 (Telecel): Dial *700# -> pick 'Buy Data' -> Cancel",
    ),
    MTN_AIRTIME_BUNDLES(
        network = Network.MTN,
        menuLabel = "Airtime&Bundles",
        buttonTitle = "Test Phase 1 (MTN): Dial *170# -> pick 'Airtime&Bundles' -> Cancel",
    ),
}

data class DriverTestStatus(
    val running: Boolean = false,
    val isScreenOffTest: Boolean = false,
    val activeTarget: Phase1Target? = null,
    val stepText: String = "Idle",
    val lastOutcomeOk: Boolean? = null,
) {
    /** Per Section 15: keep screen awake during normal foreground runs, but not during screen-off tests. */
    val keepScreenAwake: Boolean
        get() = running && !isScreenOffTest
}

/**
 * Phase 1 automated USSD driver test runner:
 * 1. Dials *700# (Telecel) or *170# (MTN) on the owner-mapped SIM.
 * 2. Waits on [UssdBus] for a non-progress USSD menu screen with input field (20 s timeout).
 * 3. Matches the target menu option by label (supporting `1.`, `1)`, `1:`, `1-` prefixes; never hardcoded numbers).
 * 4. Calls [UssdAccessibilityService.reply] with the matched option number.
 * 5. Waits for the next distinct non-progress USSD screen, logs `SCREEN 2 RECEIVED`, pauses 1.2 s so the
 *    owner can see it, then calls [UssdAccessibilityService.dismiss] and verifies dialog closure.
 */
object Phase1DriverTest {

    private const val SCREEN_TIMEOUT_MS = 20_000L
    private const val REPLY_SETTLE_MS = 250L
    private const val SCREEN_2_VIEW_DELAY_MS = 1_200L
    private const val DISMISS_VERIFY_MS = 2_500L

    private val OPTION_LINE_REGEX = Regex("""^\s*(\d+)\s*[.):\-]\s*(.+)$""")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    private val _status = MutableStateFlow(DriverTestStatus())
    val status: StateFlow<DriverTestStatus> = _status.asStateFlow()

    private sealed interface OptionMatch {
        data class Single(val number: String, val label: String) : OptionMatch
        data object None : OptionMatch
        data class Ambiguous(val matches: List<Pair<String, String>>) : OptionMatch
    }

    /** Starts an immediate foreground Phase 1 driver test (keeps screen awake). */
    fun startImmediate(context: Context, target: Phase1Target, sim: SimRef): Boolean {
        return launchTest(
            appContext = context.applicationContext,
            target = target,
            sim = sim,
            method = DialMethod.ACTION_CALL,
            delaySeconds = 0,
            isScreenOffTest = false,
            onNotificationUpdate = null,
            onFinished = null,
        )
    }

    /** Starts a delayed Phase 1 driver test hosted inside [DelayedDialService] for screen-off testing. */
    internal fun startFromDelayedService(
        context: Context,
        target: Phase1Target,
        sim: SimRef,
        method: DialMethod,
        delaySeconds: Int,
        onNotificationUpdate: (String) -> Unit,
        onFinished: () -> Unit,
    ): Boolean {
        return launchTest(
            appContext = context.applicationContext,
            target = target,
            sim = sim,
            method = method,
            delaySeconds = delaySeconds,
            isScreenOffTest = true,
            onNotificationUpdate = onNotificationUpdate,
            onFinished = onFinished,
        )
    }

    /** Immediately aborts any running Phase 1 test and dismisses any open USSD dialog. */
    fun stopNow(context: Context, reason: String = "Stop / Cancel Now tapped by owner") {
        val wasRunning = activeJob?.isActive == true || _status.value.running
        val wasScreenOff = _status.value.isScreenOffTest
        activeJob?.cancel()
        activeJob = null

        val dismissed = UssdAccessibilityService.instance?.dismiss() == true
        AppLog.log("PHASE 1 TEST STOPPED: $reason (dismiss()=$dismissed)")
        _status.value = DriverTestStatus(
            running = false,
            stepText = "Stopped: $reason",
            lastOutcomeOk = false,
        )
        if (wasRunning && wasScreenOff) {
            DelayedDialService.stopIfRunning(context.applicationContext)
        }
    }

    private fun launchTest(
        appContext: Context,
        target: Phase1Target,
        sim: SimRef,
        method: DialMethod,
        delaySeconds: Int,
        isScreenOffTest: Boolean,
        onNotificationUpdate: ((String) -> Unit)?,
        onFinished: (() -> Unit)?,
    ): Boolean {
        if (activeJob?.isActive == true) {
            AppLog.log("PHASE 1 TEST IGNORED: another test is already running")
            return false
        }
        val service = UssdAccessibilityService.instance
        if (service == null || !UssdAccessibilityService.connected.value) {
            val msg = "Accessibility service is not connected. Enable 'RK Buy USSD service (Phase 1)' first."
            AppLog.log("PHASE 1 TEST BLOCKED: $msg")
            _status.value = DriverTestStatus(running = false, stepText = msg, lastOutcomeOk = false)
            onFinished?.invoke()
            return false
        }
        if (!Dialer.hasCallPermission(appContext)) {
            val msg = "CALL_PHONE permission is not granted."
            AppLog.log("PHASE 1 TEST BLOCKED: $msg")
            _status.value = DriverTestStatus(running = false, stepText = msg, lastOutcomeOk = false)
            onFinished?.invoke()
            return false
        }
        if (Dialer.findSim(appContext, sim) == null) {
            val msg = "${target.network.displayName} SIM is not available. Re-map it in section 2."
            AppLog.log("PHASE 1 TEST BLOCKED: $msg")
            _status.value = DriverTestStatus(running = false, stepText = msg, lastOutcomeOk = false)
            onFinished?.invoke()
            return false
        }

        activeJob = scope.launch {
            val inbox = Channel<UssdScreen>(Channel.BUFFERED)
            val busJob = launch(start = CoroutineStart.UNDISPATCHED) {
                UssdBus.screens.collect { inbox.trySend(it) }
            }
            try {
                runFlow(
                    appContext = appContext,
                    target = target,
                    sim = sim,
                    method = method,
                    delaySeconds = delaySeconds,
                    isScreenOffTest = isScreenOffTest,
                    inbox = inbox,
                    onNotificationUpdate = onNotificationUpdate,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppLog.log("PHASE 1 TEST ERROR: ${e.javaClass.simpleName}: ${e.message}")
                UssdAccessibilityService.instance?.dismiss()
                _status.value = DriverTestStatus(
                    running = false,
                    stepText = "Failed: ${e.message ?: e.javaClass.simpleName}",
                    lastOutcomeOk = false,
                )
            } finally {
                busJob.cancel()
                onFinished?.invoke()
            }
        }
        return true
    }

    private suspend fun runFlow(
        appContext: Context,
        target: Phase1Target,
        sim: SimRef,
        method: DialMethod,
        delaySeconds: Int,
        isScreenOffTest: Boolean,
        inbox: Channel<UssdScreen>,
        onNotificationUpdate: ((String) -> Unit)?,
    ) {
        val modeTag = if (isScreenOffTest) "SCREEN-OFF DELAYED" else "FOREGROUND"
        if (delaySeconds > 0) {
            AppLog.log(
                "PHASE 1 TEST ($modeTag): ${delaySeconds} s countdown for ${target.network.displayName} " +
                    "${target.network.testCode} -> '${target.menuLabel}' -> Cancel via ${method.displayName}. " +
                    "Lock the screen now (press the side key)."
            )
            onNotificationUpdate?.invoke(
                "Starting ${target.network.displayName} Phase 1 test in ${delaySeconds} s. Lock the screen now."
            )
            for (remaining in delaySeconds downTo 1) {
                updateRunning(
                    target = target,
                    isScreenOffTest = isScreenOffTest,
                    step = "Lock screen now — dialing ${target.network.testCode} in ${remaining} s...",
                )
                delay(1_000L)
            }
            val screenOnAtDial = AppLog.isScreenOn()
            AppLog.log(
                "PHASE 1 TEST ($modeTag): countdown finished. Screen is " +
                    "${if (screenOnAtDial) "ON (note: screen was not off at dial time)" else "OFF"} " +
                    "(${AppLog.screenState()})."
            )
        } else {
            AppLog.log(
                "PHASE 1 TEST ($modeTag): starting ${target.network.displayName} " +
                    "${target.network.testCode} -> pick '${target.menuLabel}' -> Cancel"
            )
        }

        // Clear any old queued screens right before dialing.
        while (inbox.tryReceive().isSuccess) {}

        val simInfo = Dialer.findSim(appContext, sim)
        if (simInfo == null) {
            fail(target, "${target.network.displayName} SIM no longer available", dismissIfOpen = false)
            return
        }

        updateRunning(target, isScreenOffTest, "Dialing ${target.network.testCode} on ${target.network.displayName} SIM...")
        onNotificationUpdate?.invoke("Dialing ${target.network.testCode} on ${target.network.displayName} SIM...")

        val dialReason = if (isScreenOffTest) {
            "Phase 1 screen-off automated test, ${AppLog.screenState()}"
        } else {
            "Phase 1 automated test"
        }
        if (!Dialer.dial(appContext, target.network, simInfo.handle, method, dialReason)) {
            fail(target, "Dial request failed", dismissIfOpen = false)
            return
        }

        updateRunning(target, isScreenOffTest, "Waiting for Screen 1 (${target.network.displayName} menu)...")
        val screen1 = waitForMenuScreen(inbox, target, isScreenOffTest, previousMessageText = null)
        if (screen1 == null) {
            fail(target, "Timed out (20 s) waiting for ${target.network.displayName} Screen 1", dismissIfOpen = true)
            return
        }
        if (!screen1.hasInputField) {
            AppLog.log(
                "PHASE 1 TEST STOPPED: Screen 1 has no input field (buttons=${screen1.buttons}):\n${screen1.messageText}"
            )
            fail(target, "USSD dialog had no input box (dismissed)", dismissIfOpen = true)
            return
        }

        AppLog.log("PHASE 1 TEST: SCREEN 1 RECEIVED (${target.network.displayName}):\n${screen1.messageText}")

        val option = when (val match = matchOptionByLabel(screen1.messageText, target.menuLabel)) {
            is OptionMatch.None -> {
                AppLog.log("PHASE 1 TEST FAILED: label '${target.menuLabel}' not found in Screen 1 menu")
                fail(target, "Menu option '${target.menuLabel}' not found (cancelled)", dismissIfOpen = true)
                return
            }
            is OptionMatch.Ambiguous -> {
                val list = match.matches.joinToString { "${it.first}: ${it.second}" }
                AppLog.log("PHASE 1 TEST FAILED: label '${target.menuLabel}' is ambiguous ($list)")
                fail(target, "Menu option '${target.menuLabel}' matched multiple lines (cancelled)", dismissIfOpen = true)
                return
            }
            is OptionMatch.Single -> match
        }

        AppLog.log(
            "PHASE 1 TEST: matched label '${target.menuLabel}' -> option '${option.number}' ('${option.label}')"
        )
        updateRunning(target, isScreenOffTest, "Sending option '${option.number}' (${option.label})...")
        onNotificationUpdate?.invoke("Picked '${option.label}' (${option.number}); waiting for Screen 2...")

        delay(REPLY_SETTLE_MS)
        while (inbox.tryReceive().isSuccess) {}

        val service = UssdAccessibilityService.instance
        if (service == null) {
            fail(target, "Accessibility service disconnected before reply()", dismissIfOpen = false)
            return
        }
        val replied = service.reply(option.number)
        if (!replied) {
            fail(target, "reply('${option.number}') failed (cancelled)", dismissIfOpen = true)
            return
        }

        updateRunning(target, isScreenOffTest, "Waiting for Screen 2 after '${option.label}'...")
        val screen2 = waitForMenuScreen(
            inbox = inbox,
            target = target,
            isScreenOffTest = isScreenOffTest,
            previousMessageText = screen1.messageText,
        )
        if (screen2 == null) {
            fail(target, "Timed out (20 s) waiting for Screen 2 (cancelled)", dismissIfOpen = true)
            return
        }

        AppLog.log(
            "SCREEN 2 RECEIVED (${target.network.displayName}, hasInput=${screen2.hasInputField}, " +
                "buttons=${screen2.buttons}, ${screen2.screenState}):\n${screen2.messageText}"
        )
        updateRunning(target, isScreenOffTest, "Screen 2 received — cancelling dialog in 1.2 s...")
        onNotificationUpdate?.invoke("Screen 2 received — cancelling USSD dialog...")

        delay(SCREEN_2_VIEW_DELAY_MS)
        val dismissed = UssdAccessibilityService.instance?.dismiss() == true
        val closed = waitUntilDialogClosed(DISMISS_VERIFY_MS)

        AppLog.log(
            "PHASE 1 TEST PASSED (${target.network.displayName}): dialed ${target.network.testCode}, " +
                "matched '${target.menuLabel}' -> '${option.number}', logged Screen 2, " +
                "dismiss()=$dismissed, dialogClosed=$closed"
        )
        _status.value = DriverTestStatus(
            running = false,
            stepText = "PASSED (${target.network.displayName}): picked '${option.label}' -> Screen 2 logged -> Cancelled",
            lastOutcomeOk = dismissed,
        )
    }

    private suspend fun waitForMenuScreen(
        inbox: Channel<UssdScreen>,
        target: Phase1Target,
        isScreenOffTest: Boolean,
        previousMessageText: String?,
    ): UssdScreen? = withTimeoutOrNull(SCREEN_TIMEOUT_MS) {
        val prevTrimmed = previousMessageText?.trim()
        while (true) {
            val screen = inbox.receive()
            if (screen.isProgress) {
                val firstLine = screen.messageText.lineSequence().firstOrNull().orEmpty()
                AppLog.log("PHASE 1 TEST: loading dialog ('$firstLine'), continuing to wait...")
                updateRunning(target, isScreenOffTest, "USSD code running (${target.network.displayName})...")
                continue
            }
            if (prevTrimmed != null && screen.messageText.trim() == prevTrimmed) {
                // Ignore trailing content update from the previous screen before it closes.
                continue
            }
            return@withTimeoutOrNull screen
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }

    private fun matchOptionByLabel(screenText: String, targetLabel: String): OptionMatch {
        val options = screenText.lineSequence()
            .mapNotNull { rawLine ->
                val m = OPTION_LINE_REGEX.matchEntire(rawLine.trim()) ?: return@mapNotNull null
                m.groupValues[1] to m.groupValues[2].trim()
            }
            .toList()

        val matches = options.filter { (_, label) -> label.contains(targetLabel, ignoreCase = true) }
        return when (matches.size) {
            0 -> OptionMatch.None
            1 -> OptionMatch.Single(matches[0].first, matches[0].second)
            else -> OptionMatch.Ambiguous(matches)
        }
    }

    private suspend fun waitUntilDialogClosed(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (UssdAccessibilityService.instance?.isUssdWindowOpen() != true) {
                return true
            }
            delay(150L)
        }
        return UssdAccessibilityService.instance?.isUssdWindowOpen() != true
    }

    private fun updateRunning(target: Phase1Target, isScreenOffTest: Boolean, step: String) {
        _status.value = DriverTestStatus(
            running = true,
            isScreenOffTest = isScreenOffTest,
            activeTarget = target,
            stepText = step,
            lastOutcomeOk = null,
        )
    }

    private fun fail(target: Phase1Target, summary: String, dismissIfOpen: Boolean) {
        val dismissed = if (dismissIfOpen) UssdAccessibilityService.instance?.dismiss() == true else false
        AppLog.log("PHASE 1 TEST FAILED (${target.network.displayName}): $summary (dismiss()=$dismissed)")
        _status.value = DriverTestStatus(
            running = false,
            stepText = "FAILED (${target.network.displayName}): $summary",
            lastOutcomeOk = false,
        )
    }
}
