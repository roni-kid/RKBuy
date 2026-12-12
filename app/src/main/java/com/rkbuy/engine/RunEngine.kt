package com.rkbuy.engine

import com.rkbuy.confirm.Classification
import com.rkbuy.confirm.ResultClassifier
import com.rkbuy.flow.FailureReason
import com.rkbuy.flow.FlowDefinition
import com.rkbuy.flow.MatchResult
import com.rkbuy.flow.Matcher
import com.rkbuy.flow.MenuOption
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.flow.ParsedScreen
import com.rkbuy.flow.ScreenParser
import com.rkbuy.ussd.UssdDriver
import com.rkbuy.ussd.UssdScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Unified, 100% network-agnostic purchase & dry-run state machine (Section 7, 10, 12 Phase 4).
 *
 * Safety invariants:
 * - Zero Telecel or MTN strings or dial codes in code: every dial code, menu label, bundle,
 *   payment label, and classification pattern comes from `catalog.json`.
 * - Only a positive match in `ResultClassifier` (`patterns.success`) counts as [RunPhase.SUCCESS].
 * - Any failure, unknown screen, PIN prompt (in Phase 4), or drop stops the run immediately with
 *   NO automatic retry.
 * - Any timeout or session drop AFTER entering [RunPhase.SUBMITTING] marks [StopReason.UNCONFIRMED]
 *   with [UNCONFIRMED_WARNING_MESSAGE].
 * - In dry-run mode (`dryRun == true`), always stops at [RunPhase.AT_PAYMENT] and calls `dismiss()`,
 *   never selecting a payment option or submitting a purchase.
 */
