package com.rkbuy.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rkbuy.data.HistoryFilter
import com.rkbuy.data.RunRepository
import com.rkbuy.data.SettingsStore
import com.rkbuy.data.SimRef
import com.rkbuy.engine.RunPhase
import com.rkbuy.engine.RunRequest
import com.rkbuy.engine.RunService
import com.rkbuy.flow.Catalog
import com.rkbuy.ui.buy.BuyViewModel
import com.rkbuy.ui.buy.BuyWizardScreen
import com.rkbuy.ui.buy.BuyWizardStep
import com.rkbuy.ui.components.RKBuyIcons
import com.rkbuy.ui.components.SetupChecklistStatus
import com.rkbuy.ui.history.HistoryScreen
import com.rkbuy.ui.home.HomeScreen
import com.rkbuy.ui.run.RunScreen
import com.rkbuy.ui.run.RunViewModel
import com.rkbuy.ui.settings.SettingsActions
import com.rkbuy.ui.settings.SettingsScreen
import com.rkbuy.ui.theme.RKBuyRadius
import com.rkbuy.ui.theme.RKBuySpacing
import com.rkbuy.ui.theme.RKBuyTheme
import com.rkbuy.ussd.SimInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Top-level destinations in RK Buy.
 *
 * Section 14 rule: The bottom navigation bar (`Home`, `History`, `Settings`) is strictly hidden on
 * the wizard ([BUY_WIZARD], including Review & confirm) and run ([RUN]) screens.
 */
enum class AppDestination(val showBottomBar: Boolean) {
    HOME(showBottomBar = true),
    HISTORY(showBottomBar = true),
    SETTINGS(showBottomBar = true),
    BUY_WIZARD(showBottomBar = false),
    RUN(showBottomBar = false),
}

