package com.rkbuy.engine

import com.rkbuy.confirm.Classification
import com.rkbuy.confirm.IncomingSms
import com.rkbuy.confirm.ResultClassifier
import com.rkbuy.data.PurchaseEntity
import com.rkbuy.data.RunEntity
import com.rkbuy.data.RunHistoryRecorder
import com.rkbuy.data.RunOutcome
import com.rkbuy.data.SettingsStore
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
 * Unified, 100% network-agnostic purchase & dry-run state machine (Phases 4, 5 & 7 Core).
 *
 * Safety invariants (Sections 7, 9, 10):
 * - Zero Telecel or MTN strings or dial codes in code: every dial code, menu label, bundle,
 *   payment label, and classification pattern comes from `catalog.json`.
 * - NEVER types, stores, or logs a PIN. During [RunPhase.HALT_FOR_PIN], the engine alerts the
 *   owner via [UssdDriver.onPinNeeded] and waits hands-off while the owner enters their PIN in
 *   the system USSD dialog.
 * - For PIN-based payment methods (`telecel_cash`, `momo`), interim USSD text such as
 *   `"your request will be processed shortly"` is NOT counted as a success; the engine waits up
 *   to `smsConfirmationTimeoutSeconds` (default 90 s) on both USSD and [UssdDriver.smsMessages]
 *   for a positive `patterns.success` match.
 * - Only a positive match in `ResultClassifier` (`patterns.success`) counts as [RunPhase.SUCCESS].
 * - Any timeout or session drop AFTER payment submission (or after PIN submission without a
 *   positive confirmation) marks [StopReason.UNCONFIRMED] with [UNCONFIRMED_WARNING_MESSAGE] and
 *   NEVER retries automatically.
 * - Every run and every purchase attempt (with raw final USSD/SMS text) is persisted via
 *   [historyRecorder].
 */