class RunEngine(
    private val driver: UssdDriver,
    private val maxForwardPages: Int = DEFAULT_MAX_FORWARD_PAGES,
    private val screenTimeoutMs: Long = DEFAULT_SCREEN_TIMEOUT_MS,
    private val resultTimeoutMs: Long = DEFAULT_RESULT_TIMEOUT_MS,
    private val replySettleMs: Long = DEFAULT_REPLY_SETTLE_MS,
    private val paymentPreviewMs: Long = DEFAULT_PAYMENT_PREVIEW_MS,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val dismissVerifyMs: Long = DEFAULT_DISMISS_VERIFY_MS,
    private val onSnapshot: (RunSnapshot) -> Unit = {},
) {
    companion object {
        const val PAYMENT_METHOD_AIRTIME = "airtime"

        const val DEFAULT_MAX_FORWARD_PAGES = 3
        const val DEFAULT_SCREEN_TIMEOUT_MS = 25_000L
        const val DEFAULT_RESULT_TIMEOUT_MS = 30_000L
        const val DEFAULT_REPLY_SETTLE_MS = 250L
        const val DEFAULT_PAYMENT_PREVIEW_MS = 1_500L
        const val DEFAULT_COOLDOWN_MS = 4_000L
        const val DEFAULT_DISMISS_VERIFY_MS = 2_500L
    }

    private val _snapshot = MutableStateFlow(RunSnapshot())
    val snapshot: StateFlow<RunSnapshot> = _snapshot.asStateFlow()

    private sealed interface IncomingEvent {
        data class Screen(val screen: UssdScreen) : IncomingEvent
        data class Dropped(val reason: String) : IncomingEvent
    }

    private sealed interface WaitOutcome {
        data class Received(val screen: UssdScreen) : WaitOutcome
        data class SessionDropped(val detail: String) : WaitOutcome
        data object TimedOut : WaitOutcome
    }

    private sealed interface StepOutcome {
        data class Selected(val lastRawScreen: String) : StepOutcome
        data class Stopped(val snapshot: RunSnapshot) : StepOutcome
    }

    suspend fun run(
        request: RunRequest,
        allowedDialCodes: Set<String>,
    ): RunSnapshot {
        val targetCount = if (request.dryRun) 1 else request.repeatCount
        val totalPrice = if (request.dryRun) null else request.computeTotalPrice()

        fun baseSnapshot(
            isRunning: Boolean,
            phase: RunPhase,
            confirmed: Int,
            statusMessage: String,
            stopReason: StopReason? = null,
            rawFinalText: String? = null,
            discoveredOffers: List<MenuOption> = emptyList(),
        ) = RunSnapshot(
            isRunning = isRunning,
            dryRun = request.dryRun,
            phase = phase,
            networkId = request.network.id,
            flowId = request.flow.id,
            flowTitle = request.flow.title,
            bundleLabel = request.effectiveBundleLabel,
            paymentMethod = request.paymentMethod,
            confirmedCount = confirmed,
            targetCount = targetCount,
            totalPrice = totalPrice,
            statusMessage = statusMessage,
            stopReason = stopReason,
            rawFinalText = rawFinalText,
            discoveredOffers = discoveredOffers,
        )

        fun emitState(snap: RunSnapshot): RunSnapshot {
            _snapshot.value = snap
            onSnapshot(snap)
            return snap
        }

        // --- Pre-run validation (never dial if any invariant fails) ---
        val flow = request.flow
        val network = request.network

        if (flow.dial.isBlank() || flow.dial !in allowedDialCodes) {
            val msg = "Dial code '${flow.dial}' is not permitted by catalog.json"
            driver.log("RUN BLOCKED (${flow.id}): $msg")
            return emitState(baseSnapshot(false, RunPhase.STOPPED, 0, msg, StopReason.MENU_CHANGED))
        }

        if (request.maxRepeatCap < 1 || request.repeatCount !in 1..request.maxRepeatCap) {
            val msg = "Repeat count (${request.repeatCount}) must be between 1 and ${request.maxRepeatCap}"
            driver.log("RUN BLOCKED (${flow.id}): $msg")
            return emitState(baseSnapshot(false, RunPhase.STOPPED, 0, msg, StopReason.REQUEST_FAILED))
        }

        if (request.paymentMethod !in flow.payments) {
            val msg = "Payment method '${request.paymentMethod}' is not supported by '${flow.title}'"
            driver.log("RUN BLOCKED (${flow.id}): $msg")
            return emitState(baseSnapshot(false, RunPhase.STOPPED, 0, msg, StopReason.REQUEST_FAILED))
        }

        if (flow.bundles.isNotEmpty()) {
            if (request.selectedBundle == null || request.selectedBundle !in flow.bundles) {
                val msg = "Select a valid bundle for '${flow.title}'"
                driver.log("RUN BLOCKED (${flow.id}): $msg")
                return emitState(baseSnapshot(false, RunPhase.STOPPED, 0, msg, StopReason.REQUEST_FAILED))
            }
        } else if (flow.include.isEmpty() && request.selectedOfferLabel.isNullOrBlank()) {
            val msg = "Flow '${flow.id}' defines neither bundles nor include filters"
            driver.log("RUN BLOCKED (${flow.id}): $msg")
            return emitState(baseSnapshot(false, RunPhase.STOPPED, 0, msg, StopReason.MENU_CHANGED))
        }

        val validatedAmount: String? = if (flow.amountInput != null) {
            val valid = flow.amountInput.validate(request.amountInput)
            if (valid == null) {
                val msg =
                    "Amount '${request.amountInput.orEmpty()}' must be between " +
                        "${flow.amountInput.minDisplay} and ${flow.amountInput.maxDisplay}"
                driver.log("RUN BLOCKED (${flow.id}): $msg")
                return emitState(baseSnapshot(false, RunPhase.STOPPED, 0, msg, StopReason.REQUEST_FAILED))
            }
            valid
        } else {
            null
        }

        var confirmedCount = 0

        return try {
            coroutineScope {
                val inbox = Channel<IncomingEvent>(Channel.BUFFERED)
                val screenJob = launch(start = CoroutineStart.UNDISPATCHED) {
                    driver.screens.collect { inbox.trySend(IncomingEvent.Screen(it)) }
                }
                val dropJob = launch(start = CoroutineStart.UNDISPATCHED) {
                    driver.sessionDrops.collect { inbox.trySend(IncomingEvent.Dropped(it)) }
                }

                try {
                    val modeText = if (request.dryRun) {
                        "DRY RUN · No payment will be made"
                    } else {
                        "REAL PURCHASE ($targetCount x ${request.effectiveBundleLabel}, payment=${request.paymentMethod})"
                    }
                    driver.log("RUN START (${network.id}/${flow.id}): $modeText")

                    for (purchaseIndex in 1..targetCount) {
                        while (inbox.tryReceive().isSuccess) {}

                        val prefix = if (request.dryRun) {
                            "Dry run"
                        } else {
                            "Purchase $purchaseIndex of $targetCount"
                        }

                        // 1. DIALING
                        emitState(
                            baseSnapshot(
                                isRunning = true,
                                phase = RunPhase.DIALING,
                                confirmed = confirmedCount,
                                statusMessage = "$prefix: dialing ${flow.dial}...",
                            )
                        )
                        if (!driver.dial(flow.dial)) {
                            val msg = "$prefix: failed to initiate USSD call for ${flow.dial}"
                            driver.log("RUN STOPPED (${flow.id}): $msg")
                            return@coroutineScope emitState(
                                baseSnapshot(false, RunPhase.STOPPED, confirmedCount, msg, StopReason.SESSION_DROPPED)
                            )
                        }

                        var lastRawScreen: String? = null
                        var screenCounter = 0

                        // 2a. Navigate flow.steps
                        for ((stepIdx, step) in flow.steps.withIndex()) {
                            val stepDesc = "$prefix · Step ${stepIdx + 1}/${flow.steps.size} ('${step.match}')"
                            val outcome = navigateMenuStep(
                                request = request,
                                inbox = inbox,
                                confirmedCount = confirmedCount,
                                stepDesc = stepDesc,
                                target = step.match,
                                include = emptyList(),
                                exclude = step.exclude,
                                allowInteractiveOfferDiscovery = false,
                                previousRawScreen = lastRawScreen,
                                nextScreenNumber = { ++screenCounter },
                                emitState = ::emitState,
                                buildSnap = ::baseSnapshot,
                            )
                            when (outcome) {
                                is StepOutcome.Stopped -> return@coroutineScope outcome.snapshot
                                is StepOutcome.Selected -> lastRawScreen = outcome.lastRawScreen
                            }
                        }

                        // 2b. Optional amount input step
                        if (validatedAmount != null) {
                            emitState(
                                baseSnapshot(
                                    isRunning = true,
                                    phase = RunPhase.WAIT_SCREEN,
                                    confirmed = confirmedCount,
                                    statusMessage = "$prefix: waiting for amount prompt...",
                                )
                            )
                            val amountScreen = when (
                                val w = waitForNextScreen(inbox, lastRawScreen, screenTimeoutMs, flow.title)
                            ) {
                                is WaitOutcome.TimedOut -> {
                                    dismissQuietly()
                                    val msg = "$prefix: timed out waiting for amount prompt"
                                    driver.log("RUN STOPPED (${flow.id}): $msg")
                                    return@coroutineScope emitState(
                                        baseSnapshot(false, RunPhase.STOPPED, confirmedCount, msg, StopReason.TIMEOUT)
                                    )
                                }
                                is WaitOutcome.SessionDropped -> {
                                    dismissQuietly()
                                    val msg = "$prefix: USSD session dropped before amount input (${w.detail})"
                                    driver.log("RUN STOPPED (${flow.id}): $msg")
                                    return@coroutineScope emitState(
                                        baseSnapshot(false, RunPhase.STOPPED, confirmedCount, msg, StopReason.SESSION_DROPPED)
                                    )
                                }
                                is WaitOutcome.Received -> w.screen
                            }

                            logParsedScreen(++screenCounter, flow, amountScreen)

                            checkPreSubmitClassifier(
                                network = network,
                                flow = flow,
                                screen = amountScreen,
                                confirmedCount = confirmedCount,
                                buildSnap = ::baseSnapshot,
                                emitState = ::emitState,
                            )?.let { return@coroutineScope it }

                            if (!amountScreen.hasInputField) {
                                dismissQuietly()
                                val msg = "$prefix: expected amount input box, but USSD screen had none"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope emitState(
                                    baseSnapshot(
                                        isRunning = false,
                                        phase = RunPhase.STOPPED,
                                        confirmed = confirmedCount,
                                        statusMessage = msg,
                                        stopReason = StopReason.UNKNOWN_SCREEN,
                                        rawFinalText = amountScreen.messageText,
                                    )
                                )
                            }

                            emitState(
                                baseSnapshot(
                                    isRunning = true,
                                    phase = RunPhase.NAVIGATING,
                                    confirmed = confirmedCount,
                                    statusMessage = "$prefix: entering amount $validatedAmount...",
                                )
                            )
                            driver.log("RUN NAVIGATING (${flow.id}): entering validated amount '$validatedAmount'")
                            if (replySettleMs > 0) delay(replySettleMs)
                            while (inbox.tryReceive().isSuccess) {}

                            if (!driver.reply(validatedAmount)) {
                                dismissQuietly()
                                val msg = "$prefix: failed to send amount '$validatedAmount'"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope emitState(
                                    baseSnapshot(
                                        isRunning = false,
                                        phase = RunPhase.STOPPED,
                                        confirmed = confirmedCount,
                                        statusMessage = msg,
                                        stopReason = StopReason.SESSION_DROPPED,
                                        rawFinalText = amountScreen.messageText,
                                    )
                                )
                            }
                            lastRawScreen = amountScreen.messageText
                        }

                        // 2c. Bundle / Offer selection step
                        val explicitBundleTarget = request.selectedBundle?.match
                            ?: request.selectedOfferLabel?.takeIf { it.isNotBlank() }
                        val canDiscoverOffers = flow.bundles.isEmpty() && explicitBundleTarget == null
                        val bundleDesc = if (explicitBundleTarget != null) {
                            "$prefix · Bundle ('$explicitBundleTarget')"
                        } else {
                            "$prefix · Offer filter (include=${flow.include}, exclude=${flow.exclude})"
                        }

                        val bundleOutcome = navigateMenuStep(
                            request = request,
                            inbox = inbox,
                            confirmedCount = confirmedCount,
                            stepDesc = bundleDesc,
                            target = explicitBundleTarget,
                            include = flow.include,
                            exclude = flow.exclude,
                            allowInteractiveOfferDiscovery = canDiscoverOffers,
                            previousRawScreen = lastRawScreen,
                            nextScreenNumber = { ++screenCounter },
                            emitState = ::emitState,
                            buildSnap = ::baseSnapshot,
                        )
                        when (bundleOutcome) {
                            is StepOutcome.Stopped -> return@coroutineScope bundleOutcome.snapshot
                            is StepOutcome.Selected -> lastRawScreen = bundleOutcome.lastRawScreen
                        }

                        // 3. AT_PAYMENT: wait for the payment / confirmation screen
                        emitState(
                            baseSnapshot(
                                isRunning = true,
                                phase = RunPhase.WAIT_SCREEN,
                                confirmed = confirmedCount,
                                statusMessage = "$prefix: waiting for payment screen...",
                            )
                        )
                        val paymentScreen = when (
                            val w = waitForNextScreen(inbox, lastRawScreen, screenTimeoutMs, flow.title)
                        ) {
                            is WaitOutcome.TimedOut -> {
                                dismissQuietly()
                                val msg = "$prefix: timed out waiting for payment screen"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope emitState(
                                    baseSnapshot(false, RunPhase.STOPPED, confirmedCount, msg, StopReason.TIMEOUT)
                                )
                            }
                            is WaitOutcome.SessionDropped -> {
                                dismissQuietly()
                                val msg = "$prefix: USSD session dropped before payment screen (${w.detail})"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope emitState(
                                    baseSnapshot(false, RunPhase.STOPPED, confirmedCount, msg, StopReason.SESSION_DROPPED)
                                )
                            }
                            is WaitOutcome.Received -> w.screen
                        }

                        val parsedPayment = logParsedScreen(++screenCounter, flow, paymentScreen)

                        // Check if carrier returned an immediate failure screen instead of payment options.
                        val paymentClassification = ResultClassifier.classify(paymentScreen.messageText, network.patterns)
                        if (paymentClassification is Classification.Failure) {
                            dismissQuietly()
                            val reason = if (paymentClassification.isInsufficientBalance) {
                                StopReason.INSUFFICIENT_BALANCE
                            } else {
                                StopReason.REQUEST_FAILED
                            }
                            val msg = "$prefix: failed ('${paymentClassification.matchedPattern}')"
                            driver.log("RUN STOPPED (${flow.id}): $reason — $msg")
                            return@coroutineScope emitState(
                                baseSnapshot(
                                    isRunning = false,
                                    phase = RunPhase.STOPPED,
                                    confirmed = confirmedCount,
                                    statusMessage = msg,
                                    stopReason = reason,
                                    rawFinalText = paymentScreen.messageText,
                                )
                            )
                        }

                        emitState(
                            baseSnapshot(
                                isRunning = true,
                                phase = RunPhase.AT_PAYMENT,
                                confirmed = confirmedCount,
                                statusMessage = if (request.dryRun) {
                                    "Dry run reached payment screen — cancelling..."
                                } else {
                                    "$prefix: at payment screen (${request.paymentMethod})..."
                                },
                                rawFinalText = paymentScreen.messageText,
                            )
                        )

                        // 3a. DRY RUN HARD STOP AT PAYMENT SCREEN
                        if (request.dryRun) {
                            driver.log(
                                "DRY RUN REACHED PAYMENT SCREEN (${flow.id} / '${flow.title}') — " +
                                    "stopping before payment and cancelling:\n${paymentScreen.messageText}"
                            )
                            if (paymentPreviewMs > 0) delay(paymentPreviewMs)
                            val dismissed = dismissQuietly()
                            driver.log("DRY RUN COMPLETE (${flow.id}): cancelled at payment screen (dismiss()=$dismissed)")
                            return@coroutineScope emitState(
                                baseSnapshot(
                                    isRunning = false,
                                    phase = RunPhase.DONE,
                                    confirmed = 0,
                                    statusMessage = "Dry run complete — reached payment screen & cancelled (no payment made)",
                                    rawFinalText = paymentScreen.messageText,
                                )
                            )
                        }

                        // 3b. LIVE PURCHASE: Phase 4 supports Airtime only; PIN methods wait for Phase 5.
                        if (request.paymentMethod != PAYMENT_METHOD_AIRTIME) {
                            dismissQuietly()
                            driver.log("RUN STOPPED (${flow.id}): $PHASE5_PIN_FLOW_MESSAGE")
                            return@coroutineScope emitState(
                                baseSnapshot(
                                    isRunning = false,
                                    phase = RunPhase.STOPPED,
                                    confirmed = confirmedCount,
                                    statusMessage = PHASE5_PIN_FLOW_MESSAGE,
                                    stopReason = StopReason.USER_STOPPED,
                                    rawFinalText = paymentScreen.messageText,
                                )
                            )
                        }

                        // Safety: Airtime flow must NEVER proceed if a PIN prompt appeared!
                        if (paymentClassification is Classification.PinPrompt) {
                            dismissQuietly()
                            val msg = "Safety stop: unexpected PIN prompt appeared during Airtime purchase"
                            driver.log("SAFETY STOP (${flow.id}): $msg")
                            return@coroutineScope emitState(
                                baseSnapshot(
                                    isRunning = false,
                                    phase = RunPhase.STOPPED,
                                    confirmed = confirmedCount,
                                    statusMessage = msg,
                                    stopReason = StopReason.UNKNOWN_SCREEN,
                                    rawFinalText = paymentScreen.messageText,
                                )
                            )
                        }

                        if (!paymentScreen.hasInputField) {
                            dismissQuietly()
                            val msg = "$prefix: payment screen has no input field"
                            driver.log("RUN STOPPED (${flow.id}): $msg")
                            return@coroutineScope emitState(
                                baseSnapshot(
                                    isRunning = false,
                                    phase = RunPhase.STOPPED,
                                    confirmed = confirmedCount,
                                    statusMessage = msg,
                                    stopReason = StopReason.MENU_CHANGED,
                                    rawFinalText = paymentScreen.messageText,
                                )
                            )
                        }

                        val paymentLabel = network.paymentLabels[request.paymentMethod]
                        if (paymentLabel.isNullOrBlank()) {
                            dismissQuietly()
                            val msg = "No paymentLabel configured in catalog.json for '${request.paymentMethod}'"
                            driver.log("RUN STOPPED (${flow.id}): $msg")
                            return@coroutineScope emitState(
                                baseSnapshot(
                                    isRunning = false,
                                    phase = RunPhase.STOPPED,
                                    confirmed = confirmedCount,
                                    statusMessage = msg,
                                    stopReason = StopReason.MENU_CHANGED,
                                    rawFinalText = paymentScreen.messageText,
                                )
                            )
                        }

                        val paymentMatch = Matcher.match(parsedPayment, target = paymentLabel)
                        val paymentOption = when (paymentMatch) {
                            is MatchResult.MenuChanged -> {
                                dismissQuietly()
                                val msg = "$prefix: MENU_CHANGED (${paymentMatch.reason}) matching payment '$paymentLabel'"
                                driver.log("RUN STOPPED (${flow.id}): $msg\n${paymentMatch.rawScreen}")
                                return@coroutineScope emitState(
                                    baseSnapshot(
                                        isRunning = false,
                                        phase = RunPhase.STOPPED,
                                        confirmed = confirmedCount,
                                        statusMessage = msg,
                                        stopReason = StopReason.MENU_CHANGED,
                                        rawFinalText = paymentMatch.rawScreen,
                                    )
                                )
                            }
                            is MatchResult.Matched -> paymentMatch.option
                        }

                        // 4. SUBMITTING -> WAIT_RESULT
                        emitState(
                            baseSnapshot(
                                isRunning = true,
                                phase = RunPhase.SUBMITTING,
                                confirmed = confirmedCount,
                                statusMessage = "$prefix: submitting '${paymentOption.label}' (${paymentOption.number})...",
                            )
                        )
                        driver.log(
                            "RUN SUBMITTING (${flow.id} #$purchaseIndex): selecting '${paymentOption.label}' " +
                                "(option '${paymentOption.number}')"
                        )
                        if (replySettleMs > 0) delay(replySettleMs)
                        while (inbox.tryReceive().isSuccess) {}

                        val submitSent = driver.reply(paymentOption.number)
                        if (!submitSent) {
                            // Once in SUBMITTING, we cannot be sure whether the click reached the carrier;
                            // fail conservatively as UNCONFIRMED with no retry.
                            dismissQuietly()
                            driver.log("RUN UNCONFIRMED (${flow.id}): reply() returned false during SUBMITTING")
                            return@coroutineScope emitState(
                                baseSnapshot(
                                    isRunning = false,
                                    phase = RunPhase.STOPPED,
                                    confirmed = confirmedCount,
                                    statusMessage = UNCONFIRMED_WARNING_MESSAGE,
                                    stopReason = StopReason.UNCONFIRMED,
                                    rawFinalText = paymentScreen.messageText,
                                )
                            )
                        }

                        emitState(
                            baseSnapshot(
                                isRunning = true,
                                phase = RunPhase.WAIT_RESULT,
                                confirmed = confirmedCount,
                                statusMessage = "$prefix: waiting for confirmation...",
                            )
                        )

                        // Post-SUBMITTING: any timeout or session drop MUST mark UNCONFIRMED (never TIMEOUT!).
                        val resultScreen = when (
                            val w = waitForNextScreen(inbox, paymentScreen.messageText, resultTimeoutMs, flow.title)
                        ) {
                            is WaitOutcome.TimedOut -> {
                                dismissQuietly()
                                driver.log(
                                    "RUN UNCONFIRMED (${flow.id} #$purchaseIndex): timed out after SUBMITTING! " +
                                        "Stopping with UNCONFIRMED (no retry)."
                                )
                                return@coroutineScope emitState(
                                    baseSnapshot(
                                        isRunning = false,
                                        phase = RunPhase.STOPPED,
                                        confirmed = confirmedCount,
                                        statusMessage = UNCONFIRMED_WARNING_MESSAGE,
                                        stopReason = StopReason.UNCONFIRMED,
                                    )
                                )
                            }
                            is WaitOutcome.SessionDropped -> {
                                dismissQuietly()
                                driver.log(
                                    "RUN UNCONFIRMED (${flow.id} #$purchaseIndex): dialog/session dropped after SUBMITTING " +
                                        "(${w.detail})! Stopping with UNCONFIRMED (no retry)."
                                )
                                return@coroutineScope emitState(
                                    baseSnapshot(
                                        isRunning = false,
                                        phase = RunPhase.STOPPED,
                                        confirmed = confirmedCount,
                                        statusMessage = UNCONFIRMED_WARNING_MESSAGE,
                                        stopReason = StopReason.UNCONFIRMED,
                                    )
                                )
                            }
                            is WaitOutcome.Received -> w.screen
                        }

                        logParsedScreen(++screenCounter, flow, resultScreen)

                        when (val classification = ResultClassifier.classify(resultScreen.messageText, network.patterns)) {
                            is Classification.Success -> {
                                confirmedCount++
                                driver.log(
                                    "PURCHASE CONFIRMED ($confirmedCount of $targetCount, matched '${classification.matchedPattern}'):\n" +
                                        resultScreen.messageText
                                )
                                dismissQuietly()
                                emitState(
                                    baseSnapshot(
                                        isRunning = confirmedCount < targetCount,
                                        phase = RunPhase.SUCCESS,
                                        confirmed = confirmedCount,
                                        statusMessage = "$confirmedCount of $targetCount confirmed",
                                        rawFinalText = resultScreen.messageText,
                                    )
                                )
                                if (confirmedCount < targetCount) {
                                    driver.log("RUN COOLDOWN (${flow.id}): waiting ${cooldownMs} ms before purchase ${purchaseIndex + 1}...")
                                    if (cooldownMs > 0) delay(cooldownMs)
                                }
                            }

                            is Classification.Failure -> {
                                dismissQuietly()
                                val reason = if (classification.isInsufficientBalance) {
                                    StopReason.INSUFFICIENT_BALANCE
                                } else {
                                    StopReason.REQUEST_FAILED
                                }
                                val msg = "Stopped ($reason): matched '${classification.matchedPattern}' — no retry"
                                driver.log("RUN STOPPED (${flow.id}): $msg\n${resultScreen.messageText}")
                                return@coroutineScope emitState(
                                    baseSnapshot(
                                        isRunning = false,
                                        phase = RunPhase.STOPPED,
                                        confirmed = confirmedCount,
                                        statusMessage = msg,
                                        stopReason = reason,
                                        rawFinalText = resultScreen.messageText,
                                    )
                                )
                            }

                            is Classification.PinPrompt -> {
                                dismissQuietly()
                                val msg = "Safety stop: PIN prompt appeared after Airtime submit — no PIN entered, no retry"
                                driver.log("SAFETY STOP (${flow.id}): $msg")
                                return@coroutineScope emitState(
                                    baseSnapshot(
                                        isRunning = false,
                                        phase = RunPhase.STOPPED,
                                        confirmed = confirmedCount,
                                        statusMessage = msg,
                                        stopReason = StopReason.UNKNOWN_SCREEN,
                                        rawFinalText = resultScreen.messageText,
                                    )
                                )
                            }

                            is Classification.Unknown -> {
                                dismissQuietly()
                                val msg = "Stopped (UNKNOWN_SCREEN): response did not match any known success text — no retry"
                                driver.log("RUN STOPPED (${flow.id}): $msg\n${resultScreen.messageText}")
                                return@coroutineScope emitState(
                                    baseSnapshot(
                                        isRunning = false,
                                        phase = RunPhase.STOPPED,
                                        confirmed = confirmedCount,
                                        statusMessage = msg,
                                        stopReason = StopReason.UNKNOWN_SCREEN,
                                        rawFinalText = resultScreen.messageText,
                                    )
                                )
                            }
                        }
                    }

                    // All targetCount purchases confirmed!
                    val doneMsg = "Complete: $confirmedCount of $targetCount confirmed"
                    driver.log("RUN DONE (${flow.id}): $doneMsg")
                    emitState(
                        baseSnapshot(
                            isRunning = false,
                            phase = RunPhase.DONE,
                            confirmed = confirmedCount,
                            statusMessage = doneMsg,
                            rawFinalText = _snapshot.value.rawFinalText,
                        )
                    )
                } finally {
                    screenJob.cancel()
                    dropJob.cancel()
                }
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                dismissQuietly()
                val msg = "Stopped by owner ($confirmedCount of $targetCount confirmed)"
                driver.log("RUN USER_STOPPED (${flow.id}): $msg")
                emitState(
                    baseSnapshot(
                        isRunning = false,
                        phase = RunPhase.STOPPED,
                        confirmed = confirmedCount,
                        statusMessage = msg,
                        stopReason = StopReason.USER_STOPPED,
                        rawFinalText = _snapshot.value.rawFinalText,
                    )
                )
            }
            throw ce
        }
    }

    private suspend fun navigateMenuStep(
        request: RunRequest,
        inbox: Channel<IncomingEvent>,
        confirmedCount: Int,
        stepDesc: String,
        target: String?,
        include: List<String>,
        exclude: List<String>,
        allowInteractiveOfferDiscovery: Boolean,
        previousRawScreen: String?,
        nextScreenNumber: () -> Int,
        emitState: (RunSnapshot) -> RunSnapshot,
        buildSnap: (Boolean, RunPhase, Int, String, StopReason?, String?, List<MenuOption>) -> RunSnapshot,
    ): StepOutcome {
        val flow = request.flow
        val network = request.network
        var forwardPagesUsed = 0
        var lastRaw = previousRawScreen

        while (true) {
            emitState(
                buildSnap(
                    true,
                    RunPhase.WAIT_SCREEN,
                    confirmedCount,
                    "$stepDesc: waiting for menu...",
                    null,
                    null,
                    emptyList(),
                )
            )

            val screen = when (val w = waitForNextScreen(inbox, lastRaw, screenTimeoutMs, flow.title)) {
                is WaitOutcome.TimedOut -> {
                    dismissQuietly()
                    val msg = "$stepDesc: timed out waiting for USSD menu"
                    driver.log("RUN STOPPED (${flow.id}): $msg")
                    return StepOutcome.Stopped(
                        emitState(buildSnap(false, RunPhase.STOPPED, confirmedCount, msg, StopReason.TIMEOUT, null, emptyList()))
                    )
                }
                is WaitOutcome.SessionDropped -> {
                    dismissQuietly()
                    val msg = "$stepDesc: USSD session dropped (${w.detail})"
                    driver.log("RUN STOPPED (${flow.id}): $msg")
                    return StepOutcome.Stopped(
                        emitState(buildSnap(false, RunPhase.STOPPED, confirmedCount, msg, StopReason.SESSION_DROPPED, null, emptyList()))
                    )
                }
                is WaitOutcome.Received -> w.screen
            }

            val parsed = logParsedScreen(nextScreenNumber(), flow, screen)

            checkPreSubmitClassifier(
                network = network,
                flow = flow,
                screen = screen,
                confirmedCount = confirmedCount,
                buildSnap = { running, phase, conf, msg, stop, raw ->
                    buildSnap(running, phase, conf, msg, stop, raw, emptyList())
                },
                emitState = emitState,
            )?.let { return StepOutcome.Stopped(it) }

            if (!screen.hasInputField) {
                dismissQuietly()
                val msg = "$stepDesc: USSD dialog has no input field"
                driver.log("RUN STOPPED (${flow.id}): $msg")
                return StepOutcome.Stopped(
                    emitState(
                        buildSnap(
                            false,
                            RunPhase.STOPPED,
                            confirmedCount,
                            msg,
                            StopReason.UNKNOWN_SCREEN,
                            screen.messageText,
                            emptyList(),
                        )
                    )
                )
            }

            emitState(
                buildSnap(
                    true,
                    RunPhase.NAVIGATING,
                    confirmedCount,
                    "$stepDesc: matching menu...",
                    null,
                    null,
                    emptyList(),
                )
            )

            val matchResult = Matcher.match(
                screen = parsed,
                target = target,
                include = include,
                exclude = exclude,
            )

            when (matchResult) {
                is MatchResult.Matched -> {
                    val opt = matchResult.option
                    driver.log(
                        "RUN MATCH (${flow.id} - $stepDesc, page ${forwardPagesUsed + 1}): " +
                            "-> option '${opt.number}' ('${opt.label}')"
                    )
                    emitState(
                        buildSnap(
                            true,
                            RunPhase.NAVIGATING,
                            confirmedCount,
                            "$stepDesc: selecting '${opt.label}' (${opt.number})...",
                            null,
                            null,
                            emptyList(),
                        )
                    )
                    if (replySettleMs > 0) delay(replySettleMs)
                    while (inbox.tryReceive().isSuccess) {}

                    if (!driver.reply(opt.number)) {
                        dismissQuietly()
                        val msg = "$stepDesc: failed to reply '${opt.number}'"
                        driver.log("RUN STOPPED (${flow.id}): $msg")
                        return StepOutcome.Stopped(
                            emitState(
                                buildSnap(
                                    false,
                                    RunPhase.STOPPED,
                                    confirmedCount,
                                    msg,
                                    StopReason.SESSION_DROPPED,
                                    screen.messageText,
                                    emptyList(),
                                )
                            )
                        )
                    }
                    return StepOutcome.Selected(lastRawScreen = screen.messageText)
                }

                is MatchResult.MenuChanged -> {
                    // Bounded forward pagination (Section 8)
                    val canPage = matchResult.reason == FailureReason.NO_MATCH &&
                        matchResult.nextPageReply != null &&
                        forwardPagesUsed < maxForwardPages

                    if (canPage) {
                        val pageToken = matchResult.nextPageReply!!
                        forwardPagesUsed++
                        driver.log(
                            "RUN PAGINATION (${flow.id} - $stepDesc): option not on current page; " +
                                "paging forward ($forwardPagesUsed/$maxForwardPages) via '$pageToken'"
                        )
                        emitState(
                            buildSnap(
                                true,
                                RunPhase.NAVIGATING,
                                confirmedCount,
                                "$stepDesc: paging forward ($forwardPagesUsed/$maxForwardPages)...",
                                null,
                                null,
                                emptyList(),
                            )
                        )
                        if (replySettleMs > 0) delay(replySettleMs)
                        while (inbox.tryReceive().isSuccess) {}

                        if (!driver.reply(pageToken)) {
                            dismissQuietly()
                            val msg = "$stepDesc: pagination reply('$pageToken') failed"
                            driver.log("RUN STOPPED (${flow.id}): $msg")
                            return StepOutcome.Stopped(
                                emitState(
                                    buildSnap(
                                        false,
                                        RunPhase.STOPPED,
                                        confirmedCount,
                                        msg,
                                        StopReason.SESSION_DROPPED,
                                        screen.messageText,
                                        emptyList(),
                                    )
                                )
                            )
                        }
                        lastRaw = screen.messageText
                        continue
                    }

                    // M4M interactive offer discovery: when multiple offers match include/exclude
                    // and no specific offer label was chosen yet, surface them to the UI!
                    if (allowInteractiveOfferDiscovery &&
                        matchResult.reason == FailureReason.MULTIPLE_MATCHES &&
                        matchResult.matches.isNotEmpty()
                    ) {
                        dismissQuietly()
                        val offersSummary = matchResult.matches.joinToString(" | ") { "${it.number}='${it.label}'" }
                        val msg =
                            "${matchResult.matches.size} offers found for '${flow.title}'. " +
                                "Pick which offer you want on the card below, then start again."
                        driver.log(
                            "OFFERS DISCOVERED (${flow.id}): $offersSummary\n" +
                                "  raw screen:\n${matchResult.rawScreen}"
                        )
                        return StepOutcome.Stopped(
                            emitState(
                                buildSnap(
                                    false,
                                    RunPhase.STOPPED,
                                    confirmedCount,
                                    msg,
                                    StopReason.MENU_CHANGED,
                                    matchResult.rawScreen,
                                    matchResult.matches,
                                )
                            )
                        )
                    }

                    dismissQuietly()
                    val candidates = if (matchResult.matches.isEmpty()) {
                        "none"
                    } else {
                        matchResult.matches.joinToString(" | ") { "${it.number}='${it.label}'" }
                    }
                    val pageNote = if (forwardPagesUsed > 0) " after $forwardPagesUsed forward page(s)" else ""
                    val msg = "MENU_CHANGED (${matchResult.reason}) on $stepDesc$pageNote; candidates=[$candidates]"
                    driver.log("RUN STOPPED (${flow.id}): $msg\n${matchResult.rawScreen}")
                    return StepOutcome.Stopped(
                        emitState(
                            buildSnap(
                                false,
                                RunPhase.STOPPED,
                                confirmedCount,
                                msg,
                                StopReason.MENU_CHANGED,
                                matchResult.rawScreen,
                                emptyList(),
                            )
                        )
                    )
                }
            }
        }
    }

    private suspend fun checkPreSubmitClassifier(
        network: NetworkCatalog,
        flow: FlowDefinition,
        screen: UssdScreen,
        confirmedCount: Int,
        buildSnap: (Boolean, RunPhase, Int, String, StopReason?, String?) -> RunSnapshot,
        emitState: (RunSnapshot) -> RunSnapshot,
    ): RunSnapshot? {
        return when (val c = ResultClassifier.classify(screen.messageText, network.patterns)) {
            is Classification.PinPrompt -> {
                dismissQuietly()
                val msg = "Safety stop: PIN prompt detected — stopped immediately without typing"
                driver.log("SAFETY STOP (${flow.id}): $msg\n${screen.messageText}")
                emitState(buildSnap(false, RunPhase.STOPPED, confirmedCount, msg, StopReason.UNKNOWN_SCREEN, screen.messageText))
            }
            is Classification.Failure -> {
                dismissQuietly()
                val reason = if (c.isInsufficientBalance) StopReason.INSUFFICIENT_BALANCE else StopReason.REQUEST_FAILED
                val msg = "Stopped ($reason): matched '${c.matchedPattern}'"
                driver.log("RUN STOPPED (${flow.id}): $msg\n${screen.messageText}")
                emitState(buildSnap(false, RunPhase.STOPPED, confirmedCount, msg, reason, screen.messageText))
            }
            is Classification.Success, is Classification.Unknown -> null
        }
    }

    private fun logParsedScreen(
        screenNumber: Int,
        flow: FlowDefinition,
        screen: UssdScreen,
    ): ParsedScreen {
        val parsed = ScreenParser.parse(screen.messageText)
        val optionsSummary = if (parsed.options.isEmpty()) {
            "(none)"
        } else {
            parsed.options.joinToString(" | ") { "${it.number}='${it.label}'" }
        }
        driver.log(
            "SCREEN $screenNumber (${flow.id}, hasInput=${screen.hasInputField}, " +
                "buttons=${screen.buttons}, ${screen.screenState}):\n" +
                "  parsed headers (${parsed.headerLines.size}): ${parsed.headerLines}\n" +
                "  parsed options (${parsed.options.size}): $optionsSummary\n" +
                "  nextPageReply: ${parsed.nextPageReply ?: "null"}\n" +
                "  raw text:\n${screen.messageText}"
        )
        return parsed
    }

    private suspend fun waitForNextScreen(
        inbox: Channel<IncomingEvent>,
        previousRawScreen: String?,
        timeoutMs: Long,
        flowTitle: String,
    ): WaitOutcome {
        val prevTrimmed = previousRawScreen?.trim()
        val result = withTimeoutOrNull(timeoutMs) {
            while (true) {
                when (val event = inbox.receive()) {
                    is IncomingEvent.Dropped -> return@withTimeoutOrNull WaitOutcome.SessionDropped(event.reason)
                    is IncomingEvent.Screen -> {
                        val screen = event.screen
                        if (screen.isProgress) {
                            val firstLine = screen.messageText.lineSequence().firstOrNull().orEmpty()
                            driver.log("RUN ($flowTitle): loading dialog ('$firstLine'), waiting...")
                            continue
                        }
                        if (prevTrimmed != null && screen.messageText.trim() == prevTrimmed) {
                            continue
                        }
                        return@withTimeoutOrNull WaitOutcome.Received(screen)
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            WaitOutcome.TimedOut
        }
        return result ?: WaitOutcome.TimedOut
    }

    private suspend fun dismissQuietly(): Boolean {
        val dismissed = try { driver.dismiss() } catch (_: Exception) { false }
        if (dismissVerifyMs > 0L) {
            val deadline = System.currentTimeMillis() + dismissVerifyMs
            while (System.currentTimeMillis() < deadline) {
                if (!driver.isDialogOpen()) break
                delay(150L)
            }
        }
        return dismissed
    }
}
