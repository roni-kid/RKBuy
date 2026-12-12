package com.rkbuy.flow

import com.rkbuy.ussd.UssdScreen
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Abstract USSD transport so [DryRunRunner] is 100% testable in pure JVM unit tests
 * without Android framework mocks, and contains zero carrier-specific details.
 */
interface UssdDriver {
    val screens: Flow<UssdScreen>
    suspend fun dial(dialCode: String): Boolean
    suspend fun reply(text: String): Boolean
    suspend fun dismiss(): Boolean
    suspend fun isDialogOpen(): Boolean
    fun log(message: String)
}

enum class DryRunStopReason {
    INVALID_AMOUNT,
    MISSING_BUNDLE_SELECTION,
    DIAL_FAILED,
    PIN_PROMPT_DETECTED,
    FAILURE_SCREEN,
    MENU_CHANGED,
    UNEXPECTED_SCREEN,
    TIMEOUT,
    USER_STOPPED,
}

sealed interface DryRunOutcome {
    /**
     * Golden dry-run completion: navigated every menu up to the payment/confirmation screen
     * and cancelled (`dismiss()`) without making any payment.
     */
    data class ReachedPaymentAndCancelled(
        val paymentScreenText: String,
        val dismissed: Boolean,
    ) : DryRunOutcome

    /** Stopped cleanly before reaching payment (and cancelled any open USSD dialog). */
    data class Stopped(
        val reason: DryRunStopReason,
        val detail: String,
        val rawScreen: String? = null,
    ) : DryRunOutcome
}

/**
 * Catalog-driven Dry Run runner (Phase 3, Sections 6, 8, 10, 12, 13).
 *
 * Rules:
 * - Zero Telecel or MTN specifics in code: every dial code, menu label, bundle, amount range,
 *   include/exclude filter, and text pattern comes from [FlowDefinition] and [PatternSet].
 * - Bounded forward pagination (up to [maxForwardPages] = 3 pages) when [Matcher] reports
 *   [FailureReason.NO_MATCH] and [ParsedScreen.nextPageReply] is non-null.
 * - Immediately halts without typing if a PIN prompt (`patterns.pin` or `"pin"`) appears.
 * - Hard-stops on the post-bundle payment/confirmation screen, logs `DRY RUN REACHED PAYMENT SCREEN`,
 *   and ALWAYS calls [UssdDriver.dismiss] — never selects a payment method or submits a purchase.
 */
