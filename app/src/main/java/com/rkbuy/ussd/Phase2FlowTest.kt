package com.rkbuy.ussd

import android.content.Context
import com.rkbuy.data.Network
import com.rkbuy.data.SimRef
import com.rkbuy.flow.FailureReason
import com.rkbuy.flow.MatchResult
import com.rkbuy.flow.Matcher
import com.rkbuy.flow.ParsedScreen
import com.rkbuy.flow.ScreenParser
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

internal data class Phase2Step(
    val target: String,
    val exclude: List<String> = emptyList(),
)

/**
 * Zero-cost, cancel-only on-phone verification scenarios for Phase 2 (`ScreenParser` + `Matcher`).
 * Safety: only dials *700# or *170#, never selects a bundle or payment, and always cancels.
 */
enum class Phase2Scenario(
    val network: Network,
    val buttonTitle: String,
    internal val steps: List<Phase2Step>,
    internal val expectMenuChangedDrill: Boolean = false,
) {
    TELECEL_NIGHT_KING(
        network = Network.TELECEL,
        buttonTitle = "Test Phase 2 (Telecel 2-step): *700# -> 'Buy Data' -> 'Night King' -> Cancel",
        steps = listOf(
            Phase2Step(target = "Buy Data"),
            Phase2Step(target = "Night King"),
        ),
    ),
    MTN_INTERNET_BUNDLES(
        network = Network.MTN,
        buttonTitle = "Test Phase 2 (MTN 2-step): *170# -> 'Airtime&Bundles' -> 'Internet Bundles' -> Cancel",
        steps = listOf(
            Phase2Step(target = "Airtime&Bundles"),
            Phase2Step(
                target = "Internet Bundles",
                exclude = listOf("Airtime", "Fixed Broadband", "Schedule Airtime"),
            ),
        ),
    ),
    SAFETY_DRILL_MISSING_LABEL(
        network = Network.TELECEL,
        buttonTitle = "Test Phase 2 Safety Drill (Missing Label -> MENU_CHANGED -> Cancel)",
        steps = listOf(
            Phase2Step(target = "NonExistentBundleXYZ"),
        ),
        expectMenuChangedDrill = true,
    ),
}

data class FlowTestStatus(
    val running: Boolean = false,
    val isScreenOffTest: Boolean = false,
    val activeScenario: Phase2Scenario? = null,
    val stepText: String = "Idle",
    val lastOutcomeOk: Boolean? = null,
) {
    /** Per Section 15: keep screen awake during normal foreground tests, clear during screen-off tests. */
    val keepScreenAwake: Boolean
        get() = running && !isScreenOffTest
}

/**
 * Phase 2 on-phone test runner powered strictly by [ScreenParser] and [Matcher].
 * Logs parsed headers, option count, parsed options, and `nextPageReply` on every received USSD screen.
 */
object Phase2FlowTest {

    private const val SCREEN_TIMEOUT_MS = 20_000L
    private const val REPLY_SETTLE_MS = 250L
    private const val FINAL_SCREEN_VIEW_DELAY_MS = 1_200L
    private const val DISMISS_VERIFY_MS = 2_500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    private val _status = MutableStateFlow(FlowTestStatus())
    val status: StateFlow<FlowTestStatus> = _status.asStateFlow()

    /** Starts an immediate foreground Phase 2 test (keeps screen awake). */
    fun startImmediate(context: Context, scenario: Phase2Scenario, sim: SimRef): Boolean {
        return launchTest(
            appContext = context.applicationContext,
            scenario = scenario,
            sim = sim,
            method = DialMethod.ACTION_CALL,
            delaySeconds = 0,
            isScreenOffTest = false,
            onNotificationUpdate = null,
            onFinished = null,
        )
    }

    /** Starts a delayed Phase 2 test hosted inside [DelayedDialService] for screen-off testing. */
    internal fun startFromDelayedService(
        context: Context,
        scenario: Phase2Scenario,
        sim: SimRef,
        method: DialMethod,
        delaySeconds: Int,
        onNotificationUpdate: (String) -> Unit,
        onFinished: () -> Unit,
    ): Boolean {
        return launchTest(
            appContext = context.applicationContext,
            scenario = scenario,
            sim = sim,
            method = method,
            delaySeconds = delaySeconds,
            isScreenOffTest = true,
            onNotificationUpdate = onNotificationUpdate,
            onFinished = onFinished,
        )
    }

