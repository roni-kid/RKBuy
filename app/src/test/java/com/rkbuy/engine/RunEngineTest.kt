package com.rkbuy.engine

import com.rkbuy.flow.CatalogTest
import com.rkbuy.flow.MenuOption
import com.rkbuy.flow.RealDeviceScreens
import com.rkbuy.ussd.UssdDriver
import com.rkbuy.ussd.UssdScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunEngineTest {

    /**
     * Scripted multi-session USSD fake driver:
     * - [sessions] holds one entry per `dial()` call (`Pair(onDialScreens, listOfOnReplyBatches)`).
     * - If a reply batch is empty, no screen is emitted (simulating a timeout!).
     * - If [dropAfterReplyIndex] matches a reply index, emits a session drop signal.
     */
    private class ScriptedUssdDriver(
        private val sessions: List<SessionScript>,
    ) : UssdDriver {

        data class SessionScript(
            val onDial: List<UssdScreen>,
            val onReplies: List<List<UssdScreen>> = emptyList(),
            val dropAfterReplyIndex: Int? = null,
            val blockOnDialSignal: CompletableDeferred<Unit>? = null,
        )

        private val screenBus = MutableSharedFlow<UssdScreen>(
            replay = 0,
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        private val dropBus = MutableSharedFlow<String>(
            replay = 0,
            extraBufferCapacity = 8,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

        override val screens: Flow<UssdScreen> get() = screenBus
        override val sessionDrops: Flow<String> get() = dropBus

        val actions = mutableListOf<String>()
        val logs = mutableListOf<String>()

        private var dialCount = 0
        private var currentSession: SessionScript? = null
        private var replyIndexInSession = 0
        private var dialogOpen = false

        override suspend fun dial(dialCode: String): Boolean {
            actions.add("DIAL:$dialCode")
            val script = sessions.getOrNull(dialCount++) ?: return false
            currentSession = script
            replyIndexInSession = 0
            dialogOpen = true
            script.onDial.forEach { screenBus.tryEmit(it) }
            script.blockOnDialSignal?.complete(Unit)
            return true
        }

        override suspend fun reply(text: String): Boolean {
            actions.add("REPLY:$text")
            val script = currentSession ?: return false
            val idx = replyIndexInSession++
            if (script.dropAfterReplyIndex == idx) {
                dialogOpen = false
                dropBus.tryEmit("dialog dismissed unexpectedly")
                return true
            }
            script.onReplies.getOrNull(idx).orEmpty().forEach { screenBus.tryEmit(it) }
            return true
        }

        override suspend fun dismiss(): Boolean {
            actions.add("DISMISS")
            dialogOpen = false
            return true
        }

        override suspend fun isDialogOpen(): Boolean = dialogOpen

        override fun log(message: String) {
            logs.add(message)
        }
    }

    companion object {
        private const val TELECEL_NIGHT_KING_BUNDLES = """Night King Bundles
1. 4.02GB (GHS 2)
2. 10.03GB (GHS 3)
0. Back"""

        // Exact Telecel payment screen captured on the owner's Galaxy A25 5G in Phase 3:
        private const val TELECEL_REAL_PAYMENT_SCREEN = """1. Pay with Airtime
2. Pay with Telecel Cash
0. Back"""

        // Exact MTN Screen 3 captured on the owner's Galaxy A25 5G in Phase 3:
        private const val MTN_REAL_PORTAL_SCREEN_3 = """Welcome to the Bundle Portal
1. Data Bundle
2. Midnight Bundles
3. Kokrokoo Bundle
#. More"""

        // Exact Telecel *530# M4M offers captured on the owner's Galaxy A25 5G in Phase 3:
        private const val TELECEL_REAL_M4M_SCREEN = """Made 4 Me
1. 16.8GB @GHs26 5days
2. 19.4GB @GHs30 7days
3. 2.5GB + 30 mins @GHs10
4. 100 mins @GHs5
0. Back"""
    }

    private fun menuScreen(text: String, hasInput: Boolean = true) = UssdScreen(
        packageName = "com.android.phone",
        windowClass = "android.app.AlertDialog",
        messageText = text,
        hasInputField = hasInput,
        buttons = if (hasInput) listOf("Cancel", "Send") else listOf("OK"),
        isProgress = false,
        screenInteractive = true,
        keyguardLocked = false,
    )

    private fun progressScreen() = UssdScreen(
        packageName = "com.android.phone",
        windowClass = "android.app.ProgressDialog",
        messageText = "USSD code running…",
        hasInputField = false,
        buttons = emptyList(),
        isProgress = true,
        screenInteractive = true,
        keyguardLocked = false,
    )

    private fun fastEngine(
        driver: UssdDriver,
        screenTimeoutMs: Long = 200L,
        resultTimeoutMs: Long = 200L,
        onSnapshot: (RunSnapshot) -> Unit = {},
    ) = RunEngine(
        driver = driver,
        maxForwardPages = 3,
        screenTimeoutMs = screenTimeoutMs,
        resultTimeoutMs = resultTimeoutMs,
        replySettleMs = 0L,
        paymentPreviewMs = 0L,
        cooldownMs = 0L,
        dismissVerifyMs = 0L,
        onSnapshot = onSnapshot,
    )

    private fun telecelNightKingSession(finalResultScreen: UssdScreen?): ScriptedUssdDriver.SessionScript =
        ScriptedUssdDriver.SessionScript(
            onDial = listOf(progressScreen(), menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)), // after Buy Data -> 1
                listOf(menuScreen(TELECEL_NIGHT_KING_BUNDLES)),              // after Night King -> 7
                listOf(menuScreen(TELECEL_REAL_PAYMENT_SCREEN)),             // after 4.02GB -> 1
                if (finalResultScreen != null) listOf(progressScreen(), finalResultScreen) else emptyList(),
            ),
        )

    @Test
    fun dryRun_mtnThreeStepDataBundleReachesPaymentAndCancelsWithoutReplying() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val mtn = catalog.network("mtn")!!
        val flow = mtn.flows.single()
        val bundle = flow.bundles.single()

        val mtnBundlesScreen4 = "1) 470.82MB (GHS 3)\n2) 1.2GB (GHS 10)\n0) Back"
        val mtnConfirmScreen5 = "Buy 470.82MB for GHS 3 via MoMo. Enter your PIN:"

        val driver = ScriptedUssdDriver(
            listOf(
                ScriptedUssdDriver.SessionScript(
                    onDial = listOf(menuScreen(RealDeviceScreens.MTN_170_SCREEN_1)),
                    onReplies = listOf(
                        listOf(menuScreen(RealDeviceScreens.MTN_170_SCREEN_2)), // 3 -> Airtime&Bundles
                        listOf(menuScreen(MTN_REAL_PORTAL_SCREEN_3)),           // 2 -> Internet Bundles
                        listOf(menuScreen(mtnBundlesScreen4)),                  // 1 -> Data Bundle (new step 3!)
                        listOf(menuScreen(mtnConfirmScreen5)),                  // 1 -> GHS 3
                    ),
                )
            )
        )

        val snap = fastEngine(driver).run(
            request = RunRequest(
                network = mtn,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "momo",
                dryRun = true,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )

        assertEquals(RunPhase.DONE, snap.phase)
        assertEquals(0, snap.confirmedCount)
        assertNull(snap.stopReason)
        assertEquals(
            listOf("DIAL:*170#", "REPLY:3", "REPLY:2", "REPLY:1", "REPLY:1", "DISMISS"),
            driver.actions,
        )
    }

    @Test
    fun liveTelecelAirtime_singleAndTwoInARowCompleteWithExactStateProgression() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        val confirmDialog = menuScreen(
            "Dear Customer, you have successfully bought 4.02GB Night King bundle.",
            hasInput = false,
        )

        // 2 purchases in a row:
        val driver = ScriptedUssdDriver(
            listOf(
                telecelNightKingSession(confirmDialog),
                telecelNightKingSession(confirmDialog),
            )
        )
        val observedPhases = mutableListOf<RunPhase>()
        val engine = fastEngine(driver) { s ->
            if (observedPhases.lastOrNull() != s.phase) {
                observedPhases.add(s.phase)
            }
        }

        val finalSnap = engine.run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 2,
                maxRepeatCap = 5,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )

        assertEquals(RunPhase.DONE, finalSnap.phase)
        assertFalse(finalSnap.isRunning)
        assertEquals(2, finalSnap.confirmedCount)
        assertEquals(2, finalSnap.targetCount)
        assertEquals(4.0, finalSnap.totalPrice ?: 0.0, 0.001)
        assertNull(finalSnap.stopReason)

        // Verify state machine progression across both purchases:
        assertTrue(observedPhases.contains(RunPhase.DIALING))
        assertTrue(observedPhases.contains(RunPhase.WAIT_SCREEN))
        assertTrue(observedPhases.contains(RunPhase.NAVIGATING))
        assertTrue(observedPhases.contains(RunPhase.AT_PAYMENT))
        assertTrue(observedPhases.contains(RunPhase.SUBMITTING))
        assertTrue(observedPhases.contains(RunPhase.WAIT_RESULT))
        assertTrue(observedPhases.contains(RunPhase.SUCCESS))
        assertEquals(RunPhase.DONE, observedPhases.last())
        // DIALING appeared twice (purchase 1 and purchase 2 after SUCCESS + cooldown):
        assertEquals(2, observedPhases.count { it == RunPhase.DIALING })
        assertEquals(2, observedPhases.count { it == RunPhase.SUBMITTING })

        // Verify each purchase replied 1 (Buy Data), 7 (Night King), 1 (4.02GB), 1 (Pay with Airtime), then DISMISS:
        assertEquals(
            listOf(
                "DIAL:*700#", "REPLY:1", "REPLY:7", "REPLY:1", "REPLY:1", "DISMISS",
                "DIAL:*700#", "REPLY:1", "REPLY:7", "REPLY:1", "REPLY:1", "DISMISS",
            ),
            driver.actions,
        )
    }

    @Test
    fun liveFailure_insufficientBalanceStopsImmediatelyWithZeroRetry() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        val lowBalanceScreen = menuScreen(
            "Sorry, you have not enough airtime to complete this transaction.",
            hasInput = false,
        )
        val driver = ScriptedUssdDriver(
            listOf(
                telecelNightKingSession(lowBalanceScreen),
                telecelNightKingSession(lowBalanceScreen), // must NEVER be dialed!
            )
        )

        val snap = fastEngine(driver).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 2,
                maxRepeatCap = 5,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )

        assertEquals(RunPhase.STOPPED, snap.phase)
        assertEquals(StopReason.INSUFFICIENT_BALANCE, snap.stopReason)
        assertEquals(0, snap.confirmedCount)
        // Dialed ONLY ONCE — zero automatic retry!
        assertEquals(1, driver.actions.count { it.startsWith("DIAL:") })
    }

    @Test
    fun liveUnknownFinalScreen_stopsWithUnknownScreenAndNoRetry() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        val ambiguousFinal = menuScreen("Your request is being processed. Thank you.", hasInput = false)
        val driver = ScriptedUssdDriver(
            listOf(
                telecelNightKingSession(ambiguousFinal),
                telecelNightKingSession(ambiguousFinal),
            )
        )

        val snap = fastEngine(driver).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 2,
                maxRepeatCap = 5,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )

        assertEquals(RunPhase.STOPPED, snap.phase)
        assertEquals(StopReason.UNKNOWN_SCREEN, snap.stopReason)
        assertEquals(0, snap.confirmedCount)
        assertEquals(1, driver.actions.count { it.startsWith("DIAL:") })
    }

    @Test
    fun liveTimeoutOrDropAfterSubmitting_marksUnconfirmedNotTimeoutAndNeverRetries() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        // Case 1: Timeout after SUBMITTING -> StopReason.UNCONFIRMED
        val timeoutDriver = ScriptedUssdDriver(
            listOf(telecelNightKingSession(finalResultScreen = null))
        )
        val timeoutSnap = fastEngine(timeoutDriver, resultTimeoutMs = 80L).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 2,
                maxRepeatCap = 5,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertEquals(RunPhase.STOPPED, timeoutSnap.phase)
        assertEquals(StopReason.UNCONFIRMED, timeoutSnap.stopReason)
        assertEquals(UNCONFIRMED_WARNING_MESSAGE, timeoutSnap.statusMessage)
        assertEquals(0, timeoutSnap.confirmedCount)
        assertEquals(1, timeoutDriver.actions.count { it.startsWith("DIAL:") })

        // Case 2: Session drop right after SUBMITTING (reply index 3) -> StopReason.UNCONFIRMED
        val dropDriver = ScriptedUssdDriver(
            listOf(
                ScriptedUssdDriver.SessionScript(
                    onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
                    onReplies = listOf(
                        listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                        listOf(menuScreen(TELECEL_NIGHT_KING_BUNDLES)),
                        listOf(menuScreen(TELECEL_REAL_PAYMENT_SCREEN)),
                    ),
                    dropAfterReplyIndex = 3,
                )
            )
        )
        val dropSnap = fastEngine(dropDriver).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 2,
                maxRepeatCap = 5,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertEquals(RunPhase.STOPPED, dropSnap.phase)
        assertEquals(StopReason.UNCONFIRMED, dropSnap.stopReason)
        assertEquals(UNCONFIRMED_WARNING_MESSAGE, dropSnap.statusMessage)
    }

    @Test
    fun liveTimeoutBeforeSubmitting_marksTimeoutNotUnconfirmed() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        // Screen 2 never arrives after replying "1" (Buy Data) -> before SUBMITTING!
        val driver = ScriptedUssdDriver(
            listOf(
                ScriptedUssdDriver.SessionScript(
                    onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
                    onReplies = listOf(emptyList()),
                )
            )
        )
        val snap = fastEngine(driver, screenTimeoutMs = 80L).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 1,
                maxRepeatCap = 5,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )

        assertEquals(RunPhase.STOPPED, snap.phase)
        assertEquals(StopReason.TIMEOUT, snap.stopReason)
        assertEquals(0, snap.confirmedCount)
    }

    @Test
    fun repeatCountAboveMaxRepeatCap_isRejectedBeforeDialing() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first()

        val driver = ScriptedUssdDriver(emptyList())
        val snap = fastEngine(driver).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 6,
                maxRepeatCap = 5,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )

        assertEquals(RunPhase.STOPPED, snap.phase)
        assertTrue(driver.actions.isEmpty())
    }

    @Test
    fun m4mInteractiveOfferDiscovery_populatesDiscoveredOffersThenMatchesChosenOffer() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val m4mFlow = telecel.flows.first { it.id == "daily_m4m" }

        // Pass 1: no selectedOfferLabel -> discovers the 2 GB-only offers (excluding combo/mins) & dismisses.
        val discoverDriver = ScriptedUssdDriver(
            listOf(ScriptedUssdDriver.SessionScript(onDial = listOf(menuScreen(TELECEL_REAL_M4M_SCREEN))))
        )
        val discoverSnap = fastEngine(discoverDriver).run(
            request = RunRequest(
                network = telecel,
                flow = m4mFlow,
                selectedOfferLabel = null,
                paymentMethod = "airtime",
                dryRun = true,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )

        assertEquals(RunPhase.STOPPED, discoverSnap.phase)
        assertEquals(StopReason.MENU_CHANGED, discoverSnap.stopReason)
        assertEquals(
            listOf(
                MenuOption("1", "16.8GB @GHs26 5days"),
                MenuOption("2", "19.4GB @GHs30 7days"),
            ),
            discoverSnap.discoveredOffers,
        )
        assertEquals(listOf("DIAL:*530#", "DISMISS"), discoverDriver.actions)

        // Pass 2: owner picks "19.4GB @GHs30 7days" -> selects option 2 and reaches payment screen!
        val chosenDriver = ScriptedUssdDriver(
            listOf(
                ScriptedUssdDriver.SessionScript(
                    onDial = listOf(menuScreen(TELECEL_REAL_M4M_SCREEN)),
                    onReplies = listOf(listOf(menuScreen(TELECEL_REAL_PAYMENT_SCREEN))),
                )
            )
        )
        val chosenSnap = fastEngine(chosenDriver).run(
            request = RunRequest(
                network = telecel,
                flow = m4mFlow,
                selectedOfferLabel = "19.4GB @GHs30 7days",
                paymentMethod = "airtime",
                dryRun = true,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )

        assertEquals(RunPhase.DONE, chosenSnap.phase)
        assertEquals(listOf("DIAL:*530#", "REPLY:2", "DISMISS"), chosenDriver.actions)
    }

    @Test
    fun safety_pinPromptHaltsWithoutTypingAndUserCancelSetsUserStoppedAndDismisses() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flexiFlow = telecel.flows.first { it.id == "voice_flexi" }

        // 1. Unexpected PIN screen on amount prompt -> halts without typing amount!
        val pinDriver = ScriptedUssdDriver(
            listOf(
                ScriptedUssdDriver.SessionScript(
                    onDial = listOf(menuScreen("1. Flexi")),
                    onReplies = listOf(listOf(menuScreen("Enter your PIN to continue:"))),
                )
            )
        )
        val pinSnap = fastEngine(pinDriver).run(
            request = RunRequest(
                network = telecel,
                flow = flexiFlow,
                amountInput = "0.07",
                paymentMethod = "airtime",
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertEquals(RunPhase.STOPPED, pinSnap.phase)
        assertFalse(pinDriver.actions.contains("REPLY:0.07"))
        assertEquals(listOf("DIAL:*200#", "REPLY:1", "DISMISS"), pinDriver.actions)

        // 2. User cancellation mid-run -> sets USER_STOPPED and calls DISMISS.
        val dialedSignal = CompletableDeferred<Unit>()
        val cancelDriver = ScriptedUssdDriver(
            listOf(
                ScriptedUssdDriver.SessionScript(
                    onDial = emptyList(), // stays waiting on WAIT_SCREEN until cancelled
                    blockOnDialSignal = dialedSignal,
                )
            )
        )
        val engine = fastEngine(cancelDriver, screenTimeoutMs = 10_000L)
        val job = launch {
            try {
                engine.run(
                    request = RunRequest(
                        network = telecel,
                        flow = flexiFlow,
                        amountInput = "0.07",
                        paymentMethod = "airtime",
                        dryRun = true,
                    ),
                    allowedDialCodes = catalog.allowedDialCodes,
                )
            } catch (_: CancellationException) {
            }
        }
        dialedSignal.await()
        job.cancel(CancellationException("User tapped Stop"))
        job.join()

        assertEquals(RunPhase.STOPPED, engine.snapshot.value.phase)
        assertEquals(StopReason.USER_STOPPED, engine.snapshot.value.stopReason)
        assertTrue(cancelDriver.actions.contains("DISMISS"))
    }
}