class DryRunRunner(
    private val driver: UssdDriver,
    private val maxForwardPages: Int = DEFAULT_MAX_FORWARD_PAGES,
    private val screenTimeoutMs: Long = DEFAULT_SCREEN_TIMEOUT_MS,
    private val replySettleMs: Long = DEFAULT_REPLY_SETTLE_MS,
    private val paymentPreviewMs: Long = DEFAULT_PAYMENT_PREVIEW_MS,
    private val dismissVerifyMs: Long = DEFAULT_DISMISS_VERIFY_MS,
) {
    companion object {
        const val DEFAULT_MAX_FORWARD_PAGES = 3
        const val DEFAULT_SCREEN_TIMEOUT_MS = 20_000L
        const val DEFAULT_REPLY_SETTLE_MS = 250L
        const val DEFAULT_PAYMENT_PREVIEW_MS = 1_500L
        const val DEFAULT_DISMISS_VERIFY_MS = 2_500L
    }

    private sealed interface StepResult {
        data class Completed(val lastRawScreen: String) : StepResult
        data class Halted(val outcome: DryRunOutcome.Stopped) : StepResult
    }

    suspend fun run(
        flow: FlowDefinition,
        patterns: PatternSet,
        allowedDialCodes: Set<String>,
        selectedBundle: BundleOption? = null,
        amountInput: String? = null,
        onProgress: (String) -> Unit = {},
    ): DryRunOutcome {
        // 1. Pre-dial validation (never dial if parameters or code are invalid).
        if (flow.dial.isBlank() || flow.dial !in allowedDialCodes) {
            val detail = "Dial code '${flow.dial}' is not permitted by catalog.json"
            driver.log("DRY RUN BLOCKED (${flow.id}): $detail")
            return DryRunOutcome.Stopped(DryRunStopReason.DIAL_FAILED, detail)
        }

        if (flow.bundles.isNotEmpty()) {
            if (selectedBundle == null || selectedBundle !in flow.bundles) {
                val detail = "A valid bundle must be selected for '${flow.title}'"
                driver.log("DRY RUN BLOCKED (${flow.id}): $detail")
                return DryRunOutcome.Stopped(DryRunStopReason.MISSING_BUNDLE_SELECTION, detail)
            }
        } else if (flow.include.isEmpty()) {
            val detail = "Flow '${flow.id}' defines neither bundles nor include filters"
            driver.log("DRY RUN BLOCKED (${flow.id}): $detail")
            return DryRunOutcome.Stopped(DryRunStopReason.MENU_CHANGED, detail)
        }

        val validatedAmount: String? = if (flow.amountInput != null) {
            val valid = flow.amountInput.validate(amountInput)
            if (valid == null) {
                val detail =
                    "Amount '${amountInput.orEmpty()}' is outside allowed range " +
                        "${flow.amountInput.minDisplay}..${flow.amountInput.maxDisplay}"
                driver.log("DRY RUN BLOCKED (${flow.id}): $detail")
                return DryRunOutcome.Stopped(DryRunStopReason.INVALID_AMOUNT, detail)
            }
            valid
        } else {
            null
        }

        return coroutineScope {
            val inbox = Channel<UssdScreen>(Channel.BUFFERED)
            val collectorJob = launch(start = CoroutineStart.UNDISPATCHED) {
                driver.screens.collect { screen -> inbox.trySend(screen) }
            }
            try {
                executeSession(
                    flow = flow,
                    patterns = patterns,
                    selectedBundle = selectedBundle,
                    validatedAmount = validatedAmount,
                    inbox = inbox,
                    onProgress = onProgress,
                )
            } finally {
                collectorJob.cancel()
            }
        }
    }

    private suspend fun executeSession(
        flow: FlowDefinition,
        patterns: PatternSet,
        selectedBundle: BundleOption?,
        validatedAmount: String?,
        inbox: Channel<UssdScreen>,
        onProgress: (String) -> Unit,
    ): DryRunOutcome {
        while (inbox.tryReceive().isSuccess) {}

        driver.log("DRY RUN START: flow='${flow.id}' ('${flow.title}') dial=${flow.dial} — NO PAYMENT WILL BE MADE")
        onProgress("Dialing ${flow.dial} (${flow.title})...")
        if (!driver.dial(flow.dial)) {
            val detail = "Failed to start USSD call for ${flow.dial}"
            driver.log("DRY RUN FAILED (${flow.id}): $detail")
            return DryRunOutcome.Stopped(DryRunStopReason.DIAL_FAILED, detail)
        }

        var lastRawScreen: String? = null
        var screenCounter = 0

        // 2. Navigate each menu step in flow.steps.
        for ((index, step) in flow.steps.withIndex()) {
            val stepLabel = "Step ${index + 1}/${flow.steps.size} ('${step.match}')"
            val res = selectOptionWithPaging(
                flow = flow,
                patterns = patterns,
                inbox = inbox,
                stepLabel = stepLabel,
                target = step.match,
                include = emptyList(),
                exclude = step.exclude,
                previousRawScreen = lastRawScreen,
                nextScreenNumber = { ++screenCounter },
                onProgress = onProgress,
            )
            when (res) {
                is StepResult.Halted -> return res.outcome
                is StepResult.Completed -> lastRawScreen = res.lastRawScreen
            }
        }

        // 3. Optional amount input step (e.g. Flexi amount prompt).
        if (validatedAmount != null) {
            onProgress("Waiting for amount prompt (${flow.title})...")
            val amountScreen = waitForActionableScreen(inbox, lastRawScreen, flow.title, onProgress)
            if (amountScreen == null) {
                return stopAndDismiss(
                    flow = flow,
                    reason = DryRunStopReason.TIMEOUT,
                    detail = "Timed out waiting for amount input screen",
                    rawScreen = null,
                )
            }
            logReceivedScreen(++screenCounter, flow, amountScreen)

            checkPinOrFailure(flow, patterns, amountScreen)?.let { return it }

            if (!amountScreen.hasInputField) {
                return stopAndDismiss(
                    flow = flow,
                    reason = DryRunStopReason.UNEXPECTED_SCREEN,
                    detail = "Expected amount input field, but USSD screen had no input box",
                    rawScreen = amountScreen.messageText,
                )
            }

            driver.log("DRY RUN AMOUNT (${flow.id}): entering validated amount '$validatedAmount'")
            onProgress("Entering amount $validatedAmount...")
            if (replySettleMs > 0) delay(replySettleMs)
            while (inbox.tryReceive().isSuccess) {}

            if (!driver.reply(validatedAmount)) {
                return stopAndDismiss(
                    flow = flow,
                    reason = DryRunStopReason.UNEXPECTED_SCREEN,
                    detail = "reply('$validatedAmount') failed on amount input screen",
                    rawScreen = amountScreen.messageText,
                )
            }
            lastRawScreen = amountScreen.messageText
        }

        // 4. Bundle selection step (explicit bundle match OR include/exclude filter).
        val bundleStepLabel = if (selectedBundle != null) {
            "Bundle ('${selectedBundle.match}')"
        } else {
            "Bundle filter (include=${flow.include}, exclude=${flow.exclude})"
        }
        val bundleRes = selectOptionWithPaging(
            flow = flow,
            patterns = patterns,
            inbox = inbox,
            stepLabel = bundleStepLabel,
            target = selectedBundle?.match,
            include = flow.include,
            exclude = flow.exclude,
            previousRawScreen = lastRawScreen,
            nextScreenNumber = { ++screenCounter },
            onProgress = onProgress,
        )
        when (bundleRes) {
            is StepResult.Halted -> return bundleRes.outcome
            is StepResult.Completed -> lastRawScreen = bundleRes.lastRawScreen
        }

        // 5. DRY RUN HARD STOP AT PAYMENT SCREEN:
        // Wait for the post-bundle screen, log it, and ALWAYS cancel (never select payment or type PIN).
        onProgress("Waiting for payment screen (will cancel automatically)...")
        val paymentScreen = waitForActionableScreen(inbox, lastRawScreen, flow.title, onProgress)
        if (paymentScreen == null) {
            return stopAndDismiss(
                flow = flow,
                reason = DryRunStopReason.TIMEOUT,
                detail = "Timed out waiting for payment/confirmation screen after bundle selection",
                rawScreen = null,
            )
        }

        logReceivedScreen(++screenCounter, flow, paymentScreen)

        // If carrier rejected the bundle selection with a known failure text, report FAILURE_SCREEN.
        val failureMatch = findFailurePattern(paymentScreen.messageText, patterns)
        if (failureMatch != null) {
            return stopAndDismiss(
                flow = flow,
                reason = DryRunStopReason.FAILURE_SCREEN,
                detail = "Failure pattern '$failureMatch' matched after bundle selection",
                rawScreen = paymentScreen.messageText,
            )
        }

        driver.log(
            "DRY RUN REACHED PAYMENT SCREEN (${flow.id} / '${flow.title}') — " +
                "stopping before payment and cancelling:\n${paymentScreen.messageText}"
        )
        onProgress("Payment screen reached — cancelling (no payment will be made)...")

        if (paymentPreviewMs > 0) {
            delay(paymentPreviewMs)
        }

        // ALWAYS cancel — NEVER reply on the payment screen!
        val dismissed = driver.dismiss()
        val closed = waitUntilClosed()
        driver.log(
            "DRY RUN COMPLETE (${flow.id}): reached payment screen and cancelled " +
                "(dismiss()=$dismissed, dialogClosed=$closed)"
        )
        return DryRunOutcome.ReachedPaymentAndCancelled(
            paymentScreenText = paymentScreen.messageText,
            dismissed = dismissed,
        )
    }

    private suspend fun selectOptionWithPaging(
        flow: FlowDefinition,
        patterns: PatternSet,
        inbox: Channel<UssdScreen>,
        stepLabel: String,
        target: String?,
        include: List<String>,
        exclude: List<String>,
        previousRawScreen: String?,
        nextScreenNumber: () -> Int,
        onProgress: (String) -> Unit,
    ): StepResult {
        var forwardPagesUsed = 0
        var lastRaw = previousRawScreen

        while (true) {
            onProgress("$stepLabel: waiting for menu...")
            val screen = waitForActionableScreen(inbox, lastRaw, flow.title, onProgress)
            if (screen == null) {
                return StepResult.Halted(
                    stopAndDismiss(
                        flow = flow,
                        reason = DryRunStopReason.TIMEOUT,
                        detail = "Timed out waiting for menu on $stepLabel",
                        rawScreen = null,
                    )
                )
            }

            val parsed = logReceivedScreen(nextScreenNumber(), flow, screen)

            checkPinOrFailure(flow, patterns, screen)?.let {
                return StepResult.Halted(it)
            }

            if (!screen.hasInputField) {
                return StepResult.Halted(
                    stopAndDismiss(
                        flow = flow,
                        reason = DryRunStopReason.UNEXPECTED_SCREEN,
                        detail = "USSD dialog on $stepLabel has no input field",
                        rawScreen = screen.messageText,
                    )
                )
            }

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
                        "DRY RUN MATCH (${flow.id} - $stepLabel, page ${forwardPagesUsed + 1}): " +
                            "-> option '${opt.number}' ('${opt.label}')"
                    )
                    onProgress("$stepLabel: selecting '${opt.label}' (${opt.number})...")
                    if (replySettleMs > 0) delay(replySettleMs)
                    while (inbox.tryReceive().isSuccess) {}

                    if (!driver.reply(opt.number)) {
                        return StepResult.Halted(
                            stopAndDismiss(
                                flow = flow,
                                reason = DryRunStopReason.UNEXPECTED_SCREEN,
                                detail = "reply('${opt.number}') failed on $stepLabel",
                                rawScreen = screen.messageText,
                            )
                        )
                    }
                    return StepResult.Completed(lastRawScreen = screen.messageText)
                }

                is MatchResult.MenuChanged -> {
                    val canPageForward = matchResult.reason == FailureReason.NO_MATCH &&
                        matchResult.nextPageReply != null &&
                        forwardPagesUsed < maxForwardPages

                    if (canPageForward) {
                        val pageToken = matchResult.nextPageReply!!
                        forwardPagesUsed++
                        driver.log(
                            "DRY RUN PAGINATION (${flow.id} - $stepLabel): option not on current page; " +
                                "paging forward ($forwardPagesUsed/$maxForwardPages) with '$pageToken'"
                        )
                        onProgress("$stepLabel: paging forward ($forwardPagesUsed/$maxForwardPages)...")
                        if (replySettleMs > 0) delay(replySettleMs)
                        while (inbox.tryReceive().isSuccess) {}

                        if (!driver.reply(pageToken)) {
                            return StepResult.Halted(
                                stopAndDismiss(
                                    flow = flow,
                                    reason = DryRunStopReason.UNEXPECTED_SCREEN,
                                    detail = "Pagination reply('$pageToken') failed on $stepLabel",
                                    rawScreen = screen.messageText,
                                )
                            )
                        }
                        lastRaw = screen.messageText
                        continue
                    }

                    val candidatesText = if (matchResult.matches.isEmpty()) {
                        "none"
                    } else {
                        matchResult.matches.joinToString(" | ") { "${it.number}='${it.label}'" }
                    }
                    val pageNote = if (forwardPagesUsed > 0) " after $forwardPagesUsed forward page(s)" else ""
                    val detail = "MENU_CHANGED (${matchResult.reason}) on $stepLabel$pageNote; candidates=[$candidatesText]"
                    driver.log(
                        "DRY RUN STOPPED WITH MENU_CHANGED (${flow.id}): $detail\n" +
                            "  all parsed options: ${parsed.options.joinToString(" | ") { "${it.number}='${it.label}'" }}\n" +
                            "  raw screen:\n${matchResult.rawScreen}"
                    )
                    return StepResult.Halted(
                        stopAndDismiss(
                            flow = flow,
                            reason = DryRunStopReason.MENU_CHANGED,
                            detail = detail,
                            rawScreen = matchResult.rawScreen,
                        )
                    )
                }
            }
        }
    }

    private suspend fun checkPinOrFailure(
        flow: FlowDefinition,
        patterns: PatternSet,
        screen: UssdScreen,
    ): DryRunOutcome.Stopped? {
        if (isPinScreen(screen.messageText, patterns)) {
            driver.log(
                "SAFETY STOP (${flow.id}): PIN prompt detected during dry run — " +
                    "stopping immediately without typing:\n${screen.messageText}"
            )
            return stopAndDismiss(
                flow = flow,
                reason = DryRunStopReason.PIN_PROMPT_DETECTED,
                detail = "PIN prompt detected — stopped immediately without typing",
                rawScreen = screen.messageText,
            )
        }

        val failure = findFailurePattern(screen.messageText, patterns)
        if (failure != null) {
            driver.log(
                "DRY RUN STOPPED (${flow.id}): failure pattern '$failure' matched:\n${screen.messageText}"
            )
            return stopAndDismiss(
                flow = flow,
                reason = DryRunStopReason.FAILURE_SCREEN,
                detail = "Matched failure pattern '$failure'",
                rawScreen = screen.messageText,
            )
        }
        return null
    }

    private fun isPinScreen(text: String, patterns: PatternSet): Boolean =
        patterns.pin.any { it.isNotBlank() && text.contains(it, ignoreCase = true) } ||
            text.contains("pin", ignoreCase = true)

    private fun findFailurePattern(text: String, patterns: PatternSet): String? =
        patterns.failure.firstOrNull { it.isNotBlank() && text.contains(it, ignoreCase = true) }

    private fun logReceivedScreen(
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

    private suspend fun waitForActionableScreen(
        inbox: Channel<UssdScreen>,
        previousRawScreen: String?,
        flowTitle: String,
        onProgress: (String) -> Unit,
    ): UssdScreen? = withTimeoutOrNull(screenTimeoutMs) {
        val prevTrimmed = previousRawScreen?.trim()
        while (true) {
            val screen = inbox.receive()
            if (screen.isProgress) {
                val firstLine = screen.messageText.lineSequence().firstOrNull().orEmpty()
                driver.log("DRY RUN: loading dialog ('$firstLine'), waiting...")
                onProgress("USSD loading ($flowTitle)...")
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

    private suspend fun stopAndDismiss(
        flow: FlowDefinition,
        reason: DryRunStopReason,
        detail: String,
        rawScreen: String?,
    ): DryRunOutcome.Stopped {
        val dismissed = driver.dismiss()
        val closed = waitUntilClosed()
        driver.log("DRY RUN HALTED (${flow.id}): reason=$reason — $detail (dismiss()=$dismissed, dialogClosed=$closed)")
        return DryRunOutcome.Stopped(reason = reason, detail = detail, rawScreen = rawScreen)
    }

    private suspend fun waitUntilClosed(): Boolean {
        if (dismissVerifyMs <= 0L) return !driver.isDialogOpen()
        val deadline = System.currentTimeMillis() + dismissVerifyMs
        while (System.currentTimeMillis() < deadline) {
            if (!driver.isDialogOpen()) return true
            delay(150L)
        }
        return !driver.isDialogOpen()
    }
}