    /** Immediately aborts any running Phase 2 test and dismisses any open USSD dialog. */
    fun stopNow(context: Context, reason: String = "Stop / Cancel Now tapped by owner") {
        val wasRunning = activeJob?.isActive == true || _status.value.running
        val wasScreenOff = _status.value.isScreenOffTest
        activeJob?.cancel()
        activeJob = null

        val dismissed = UssdAccessibilityService.instance?.dismiss() == true
        AppLog.log("PHASE 2 TEST STOPPED: $reason (dismiss()=$dismissed)")
        _status.value = FlowTestStatus(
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
        scenario: Phase2Scenario,
        sim: SimRef,
        method: DialMethod,
        delaySeconds: Int,
        isScreenOffTest: Boolean,
        onNotificationUpdate: ((String) -> Unit)?,
        onFinished: (() -> Unit)?,
    ): Boolean {
        if (activeJob?.isActive == true) {
            AppLog.log("PHASE 2 TEST IGNORED: another test is already running")
            return false
        }
        val service = UssdAccessibilityService.instance
        if (service == null || !UssdAccessibilityService.connected.value) {
            val msg = "Accessibility service is not connected. Enable 'RK Buy USSD service (Phase 2)' first."
            AppLog.log("PHASE 2 TEST BLOCKED: $msg")
            _status.value = FlowTestStatus(running = false, stepText = msg, lastOutcomeOk = false)
            onFinished?.invoke()
            return false
        }
        if (!Dialer.hasCallPermission(appContext)) {
            val msg = "CALL_PHONE permission is not granted."
            AppLog.log("PHASE 2 TEST BLOCKED: $msg")
            _status.value = FlowTestStatus(running = false, stepText = msg, lastOutcomeOk = false)
            onFinished?.invoke()
            return false
        }
        if (Dialer.findSim(appContext, sim) == null) {
            val msg = "${scenario.network.displayName} SIM is not available. Re-map it in section 2."
            AppLog.log("PHASE 2 TEST BLOCKED: $msg")
            _status.value = FlowTestStatus(running = false, stepText = msg, lastOutcomeOk = false)
            onFinished?.invoke()
            return false
        }

        activeJob = scope.launch {
            val inbox = Channel<UssdScreen>(Channel.BUFFERED)
            val busJob = launch(start = CoroutineStart.UNDISPATCHED) {
                UssdBus.screens.collect { inbox.trySend(it) }
            }
            try {
                runScenario(
                    appContext = appContext,
                    scenario = scenario,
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
                AppLog.log("PHASE 2 TEST ERROR: ${e.javaClass.simpleName}: ${e.message}")
                UssdAccessibilityService.instance?.dismiss()
                _status.value = FlowTestStatus(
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

    private suspend fun runScenario(
        appContext: Context,
        scenario: Phase2Scenario,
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
                "PHASE 2 TEST ($modeTag): ${delaySeconds} s countdown for ${scenario.buttonTitle} " +
                    "via ${method.displayName}. Lock the screen now (press the side key)."
            )
            onNotificationUpdate?.invoke(
                "Starting ${scenario.network.displayName} Phase 2 test in ${delaySeconds} s. Lock the screen now."
            )
            for (remaining in delaySeconds downTo 1) {
                updateRunning(
                    scenario = scenario,
                    isScreenOffTest = isScreenOffTest,
                    step = "Lock screen now — dialing ${scenario.network.testCode} in ${remaining} s...",
                )
                delay(1_000L)
            }
            val screenOnAtDial = AppLog.isScreenOn()
            AppLog.log(
                "PHASE 2 TEST ($modeTag): countdown finished. Screen is " +
                    "${if (screenOnAtDial) "ON (note: screen was not off at dial time)" else "OFF"} " +
                    "(${AppLog.screenState()})."
            )
        } else {
            AppLog.log("PHASE 2 TEST ($modeTag): starting ${scenario.buttonTitle}")
        }

        while (inbox.tryReceive().isSuccess) {}

        val simInfo = Dialer.findSim(appContext, sim)
        if (simInfo == null) {
            fail(scenario, "${scenario.network.displayName} SIM no longer available", dismissIfOpen = false)
            return
        }

        updateRunning(scenario, isScreenOffTest, "Dialing ${scenario.network.testCode} on ${scenario.network.displayName} SIM...")
        onNotificationUpdate?.invoke("Dialing ${scenario.network.testCode} on ${scenario.network.displayName} SIM...")

        val dialReason = if (isScreenOffTest) {
            "Phase 2 screen-off test (${scenario.name}), ${AppLog.screenState()}"
        } else {
            "Phase 2 test (${scenario.name})"
        }
        if (!Dialer.dial(appContext, scenario.network, simInfo.handle, method, dialReason)) {
            fail(scenario, "Dial request failed", dismissIfOpen = false)
            return
        }

        var previousRawText: String? = null

        for ((index, step) in scenario.steps.withIndex()) {
            val screenNumber = index + 1
            updateRunning(
                scenario = scenario,
                isScreenOffTest = isScreenOffTest,
                step = "Waiting for Screen $screenNumber (${scenario.network.displayName})...",
            )

            val screen = waitForNextScreen(
                inbox = inbox,
                scenario = scenario,
                isScreenOffTest = isScreenOffTest,
                previousMessageText = previousRawText,
            )
            if (screen == null) {
                fail(
                    scenario = scenario,
                    summary = "Timed out (20 s) waiting for ${scenario.network.displayName} Screen $screenNumber",
                    dismissIfOpen = true,
                )
                return
            }

            val parsed = logParsedScreen(screenNumber, scenario.network, screen)

            if (!screen.hasInputField) {
                fail(
                    scenario = scenario,
                    summary = "Screen $screenNumber had no input box (buttons=${screen.buttons})",
                    dismissIfOpen = true,
                )
                return
            }

            val matchResult = Matcher.match(
                screen = parsed,
                target = step.target,
                exclude = step.exclude,
            )

            if (scenario.expectMenuChangedDrill) {
                if (matchResult is MatchResult.MenuChanged &&
                    matchResult.reason == FailureReason.NO_MATCH &&
                    matchResult.rawScreen == screen.messageText
                ) {
                    AppLog.log(
                        "SAFETY DRILL PASSED: stopped with MENU_CHANGED " +
                            "(reason=${matchResult.reason}, nextPageReply=${matchResult.nextPageReply ?: "null"})\n" +
                            "  rawScreen preserved (${matchResult.rawScreen.length} chars)"
                    )
                    val dismissed = UssdAccessibilityService.instance?.dismiss() == true
                    val closed = waitUntilDialogClosed(DISMISS_VERIFY_MS)
                    AppLog.log(
                        "PHASE 2 SAFETY DRILL COMPLETE: MENU_CHANGED verified, dismiss()=$dismissed, dialogClosed=$closed"
                    )
                    _status.value = FlowTestStatus(
                        running = false,
                        stepText = "PASSED (Safety Drill): stopped with MENU_CHANGED (NO_MATCH) -> Cancelled",
                        lastOutcomeOk = dismissed,
                    )
                    return
                } else {
                    fail(
                        scenario = scenario,
                        summary = "Safety drill expected MenuChanged(NO_MATCH) with rawScreen, got $matchResult",
                        dismissIfOpen = true,
                    )
                    return
                }
            }

            val matchedOption = when (matchResult) {
                is MatchResult.MenuChanged -> {
                    AppLog.log(
                        "PHASE 2 TEST STOPPED WITH MENU_CHANGED on Screen $screenNumber for target='${step.target}' " +
                            "(exclude=${step.exclude}): reason=${matchResult.reason}, " +
                            "matches=${matchResult.matches}, nextPageReply=${matchResult.nextPageReply ?: "null"}\n" +
                            "  rawScreen:\n${matchResult.rawScreen}"
                    )
                    fail(
                        scenario = scenario,
                        summary = "MENU_CHANGED (${matchResult.reason}) looking for '${step.target}' (cancelled)",
                        dismissIfOpen = true,
                    )
                    return
                }
                is MatchResult.Matched -> matchResult.option
            }

            AppLog.log(
                "PHASE 2 TEST: Screen $screenNumber Matcher matched target='${step.target}' " +
                    "(exclude=${step.exclude}) -> option '${matchedOption.number}' ('${matchedOption.label}')"
            )
            updateRunning(
                scenario = scenario,
                isScreenOffTest = isScreenOffTest,
                step = "Screen $screenNumber: replying '${matchedOption.number}' (${matchedOption.label})...",
            )
            onNotificationUpdate?.invoke(
                "Step ${index + 1}: picked '${matchedOption.label}' (${matchedOption.number})..."
            )

            delay(REPLY_SETTLE_MS)
            while (inbox.tryReceive().isSuccess) {}

            val service = UssdAccessibilityService.instance
            if (service == null) {
                fail(scenario, "Accessibility service disconnected before reply()", dismissIfOpen = false)
                return
            }
            if (!service.reply(matchedOption.number)) {
                fail(
                    scenario = scenario,
                    summary = "reply('${matchedOption.number}') failed on Screen $screenNumber (cancelled)",
                    dismissIfOpen = true,
                )
                return
            }
            previousRawText = screen.messageText
        }

        // Wait for the final destination screen (Screen 3 for the 2-step flows) and log it before cancelling.
        val finalScreenNumber = scenario.steps.size + 1
        updateRunning(
            scenario = scenario,
            isScreenOffTest = isScreenOffTest,
            step = "Waiting for Screen $finalScreenNumber (${scenario.network.displayName} target menu)...",
        )
        val finalScreen = waitForNextScreen(
            inbox = inbox,
            scenario = scenario,
            isScreenOffTest = isScreenOffTest,
            previousMessageText = previousRawText,
        )
        if (finalScreen == null) {
            fail(
                scenario = scenario,
                summary = "Timed out (20 s) waiting for Screen $finalScreenNumber (cancelled)",
                dismissIfOpen = true,
            )
            return
        }

        logParsedScreen(finalScreenNumber, scenario.network, finalScreen)
        updateRunning(
            scenario = scenario,
            isScreenOffTest = isScreenOffTest,
            step = "Screen $finalScreenNumber received — cancelling dialog in 1.2 s...",
        )
        onNotificationUpdate?.invoke("Screen $finalScreenNumber received — cancelling USSD dialog...")

        delay(FINAL_SCREEN_VIEW_DELAY_MS)
        val dismissed = UssdAccessibilityService.instance?.dismiss() == true
        val closed = waitUntilDialogClosed(DISMISS_VERIFY_MS)

        val pathSummary = scenario.steps.joinToString(" -> ") { "'${it.target}'" }
        AppLog.log(
            "PHASE 2 TEST PASSED (${scenario.network.displayName}): dialed ${scenario.network.testCode} -> " +
                "$pathSummary -> logged Screen $finalScreenNumber, dismiss()=$dismissed, dialogClosed=$closed"
        )
        _status.value = FlowTestStatus(
            running = false,
            stepText = "PASSED (${scenario.network.displayName}): $pathSummary -> Screen $finalScreenNumber logged -> Cancelled",
            lastOutcomeOk = dismissed,
        )
    }

    private fun logParsedScreen(screenNumber: Int, network: Network, screen: UssdScreen): ParsedScreen {
        val parsed = ScreenParser.parse(screen.messageText)
        val optionsSummary = if (parsed.options.isEmpty()) {
            "(none)"
        } else {
            parsed.options.joinToString(" | ") { "${it.number}='${it.label}'" }
        }
        AppLog.log(
            "SCREEN $screenNumber RECEIVED (${network.displayName}, hasInput=${screen.hasInputField}, " +
                "buttons=${screen.buttons}, ${screen.screenState}):\n" +
                "  parsed headers (${parsed.headerLines.size}): ${parsed.headerLines}\n" +
                "  parsed options (${parsed.options.size}): $optionsSummary\n" +
                "  nextPageReply: ${parsed.nextPageReply ?: "null"}\n" +
                "  raw text:\n${screen.messageText}"
        )
        return parsed
    }

    private suspend fun waitForNextScreen(
        inbox: Channel<UssdScreen>,
        scenario: Phase2Scenario,
        isScreenOffTest: Boolean,
        previousMessageText: String?,
    ): UssdScreen? = withTimeoutOrNull(SCREEN_TIMEOUT_MS) {
        val prevTrimmed = previousMessageText?.trim()
        while (true) {
            val screen = inbox.receive()
            if (screen.isProgress) {
                val firstLine = screen.messageText.lineSequence().firstOrNull().orEmpty()
                AppLog.log("PHASE 2 TEST: loading dialog ('$firstLine'), continuing to wait...")
                updateRunning(scenario, isScreenOffTest, "USSD code running (${scenario.network.displayName})...")
                continue
            }
            if (prevTrimmed != null && screen.messageText.trim() == prevTrimmed) {
                continue
            }
            return@withTimeoutOrNull screen
        }
        @Suppress("UNREACHABLE_CODE")
        null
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

    private fun updateRunning(scenario: Phase2Scenario, isScreenOffTest: Boolean, step: String) {
        _status.value = FlowTestStatus(
            running = true,
            isScreenOffTest = isScreenOffTest,
            activeScenario = scenario,
            stepText = step,
            lastOutcomeOk = null,
        )
    }

    private fun fail(scenario: Phase2Scenario, summary: String, dismissIfOpen: Boolean) {
        val dismissed = if (dismissIfOpen) UssdAccessibilityService.instance?.dismiss() == true else false
        AppLog.log("PHASE 2 TEST FAILED (${scenario.network.displayName}): $summary (dismiss()=$dismissed)")
        _status.value = FlowTestStatus(
            running = false,
            stepText = "FAILED (${scenario.network.displayName}): $summary",
            lastOutcomeOk = false,
        )
    }
}
