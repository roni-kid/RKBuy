package com.rkbuy.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rkbuy.engine.RunPhase
import com.rkbuy.engine.RunSnapshot
import com.rkbuy.engine.StopReason
import com.rkbuy.flow.CatalogTest
import com.rkbuy.flow.MenuOption
import com.rkbuy.ui.buy.BuyViewModel
import com.rkbuy.ui.buy.BuyWizardStep
import com.rkbuy.ui.components.SetupChecklistStatus
import com.rkbuy.ui.run.RunLogLevel
import com.rkbuy.ui.run.RunViewModel
import com.rkbuy.ui.run.RunVisualState
import com.rkbuy.ui.theme.DarkRKBuyColors
import com.rkbuy.ui.theme.DefaultRKBuyTypeScale
import com.rkbuy.ui.theme.LightRKBuyColors
import com.rkbuy.ui.theme.RKBuySpacing
import com.rkbuy.ui.theme.toMaterial3ColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase6UiModelTest {

    @Test
    fun qwenThemeTokens_matchExactSection14HexScalesAndM3Mapping() {
        // Dark palette exact hex values
        assertEquals(Color(0xFF110F0D), DarkRKBuyColors.background)
        assertEquals(Color(0xFF1B1815), DarkRKBuyColors.surface)
        assertEquals(Color(0xFF242019), DarkRKBuyColors.surface2)
        assertEquals(Color(0xFF2E2922), DarkRKBuyColors.surface3)
        assertEquals(Color(0xFF362F26), DarkRKBuyColors.outline)
        assertEquals(Color(0xFFF2ECE0), DarkRKBuyColors.text)
        assertEquals(Color(0xFFB8AE9C), DarkRKBuyColors.text2)
        assertEquals(Color(0xFF7A7163), DarkRKBuyColors.text3)
        assertEquals(Color(0xFFF2ECE0), DarkRKBuyColors.primary)
        assertEquals(Color(0xFF110F0D), DarkRKBuyColors.textOnPrimary)
        assertEquals(Color(0xFFD4B896), DarkRKBuyColors.accent)
        assertEquals(Color(0xFF8FB87A), DarkRKBuyColors.success)
        assertEquals(Color(0xFFE0A856), DarkRKBuyColors.warning)
        assertEquals(Color(0xFFD47A6A), DarkRKBuyColors.error)
        assertEquals(Color(0xFFE30613), DarkRKBuyColors.telecelRed)
        assertEquals(Color(0xFFFFCC00), DarkRKBuyColors.mtnYellow)
        assertEquals(0.55f, DarkRKBuyColors.scrim.alpha, 0.005f)

        // Light palette exact hex values
        assertEquals(Color(0xFFFAF6EE), LightRKBuyColors.background)
        assertEquals(Color(0xFFFFFFFF), LightRKBuyColors.surface)
        assertEquals(Color(0xFFF2ECE0), LightRKBuyColors.surface2)
        assertEquals(Color(0xFFE8DFD0), LightRKBuyColors.surface3)
        assertEquals(Color(0xFFD8CCBA), LightRKBuyColors.outline)
        assertEquals(Color(0xFF1A1612), LightRKBuyColors.text)
        assertEquals(Color(0xFF5C5245), LightRKBuyColors.text2)
        assertEquals(Color(0xFF8A7F6F), LightRKBuyColors.text3)
        assertEquals(Color(0xFF1A1612), LightRKBuyColors.primary)
        assertEquals(Color(0xFFFAF6EE), LightRKBuyColors.textOnPrimary)
        assertEquals(Color(0xFF8A6A3C), LightRKBuyColors.accent)
        assertEquals(Color(0xFF4F8A3B), LightRKBuyColors.success)
        assertEquals(Color(0xFFB07A1E), LightRKBuyColors.warning)
        assertEquals(Color(0xFFB24A3A), LightRKBuyColors.error)
        assertEquals(Color(0xFFE30613), LightRKBuyColors.telecelRed)
        assertEquals(Color(0xFFFFCC00), LightRKBuyColors.mtnYellow)
        assertEquals(Color(0xFF1A1612).copy(alpha = 0.45f), LightRKBuyColors.scrim)

        // Material 3 mapping check
        val darkM3 = DarkRKBuyColors.toMaterial3ColorScheme()
        assertEquals(DarkRKBuyColors.primary, darkM3.primary)
        assertEquals(DarkRKBuyColors.textOnPrimary, darkM3.onPrimary)
        assertEquals(DarkRKBuyColors.background, darkM3.background)
        assertEquals(DarkRKBuyColors.surface, darkM3.surface)

        val lightM3 = LightRKBuyColors.toMaterial3ColorScheme()
        assertEquals(LightRKBuyColors.primary, lightM3.primary)
        assertEquals(LightRKBuyColors.textOnPrimary, lightM3.onPrimary)
        assertEquals(LightRKBuyColors.background, lightM3.background)
        assertEquals(LightRKBuyColors.surface, lightM3.surface)

        // Typography & spacing scales (Section 14)
        assertEquals(28.sp, DefaultRKBuyTypeScale.display.fontSize)
        assertEquals(22.sp, DefaultRKBuyTypeScale.headline.fontSize)
        assertEquals(17.sp, DefaultRKBuyTypeScale.title.fontSize)
        assertEquals(15.sp, DefaultRKBuyTypeScale.body.fontSize)
        assertEquals(13.sp, DefaultRKBuyTypeScale.label.fontSize)
        assertEquals(11.sp, DefaultRKBuyTypeScale.caption.fontSize)
        assertEquals(FontFamily.Monospace, DefaultRKBuyTypeScale.monoLog.fontFamily)

        assertEquals(
            listOf(4.dp, 8.dp, 12.dp, 16.dp, 20.dp, 24.dp, 32.dp, 40.dp),
            listOf(
                RKBuySpacing.s4,
                RKBuySpacing.s8,
                RKBuySpacing.s12,
                RKBuySpacing.s16,
                RKBuySpacing.s20,
                RKBuySpacing.s24,
                RKBuySpacing.s32,
                RKBuySpacing.s40,
            ),
        )
    }

    @Test
    fun bottomNavigationVisibility_hiddenStrictlyOnWizardReviewAndRun() {
        assertTrue(AppDestination.HOME.showBottomBar)
        assertTrue(AppDestination.HISTORY.showBottomBar)
        assertTrue(AppDestination.SETTINGS.showBottomBar)
        assertFalse(AppDestination.BUY_WIZARD.showBottomBar)
        assertFalse(AppDestination.RUN.showBottomBar)
    }

    @Test
    fun buyViewModel_walksAllStepsClampsRepeatCapAndBuildsValidRequests() {
        val catalog = CatalogTest.loadRealCatalog()
        val vm = BuyViewModel()

        // Launch preselected on Telecel -> starts on FLOW_TYPE
        vm.openWizard(catalog, preselectedNetworkId = "telecel")
        assertEquals(BuyWizardStep.FLOW_TYPE, vm.uiState.value.step)
        assertEquals("telecel", vm.uiState.value.networkId)
        assertEquals("night_king", vm.uiState.value.flowId)

        // Jump to NETWORK and advance step by step through REVIEW
        vm.jumpToStep(BuyWizardStep.NETWORK)
        assertEquals(BuyWizardStep.NETWORK, vm.uiState.value.step)
        vm.nextStep()
        assertEquals(BuyWizardStep.FLOW_TYPE, vm.uiState.value.step)
        vm.nextStep()
        assertEquals(BuyWizardStep.BUNDLE, vm.uiState.value.step)
        vm.selectBundleIndex(0) // 10.03GB (GHS 3)
        vm.nextStep()
        assertEquals(BuyWizardStep.COUNT, vm.uiState.value.step)

        // Repeat count clamps to maxRepeatCap
        vm.setRepeatCount(count = 9, maxCap = 4)
        assertEquals(4, vm.uiState.value.repeatCount)
        vm.syncMaxRepeatCap(3)
        assertEquals(3, vm.uiState.value.repeatCount)

        vm.nextStep()
        assertEquals(BuyWizardStep.PAYMENT, vm.uiState.value.step)
        vm.selectPaymentMethod("telecel_cash")
        vm.nextStep()
        assertEquals(BuyWizardStep.REVIEW, vm.uiState.value.step)

        val request = BuyViewModel.buildRunRequest(
            catalog = catalog,
            state = vm.uiState.value,
            discoveredOffersByFlow = emptyMap(),
            dryRunEnabled = false,
            maxRepeatCap = 5,
            smsTimeoutSeconds = 90,
        )
        assertNotNull(request)
        request!!
        assertEquals("telecel", request.network.id)
        assertEquals("night_king", request.flow.id)
        assertEquals("10.03GB", request.selectedBundle?.match)
        assertEquals(3, request.repeatCount)
        assertEquals("telecel_cash", request.paymentMethod)
        assertEquals(9.0, request.computeTotalPrice() ?: 0.0, 0.001)

        // Dynamic M4M validation requires discovered offers for live mode, or dryRun=true
        vm.selectFlow(catalog, "daily_m4m")
        val m4mFlow = catalog.network("telecel")!!.flows.first { it.id == "daily_m4m" }
        assertFalse(BuyViewModel.isBundleStepValid(m4mFlow, vm.uiState.value, emptyList(), dryRunEnabled = false))
        assertTrue(BuyViewModel.isBundleStepValid(m4mFlow, vm.uiState.value, emptyList(), dryRunEnabled = true))
        val offers = listOf(MenuOption("1", "16.8GB @GHs26 5days"))
        assertTrue(BuyViewModel.isBundleStepValid(m4mFlow, vm.uiState.value, offers, dryRunEnabled = false))
    }

    @Test
    fun runViewModel_derivesExact5StatesModeLabelsAndLogCategories() {
        assertEquals("Dry run · No payment will be made", RunViewModel.runModeHeaderLabel(dryRun = true))
        assertEquals("Real purchase", RunViewModel.runModeHeaderLabel(dryRun = false))

        // 1. RUNNING
        assertEquals(
            RunVisualState.RUNNING,
            RunViewModel.deriveVisualState(RunSnapshot(isRunning = true, phase = RunPhase.NAVIGATING)),
        )
        // 2. WAITING_FOR_PIN
        assertEquals(
            RunVisualState.WAITING_FOR_PIN,
            RunViewModel.deriveVisualState(RunSnapshot(isRunning = true, phase = RunPhase.HALT_FOR_PIN)),
        )
        // 3. COMPLETE
        assertEquals(
            RunVisualState.COMPLETE,
            RunViewModel.deriveVisualState(RunSnapshot(isRunning = false, phase = RunPhase.DONE)),
        )
        // 4. UNCONFIRMED (separate 5th state!)
        assertEquals(
            RunVisualState.UNCONFIRMED,
            RunViewModel.deriveVisualState(
                RunSnapshot(isRunning = false, phase = RunPhase.STOPPED, stopReason = StopReason.UNCONFIRMED)
            ),
        )
        // 5. FAILED
        assertEquals(
            RunVisualState.FAILED,
            RunViewModel.deriveVisualState(
                RunSnapshot(isRunning = false, phase = RunPhase.STOPPED, stopReason = StopReason.INSUFFICIENT_BALANCE)
            ),
        )

        // Log classification
        val okLine = RunViewModel.classifyLogLine(
            "2026-12-15 16:00:01.123 [scr=ON kg=UNLOCKED] PURCHASE CONFIRMED (1 of 2, matched 'successfully bought')"
        )
        assertEquals("16:00:01", okLine.timestamp)
        assertEquals(RunLogLevel.SUCCESS, okLine.level)

        val pinLine = RunViewModel.classifyLogLine(
            "2026-12-15 16:00:05.000 [scr=ON kg=UNLOCKED] HALT_FOR_PIN (night_king #1): waiting for owner"
        )
        assertEquals(RunLogLevel.WARN, pinLine.level)

        val errLine = RunViewModel.classifyLogLine(
            "2026-12-15 16:00:09.000 [scr=ON kg=UNLOCKED] RUN STOPPED (night_king): INSUFFICIENT_BALANCE"
        )
        assertEquals(RunLogLevel.ERROR, errLine.level)
    }

    @Test
    fun setupChecklistStatus_countsAll7ItemsAccurately() {
        val incomplete = SetupChecklistStatus(
            accessibilityEnabled = false,
            accessibilityConnected = false,
            callPhoneGranted = true,
            readPhoneStateGranted = true,
            receiveSmsGranted = false,
            postNotificationsGranted = true,
            batteryUnrestricted = false,
            allCatalogSimsMapped = false,
        )
        assertEquals(7, incomplete.totalCount)
        assertEquals(2, incomplete.completedCount) // Phone + Notifications
        assertFalse(incomplete.isAllReady)

        val ready = SetupChecklistStatus(
            accessibilityEnabled = true,
            accessibilityConnected = true,
            callPhoneGranted = true,
            readPhoneStateGranted = true,
            receiveSmsGranted = true,
            postNotificationsGranted = true,
            batteryUnrestricted = true,
            allCatalogSimsMapped = true,
        )
        assertEquals(7, ready.completedCount)
        assertTrue(ready.isAllReady)
    }
}
