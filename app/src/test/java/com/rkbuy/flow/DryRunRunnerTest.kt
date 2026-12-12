package com.rkbuy.flow

import com.rkbuy.ussd.UssdScreen
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DryRunRunnerTest {

    private class FakeUssdDriver(
        private val onDialScreens: List<UssdScreen>,
        private val onReplyScreens: List<List<UssdScreen>> = emptyList(),
    ) : UssdDriver {
        private val bus = MutableSharedFlow<UssdScreen>(
            replay = 0,
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        override val screens: Flow<UssdScreen> get() = bus

        val actions = mutableListOf<String>()
        val logs = mutableListOf<String>()
        private var replyIndex = 0
        private var dialogOpen = false

        override suspend fun dial(dialCode: String): Boolean {
            actions.add("DIAL:$dialCode")
            dialogOpen = true
            onDialScreens.forEach { bus.tryEmit(it) }
            return true
        }

        override suspend fun reply(text: String): Boolean {
            actions.add("REPLY:$text")
            val nextBatch = onReplyScreens.getOrNull(replyIndex++).orEmpty()
            nextBatch.forEach { bus.tryEmit(it) }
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

    private fun menuScreen(text: String, hasInput: Boolean = true): UssdScreen = UssdScreen(
        packageName = "com.android.phone",
        windowClass = "android.app.AlertDialog",
        messageText = text,
        hasInputField = hasInput,
        buttons = if (hasInput) listOf("Cancel", "Send") else listOf("OK"),
        isProgress = false,
        screenInteractive = true,
        keyguardLocked = false,
    )

    private fun progressScreen(): UssdScreen = UssdScreen(
        packageName = "com.android.phone",
        windowClass = "android.app.ProgressDialog",
        messageText = "USSD code running…",
        hasInputField = false,
        buttons = emptyList(),
        isProgress = true,
        screenInteractive = true,
        keyguardLocked = false,
    )

    private fun fastRunner(driver: UssdDriver) = DryRunRunner(
        driver = driver,
        maxForwardPages = 3,
        screenTimeoutMs = 1_000L,
        replySettleMs = 0L,
        paymentPreviewMs = 0L,
        dismissVerifyMs = 0L,
    )

    @Test
    fun telecelNightKingDryRun_reachesPaymentScreenAndCancelsWithoutReplyingOnPayment() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "10.03GB" }

        val nightKingMenu = """
            Night King Bundles
            1. 4.02GB (GHS 2)
            2. 10.03GB (GHS 3)
            0. Back
        """.trimIndent()
        val paymentScreen = """
            Select payment mode for Night King 10.03GB (GHS 3):
            1. Airtime
            2. Telecel Cash
            0. Back
        """.trimIndent()

        val driver = FakeUssdDriver(
            onDialScreens = listOf(progressScreen(), menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplyScreens = listOf(
                listOf(progressScreen(), menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(nightKingMenu)),
                listOf(progressScreen(), menuScreen(paymentScreen)),
            ),
        )

        val outcome = fastRunner(driver).run(
            flow = flow,
            patterns = telecel.patterns,
            allowedDialCodes = catalog.allowedDialCodes,
            selectedBundle = bundle,
        )

        assertTrue(outcome is DryRunOutcome.ReachedPaymentAndCancelled)
        outcome as DryRunOutcome.ReachedPaymentAndCancelled
        assertEquals(paymentScreen, outcome.paymentScreenText)
        assertTrue(outcome.dismissed)

        // Exactly 3 replies (Buy Data -> 1, Night King -> 7, 10.03GB -> 2), then DISMISS — never replies on payment!
        assertEquals(
            listOf("DIAL:*700#", "REPLY:1", "REPLY:7", "REPLY:2", "DISMISS"),
            driver.actions,
        )
        assertTrue(driver.logs.any { it.contains("DRY RUN REACHED PAYMENT SCREEN") })
    }

    @Test
    fun mtnDataDryRun_matchesWithExcludesAndCancelsAtPaymentScreen() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val mtn = catalog.network("mtn")!!
        val flow = mtn.flows.first { it.id == "data_momo" }
        val bundle = flow.bundles.single()

        val mtnBundleMenu = """
            Choose Data Bundle
            1) 44.65MB (GHS 1)
            2) 470.82MB (GHS 3)
            3) 1.2GB (GHS 10)
            0) Back
        """.trimIndent()
        val mtnPaymentScreen = """
            Confirm purchase of 470.82MB for GHS 3 via MoMo.
            Enter your PIN to confirm:
        """.trimIndent()

        val driver = FakeUssdDriver(
            onDialScreens = listOf(menuScreen(RealDeviceScreens.MTN_170_SCREEN_1)),
            onReplyScreens = listOf(
                listOf(menuScreen(RealDeviceScreens.MTN_170_SCREEN_2)),
                listOf(menuScreen(mtnBundleMenu)),
                listOf(menuScreen(mtnPaymentScreen)),
            ),
        )

        val outcome = fastRunner(driver).run(
            flow = flow,
            patterns = mtn.patterns,
            allowedDialCodes = catalog.allowedDialCodes,
            selectedBundle = bundle,
        )

        assertTrue(outcome is DryRunOutcome.ReachedPaymentAndCancelled)
        assertEquals(
            listOf("DIAL:*170#", "REPLY:3", "REPLY:2", "REPLY:2", "DISMISS"),
            driver.actions,
        )
    }

    @Test
    fun telecelVoiceFlexiDryRun_entersValidatedAmountSelectsMinsOnlyAndCancelsAtPayment() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "voice_flexi" }

        val root200 = """
            Voice Offers
            1. Voice Bundles
            2. Flexi
            0. Back
        """.trimIndent()
        val voiceBundles = """
            Select preferred bundle
            1. 30 Mins + 40 MB
            2. 45 Mins only - 7 days
            3. 500 MB Data
            0. Back
        """.trimIndent()
        val paymentScreen = """
            Pay GHS 2.50 for 45 Mins only:
            1. Airtime
            2. Telecel Cash
        """.trimIndent()

        val driver = FakeUssdDriver(
            onDialScreens = listOf(menuScreen(root200)),
            onReplyScreens = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_FLEXI_AMOUNT_PROMPT)),
                listOf(menuScreen(voiceBundles)),
                listOf(menuScreen(paymentScreen)),
            ),
        )

        val outcome = fastRunner(driver).run(
            flow = flow,
            patterns = telecel.patterns,
            allowedDialCodes = catalog.allowedDialCodes,
            amountInput = "2.50",
        )

        assertTrue(outcome is DryRunOutcome.ReachedPaymentAndCancelled)
        assertEquals(
            listOf("DIAL:*200#", "REPLY:2", "REPLY:2.50", "REPLY:2", "DISMISS"),
            driver.actions,
        )
    }

    @Test
    fun pagination_pagesForwardOnHashForNextAndFindsTargetOnPage2() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "10.03GB" }

        val page1 = """
            Night King Bundles (Page 1)
            1. 1.5GB (GHS 1)
            2. 4.02GB (GHS 2)
            # for next
        """.trimIndent()
        val page2 = """
            Night King Bundles (Page 2)
            3. 10.03GB (GHS 3)
            0. Back
        """.trimIndent()
        val paymentScreen = "1. Airtime\n2. Telecel Cash"

        val driver = FakeUssdDriver(
            onDialScreens = listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_1)),
            onReplyScreens = listOf(
                listOf(menuScreen(RealDeviceScreens.TELECEL_700_SCREEN_2)),
                listOf(menuScreen(page1)),
                listOf(menuScreen(page2)),
                listOf(menuScreen(paymentScreen)),
            ),
        )

        val outcome = fastRunner(driver).run(
            flow = flow,
            patterns = telecel.patterns,
            allowedDialCodes = catalog.allowedDialCodes,
            selectedBundle = bundle,
        )

        assertTrue(outcome is DryRunOutcome.ReachedPaymentAndCancelled)
        assertEquals(
            listOf("DIAL:*700#", "REPLY:1", "REPLY:7", "REPLY:#", "REPLY:3", "DISMISS"),
            driver.actions,
        )
    }

    @Test
    fun pagination_stopsWithMenuChangedAfterMaxThreeForwardPages() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "night_king" }
        val bundle = flow.bundles.first { it.match == "10.03GB" }

        val p1 = "1. Other A\n# for next"
        val p2 = "2. Other B\n# for next"
        val p3 = "3. Other C\n# for next"
        val p4 = "4. Other D\n# for next"

        val driver = FakeUssdDriver(
            onDialScreens = listOf(menuScreen(p1)),
            onReplyScreens = listOf(
                listOf(menuScreen(p2)),
                listOf(menuScreen(p3)),
                listOf(menuScreen(p4)),
            ),
        )

        val outcome = fastRunner(driver).run(
            flow = flow,
            patterns = telecel.patterns,
            allowedDialCodes = catalog.allowedDialCodes,
            selectedBundle = bundle,
        )

        assertTrue(outcome is DryRunOutcome.Stopped)
        outcome as DryRunOutcome.Stopped
        assertEquals(DryRunStopReason.MENU_CHANGED, outcome.reason)
        assertEquals(p4, outcome.rawScreen)
        // Sent at most 3 forward-page "#" replies, then DISMISS.
        assertEquals(
            listOf("DIAL:*700#", "REPLY:#", "REPLY:#", "REPLY:#", "DISMISS"),
            driver.actions,
        )
    }

    @Test
    fun safety_stopsImmediatelyWithoutTypingWhenPinPromptAppearsMidFlow() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flow = telecel.flows.first { it.id == "voice_flexi" }

        val unexpectedPinScreen = "Please enter your PIN to continue:"
        val driver = FakeUssdDriver(
            onDialScreens = listOf(menuScreen("1. Flexi")),
            onReplyScreens = listOf(
                // Instead of amount prompt, a PIN screen unexpectedly appeared:
                listOf(menuScreen(unexpectedPinScreen)),
            ),
        )

        val outcome = fastRunner(driver).run(
            flow = flow,
            patterns = telecel.patterns,
            allowedDialCodes = catalog.allowedDialCodes,
            amountInput = "1.00",
        )

        assertTrue(outcome is DryRunOutcome.Stopped)
        outcome as DryRunOutcome.Stopped
        assertEquals(DryRunStopReason.PIN_PROMPT_DETECTED, outcome.reason)
        // Must NEVER send "REPLY:1.00" into a PIN prompt!
        assertEquals(listOf("DIAL:*200#", "REPLY:1", "DISMISS"), driver.actions)
        assertFalse(driver.actions.any { it == "REPLY:1.00" })
    }

    @Test
    fun safety_stopsOnFailurePatternAndRejectsOutOfRangeAmountAndAmbiguousMenus() = runBlocking {
        val catalog = CatalogTest.loadRealCatalog()
        val telecel = catalog.network("telecel")!!
        val flexiFlow = telecel.flows.first { it.id == "voice_flexi" }
        val m4mFlow = telecel.flows.first { it.id == "daily_m4m" }

        // 1. Out-of-range amount rejected BEFORE dialing.
        val noDialDriver = FakeUssdDriver(onDialScreens = emptyList())
        val badAmount = fastRunner(noDialDriver).run(
            flow = flexiFlow,
            patterns = telecel.patterns,
            allowedDialCodes = catalog.allowedDialCodes,
            amountInput = "0.02",
        )
        assertTrue(badAmount is DryRunOutcome.Stopped)
        assertEquals(DryRunStopReason.INVALID_AMOUNT, (badAmount as DryRunOutcome.Stopped).reason)
        assertTrue(noDialDriver.actions.isEmpty())

        // 2. Failure pattern ("request was not successful") halts and dismisses.
        val failDriver = FakeUssdDriver(
            onDialScreens = listOf(menuScreen("Sorry, your request was not successful.", hasInput = false)),
        )
        val failOutcome = fastRunner(failDriver).run(
            flow = m4mFlow,
            patterns = telecel.patterns,
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertTrue(failOutcome is DryRunOutcome.Stopped)
        assertEquals(DryRunStopReason.FAILURE_SCREEN, (failOutcome as DryRunOutcome.Stopped).reason)
        assertEquals(listOf("DIAL:*530#", "DISMISS"), failDriver.actions)

        // 3. Ambiguous M4M menu (multiple GB-only offers) halts with MENU_CHANGED, logs rawScreen, and dismisses.
        val multiM4mScreen = """
            Made 4 Me Offers
            1. 1.5GB (GHS 2)
            2. 3.0GB (GHS 3)
            3. 2.0GB + 20 mins (GHS 3)
            0. Back
        """.trimIndent()
        val ambiguousDriver = FakeUssdDriver(onDialScreens = listOf(menuScreen(multiM4mScreen)))
        val ambiguousOutcome = fastRunner(ambiguousDriver).run(
            flow = m4mFlow,
            patterns = telecel.patterns,
            allowedDialCodes = catalog.allowedDialCodes,
        )
        assertTrue(ambiguousOutcome is DryRunOutcome.Stopped)
        ambiguousOutcome as DryRunOutcome.Stopped
        assertEquals(DryRunStopReason.MENU_CHANGED, ambiguousOutcome.reason)
        assertEquals(multiM4mScreen, ambiguousOutcome.rawScreen)
        assertEquals(listOf("DIAL:*530#", "DISMISS"), ambiguousDriver.actions)
    }
}