@Composable
fun RKBuyAppShell(
    catalog: Catalog,
    repository: RunRepository,
    refreshTick: Int,
    readDevicePermissions: () -> DevicePermissionSnapshot,
    listSims: () -> List<SimInfo>,
    simMappingFlow: Flow<Map<String, SimRef>>,
    dryRunEnabledFlow: Flow<Boolean>,
    maxRepeatCapFlow: Flow<Int>,
    smsTimeoutSecondsFlow: Flow<Int>,
    darkThemeFlow: Flow<Boolean>,
    accessibilityConnectedFlow: StateFlow<Boolean>,
    onStartRun: (RunRequest, SimRef) -> Boolean,
    onStopRun: () -> Unit,
    onDeleteRun: (Long) -> Unit,
    onClearHistory: () -> Unit,
    settingsActions: SettingsActions,
) {
    val darkTheme by darkThemeFlow.collectAsState(initial = SettingsStore.DEFAULT_DARK_THEME)
    val dryRunEnabled by dryRunEnabledFlow.collectAsState(initial = SettingsStore.DEFAULT_DRY_RUN_ENABLED)
    val maxRepeatCap by maxRepeatCapFlow.collectAsState(initial = SettingsStore.DEFAULT_MAX_REPEAT_CAP)
    val smsTimeoutSeconds by smsTimeoutSecondsFlow.collectAsState(initial = SettingsStore.DEFAULT_SMS_TIMEOUT_SECONDS)
    val simMapping by simMappingFlow.collectAsState(initial = emptyMap())
    val accessibilityConnected by accessibilityConnectedFlow.collectAsState()

    val buyViewModel: BuyViewModel = viewModel()
    val runViewModel: RunViewModel = viewModel()

    val wizardState by buyViewModel.uiState.collectAsState()
    val runSnapshot by runViewModel.snapshot.collectAsState()
    val logEntries by runViewModel.logEntries.collectAsState()
    val discoveredOffersByFlow by RunService.discoveredOffersByFlow.collectAsState()

    var destination by rememberSaveable { mutableStateOf(AppDestination.HOME) }
    var historyFilter by rememberSaveable { mutableStateOf(HistoryFilter.ALL) }

    val recentRuns by remember(repository) {
        repository.observeRecentRuns(limit = 5)
    }.collectAsState(initial = emptyList())

    val filteredHistoryRuns by remember(repository, historyFilter) {
        repository.observeRuns(filter = historyFilter)
    }.collectAsState(initial = emptyList())

    val perms = remember(refreshTick, accessibilityConnected) { readDevicePermissions() }
    val sims = remember(refreshTick, perms.readPhoneStateGranted) { listSims() }
    val allCatalogSimsMapped = remember(catalog, simMapping, sims) {
        catalog.networkList.all { net ->
            val ref = simMapping[net.id]
            ref != null && sims.any { it.ref == ref }
        }
    }

    val setupStatus = remember(perms, accessibilityConnected, allCatalogSimsMapped) {
        SetupChecklistStatus(
            accessibilityEnabled = perms.accessibilityEnabled,
            accessibilityConnected = accessibilityConnected,
            callPhoneGranted = perms.callPhoneGranted,
            readPhoneStateGranted = perms.readPhoneStateGranted,
            receiveSmsGranted = perms.receiveSmsGranted,
            postNotificationsGranted = perms.postNotificationsGranted,
            batteryUnrestricted = perms.batteryUnrestricted,
            allCatalogSimsMapped = allCatalogSimsMapped,
        )
    }

    // Automatically bring RunScreen into view if a PIN prompt fires while the app is open
    LaunchedEffect(runSnapshot.phase) {
        if (runSnapshot.phase == RunPhase.HALT_FOR_PIN) {
            destination = AppDestination.RUN
        }
    }

    // Back from History or Settings returns to Home
    BackHandler(enabled = destination == AppDestination.HISTORY || destination == AppDestination.SETTINGS) {
        destination = AppDestination.HOME
    }

    RKBuyTheme(darkTheme = darkTheme) {
        val c = RKBuyTheme.colors

        Scaffold(
            containerColor = c.background,
            contentColor = c.text,
            bottomBar = {
                if (destination.showBottomBar) {
                    QwenBottomNavBar(
                        current = destination,
                        onSelect = { target -> destination = target },
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(c.background)
                    .statusBarsPadding()
                    .padding(bottom = innerPadding.calculateBottomPadding()),
            ) {
                when (destination) {
                    AppDestination.HOME -> {
                        HomeScreen(
                            catalog = catalog,
                            sims = sims,
                            simMapping = simMapping,
                            setupStatus = setupStatus,
                            dryRunEnabled = dryRunEnabled,
                            darkTheme = darkTheme,
                            activeSnapshot = runSnapshot,
                            recentRuns = recentRuns,
                            onToggleTheme = { settingsActions.setDarkTheme(!darkTheme) },
                            onStartBuyForNetwork = { networkId ->
                                buyViewModel.openWizard(catalog, preselectedNetworkId = networkId)
                                destination = AppDestination.BUY_WIZARD
                            },
                            onOpenActiveRun = { destination = AppDestination.RUN },
                            onOpenHistory = { destination = AppDestination.HISTORY },
                            onOpenSettings = { destination = AppDestination.SETTINGS },
                        )
                    }

                    AppDestination.HISTORY -> {
                        HistoryScreen(
                            runs = filteredHistoryRuns,
                            selectedFilter = historyFilter,
                            networks = catalog.networkList,
                            darkTheme = darkTheme,
                            onSelectFilter = { historyFilter = it },
                            onToggleTheme = { settingsActions.setDarkTheme(!darkTheme) },
                            onDeleteRun = onDeleteRun,
                            onClearAllHistory = onClearHistory,
                        )
                    }

                    AppDestination.SETTINGS -> {
                        SettingsScreen(
                            catalog = catalog,
                            setupStatus = setupStatus,
                            sims = sims,
                            simMapping = simMapping,
                            dryRunEnabled = dryRunEnabled,
                            maxRepeatCap = maxRepeatCap,
                            smsTimeoutSeconds = smsTimeoutSeconds,
                            darkTheme = darkTheme,
                            runActive = runSnapshot.isRunning,
                            logEntryCount = logEntries.size,
                            actions = settingsActions,
                        )
                    }

                    AppDestination.BUY_WIZARD -> {
                        BuyWizardScreen(
                            catalog = catalog,
                            uiState = wizardState,
                            sims = sims,
                            simMapping = simMapping,
                            setupStatus = setupStatus,
                            discoveredOffersByFlow = discoveredOffersByFlow,
                            dryRunEnabled = dryRunEnabled,
                            maxRepeatCap = maxRepeatCap,
                            smsTimeoutSeconds = smsTimeoutSeconds,
                            onBack = {
                                val stayedInWizard = buyViewModel.previousStep()
                                if (!stayedInWizard) {
                                    RunService.cancelConfirming()
                                    destination = AppDestination.HOME
                                }
                            },
                            onJumpToNetworkStep = {
                                buyViewModel.jumpToStep(BuyWizardStep.NETWORK)
                            },
                            onSelectNetwork = { netId ->
                                buyViewModel.selectNetwork(catalog, netId, advance = false)
                            },
                            onSelectFlow = { flowId ->
                                buyViewModel.selectFlow(catalog, flowId, advance = false)
                            },
                            onSelectBundleIndex = { idx ->
                                buyViewModel.selectBundleIndex(idx)
                            },
                            onSelectDiscoveredOffer = { lbl ->
                                buyViewModel.selectDiscoveredOffer(lbl)
                            },
                            onAmountChanged = { txt ->
                                buyViewModel.setAmountText(txt)
                            },
                            onRepeatCountChanged = { cnt ->
                                buyViewModel.setRepeatCount(cnt, maxRepeatCap)
                            },
                            onSyncMaxCap = { cap ->
                                buyViewModel.syncMaxRepeatCap(cap)
                            },
                            onSelectPayment = { method ->
                                buyViewModel.selectPaymentMethod(method)
                            },
                            onSetDryRunEnabled = settingsActions.setDryRunEnabled,
                            onNextStep = { buyViewModel.nextStep() },
                            onOpenSettings = { destination = AppDestination.SETTINGS },
                            onDiscoverDynamicOffers = { probeRequest, simRef ->
                                if (onStartRun(probeRequest, simRef)) {
                                    destination = AppDestination.RUN
                                }
                            },
                            onOpenRealMoneySheet = { request ->
                                RunService.enterConfirming(request)
                                buyViewModel.openRealMoneyConfirmation()
                            },
                            onDismissRealMoneySheet = {
                                buyViewModel.dismissRealMoneyConfirmation()
                                RunService.cancelConfirming()
                            },
                            onStartConfirmedRun = { request, simRef ->
                                if (onStartRun(request, simRef)) {
                                    destination = AppDestination.RUN
                                }
                            },
                        )
                    }

                    AppDestination.RUN -> {
                        RunScreen(
                            snapshot = runSnapshot,
                            rawLogEntries = logEntries,
                            networks = catalog.networkList,
                            onStopRun = onStopRun,
                            onCopyLog = settingsActions.copyLog,
                            onShareLog = settingsActions.shareLog,
                            onReturnToOfferPicker = {
                                buyViewModel.resumeAtBundleStep()
                                destination = AppDestination.BUY_WIZARD
                            },
                            onOpenHistory = { destination = AppDestination.HISTORY },
                            onExitToHome = { destination = AppDestination.HOME },
                        )
                    }
                }
            }
        }
    }
}

data class DevicePermissionSnapshot(
    val accessibilityEnabled: Boolean,
    val callPhoneGranted: Boolean,
    val readPhoneStateGranted: Boolean,
    val receiveSmsGranted: Boolean,
    val postNotificationsGranted: Boolean,
    val batteryUnrestricted: Boolean,
)

private data class NavBarTab(
    val destination: AppDestination,
    val label: String,
    val icon: ImageVector,
)

@Composable
private fun QwenBottomNavBar(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    val tabs = remember {
        listOf(
            NavBarTab(AppDestination.HOME, "Home", RKBuyIcons.Home),
            NavBarTab(AppDestination.HISTORY, "History", RKBuyIcons.History),
            NavBarTab(AppDestination.SETTINGS, "Settings", RKBuyIcons.Settings),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.surface)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(color = c.outline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = RKBuySpacing.s16),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val selected = current == tab.destination
                val fg = if (selected) c.primary else c.text3
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RKBuyRadius.r12)
                        .clickable { onSelect(tab.destination) }
                        .padding(vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = fg,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = tab.label,
                        style = t.caption.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = fg,
                    )
                }
            }
        }
    }
}
