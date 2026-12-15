package com.rkbuy.engine

import com.rkbuy.confirm.IncomingSms
import com.rkbuy.confirm.SmsBus
import com.rkbuy.data.FakeRunDao
import com.rkbuy.data.RunOutcome
import com.rkbuy.data.RunRepository
import com.rkbuy.flow.CatalogTest
import com.rkbuy.flow.RealDeviceScreens
import com.rkbuy.ussd.UssdDriver
import com.rkbuy.ussd.UssdScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunPhase5And7Test {

    /**
     * Fake driver supporting USSD screens, owner PIN submission simulation, incoming SMS messages,
     * and unexpected dialog drops for Phase 5 & Phase 7 failure-drill tests.
     */
    private class PinAndSmsFakeDriver(
        private val onDial: List<UssdScreen>,
        private val onReplies: List<List<UssdScreen>> = emptyList(),
        private val dropOnReplyIndex: Int? = null,
    ) : UssdDriver {

        private val screenBus = MutableSharedFlow<UssdScreen>(
            replay = 0,
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        private val smsBus = MutableSharedFlow<IncomingSms>(
            replay = 0,
            extraBufferCapacity = 16,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        private val dropBus = MutableSharedFlow<String>(
            replay = 0,
            extraBufferCapacity = 8,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

        override val screens: Flow<UssdScreen> get() = screenBus
        override val smsMessages: Flow<IncomingSms> get() = smsBus
        override val sessionDrops: Flow<String> get() = dropBus

        val actions = mutableListOf<String>()
        val logs = mutableListOf<String>()
        val pinAlerts = mutableListOf<String>()
        var pinClearedCount = 0
        var isSmsCaptureActive = false
        var dialogOpen = false

        val pinNeededReached = CompletableDeferred<Unit>()
        private var replyIdx = 0

        override fun setSmsListening(listening: Boolean) {
            isSmsCaptureActive = listening
        }

        override fun onPinNeeded(flowTitle: String, purchaseIndex: Int, targetCount: Int) {
            pinAlerts.add("$flowTitle:$purchaseIndex/$targetCount")
            pinNeededReached.complete(Unit)
        }

        override fun onPinPromptCleared() {
            pinClearedCount++
        }

        override suspend fun dial(dialCode: String): Boolean {
            actions.add("DIAL:$dialCode")
            dialogOpen = true
            onDial.forEach { screenBus.tryEmit(it) }
            return true
        }

        override suspend fun reply(text: String): Boolean {
            actions.add("REPLY:$text")
            val idx = replyIdx++
            if (dropOnReplyIndex == idx) {
                dialogOpen = false
                dropBus.tryEmit("USSD dialog dismissed mid-run")
                return true
            }
            onReplies.getOrNull(idx).orEmpty().forEach { screenBus.tryEmit(it) }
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

        fun simulateOwnerPinSubmitUssdScreen(screen: UssdScreen) {
            screenBus.tryEmit(screen)
        }

        fun simulateIncomingSms(sender: String, body: String) {
            smsBus.tryEmit(IncomingSms(sender = sender, body = body))
        }
    }

    companion object {
        private const val NIGHT_KING_BUNDLES = """Night King Bundles
1. 4.02GB (GHS 2)
2. 10.03GB (GHS 3)
0. Back"""

        private const val TELECEL_PAYMENT_MENU = """1. Pay with Airtime
2. Pay with Telecel Cash
0. Back"""

        private const val MTN_PORTAL_SCREEN_3 = """Welcome to the Bundle Portal
1. Data Bundle
2. Midnight Bundles
3. Kokrokoo Bundle
#. More"""

        private const val MTN_BUNDLE_SCREEN_4 = """1) 470.82MB (GHS 3)
2) 1.2GB (GHS 10)
0) Back"""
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

    private fun fastEngine(
        driver: UssdDriver,
        repo: RunRepository,
        screenTimeoutMs: Long = 200L,
        resultTimeoutMs: Long = 200L,
        pinEntryTimeoutMs: Long = 500L,
        smsOverrideMs: Long = 300L,
        onSnapshot: (RunSnapshot) -> Unit = {},
    ) = RunEngine(
        driver = driver,
        historyRecorder = repo,
        screenTimeoutMs = screenTimeoutMs,
        resultTimeoutMs = resultTimeoutMs,
        pinEntryTimeoutMs = pinEntryTimeoutMs,
        pinDialogPollMs = 0L,
        smsConfirmationTimeoutOverrideMs = smsOverrideMs,
        replySettleMs = 0L,
        paymentPreviewMs = 0L,
        cooldownMs = 0L,
        dismissVerifyMs = 0L,
        onSnapshot = onSnapshot,
    )

    @Test
    fun telecelCashPinFlow_haltsForPinIgnoresProcessedShortlyAndConfirmsViaSms() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        val pinScreen = menuScreen("Enter your PIN to confirm GHS 2.00 Telecel Cash payment:")
        val interimUssd = menuScreen("Your request will be processed shortly.", hasInput = false)
        val confirmSms = "Dear Customer, you have successfully subscribed to Night King 4.02GB."

        val driver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)), // 1 -> Buy Data
                listOf(menuScreen(NIGHT_KING_BUNDLES)),                      // 7 -> Night King
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),                    // 1 -> 4.02GB
                listOf(pinScreen),                                           // 2 -> Pay with Telecel Cash
            ),
        )
        val dao = FakeRunDao()
        val repo = RunRepository(dao)
        val observedPhases = mutableListOf<RunPhase>()

        val engine = fastEngine(driver, repo, smsOverrideMs = 2_000L) { s ->
            if (observedPhases.lastOrNull() != s.phase) observedPhases.add(s.phase)
        }

        // Simulate owner typing PIN in system dialog and carrier sending interim USSD then SMS:
        val userActor = launch {
            driver.pinNeededReached.await()
            assertEquals(RunPhase.HALT_FOR_PIN, engine.snapshot.value.phase)
            assertTrue(driver.isSmsCaptureActive)

            // Owner submits PIN -> USSD shows "Your request will be processed shortly."
            driver.simulateOwnerPinSubmitUssdScreen(interimUssd)
            delay(40L)
            // Must NOT count "processed shortly" as confirmed!
            assertEquals(0, engine.snapshot.value.confirmedCount)

            // Carrier confirmation SMS arrives:
            driver.simulateIncomingSms("Telecel", confirmSms)
        }

        val finalSnap = engine.run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "telecel_cash",
                repeatCount = 1,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        userActor.join()

        assertEquals(RunPhase.DONE, finalSnap.phase)
        assertEquals(1, finalSnap.confirmedCount)
        assertNull(finalSnap.stopReason)
        assertEquals(confirmSms, finalSnap.rawFinalText)
        assertTrue(observedPhases.contains(RunPhase.HALT_FOR_PIN))
        assertTrue(observedPhases.contains(RunPhase.WAIT_RESULT))
        assertEquals(listOf("Night data:1/1"), driver.pinAlerts)
        assertFalse(driver.isSmsCaptureActive) // cleaned up in finally!

        // Safety: only 4 replies sent (Buy Data=1, Night King=7, 4.02GB=1, Telecel Cash=2) — NEVER a 5th reply for PIN!
        assertEquals(
            listOf("DIAL:*700#", "REPLY:1", "REPLY:7", "REPLY:1", "REPLY:2"),
            driver.actions.filter { !it.equals("DISMISS") },
        )

        // Verify Room history persisted RunEntity + PurchaseEntity with raw SMS text:
        assertEquals(1, dao.currentRuns.size)
        assertEquals(RunOutcome.CONFIRMED, dao.currentRuns.single().outcome)
        assertEquals(1, dao.currentRuns.single().confirmedCount)
        assertEquals(confirmSms, dao.currentRuns.single().rawFinalText)
        assertEquals(1, dao.currentPurchases.size)
        assertEquals(RunOutcome.CONFIRMED, dao.currentPurchases.single().outcome)
        assertEquals(confirmSms, dao.currentPurchases.single().rawFinalText)
    }

    @Test
    fun telecelCashPinFlow_smsTimeoutAfterProcessedShortlyMarksUnconfirmedAndNeverRetries() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        val pinScreen = menuScreen("Enter your PIN:")
        val interimUssd = menuScreen("Your request will be processed shortly.", hasInput = false)

        val driver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(NIGHT_KING_BUNDLES)),
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),
                listOf(pinScreen),
            ),
        )
        val dao = FakeRunDao()
        val repo = RunRepository(dao)

        val userActor = launch {
            driver.pinNeededReached.await()
            driver.simulateOwnerPinSubmitUssdScreen(interimUssd)
            // No SMS ever arrives!
        }

        val finalSnap = fastEngine(driver, repo, smsOverrideMs = 120L).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "telecel_cash",
                repeatCount = 2, // Must NOT retry purchase 2!
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        userActor.join()

        assertEquals(RunPhase.STOPPED, finalSnap.phase)
        assertEquals(StopReason.UNCONFIRMED, finalSnap.stopReason)
        assertEquals(UNCONFIRMED_WARNING_MESSAGE, finalSnap.statusMessage)
        assertEquals(0, finalSnap.confirmedCount)
        assertEquals(1, driver.actions.count { it.startsWith("DIAL:") })
        assertEquals(RunOutcome.UNCONFIRMED, dao.currentRuns.single().outcome)
        assertEquals("Your request will be processed shortly.", dao.currentPurchases.single().rawFinalText)
    }

    @Test
    fun pinFlow_failureSmsStopsImmediatelyWithInsufficientBalanceAndNoRetry() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val mtn = catalog.network("mtn")!!
        val flow = mtn.flows.single()
        val bundle = flow.bundles.single()

        val momoPinPrompt = menuScreen("Confirm purchase of 470.82MB for GHS 3. Enter your PIN:")
        val lowMoMoSms = "Transaction failed: You do not have enough money in your MoMo wallet."

        val driver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.MTN_170_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.MTN_170_SCREEN_2)),
                listOf(menuScreen(MTN_PORTAL_SCREEN_3)),
                listOf(menuScreen(MTN_BUNDLE_SCREEN_4)),
                listOf(momoPinPrompt),
            ),
        )
        val dao = FakeRunDao()
        val repo = RunRepository(dao)

        val userActor = launch {
            driver.pinNeededReached.await()
            driver.simulateIncomingSms("MTNMoMo", lowMoMoSms)
        }

        val finalSnap = fastEngine(driver, repo, smsOverrideMs = 1_500L).run(
            request = RunRequest(
                network = mtn,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "momo",
                repeatCount = 2,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        userActor.join()

        assertEquals(RunPhase.STOPPED, finalSnap.phase)
        assertEquals(StopReason.INSUFFICIENT_BALANCE, finalSnap.stopReason)
        assertEquals(0, finalSnap.confirmedCount)
        assertEquals(lowMoMoSms, finalSnap.rawFinalText)
        assertEquals(1, driver.actions.count { it.startsWith("DIAL:") })
        assertEquals(RunOutcome.FAILED, dao.currentRuns.single().outcome)
        assertEquals("INSUFFICIENT_BALANCE", dao.currentRuns.single().stopReason)
    }

    @Test
    fun mtnMomoWithEmptySuccessPatterns_neverGuessesSuccessLogsRawSmsAndStopsUnconfirmed() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val mtn = catalog.network("mtn")!!
        assertTrue(mtn.patterns.success.isEmpty())

        val flow = mtn.flows.single()
        val bundle = flow.bundles.single()
        val momoPinPrompt = menuScreen("Enter your PIN to buy 470.82MB (GHS 3):")
        val unknownMtnReceiptSms = "Y'ello! You have purchased 470.82MB Data Bundle for GHS 3.00."

        val driver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.MTN_170_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.MTN_170_SCREEN_2)),
                listOf(menuScreen(MTN_PORTAL_SCREEN_3)),
                listOf(menuScreen(MTN_BUNDLE_SCREEN_4)),
                listOf(momoPinPrompt),
            ),
        )
        val dao = FakeRunDao()
        val repo = RunRepository(dao)

        val userActor = launch {
            driver.pinNeededReached.await()
            driver.simulateIncomingSms("MTN", unknownMtnReceiptSms)
        }

        val finalSnap = fastEngine(driver, repo, smsOverrideMs = 150L).run(
            request = RunRequest(
                network = mtn,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "momo",
                repeatCount = 1,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        userActor.join()

        assertEquals(RunPhase.STOPPED, finalSnap.phase)
        assertEquals(StopReason.UNCONFIRMED, finalSnap.stopReason)
        assertEquals(0, finalSnap.confirmedCount)
        // Raw SMS receipt preserved so owner can supply the real MTN success pattern!
        assertEquals(unknownMtnReceiptSms, finalSnap.rawFinalText)
        assertEquals(unknownMtnReceiptSms, dao.currentRuns.single().rawFinalText)
        assertEquals(RunOutcome.UNCONFIRMED, dao.currentRuns.single().outcome)
    }

    @Test
    fun failureDrills_preSubmitDropAndPinTimeoutVsPostSubmitDrop() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        // Drill 1: Dialog dismissed mid-run BEFORE payment submission -> SESSION_DROPPED (FAILED)
        val preDropDriver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            dropOnReplyIndex = 0, // drops right after selecting "Buy Data"
        )
        val dao1 = FakeRunDao()
        val preDropSnap = fastEngine(preDropDriver, RunRepository(dao1)).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertEquals(StopReason.SESSION_DROPPED, preDropSnap.stopReason)
        assertEquals(RunOutcome.FAILED, dao1.currentRuns.single().outcome)

        // Drill 2: Owner never enters PIN before PIN timeout -> TIMEOUT (NOT UNCONFIRMED, no PIN submitted!)
        val pinTimeoutDriver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(NIGHT_KING_BUNDLES)),
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),
                listOf(menuScreen("Enter your PIN:")),
            ),
        )
        val dao2 = FakeRunDao()
        val pinTimeoutSnap = fastEngine(
            driver = pinTimeoutDriver,
            repo = RunRepository(dao2),
            pinEntryTimeoutMs = 90L,
        ).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "telecel_cash",
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertEquals(StopReason.TIMEOUT, pinTimeoutSnap.stopReason)
        assertEquals(RunOutcome.FAILED, dao2.currentRuns.single().outcome)

        // Drill 3: SmsBus privacy guard — drops SMS when listeningForConfirmation is false
        SmsBus.listeningForConfirmation = false
        assertFalse(SmsBus.emitIfListening(IncomingSms("Friend", "Private message")))

        // Drill 4: Dialog dismissed AFTER payment submission -> UNCONFIRMED (never FAILED/SESSION_DROPPED!)
        val postDropDriver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(NIGHT_KING_BUNDLES)),
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),
            ),
            dropOnReplyIndex = 3, // drops right after selecting "Pay with Airtime" (SUBMITTING)
        )
        val dao4 = FakeRunDao()
        val postDropSnap = fastEngine(postDropDriver, RunRepository(dao4)).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 2,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertEquals(StopReason.UNCONFIRMED, postDropSnap.stopReason)
        assertEquals(UNCONFIRMED_WARNING_MESSAGE, postDropSnap.statusMessage)
        assertEquals(1, postDropDriver.actions.count { it.startsWith("DIAL:") })
        assertEquals(RunOutcome.UNCONFIRMED, dao4.currentRuns.single().outcome)
        assertEquals(RunOutcome.UNCONFIRMED, dao4.currentPurchases.single().outcome)

        // Drill 5: Airplane-mode / zero-response timeout BEFORE submit -> TIMEOUT (FAILED)
        val airplanePreSubmitDriver = PinAndSmsFakeDriver(onDial = emptyList())
        val dao5 = FakeRunDao()
        val airplanePreSnap = fastEngine(
            driver = airplanePreSubmitDriver,
            repo = RunRepository(dao5),
            screenTimeoutMs = 70L,
        ).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertEquals(StopReason.TIMEOUT, airplanePreSnap.stopReason)
        assertEquals(RunOutcome.FAILED, dao5.currentRuns.single().outcome)

        // Drill 6: Airplane-mode / no-response timeout AFTER submit -> UNCONFIRMED
        val airplanePostSubmitDriver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(NIGHT_KING_BUNDLES)),
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),
                emptyList(), // no response after SUBMITTING
            ),
        )
        val dao6 = FakeRunDao()
        val airplanePostSnap = fastEngine(
            driver = airplanePostSubmitDriver,
            repo = RunRepository(dao6),
            resultTimeoutMs = 70L,
        ).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 2,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertEquals(StopReason.UNCONFIRMED, airplanePostSnap.stopReason)
        assertEquals(1, airplanePostDriverCountDials(airplanePostSubmitDriver))
        assertEquals(RunOutcome.UNCONFIRMED, dao6.currentRuns.single().outcome)

        // Drill 7: Too little airtime -> INSUFFICIENT_BALANCE + rawFinalText persisted in Room
        val lowAirtimeRaw = "Sorry, you have not enough airtime for Night King 4.02GB."
        val lowAirtimeDriver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(NIGHT_KING_BUNDLES)),
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),
                listOf(menuScreen(lowAirtimeRaw, hasInput = false)),
            ),
        )
        val dao7 = FakeRunDao()
        val lowAirtimeSnap = fastEngine(lowAirtimeDriver, RunRepository(dao7)).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 2,
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertEquals(StopReason.INSUFFICIENT_BALANCE, lowAirtimeSnap.stopReason)
        assertEquals(RunOutcome.FAILED, dao7.currentRuns.single().outcome)
        assertEquals(lowAirtimeRaw, dao7.currentPurchases.single().rawFinalText)
    }

    @Test
    fun pinDialogClosedPollingAndCancelDuringPinWaitBehaveSafely() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        // Case 1: PIN dialog closes quietly on device (detected via 2 consecutive isDialogOpen()==false polls)
        // and confirmation SMS arrives afterward -> CONFIRMED!
        val driver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(NIGHT_KING_BUNDLES)),
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),
                listOf(menuScreen("Enter your PIN:")),
            ),
        )
        val dao = FakeRunDao()
        val engine = RunEngine(
            driver = driver,
            historyRecorder = RunRepository(dao),
            screenTimeoutMs = 200L,
            resultTimeoutMs = 200L,
            pinEntryTimeoutMs = 1_500L,
            pinDialogPollMs = 25L,
            smsConfirmationTimeoutOverrideMs = 1_000L,
            replySettleMs = 0L,
            paymentPreviewMs = 0L,
            cooldownMs = 0L,
            dismissVerifyMs = 0L,
        )

        val confirmSms = "You have successfully bought Night King 4.02GB."
        val actor = launch {
            driver.pinNeededReached.await()
            // Simulate owner submitting PIN and system closing the USSD dialog without another USSD screen:
            driver.dialogOpen = false
            delay(80L)
            driver.simulateIncomingSms("Telecel", confirmSms)
        }

        val snap = engine.run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "telecel_cash",
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )
        actor.join()

        assertEquals(RunPhase.DONE, snap.phase)
        assertEquals(1, snap.confirmedCount)
        assertEquals(confirmSms, dao.currentPurchases.single().rawFinalText)

        // Case 2: User taps Stop during HALT_FOR_PIN BEFORE submitting PIN -> USER_STOPPED & FAILED (NOT UNCONFIRMED!)
        val cancelDriver = PinAndSmsFakeDriver(
            onDial = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplies = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(NIGHT_KING_BUNDLES)),
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),
                listOf(menuScreen("Enter your PIN:")),
            ),
        )
        val cancelDao = FakeRunDao()
        val cancelEngine = fastEngine(cancelDriver, RunRepository(cancelDao), pinEntryTimeoutMs = 5_000L)
        val runJob = launch {
            try {
                cancelEngine.run(
                    request = RunRequest(
                        network = telecel,
                        flow = flow,
                        selectedBundle = bundle,
                        paymentMethod = "telecel_cash",
                        dryRun = false,
                    ),
                    allowedDialCodes = catalog.allowedDialCodes,
                )
            } catch (_: kotlinx.coroutines.CancellationException) {
            }
        }
        cancelDriver.pinNeededReached.await()
        runJob.cancel(kotlinx.coroutines.CancellationException("Owner tapped Stop before typing PIN"))
        runJob.join()

        assertEquals(StopReason.USER_STOPPED, cancelEngine.snapshot.value.stopReason)
        assertEquals(RunOutcome.FAILED, cancelDao.currentRuns.single().outcome)
        assertEquals(RunOutcome.FAILED, cancelDao.currentPurchases.single().outcome)
    }

    @Test
    fun multiPurchaseRoomRecording_recordsEveryPurchaseOutcomeAndCooldownCancelNeverDuplicates() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "4.02GB" }

        val okText1 = "Congratulations! You have successfully bought Night King 4.02GB (#1)."
        val failText2 = "Sorry, you have not enough airtime for Night King 4.02GB (#2)."

        // Multi-session driver: purchase 1 confirms, purchase 2 fails with low airtime:
        var dialIdx = 0
        val sessionReplies = listOf(
            listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(NIGHT_KING_BUNDLES)),
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),
                listOf(menuScreen(okText1, hasInput = false)),
            ),
            listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(NIGHT_KING_BUNDLES)),
                listOf(menuScreen(TELECEL_PAYMENT_MENU)),
                listOf(menuScreen(failText2, hasInput = false)),
            ),
        )
        val screenBus = MutableSharedFlow<UssdScreen>(
            replay = 0,
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        var stepIdx = 0
        val multiDriver = object : UssdDriver {
            override val screens: Flow<UssdScreen> get() = screenBus
            override suspend fun dial(dialCode: String): Boolean {
                stepIdx = 0
                dialIdx++
                screenBus.tryEmit(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1))
                return true
            }
            override suspend fun reply(text: String): Boolean {
                val batch = sessionReplies[dialIdx - 1][stepIdx++]
                batch.forEach { screenBus.tryEmit(it) }
                return true
            }
            override suspend fun dismiss(): Boolean = true
            override suspend fun isDialogOpen(): Boolean = false
            override fun log(message: String) {}
        }

        val dao = FakeRunDao()
        val repo = RunRepository(dao)
        val snap = fastEngine(multiDriver, repo).run(
            request = RunRequest(
                network = telecel,
                flow = flow,
                selectedBundle = bundle,
                paymentMethod = "airtime",
                repeatCount = 3, // stops at purchase #2 without dialing #3!
                dryRun = false,
            ),
            allowedDialCodes = catalog.allowedDialCodes,
        )

        assertEquals(RunPhase.STOPPED, snap.phase)
        assertEquals(StopReason.INSUFFICIENT_BALANCE, snap.stopReason)
        assertEquals(1, snap.confirmedCount)
        assertEquals(2, dialIdx) // never dialed #3!

        val savedRun = dao.currentRuns.single()
        assertEquals(RunOutcome.FAILED, savedRun.outcome)
        assertEquals(1, savedRun.confirmedCount)
        assertEquals(3, savedRun.targetCount)
        assertEquals("INSUFFICIENT_BALANCE", savedRun.stopReason)
        assertEquals(failText2, savedRun.rawFinalText)

        assertEquals(2, dao.currentPurchases.size)
        val p1 = dao.currentPurchases[0]
        val p2 = dao.currentPurchases[1]
        assertEquals(1, p1.index)
        assertEquals(RunOutcome.CONFIRMED, p1.outcome)
        assertEquals(okText1, p1.rawFinalText)
        assertEquals(2, p2.index)
        assertEquals(RunOutcome.FAILED, p2.outcome)
        assertEquals("INSUFFICIENT_BALANCE", p2.stopReason)
        assertEquals(failText2, p2.rawFinalText)
    }

    private fun airplanePostDriverCountDials(driver: PinAndSmsFakeDriver): Int =
        driver.actions.count { it.startsWith("DIAL:") }
}