class RunEngine(
    private val driver: UssdDriver,
    private val historyRecorder: RunHistoryRecorder? = null,
    private val maxForwardPages: Int = DEFAULT_MAX_FORWARD_PAGES,
    private val screenTimeoutMs: Long = DEFAULT_SCREEN_TIMEOUT_MS,
    private val resultTimeoutMs: Long = DEFAULT_RESULT_TIMEOUT_MS,
    private val pinEntryTimeoutMs: Long = DEFAULT_PIN_ENTRY_TIMEOUT_MS,
    private val pinDialogPollMs: Long = DEFAULT_PIN_DIALOG_POLL_MS,
    private val smsConfirmationTimeoutOverrideMs: Long? = null,
    private val replySettleMs: Long = DEFAULT_REPLY_SETTLE_MS,
    private val paymentPreviewMs: Long = DEFAULT_PAYMENT_PREVIEW_MS,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val dismissVerifyMs: Long = DEFAULT_DISMISS_VERIFY_MS,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val onSnapshot: (RunSnapshot) -> Unit = {},
) {
    companion object {
        const val PAYMENT_METHOD_AIRTIME = "airtime"

        const val DEFAULT_MAX_FORWARD_PAGES = 3
        const val DEFAULT_SCREEN_TIMEOUT_MS = 25_000L
        const val DEFAULT_RESULT_TIMEOUT_MS = 30_000L
        const val DEFAULT_PIN_ENTRY_TIMEOUT_MS = 90_000L
        const val DEFAULT_PIN_DIALOG_POLL_MS = 500L
        const val DEFAULT_REPLY_SETTLE_MS = 250L
        const val DEFAULT_PAYMENT_PREVIEW_MS = 1_500L
        const val DEFAULT_COOLDOWN_MS = 4_000L
        const val DEFAULT_DISMISS_VERIFY_MS = 2_500L
    }

    private val _snapshot = MutableStateFlow(RunSnapshot())
    val snapshot: StateFlow<RunSnapshot> = _snapshot.asStateFlow()

    private sealed interface IncomingEvent {
        data class Screen(val screen: UssdScreen) : IncomingEvent
        data class Sms(val sms: IncomingSms) : IncomingEvent
        data class Dropped(val reason: String) : IncomingEvent
    }

    private sealed interface WaitOutcome {
        data class Received(val screen: UssdScreen) : WaitOutcome
        data class SessionDropped(val detail: String) : WaitOutcome
        data object TimedOut : WaitOutcome
    }

    private sealed interface PinSubmissionOutcome {
        data class Submitted(val firstPostPinEvent: IncomingEvent?) : PinSubmissionOutcome
        data object TimedOutWithoutSubmission : PinSubmissionOutcome
    }

    private sealed interface PinConfirmationOutcome {
        data class Confirmed(val matchedPattern: String, val rawConfirmationText: String) : PinConfirmationOutcome
        data class Failed(val stopReason: StopReason, val matchedPattern: String, val rawText: String) : PinConfirmationOutcome
        data class Unconfirmed(val latestObservedText: String?) : PinConfirmationOutcome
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
        val unitPrice = if (request.dryRun) null else request.computeUnitPrice()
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
        var activeRunId: Long? = null
        var currentPurchaseIndex = 1
        var purchaseSubmittedOrPinEntered = false
        var currentAttemptRecorded = false

        suspend fun ensureRunRowCreated(): Long? {
            if (historyRecorder == null) return null
            activeRunId?.let { return it }
            val now = clockMillis()
            val id = historyRecorder.startRun(
                RunEntity(
                    startedAtMillis = now,
                    finishedAtMillis = now,
                    networkId = network.id,
                    flowId = flow.id,
                    flowTitle = flow.title,
                    bundleLabel = request.effectiveBundleLabel,
                    unitPrice = unitPrice,
                    totalPrice = totalPrice,
                    paymentMethod = request.paymentMethod,
                    dryRun = request.dryRun,
                    targetCount = targetCount,
                    confirmedCount = 0,
                    outcome = if (request.dryRun) RunOutcome.DRY_RUN else RunOutcome.FAILED,
                    stopReason = null,
                    rawFinalText = null,
                )
            )
            activeRunId = id
            return id
        }

        suspend fun recordAttemptAndFinishRun(
            attemptIndex: Int,
            attemptOutcome: String,
            runOutcome: String,
            stopReason: StopReason?,
            rawText: String?,
        ) {
            val runId = ensureRunRowCreated() ?: return
            val now = clockMillis()
            historyRecorder?.recordPurchase(
                PurchaseEntity(
                    runId = runId,
                    index = attemptIndex,
                    timestampMillis = now,
                    bundleLabel = request.effectiveBundleLabel,
                    price = unitPrice,
                    paymentMethod = request.paymentMethod,
                    outcome = attemptOutcome,
                    stopReason = stopReason?.name,
                    rawFinalText = rawText,
                )
            )
            historyRecorder?.finishRun(
                runId = runId,
                finishedAtMillis = now,
                confirmedCount = confirmedCount,
                outcome = runOutcome,
                stopReason = stopReason?.name,
                rawFinalText = rawText,
            )
        }

        suspend fun stopPurchaseAndRun(
            attemptIndex: Int,
            stopReason: StopReason,
            statusMessage: String,
            rawText: String? = null,
            discoveredOffers: List<MenuOption> = emptyList(),
        ): RunSnapshot {
            val outcomeTag = when {
                stopReason == StopReason.UNCONFIRMED -> RunOutcome.UNCONFIRMED
                request.dryRun -> RunOutcome.DRY_RUN
                else -> RunOutcome.FAILED
            }
            // Don't record interactive M4M offer discovery probes as failed real purchases.
            if (discoveredOffers.isEmpty()) {
                recordAttemptAndFinishRun(
                    attemptIndex = attemptIndex,
                    attemptOutcome = outcomeTag,
                    runOutcome = outcomeTag,
                    stopReason = stopReason,
                    rawText = rawText,
                )
            } else {
                activeRunId?.let { id ->
                    historyRecorder?.finishRun(
                        runId = id,
                        finishedAtMillis = clockMillis(),
                        confirmedCount = confirmedCount,
                        outcome = RunOutcome.DRY_RUN,
                        stopReason = stopReason.name,
                        rawFinalText = rawText,
                    )
                }
            }
            return emitState(
                baseSnapshot(
                    isRunning = false,
                    phase = RunPhase.STOPPED,
                    confirmed = confirmedCount,
                    statusMessage = statusMessage,
                    stopReason = stopReason,
                    rawFinalText = rawText,
                    discoveredOffers = discoveredOffers,
                )
            )
        }

        return try {
            coroutineScope {
                val inbox = Channel<IncomingEvent>(Channel.BUFFERED)
                val screenJob = launch(start = CoroutineStart.UNDISPATCHED) {
                    driver.screens.collect { inbox.trySend(IncomingEvent.Screen(it)) }
                }
                val smsJob = launch(start = CoroutineStart.UNDISPATCHED) {
                    driver.smsMessages.collect { inbox.trySend(IncomingEvent.Sms(it)) }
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
                    ensureRunRowCreated()

                    for (purchaseIndex in 1..targetCount) {
                        currentPurchaseIndex = purchaseIndex
                        purchaseSubmittedOrPinEntered = false
                        currentAttemptRecorded = false
                        driver.setSmsListening(false)
                        driver.onPinPromptCleared()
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
                            return@coroutineScope stopPurchaseAndRun(
                                attemptIndex = purchaseIndex,
                                stopReason = StopReason.SESSION_DROPPED,
                                statusMessage = msg,
                            )
                        }

                        var lastRawScreen: String? = null
                        var screenCounter = 0

                        // 2a. Navigate flow.steps
                        for ((stepIdx, step) in flow.steps.withIndex()) {
                            val stepDesc = "$prefix · Step ${stepIdx + 1}/${flow.steps.size} ('${step.match}')"
                            val outcome = navigateMenuStep(
                                request = request,
                                purchaseIndex = purchaseIndex,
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
                                stopAndRecord = ::stopPurchaseAndRun,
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
                                val w = waitForNextUssdScreen(inbox, lastRawScreen, screenTimeoutMs, flow.title)
                            ) {
                                is WaitOutcome.TimedOut -> {
                                    dismissQuietly()
                                    val msg = "$prefix: timed out waiting for amount prompt"
                                    driver.log("RUN STOPPED (${flow.id}): $msg")
                                    return@coroutineScope stopPurchaseAndRun(purchaseIndex, StopReason.TIMEOUT, msg)
                                }
                                is WaitOutcome.SessionDropped -> {
                                    dismissQuietly()
                                    val msg = "$prefix: USSD session dropped before amount input (${w.detail})"
                                    driver.log("RUN STOPPED (${flow.id}): $msg")
                                    return@coroutineScope stopPurchaseAndRun(purchaseIndex, StopReason.SESSION_DROPPED, msg)
                                }
                                is WaitOutcome.Received -> w.screen
                            }

                            logParsedScreen(++screenCounter, flow, amountScreen)

                            checkPrePaymentClassifier(
                                purchaseIndex = purchaseIndex,
                                network = network,
                                flow = flow,
                                screen = amountScreen,
                                stopAndRecord = ::stopPurchaseAndRun,
                            )?.let { return@coroutineScope it }

                            if (!amountScreen.hasInputField) {
                                dismissQuietly()
                                val msg = "$prefix: expected amount input box, but USSD screen had none"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope stopPurchaseAndRun(
                                    purchaseIndex,
                                    StopReason.UNKNOWN_SCREEN,
                                    msg,
                                    amountScreen.messageText,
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
                            drainScreenAndDropEvents(inbox)

                            if (!driver.reply(validatedAmount)) {
                                dismissQuietly()
                                val msg = "$prefix: failed to send amount '$validatedAmount'"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope stopPurchaseAndRun(
                                    purchaseIndex,
                                    StopReason.SESSION_DROPPED,
                                    msg,
                                    amountScreen.messageText,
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
                            purchaseIndex = purchaseIndex,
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
                            stopAndRecord = ::stopPurchaseAndRun,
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
                            val w = waitForNextUssdScreen(inbox, lastRawScreen, screenTimeoutMs, flow.title)
                        ) {
                            is WaitOutcome.TimedOut -> {
                                dismissQuietly()
                                val msg = "$prefix: timed out waiting for payment screen"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope stopPurchaseAndRun(purchaseIndex, StopReason.TIMEOUT, msg)
                            }
                            is WaitOutcome.SessionDropped -> {
                                dismissQuietly()
                                val msg = "$prefix: USSD session dropped before payment screen (${w.detail})"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope stopPurchaseAndRun(purchaseIndex, StopReason.SESSION_DROPPED, msg)
                            }
                            is WaitOutcome.Received -> w.screen
                        }

                        val parsedPayment = logParsedScreen(++screenCounter, flow, paymentScreen)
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
                            return@coroutineScope stopPurchaseAndRun(
                                purchaseIndex,
                                reason,
                                msg,
                                paymentScreen.messageText,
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
                            recordAttemptAndFinishRun(
                                attemptIndex = 1,
                                attemptOutcome = RunOutcome.DRY_RUN,
                                runOutcome = RunOutcome.DRY_RUN,
                                stopReason = null,
                                rawText = paymentScreen.messageText,
                            )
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

                        // 3b. LIVE PURCHASE — Branch 1: AIRTIME (automatic USSD submission & USSD confirmation)
                        if (request.paymentMethod == PAYMENT_METHOD_AIRTIME) {
                            if (paymentClassification is Classification.PinPrompt) {
                                dismissQuietly()
                                val msg = "Safety stop: unexpected PIN prompt appeared during Airtime purchase"
                                driver.log("SAFETY STOP (${flow.id}): $msg")
                                return@coroutineScope stopPurchaseAndRun(
                                    purchaseIndex,
                                    StopReason.UNKNOWN_SCREEN,
                                    msg,
                                    paymentScreen.messageText,
                                )
                            }
                            if (!paymentScreen.hasInputField) {
                                dismissQuietly()
                                val msg = "$prefix: payment screen has no input field"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope stopPurchaseAndRun(
                                    purchaseIndex,
                                    StopReason.MENU_CHANGED,
                                    msg,
                                    paymentScreen.messageText,
                                )
                            }
                            val paymentLabel = network.paymentLabels[request.paymentMethod]
                            if (paymentLabel.isNullOrBlank()) {
                                dismissQuietly()
                                val msg = "No paymentLabel configured in catalog.json for '${request.paymentMethod}'"
                                driver.log("RUN STOPPED (${flow.id}): $msg")
                                return@coroutineScope stopPurchaseAndRun(
                                    purchaseIndex,
                                    StopReason.MENU_CHANGED,
                                    msg,
                                    paymentScreen.messageText,
                                )
                            }
                            val paymentMatch = Matcher.match(parsedPayment, target = paymentLabel)
                            val paymentOption = when (paymentMatch) {
                                is MatchResult.MenuChanged -> {
                                    dismissQuietly()
                                    val msg = "$prefix: MENU_CHANGED (${paymentMatch.reason}) matching payment '$paymentLabel'"
                                    driver.log("RUN STOPPED (${flow.id}): $msg\n${paymentMatch.rawScreen}")
                                    return@coroutineScope stopPurchaseAndRun(
                                        purchaseIndex,
                                        StopReason.MENU_CHANGED,
                                        msg,
                                        paymentMatch.rawScreen,
                                    )
                                }
                                is MatchResult.Matched -> paymentMatch.option
                            }

                            // SUBMITTING -> WAIT_RESULT
                            purchaseSubmittedOrPinEntered = true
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
                            drainScreenAndDropEvents(inbox)

                            if (!driver.reply(paymentOption.number)) {
                                dismissQuietly()
                                driver.log("RUN UNCONFIRMED (${flow.id}): reply() returned false during SUBMITTING")
                                return@coroutineScope stopPurchaseAndRun(
                                    purchaseIndex,
                                    StopReason.UNCONFIRMED,
                                    UNCONFIRMED_WARNING_MESSAGE,
                                    paymentScreen.messageText,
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

                            val resultScreen = when (
                                val w = waitForNextUssdScreen(inbox, paymentScreen.messageText, resultTimeoutMs, flow.title)
                            ) {
                                is WaitOutcome.TimedOut -> {
                                    dismissQuietly()
                                    driver.log("RUN UNCONFIRMED (${flow.id} #$purchaseIndex): timed out after SUBMITTING")
                                    return@coroutineScope stopPurchaseAndRun(
                                        purchaseIndex,
                                        StopReason.UNCONFIRMED,
                                        UNCONFIRMED_WARNING_MESSAGE,
                                    )
                                }
                                is WaitOutcome.SessionDropped -> {
                                    dismissQuietly()
                                    driver.log("RUN UNCONFIRMED (${flow.id} #$purchaseIndex): session dropped after SUBMITTING (${w.detail})")
                                    return@coroutineScope stopPurchaseAndRun(
                                        purchaseIndex,
                                        StopReason.UNCONFIRMED,
                                        UNCONFIRMED_WARNING_MESSAGE,
                                    )
                                }
                                is WaitOutcome.Received -> w.screen
                            }

                            logParsedScreen(++screenCounter, flow, resultScreen)

                            when (val classification = ResultClassifier.classify(resultScreen.messageText, network.patterns)) {
                                is Classification.Success -> {
                                    confirmedCount++
                                    purchaseSubmittedOrPinEntered = false
                                    currentAttemptRecorded = true
                                    recordConfirmedPurchase(
                                        runId = activeRunId,
                                        attemptIndex = purchaseIndex,
                                        bundleLabel = request.effectiveBundleLabel,
                                        unitPrice = unitPrice,
                                        paymentMethod = request.paymentMethod,
                                        rawText = resultScreen.messageText,
                                    )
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
                                    if (confirmedCount < targetCount && cooldownMs > 0) {
                                        driver.log("RUN COOLDOWN (${flow.id}): waiting ${cooldownMs} ms before purchase ${purchaseIndex + 1}...")
                                        delay(cooldownMs)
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
                                    return@coroutineScope stopPurchaseAndRun(
                                        purchaseIndex,
                                        reason,
                                        msg,
                                        resultScreen.messageText,
                                    )
                                }

                                is Classification.PinPrompt -> {
                                    dismissQuietly()
                                    val msg = "Safety stop: PIN prompt appeared after Airtime submit — no PIN entered, no retry"
                                    driver.log("SAFETY STOP (${flow.id}): $msg")
                                    return@coroutineScope stopPurchaseAndRun(
                                        purchaseIndex,
                                        StopReason.UNKNOWN_SCREEN,
                                        msg,
                                        resultScreen.messageText,
                                    )
                                }

                                is Classification.Unknown -> {
                                    dismissQuietly()
                                    val msg = "Stopped (UNKNOWN_SCREEN): response did not match any known success text — no retry"
                                    driver.log("RUN STOPPED (${flow.id}): $msg\n${resultScreen.messageText}")
                                    return@coroutineScope stopPurchaseAndRun(
                                        purchaseIndex,
                                        StopReason.UNKNOWN_SCREEN,
                                        msg,
                                        resultScreen.messageText,
                                    )
                                }
                            }
                        } else {
                            // 3c. LIVE PURCHASE — Branch 2: PIN-BASED FLOWS (Telecel Cash / MTN MoMo)
                            driver.setSmsListening(true)
                            try {
                                val pinPromptScreen: UssdScreen = if (paymentClassification is Classification.PinPrompt) {
                                    paymentScreen
                                } else {
                                    val paymentLabel = network.paymentLabels[request.paymentMethod]
                                    if (paymentLabel.isNullOrBlank()) {
                                        dismissQuietly()
                                        val msg =
                                            "$prefix: expected PIN prompt or configured paymentLabel for '${request.paymentMethod}'"
                                        driver.log("RUN STOPPED (${flow.id}): $msg\n${paymentScreen.messageText}")
                                        return@coroutineScope stopPurchaseAndRun(
                                            purchaseIndex,
                                            StopReason.MENU_CHANGED,
                                            msg,
                                            paymentScreen.messageText,
                                        )
                                    }
                                    if (!paymentScreen.hasInputField) {
                                        dismissQuietly()
                                        val msg = "$prefix: payment menu has no input field"
                                        driver.log("RUN STOPPED (${flow.id}): $msg")
                                        return@coroutineScope stopPurchaseAndRun(
                                            purchaseIndex,
                                            StopReason.MENU_CHANGED,
                                            msg,
                                            paymentScreen.messageText,
                                        )
                                    }
                                    val paymentMatch = Matcher.match(parsedPayment, target = paymentLabel)
                                    val paymentOption = when (paymentMatch) {
                                        is MatchResult.MenuChanged -> {
                                            dismissQuietly()
                                            val msg =
                                                "$prefix: MENU_CHANGED (${paymentMatch.reason}) matching payment '$paymentLabel'"
                                            driver.log("RUN STOPPED (${flow.id}): $msg\n${paymentMatch.rawScreen}")
                                            return@coroutineScope stopPurchaseAndRun(
                                                purchaseIndex,
                                                StopReason.MENU_CHANGED,
                                                msg,
                                                paymentMatch.rawScreen,
                                            )
                                        }
                                        is MatchResult.Matched -> paymentMatch.option
                                    }

                                    driver.log(
                                        "RUN AT_PAYMENT (${flow.id} #$purchaseIndex): selecting '${paymentOption.label}' " +
                                            "(option '${paymentOption.number}') to open PIN prompt"
                                    )
                                    if (replySettleMs > 0) delay(replySettleMs)
                                    drainScreenAndDropEvents(inbox)

                                    if (!driver.reply(paymentOption.number)) {
                                        dismissQuietly()
                                        val msg = "$prefix: failed to select payment '${paymentOption.label}'"
                                        driver.log("RUN STOPPED (${flow.id}): $msg")
                                        return@coroutineScope stopPurchaseAndRun(
                                            purchaseIndex,
                                            StopReason.SESSION_DROPPED,
                                            msg,
                                            paymentScreen.messageText,
                                        )
                                    }

                                    val nextAfterPayChoice = when (
                                        val w = waitForNextUssdScreen(inbox, paymentScreen.messageText, screenTimeoutMs, flow.title)
                                    ) {
                                        is WaitOutcome.TimedOut -> {
                                            dismissQuietly()
                                            val msg = "$prefix: timed out waiting for PIN prompt"
                                            driver.log("RUN STOPPED (${flow.id}): $msg")
                                            return@coroutineScope stopPurchaseAndRun(purchaseIndex, StopReason.TIMEOUT, msg)
                                        }
                                        is WaitOutcome.SessionDropped -> {
                                            dismissQuietly()
                                            val msg = "$prefix: USSD session dropped before PIN prompt (${w.detail})"
                                            driver.log("RUN STOPPED (${flow.id}): $msg")
                                            return@coroutineScope stopPurchaseAndRun(purchaseIndex, StopReason.SESSION_DROPPED, msg)
                                        }
                                        is WaitOutcome.Received -> w.screen
                                    }

                                    logParsedScreen(++screenCounter, flow, nextAfterPayChoice)
                                    when (val c = ResultClassifier.classify(nextAfterPayChoice.messageText, network.patterns)) {
                                        is Classification.Failure -> {
                                            dismissQuietly()
                                            val reason = if (c.isInsufficientBalance) {
                                                StopReason.INSUFFICIENT_BALANCE
                                            } else {
                                                StopReason.REQUEST_FAILED
                                            }
                                            val msg = "$prefix: failed ('${c.matchedPattern}')"
                                            return@coroutineScope stopPurchaseAndRun(
                                                purchaseIndex,
                                                reason,
                                                msg,
                                                nextAfterPayChoice.messageText,
                                            )
                                        }
                                        is Classification.PinPrompt -> nextAfterPayChoice
                                        else -> {
                                            dismissQuietly()
                                            val msg = "$prefix: expected PIN prompt after selecting '${paymentOption.label}', got unknown screen"
                                            driver.log("RUN STOPPED (${flow.id}): $msg\n${nextAfterPayChoice.messageText}")
                                            return@coroutineScope stopPurchaseAndRun(
                                                purchaseIndex,
                                                StopReason.UNKNOWN_SCREEN,
                                                msg,
                                                nextAfterPayChoice.messageText,
                                            )
                                        }
                                    }
                                }

                                // --- HALT_FOR_PIN (Section 9 & 10: NEVER type, store, or log PIN) ---
                                driver.log(
                                    "HALT_FOR_PIN (${flow.id} #$purchaseIndex): waiting for owner to type PIN " +
                                        "in system USSD dialog (RK Buy never reads or types PIN)"
                                )
                                emitState(
                                    baseSnapshot(
                                        isRunning = true,
                                        phase = RunPhase.HALT_FOR_PIN,
                                        confirmed = confirmedCount,
                                        statusMessage = "$prefix: Enter your PIN in the phone's USSD dialog now",
                                        rawFinalText = pinPromptScreen.messageText,
                                    )
                                )
                                driver.onPinNeeded(flow.title, purchaseIndex, targetCount)

                                val pinWaitResult = awaitOwnerPinSubmission(
                                    inbox = inbox,
                                    pinPromptText = pinPromptScreen.messageText,
                                )
                                driver.onPinPromptCleared()

                                val initialPostPinEvent = when (pinWaitResult) {
                                    is PinSubmissionOutcome.TimedOutWithoutSubmission -> {
                                        dismissQuietly()
                                        val msg = "$prefix: timed out waiting for PIN entry (no PIN submitted)"
                                        driver.log("RUN STOPPED (${flow.id}): $msg")
                                        return@coroutineScope stopPurchaseAndRun(
                                            purchaseIndex,
                                            StopReason.TIMEOUT,
                                            msg,
                                            pinPromptScreen.messageText,
                                        )
                                    }
                                    is PinSubmissionOutcome.Submitted -> pinWaitResult.firstPostPinEvent
                                }

                                // Once PIN dialog advances/closes, the payment may have been charged!
                                purchaseSubmittedOrPinEntered = true

                                val smsWaitSec = request.smsConfirmationTimeoutSeconds.coerceIn(
                                    SettingsStore.MIN_SMS_TIMEOUT_SECONDS,
                                    SettingsStore.MAX_SMS_TIMEOUT_SECONDS,
                                )
                                val effectiveSmsTimeoutMs = smsConfirmationTimeoutOverrideMs ?: (smsWaitSec * 1_000L)
                                emitState(
                                    baseSnapshot(
                                        isRunning = true,
                                        phase = RunPhase.WAIT_RESULT,
                                        confirmed = confirmedCount,
                                        statusMessage = "$prefix: waiting for confirmation SMS / USSD (up to ${smsWaitSec} s)...",
                                    )
                                )

                                val pinConfirmOutcome = awaitPinFlowConfirmation(
                                    flow = flow,
                                    network = network,
                                    inbox = inbox,
                                    pinPromptText = pinPromptScreen.messageText,
                                    initialEvent = initialPostPinEvent,
                                    timeoutMs = effectiveSmsTimeoutMs,
                                    nextScreenNumber = { ++screenCounter },
                                )

                                when (pinConfirmOutcome) {
                                    is PinConfirmationOutcome.Confirmed -> {
                                        confirmedCount++
                                        purchaseSubmittedOrPinEntered = false
                                        currentAttemptRecorded = true
                                        recordConfirmedPurchase(
                                            runId = activeRunId,
                                            attemptIndex = purchaseIndex,
                                            bundleLabel = request.effectiveBundleLabel,
                                            unitPrice = unitPrice,
                                            paymentMethod = request.paymentMethod,
                                            rawText = pinConfirmOutcome.rawConfirmationText,
                                        )
                                        driver.log(
                                            "PURCHASE CONFIRMED ($confirmedCount of $targetCount, matched '${pinConfirmOutcome.matchedPattern}'):\n" +
                                                pinConfirmOutcome.rawConfirmationText
                                        )
                                        dismissQuietly()
                                        emitState(
                                            baseSnapshot(
                                                isRunning = confirmedCount < targetCount,
                                                phase = RunPhase.SUCCESS,
                                                confirmed = confirmedCount,
                                                statusMessage = "$confirmedCount of $targetCount confirmed",
                                                rawFinalText = pinConfirmOutcome.rawConfirmationText,
                                            )
                                        )
                                        if (confirmedCount < targetCount && cooldownMs > 0) {
                                            driver.log("RUN COOLDOWN (${flow.id}): waiting ${cooldownMs} ms before purchase ${purchaseIndex + 1}...")
                                            delay(cooldownMs)
                                        }
                                    }

                                    is PinConfirmationOutcome.Failed -> {
                                        dismissQuietly()
                                        val msg =
                                            "Stopped (${pinConfirmOutcome.stopReason}): matched '${pinConfirmOutcome.matchedPattern}' — no retry"
                                        driver.log("RUN STOPPED (${flow.id}): $msg\n${pinConfirmOutcome.rawText}")
                                        return@coroutineScope stopPurchaseAndRun(
                                            purchaseIndex,
                                            pinConfirmOutcome.stopReason,
                                            msg,
                                            pinConfirmOutcome.rawText,
                                        )
                                    }

                                    is PinConfirmationOutcome.Unconfirmed -> {
                                        dismissQuietly()
                                        driver.log(
                                            "RUN UNCONFIRMED (${flow.id} #$purchaseIndex): no positive confirmation " +
                                                "received within ${smsWaitSec} s. Latest text: " +
                                                (pinConfirmOutcome.latestObservedText ?: "(none)")
                                        )
                                        return@coroutineScope stopPurchaseAndRun(
                                            purchaseIndex,
                                            StopReason.UNCONFIRMED,
                                            UNCONFIRMED_WARNING_MESSAGE,
                                            pinConfirmOutcome.latestObservedText,
                                        )
                                    }
                                }
                            } finally {
                                driver.setSmsListening(false)
                                driver.onPinPromptCleared()
                            }
                        }
                    }

                    // All targetCount live purchases confirmed!
                    val finalRaw = _snapshot.value.rawFinalText
                    activeRunId?.let { id ->
                        historyRecorder?.finishRun(
                            runId = id,
                            finishedAtMillis = clockMillis(),
                            confirmedCount = confirmedCount,
                            outcome = RunOutcome.CONFIRMED,
                            stopReason = null,
                            rawFinalText = finalRaw,
                        )
                    }
                    val doneMsg = "Complete: $confirmedCount of $targetCount confirmed"
                    driver.log("RUN DONE (${flow.id}): $doneMsg")
                    emitState(
                        baseSnapshot(
                            isRunning = false,
                            phase = RunPhase.DONE,
                            confirmed = confirmedCount,
                            statusMessage = doneMsg,
                            rawFinalText = finalRaw,
                        )
                    )
                } finally {
                    driver.setSmsListening(false)
                    driver.onPinPromptCleared()
                    screenJob.cancel()
                    smsJob.cancel()
                    dropJob.cancel()
                }
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                driver.setSmsListening(false)
                driver.onPinPromptCleared()
                dismissQuietly()
                val wasInFlightAfterSubmit = purchaseSubmittedOrPinEntered && !currentAttemptRecorded
                val baseMsg = "Stopped by owner ($confirmedCount of $targetCount confirmed)"
                val msg = if (wasInFlightAfterSubmit) {
                    "$baseMsg — $UNCONFIRMED_WARNING_MESSAGE"
                } else {
                    baseMsg
                }
                driver.log("RUN USER_STOPPED (${flow.id}): $msg")
                val cancelOutcome = when {
                    wasInFlightAfterSubmit -> RunOutcome.UNCONFIRMED
                    request.dryRun -> RunOutcome.DRY_RUN
                    else -> RunOutcome.FAILED
                }
                if (!currentAttemptRecorded) {
                    recordAttemptAndFinishRun(
                        attemptIndex = currentPurchaseIndex,
                        attemptOutcome = cancelOutcome,
                        runOutcome = cancelOutcome,
                        stopReason = StopReason.USER_STOPPED,
                        rawText = _snapshot.value.rawFinalText,
                    )
                } else {
                    activeRunId?.let { id ->
                        historyRecorder?.finishRun(
                            runId = id,
                            finishedAtMillis = clockMillis(),
                            confirmedCount = confirmedCount,
                            outcome = cancelOutcome,
                            stopReason = StopReason.USER_STOPPED.name,
                            rawFinalText = _snapshot.value.rawFinalText,
                        )
                    }
                }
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

    private suspend fun recordConfirmedPurchase(
        runId: Long?,
        attemptIndex: Int,
        bundleLabel: String,
        unitPrice: Double?,
        paymentMethod: String,
        rawText: String,
    ) {
        if (runId == null || historyRecorder == null) return
        historyRecorder.recordPurchase(
            PurchaseEntity(
                runId = runId,
                index = attemptIndex,
                timestampMillis = clockMillis(),
                bundleLabel = bundleLabel,
                price = unitPrice,
                paymentMethod = paymentMethod,
                outcome = RunOutcome.CONFIRMED,
                stopReason = null,
                rawFinalText = rawText,
            )
        )
    }

    /**
     * Waits up to [pinEntryTimeoutMs] while the owner enters their PIN in the system USSD dialog.
     * Never calls `driver.reply()` and never inspects editable input nodes.
     */
    private suspend fun awaitOwnerPinSubmission(
        inbox: Channel<IncomingEvent>,
        pinPromptText: String,
    ): PinSubmissionOutcome {
        val pinTrimmed = pinPromptText.trim()
        val result = withTimeoutOrNull(pinEntryTimeoutMs) {
            var consecutiveClosedPolls = 0
            while (true) {
                val event = if (pinDialogPollMs > 0L) {
                    withTimeoutOrNull(pinDialogPollMs) { inbox.receive() }
                } else {
                    inbox.receive()
                }

                if (event == null) {
                    // Require two consecutive closed-window polls so a single IME animation frame
                    // never prematurely exits HALT_FOR_PIN while the owner is typing.
                    if (!driver.isDialogOpen()) {
                        consecutiveClosedPolls++
                        if (consecutiveClosedPolls >= 2) {
                            driver.log("HALT_FOR_PIN: PIN dialog closed; transitioning to WAIT_RESULT")
                            return@withTimeoutOrNull PinSubmissionOutcome.Submitted(null)
                        }
                    } else {
                        consecutiveClosedPolls = 0
                    }
                    continue
                }
                consecutiveClosedPolls = 0

                when (event) {
                    is IncomingEvent.Dropped -> {
                        driver.log("HALT_FOR_PIN: PIN dialog ended (${event.reason}); transitioning to WAIT_RESULT")
                        return@withTimeoutOrNull PinSubmissionOutcome.Submitted(null)
                    }
                    is IncomingEvent.Sms -> {
                        driver.log("HALT_FOR_PIN: SMS arrived; transitioning to WAIT_RESULT")
                        return@withTimeoutOrNull PinSubmissionOutcome.Submitted(event)
                    }
                    is IncomingEvent.Screen -> {
                        val s = event.screen
                        if (s.isProgress) {
                            driver.log("HALT_FOR_PIN: USSD progress dialog seen (owner submitted PIN)")
                            return@withTimeoutOrNull PinSubmissionOutcome.Submitted(null)
                        }
                        if (s.messageText.trim() != pinTrimmed) {
                            driver.log("HALT_FOR_PIN: post-PIN USSD screen arrived; transitioning to WAIT_RESULT")
                            return@withTimeoutOrNull PinSubmissionOutcome.Submitted(event)
                        }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            PinSubmissionOutcome.TimedOutWithoutSubmission
        }
        return result ?: PinSubmissionOutcome.TimedOutWithoutSubmission
    }

    /**
     * Listens concurrently to USSD screens AND [IncomingEvent.Sms] for up to [timeoutMs] after
     * the owner submits their PIN.
     *
     * Section 9 rule: interim USSD messages such as `"your request will be processed shortly"` are
     * dismissed and NOT counted as success; only a positive `patterns.success` match counts!
     */
    private suspend fun awaitPinFlowConfirmation(
        flow: FlowDefinition,
        network: NetworkCatalog,
        inbox: Channel<IncomingEvent>,
        pinPromptText: String,
        initialEvent: IncomingEvent?,
        timeoutMs: Long,
        nextScreenNumber: () -> Int,
    ): PinConfirmationOutcome {
        val pinTrimmed = pinPromptText.trim()
        var pendingFirst: IncomingEvent? = initialEvent
        var latestObservedText: String? = null

        val outcome = withTimeoutOrNull(timeoutMs) {
            while (true) {
                val event = if (pendingFirst != null) {
                    val e = pendingFirst!!
                    pendingFirst = null
                    e
                } else {
                    inbox.receive()
                }

                when (event) {
                    is IncomingEvent.Dropped -> {
                        // Expected for PIN flows: USSD closes while carrier sends confirmation SMS.
                        driver.log("WAIT_RESULT (${flow.id}): USSD dialog closed; continuing to wait for confirmation SMS...")
                    }

                    is IncomingEvent.Screen -> {
                        val screen = event.screen
                        if (screen.isProgress) {
                            val firstLine = screen.messageText.lineSequence().firstOrNull().orEmpty()
                            driver.log("WAIT_RESULT (${flow.id}): loading dialog ('$firstLine'), waiting...")
                            continue
                        }
                        if (screen.messageText.trim() == pinTrimmed) {
                            continue
                        }
                        logParsedScreen(nextScreenNumber(), flow, screen)

                        when (val c = ResultClassifier.classify(screen.messageText, network.patterns)) {
                            is Classification.Success -> {
                                return@withTimeoutOrNull PinConfirmationOutcome.Confirmed(
                                    matchedPattern = c.matchedPattern,
                                    rawConfirmationText = screen.messageText,
                                )
                            }
                            is Classification.Failure -> {
                                val reason = if (c.isInsufficientBalance) {
                                    StopReason.INSUFFICIENT_BALANCE
                                } else {
                                    StopReason.REQUEST_FAILED
                                }
                                return@withTimeoutOrNull PinConfirmationOutcome.Failed(
                                    stopReason = reason,
                                    matchedPattern = c.matchedPattern,
                                    rawText = screen.messageText,
                                )
                            }
                            is Classification.PinPrompt -> {
                                return@withTimeoutOrNull PinConfirmationOutcome.Failed(
                                    stopReason = StopReason.REQUEST_FAILED,
                                    matchedPattern = c.matchedPattern,
                                    rawText = screen.messageText,
                                )
                            }
                            is Classification.Unknown -> {
                                latestObservedText = screen.messageText
                                driver.log(
                                    "WAIT_RESULT (${flow.id}): interim USSD screen (not a confirmation; " +
                                        "continuing to wait for SMS):\n${screen.messageText}"
                                )
                                if (!screen.hasInputField) {
                                    dismissQuietly()
                                }
                            }
                        }
                    }

                    is IncomingEvent.Sms -> {
                        val sms = event.sms
                        when (val c = ResultClassifier.classify(sms.body, network.patterns)) {
                            is Classification.Success -> {
                                driver.log(
                                    "WAIT_RESULT (${flow.id}): SMS confirmation matched '${c.matchedPattern}' " +
                                        "(from=${sms.sender}):\n${sms.body}"
                                )
                                return@withTimeoutOrNull PinConfirmationOutcome.Confirmed(
                                    matchedPattern = c.matchedPattern,
                                    rawConfirmationText = sms.body,
                                )
                            }
                            is Classification.Failure -> {
                                val reason = if (c.isInsufficientBalance) {
                                    StopReason.INSUFFICIENT_BALANCE
                                } else {
                                    StopReason.REQUEST_FAILED
                                }
                                driver.log(
                                    "WAIT_RESULT (${flow.id}): SMS failure matched '${c.matchedPattern}' " +
                                        "(from=${sms.sender}):\n${sms.body}"
                                )
                                return@withTimeoutOrNull PinConfirmationOutcome.Failed(
                                    stopReason = reason,
                                    matchedPattern = c.matchedPattern,
                                    rawText = sms.body,
                                )
                            }
                            is Classification.Unknown, is Classification.PinPrompt -> {
                                latestObservedText = sms.body
                                driver.log(
                                    "WAIT_RESULT (${flow.id}): SMS from '${sms.sender}' did not match known " +
                                        "success/failure patterns; continuing to wait:\n${sms.body}"
                                )
                            }
                        }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            PinConfirmationOutcome.Unconfirmed(latestObservedText)
        }

        return outcome ?: PinConfirmationOutcome.Unconfirmed(latestObservedText)
    }

    private suspend fun navigateMenuStep(
        request: RunRequest,
        purchaseIndex: Int,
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
        stopAndRecord: suspend (Int, StopReason, String, String?, List<MenuOption>) -> RunSnapshot,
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

            val screen = when (val w = waitForNextUssdScreen(inbox, lastRaw, screenTimeoutMs, flow.title)) {
                is WaitOutcome.TimedOut -> {
                    dismissQuietly()
                    val msg = "$stepDesc: timed out waiting for USSD menu"
                    driver.log("RUN STOPPED (${flow.id}): $msg")
                    return StepOutcome.Stopped(
                        stopAndRecord(purchaseIndex, StopReason.TIMEOUT, msg, null, emptyList())
                    )
                }
                is WaitOutcome.SessionDropped -> {
                    dismissQuietly()
                    val msg = "$stepDesc: USSD session dropped (${w.detail})"
                    driver.log("RUN STOPPED (${flow.id}): $msg")
                    return StepOutcome.Stopped(
                        stopAndRecord(purchaseIndex, StopReason.SESSION_DROPPED, msg, null, emptyList())
                    )
                }
                is WaitOutcome.Received -> w.screen
            }

            val parsed = logParsedScreen(nextScreenNumber(), flow, screen)

            checkPrePaymentClassifier(
                purchaseIndex = purchaseIndex,
                network = network,
                flow = flow,
                screen = screen,
                stopAndRecord = { idx, reason, msg, raw ->
                    stopAndRecord(idx, reason, msg, raw, emptyList())
                },
            )?.let { return StepOutcome.Stopped(it) }

            if (!screen.hasInputField) {
                dismissQuietly()
                val msg = "$stepDesc: USSD dialog has no input field"
                driver.log("RUN STOPPED (${flow.id}): $msg")
                return StepOutcome.Stopped(
                    stopAndRecord(
                        purchaseIndex,
                        StopReason.UNKNOWN_SCREEN,
                        msg,
                        screen.messageText,
                        emptyList(),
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
                    drainScreenAndDropEvents(inbox)

                    if (!driver.reply(opt.number)) {
                        dismissQuietly()
                        val msg = "$stepDesc: failed to reply '${opt.number}'"
                        driver.log("RUN STOPPED (${flow.id}): $msg")
                        return StepOutcome.Stopped(
                            stopAndRecord(
                                purchaseIndex,
                                StopReason.SESSION_DROPPED,
                                msg,
                                screen.messageText,
                                emptyList(),
                            )
                        )
                    }
                    return StepOutcome.Selected(lastRawScreen = screen.messageText)
                }

                is MatchResult.MenuChanged -> {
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
                        drainScreenAndDropEvents(inbox)

                        if (!driver.reply(pageToken)) {
                            dismissQuietly()
                            val msg = "$stepDesc: pagination reply('$pageToken') failed"
                            driver.log("RUN STOPPED (${flow.id}): $msg")
                            return StepOutcome.Stopped(
                                stopAndRecord(
                                    purchaseIndex,
                                    StopReason.SESSION_DROPPED,
                                    msg,
                                    screen.messageText,
                                    emptyList(),
                                )
                            )
                        }
                        lastRaw = screen.messageText
                        continue
                    }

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
                            stopAndRecord(
                                purchaseIndex,
                                StopReason.MENU_CHANGED,
                                msg,
                                matchResult.rawScreen,
                                matchResult.matches,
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
                        stopAndRecord(
                            purchaseIndex,
                            StopReason.MENU_CHANGED,
                            msg,
                            matchResult.rawScreen,
                            emptyList(),
                        )
                    )
                }
            }
        }
    }

    private suspend fun checkPrePaymentClassifier(
        purchaseIndex: Int,
        network: NetworkCatalog,
        flow: FlowDefinition,
        screen: UssdScreen,
        stopAndRecord: suspend (Int, StopReason, String, String?) -> RunSnapshot,
    ): RunSnapshot? {
        return when (val c = ResultClassifier.classify(screen.messageText, network.patterns)) {
            is Classification.PinPrompt -> {
                dismissQuietly()
                val msg = "Safety stop: unexpected PIN prompt during menu navigation — stopped without typing"
                driver.log("SAFETY STOP (${flow.id}): $msg\n${screen.messageText}")
                stopAndRecord(purchaseIndex, StopReason.UNKNOWN_SCREEN, msg, screen.messageText)
            }
            is Classification.Failure -> {
                dismissQuietly()
                val reason = if (c.isInsufficientBalance) StopReason.INSUFFICIENT_BALANCE else StopReason.REQUEST_FAILED
                val msg = "Stopped ($reason): matched '${c.matchedPattern}'"
                driver.log("RUN STOPPED (${flow.id}): $msg\n${screen.messageText}")
                stopAndRecord(purchaseIndex, reason, msg, screen.messageText)
            }
            is Classification.Success, is Classification.Unknown -> null
        }
    }

    /** Drains stale Screen/Dropped events before sending a new reply, while preserving any buffered SMS. */
    private fun drainScreenAndDropEvents(inbox: Channel<IncomingEvent>) {
        val preservedSms = mutableListOf<IncomingEvent.Sms>()
        while (true) {
            val item = inbox.tryReceive().getOrNull() ?: break
            if (item is IncomingEvent.Sms) preservedSms.add(item)
        }
        preservedSms.forEach { inbox.trySend(it) }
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

    private suspend fun waitForNextUssdScreen(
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
                    is IncomingEvent.Sms -> {
                        // Ignore SMS events while navigating USSD menus prior to HALT_FOR_PIN / WAIT_RESULT.
                        continue
                    }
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
