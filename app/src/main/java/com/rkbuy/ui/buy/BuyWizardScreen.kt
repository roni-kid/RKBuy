package com.rkbuy.ui.buy

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rkbuy.data.SimRef
import com.rkbuy.engine.RunEngine
import com.rkbuy.engine.RunRequest
import com.rkbuy.engine.RunService
import com.rkbuy.flow.Catalog
import com.rkbuy.flow.FlowDefinition
import com.rkbuy.flow.MenuOption
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.ui.components.NetworkAccentDot
import com.rkbuy.ui.components.NetworkBadgePill
import com.rkbuy.ui.components.QwenCard
import com.rkbuy.ui.components.QwenPrimaryButton
import com.rkbuy.ui.components.QwenSecondaryButton
import com.rkbuy.ui.components.RKBuyIcons
import com.rkbuy.ui.components.SetupChecklistStatus
import com.rkbuy.ui.components.formatPaymentMethodLabel
import com.rkbuy.ui.components.formatSimSummary
import com.rkbuy.ui.theme.RKBuyRadius
import com.rkbuy.ui.theme.RKBuySpacing
import com.rkbuy.ui.theme.RKBuyTheme
import com.rkbuy.ussd.SimInfo

@Composable
fun BuyWizardScreen(
    catalog: Catalog,
    uiState: BuyWizardUiState,
    sims: List<SimInfo>,
    simMapping: Map<String, SimRef>,
    setupStatus: SetupChecklistStatus,
    discoveredOffersByFlow: Map<String, List<MenuOption>>,
    dryRunEnabled: Boolean,
    maxRepeatCap: Int,
    smsTimeoutSeconds: Int,
    onBack: () -> Unit,
    onJumpToNetworkStep: () -> Unit,
    onSelectNetwork: (String) -> Unit,
    onSelectFlow: (String) -> Unit,
    onSelectBundleIndex: (Int) -> Unit,
    onSelectDiscoveredOffer: (String) -> Unit,
    onAmountChanged: (String) -> Unit,
    onRepeatCountChanged: (Int) -> Unit,
    onSyncMaxCap: (Int) -> Unit,
    onSelectPayment: (String) -> Unit,
    onSetDryRunEnabled: (Boolean) -> Unit,
    onNextStep: () -> Unit,
    onOpenSettings: () -> Unit,
    onDiscoverDynamicOffers: (RunRequest, SimRef) -> Unit,
    onOpenRealMoneySheet: (RunRequest) -> Unit,
    onDismissRealMoneySheet: () -> Unit,
    onStartConfirmedRun: (RunRequest, SimRef) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    LaunchedEffect(maxRepeatCap) {
        onSyncMaxCap(maxRepeatCap)
    }

    BackHandler(onBack = onBack)

    val pair = BuyViewModel.resolveNetworkAndFlow(catalog, uiState) ?: return
    val (network, flow) = pair
    val discovered = discoveredOffersByFlow[RunService.flowKey(network.id, flow.id)].orEmpty()
    val mappedSimRef = simMapping[network.id]
    val simSummary = formatSimSummary(mappedSimRef, sims)

    val candidateRequest = BuyViewModel.buildRunRequest(
        catalog = catalog,
        state = uiState,
        discoveredOffersByFlow = discoveredOffersByFlow,
        dryRunEnabled = dryRunEnabled,
        maxRepeatCap = maxRepeatCap,
        smsTimeoutSeconds = smsTimeoutSeconds,
    ) ?: return

    val bundleValid = BuyViewModel.isBundleStepValid(
        flow = flow,
        state = uiState,
        discoveredForFlow = discovered,
        dryRunEnabled = dryRunEnabled,
    )
    val needsOfferDiscoveryForLive = !dryRunEnabled &&
        flow.bundles.isEmpty() &&
        flow.amountInput == null &&
        discovered.isEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        // Wizard Top Bar + Step Progress
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = RKBuySpacing.s16,
                    end = RKBuySpacing.s20,
                    top = RKBuySpacing.s12,
                    bottom = RKBuySpacing.s12,
                ),
            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RKBuyRadius.r12)
                            .background(c.surface2)
                            .border(1.dp, c.outline, RKBuyRadius.r12),
                    ) {
                        Icon(
                            imageVector = RKBuyIcons.ArrowBack,
                            contentDescription = "Back",
                            tint = c.text,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = uiState.step.title,
                            style = t.headline,
                            color = c.text,
                        )
                        Text(
                            text = "Step ${uiState.step.stepNumber} of ${BuyWizardStep.entries.size}",
                            style = t.caption,
                            color = c.text2,
                        )
                    }
                }

                if (uiState.step != BuyWizardStep.NETWORK) {
                    NetworkBadgePill(
                        networkId = network.id,
                        displayName = network.displayName,
                        modifier = Modifier.clickable(onClick = onJumpToNetworkStep),
                    )
                }
            }

            // 6-segment horizontal progress indicator
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RKBuySpacing.s4),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BuyWizardStep.entries.forEach { stepItem ->
                    val active = stepItem.stepNumber <= uiState.step.stepNumber
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RKBuyRadius.full)
                            .background(if (active) c.primary else c.surface3),
                    )
                }
            }
        }

        // Step Body
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RKBuySpacing.s20, vertical = RKBuySpacing.s8),
            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
        ) {
            when (uiState.step) {
                BuyWizardStep.NETWORK -> {
                    NetworkSelectionStep(
                        networks = catalog.networkList,
                        selectedNetworkId = network.id,
                        sims = sims,
                        simMapping = simMapping,
                        onSelect = onSelectNetwork,
                    )
                }

                BuyWizardStep.FLOW_TYPE -> {
                    FlowTypeSelectionStep(
                        network = network,
                        selectedFlowId = flow.id,
                        onSelectFlow = onSelectFlow,
                    )
                }

                BuyWizardStep.BUNDLE -> {
                    BundleSelectionStep(
                        network = network,
                        flow = flow,
                        uiState = uiState,
                        discoveredOffers = discovered,
                        simReady = mappedSimRef != null && simSummary != null,
                        onSelectBundleIndex = onSelectBundleIndex,
                        onSelectOffer = onSelectDiscoveredOffer,
                        onAmountChanged = onAmountChanged,
                        onDiscoverOffers = {
                            if (mappedSimRef != null) {
                                val probe = candidateRequest.copy(
                                    selectedOfferLabel = null,
                                    dryRun = true,
                                    repeatCount = 1,
                                )
                                onDiscoverDynamicOffers(probe, mappedSimRef)
                            } else {
                                onOpenSettings()
                            }
                        },
                    )
                }

                BuyWizardStep.COUNT -> {
                    RepeatCountStep(
                        request = candidateRequest,
                        repeatCount = uiState.repeatCount,
                        maxRepeatCap = maxRepeatCap,
                        dryRunEnabled = dryRunEnabled,
                        onRepeatCountChanged = onRepeatCountChanged,
                    )
                }

                BuyWizardStep.PAYMENT -> {
                    PaymentSelectionStep(
                        flow = flow,
                        selectedPayment = candidateRequest.paymentMethod,
                        smsTimeoutSeconds = smsTimeoutSeconds,
                        onSelectPayment = onSelectPayment,
                    )
                }

                BuyWizardStep.REVIEW -> {
                    ReviewAndConfirmStep(
                        request = candidateRequest,
                        simSummary = simSummary,
                        setupStatus = setupStatus,
                        dryRunEnabled = dryRunEnabled,
                        needsOfferDiscoveryForLive = needsOfferDiscoveryForLive,
                        onSetDryRunEnabled = onSetDryRunEnabled,
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
            Spacer(Modifier.height(RKBuySpacing.s16))
        }

        // Bottom CTA Bar (no bottom nav on wizard / review!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.surface)
                .navigationBarsPadding(),
        ) {
            HorizontalDivider(color = c.outline)
            Column(
                modifier = Modifier.padding(
                    horizontal = RKBuySpacing.s20,
                    vertical = RKBuySpacing.s16,
                ),
            ) {
                when (uiState.step) {
                    BuyWizardStep.NETWORK,
                    BuyWizardStep.FLOW_TYPE,
                    BuyWizardStep.COUNT,
                    BuyWizardStep.PAYMENT -> {
                        QwenPrimaryButton(
                            text = "Continue",
                            onClick = onNextStep,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    BuyWizardStep.BUNDLE -> {
                        if (needsOfferDiscoveryForLive) {
                            QwenPrimaryButton(
                                text = if (mappedSimRef != null && simSummary != null) {
                                    "Discover ${flow.title} offers first (Dry run)"
                                } else {
                                    "Map ${network.displayName} SIM in Settings"
                                },
                                onClick = {
                                    if (mappedSimRef != null && simSummary != null) {
                                        val probe = candidateRequest.copy(
                                            selectedOfferLabel = null,
                                            dryRun = true,
                                            repeatCount = 1,
                                        )
                                        onDiscoverDynamicOffers(probe, mappedSimRef)
                                    } else {
                                        onOpenSettings()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            QwenPrimaryButton(
                                text = "Continue",
                                onClick = onNextStep,
                                enabled = bundleValid,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    BuyWizardStep.REVIEW -> {
                        val simAssigned = mappedSimRef != null && simSummary != null
                        val smsNeededAndMissing = !dryRunEnabled &&
                            candidateRequest.paymentMethod != RunEngine.PAYMENT_METHOD_AIRTIME &&
                            !setupStatus.receiveSmsGranted
                        val prereqsReady = simAssigned &&
                            setupStatus.accessibilityReady &&
                            setupStatus.callPhoneGranted &&
                            !smsNeededAndMissing

                        if (!prereqsReady) {
                            QwenPrimaryButton(
                                text = "Complete setup in Settings to start",
                                onClick = onOpenSettings,
                                containerColor = c.warning,
                                contentColor = c.textOnPrimary,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (dryRunEnabled) {
                            // Section 14: "A dry run skips the sheet."
                            QwenPrimaryButton(
                                text = "Start dry run (no payment)",
                                icon = RKBuyIcons.DryRunEye,
                                onClick = {
                                    onStartConfirmedRun(
                                        candidateRequest.copy(dryRun = true, repeatCount = 1),
                                        mappedSimRef!!,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (needsOfferDiscoveryForLive) {
                            QwenPrimaryButton(
                                text = "Discover ${flow.title} offers first (Dry run)",
                                onClick = {
                                    val probe = candidateRequest.copy(
                                        selectedOfferLabel = null,
                                        dryRun = true,
                                        repeatCount = 1,
                                    )
                                    onDiscoverDynamicOffers(probe, mappedSimRef!!)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            val totalFormatted = RunRequest.formatPrice(candidateRequest.computeTotalPrice())
                            val priceTag = if (totalFormatted != null) " · GHS $totalFormatted" else ""
                            QwenPrimaryButton(
                                text = "Start real purchase$priceTag",
                                icon = RKBuyIcons.Bolt,
                                onClick = { onOpenRealMoneySheet(candidateRequest) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }

    // Section 14 Real-money confirmation sheet ("Confirm real purchase")
    if (uiState.showRealMoneySheet && !dryRunEnabled && mappedSimRef != null && simSummary != null) {
        ConfirmRealPurchaseBottomSheet(
            request = candidateRequest,
            simDisplayLabel = simSummary,
            onDismiss = onDismissRealMoneySheet,
            onConfirmStart = {
                onDismissRealMoneySheet()
                onStartConfirmedRun(candidateRequest.copy(dryRun = false), mappedSimRef)
            },
        )
    }
}

@Composable
private fun NetworkSelectionStep(
    networks: List<NetworkCatalog>,
    selectedNetworkId: String,
    sims: List<SimInfo>,
    simMapping: Map<String, SimRef>,
    onSelect: (String) -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    Text(
        text = "Pick which SIM network to buy on.",
        style = t.body,
        color = c.text2,
    )

    networks.forEach { net ->
        val selected = net.id == selectedNetworkId
        val simSummary = formatSimSummary(simMapping[net.id], sims)
        SelectableOptionCard(
            selected = selected,
            accentColor = c.networkAccent(net.id),
            onClick = { onSelect(net.id) },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                    ) {
                        NetworkAccentDot(networkId = net.id, sizeDp = 10)
                        Text(
                            text = net.displayName,
                            style = t.title,
                            color = c.text,
                        )
                    }
                    Text(
                        text = net.flows.joinToString(" · ") { it.title },
                        style = t.label,
                        color = c.text2,
                    )
                    Text(
                        text = simSummary?.let { "SIM: $it" } ?: "SIM not mapped yet",
                        style = t.caption,
                        color = if (simSummary != null) c.accent else c.warning,
                    )
                }
                SelectionIndicatorCircle(selected = selected)
            }
        }
    }
}

@Composable
private fun FlowTypeSelectionStep(
    network: NetworkCatalog,
    selectedFlowId: String,
    onSelectFlow: (String) -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    Text(
        text = "Select a ${network.displayName} bundle category.",
        style = t.body,
        color = c.text2,
    )

    network.flows.forEach { flow ->
        val selected = flow.id == selectedFlowId
        val subtitle = when {
            flow.bundles.isNotEmpty() ->
                "${flow.dial} · ${flow.bundles.joinToString(", ") { "${it.match} (GHS ${it.priceDisplay})" }}"
            flow.amountInput != null ->
                "${flow.dial} · Custom amount GHS ${flow.amountInput.minDisplay}–${flow.amountInput.maxDisplay}"
            else ->
                "${flow.dial} · Dynamic SIM offers (${flow.include.joinToString("/")})"
        }

        SelectableOptionCard(
            selected = selected,
            accentColor = c.networkAccent(network.id),
            onClick = { onSelectFlow(flow.id) },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = flow.title,
                        style = t.title,
                        color = c.text,
                    )
                    Text(
                        text = subtitle,
                        style = t.label,
                        color = c.text2,
                    )
                }
                Spacer(Modifier.width(RKBuySpacing.s12))
                SelectionIndicatorCircle(selected = selected)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BundleSelectionStep(
    network: NetworkCatalog,
    flow: FlowDefinition,
    uiState: BuyWizardUiState,
    discoveredOffers: List<MenuOption>,
    simReady: Boolean,
    onSelectBundleIndex: (Int) -> Unit,
    onSelectOffer: (String) -> Unit,
    onAmountChanged: (String) -> Unit,
    onDiscoverOffers: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    when {
        // Case 1: Fixed catalog bundles (e.g. Night King 10.03GB / 4.02GB, MTN GHS 3)
        flow.bundles.isNotEmpty() -> {
            Text(
                text = "Pick a ${flow.title} bundle.",
                style = t.body,
                color = c.text2,
            )
            flow.bundles.forEachIndexed { idx, bundle ->
                val selected = idx == uiState.selectedBundleIndex
                SelectableOptionCard(
                    selected = selected,
                    accentColor = c.networkAccent(network.id),
                    onClick = { onSelectBundleIndex(idx) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = bundle.match,
                                style = t.title,
                                color = c.text,
                            )
                            Text(
                                text = "${flow.title} · ${flow.dial}",
                                style = t.caption,
                                color = c.text2,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                        ) {
                            Text(
                                text = "GHS ${bundle.priceDisplay}",
                                style = t.title,
                                color = c.accent,
                            )
                            SelectionIndicatorCircle(selected = selected)
                        }
                    }
                }
            }
        }

        // Case 2: Validated currency amount input (e.g. Voice Flexi 0.07 – 29.99 GHS)
        flow.amountInput != null -> {
            val range = flow.amountInput
            val validated = range.validate(uiState.amountText)
            val isError = validated == null

            Text(
                text = "Enter an amount between GHS ${range.minDisplay} and GHS ${range.maxDisplay}.",
                style = t.body,
                color = c.text2,
            )

            QwenCard(containerColor = c.surface, borderColor = c.outline) {
                OutlinedTextField(
                    value = uiState.amountText,
                    onValueChange = onAmountChanged,
                    singleLine = true,
                    isError = isError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text("Amount (GHS)") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = c.text,
                        unfocusedTextColor = c.text,
                        focusedBorderColor = c.primary,
                        unfocusedBorderColor = c.outline,
                        errorBorderColor = c.error,
                        focusedLabelColor = c.accent,
                        unfocusedLabelColor = c.text2,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(RKBuySpacing.s8))
                Text(
                    text = if (isError) {
                        "Amount must be between GHS ${range.minDisplay} and GHS ${range.maxDisplay} (up to 2 decimals)."
                    } else {
                        "Tip: GHS ${range.minDisplay} is the smallest bundle for live testing."
                    },
                    style = t.caption,
                    color = if (isError) c.error else c.text2,
                )
                Spacer(Modifier.height(RKBuySpacing.s12))
                val presets = listOf(range.minDisplay, "0.50", "1", "2", "5")
                    .distinct()
                    .filter { range.validate(it) != null }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                    verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                ) {
                    presets.forEach { preset ->
                        val active = uiState.amountText.trim() == preset
                        Box(
                            modifier = Modifier
                                .clip(RKBuyRadius.full)
                                .clickable { onAmountChanged(preset) }
                                .background(if (active) c.primary else c.surface2)
                                .border(1.dp, if (active) c.primary else c.outline, RKBuyRadius.full)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = "GHS $preset",
                                style = t.caption.copy(fontWeight = FontWeight.SemiBold),
                                color = if (active) c.textOnPrimary else c.text2,
                            )
                        }
                    }
                }
            }
        }

        // Case 3: Dynamic offer discovery (e.g. Telecel Daily M4M *530#)
        else -> {
            val activeLabel = BuyViewModel.resolveActiveDiscoveredOffer(uiState, discoveredOffers)
            Text(
                text = "${flow.title} (${flow.dial}) personalizes offers per SIM.",
                style = t.body,
                color = c.text2,
            )

            if (discoveredOffers.isEmpty()) {
                QwenCard(
                    containerColor = c.surface,
                    borderColor = c.outline,
                ) {
                    Text(
                        text = "Load your SIM's current ${flow.title} offers",
                        style = t.title,
                        color = c.text,
                    )
                    Spacer(Modifier.height(RKBuySpacing.s8))
                    Text(
                        text = "Run a safe dry-run probe on ${flow.dial} (no payment is made) to read your SIM's GB-only offers, then pick the exact one you want.",
                        style = t.label,
                        color = c.text2,
                    )
                    Spacer(Modifier.height(RKBuySpacing.s16))
                    QwenSecondaryButton(
                        text = if (simReady) {
                            "Discover offers now (Dry run)"
                        } else {
                            "Map ${network.displayName} SIM in Settings first"
                        },
                        icon = RKBuyIcons.DryRunEye,
                        onClick = onDiscoverOffers,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                discoveredOffers.forEach { opt ->
                    val selected = opt.label == activeLabel
                    SelectableOptionCard(
                        selected = selected,
                        accentColor = c.networkAccent(network.id),
                        onClick = { onSelectOffer(opt.label) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = opt.label,
                                    style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = c.text,
                                )
                                Text(
                                    text = "Menu option ${opt.number} · matched by label",
                                    style = t.caption,
                                    color = c.text2,
                                )
                            }
                            Spacer(Modifier.width(RKBuySpacing.s12))
                            SelectionIndicatorCircle(selected = selected)
                        }
                    }
                }
                QwenSecondaryButton(
                    text = "Refresh offers (Dry run)",
                    icon = RKBuyIcons.DryRunEye,
                    onClick = onDiscoverOffers,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepeatCountStep(
    request: RunRequest,
    repeatCount: Int,
    maxRepeatCap: Int,
    dryRunEnabled: Boolean,
    onRepeatCountChanged: (Int) -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val unitFormatted = RunRequest.formatPrice(request.computeUnitPrice())
    val totalFormatted = RunRequest.formatPrice(request.computeTotalPrice())

    Text(
        text = "RK Buy repeats the purchase loop this many times (capped at $maxRepeatCap in Settings).",
        style = t.body,
        color = c.text2,
    )

    QwenCard(containerColor = c.surface, borderColor = c.outline) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = RKBuySpacing.s8),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RKBuyRadius.r16)
                    .background(c.surface2)
                    .border(1.dp, c.outline, RKBuyRadius.r16)
                    .then(
                        if (repeatCount > 1) Modifier.clickable { onRepeatCountChanged(repeatCount - 1) }
                        else Modifier
                    ),
            ) {
                Text(
                    text = "−",
                    style = t.display,
                    color = if (repeatCount > 1) c.text else c.text3,
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${repeatCount}×",
                    style = t.display,
                    color = c.text,
                )
                Text(
                    text = if (repeatCount == 1) "1 purchase" else "$repeatCount purchases in a row",
                    style = t.label,
                    color = c.text2,
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RKBuyRadius.r16)
                    .background(c.surface2)
                    .border(1.dp, c.outline, RKBuyRadius.r16)
                    .then(
                        if (repeatCount < maxRepeatCap) Modifier.clickable { onRepeatCountChanged(repeatCount + 1) }
                        else Modifier
                    ),
            ) {
                Text(
                    text = "+",
                    style = t.display,
                    color = if (repeatCount < maxRepeatCap) c.text else c.text3,
                )
            }
        }

        Spacer(Modifier.height(RKBuySpacing.s16))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
        ) {
            val quickValues = (1..minOf(maxRepeatCap, 5)).toList()
            quickValues.forEach { countVal ->
                val active = repeatCount == countVal
                Box(
                    modifier = Modifier
                        .clip(RKBuyRadius.full)
                        .clickable { onRepeatCountChanged(countVal) }
                        .background(if (active) c.primary else c.surface2)
                        .border(1.dp, if (active) c.primary else c.outline, RKBuyRadius.full)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "${countVal}×",
                        style = t.label.copy(fontWeight = FontWeight.SemiBold),
                        color = if (active) c.textOnPrimary else c.text2,
                    )
                }
            }
        }

        Spacer(Modifier.height(RKBuySpacing.s16))
        HorizontalDivider(color = c.outline)
        Spacer(Modifier.height(RKBuySpacing.s12))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (unitFormatted != null) {
                    "$repeatCount × GHS $unitFormatted"
                } else {
                    "$repeatCount × ${request.effectiveBundleLabel}"
                },
                style = t.body,
                color = c.text2,
            )
            Text(
                text = if (totalFormatted != null) "GHS $totalFormatted total" else "${repeatCount}× total",
                style = t.title,
                color = c.accent,
            )
        }

        if (dryRunEnabled) {
            Spacer(Modifier.height(RKBuySpacing.s8))
            Text(
                text = "Note: Dry run mode is currently ON — a dry run navigates 1 pass up to the payment screen and cancels.",
                style = t.caption,
                color = c.text3,
            )
        }
    }
}

@Composable
private fun PaymentSelectionStep(
    flow: FlowDefinition,
    selectedPayment: String,
    smsTimeoutSeconds: Int,
    onSelectPayment: (String) -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    Text(
        text = "Choose how to pay for ${flow.title}.",
        style = t.body,
        color = c.text2,
    )

    flow.payments.forEach { method ->
        val selected = method == selectedPayment
        val isAirtime = method == RunEngine.PAYMENT_METHOD_AIRTIME
        val description = if (isAirtime) {
            "Fully hands-off. Confirms directly on the final USSD screen."
        } else {
            "Pauses at the PIN screen and sends a notification so you enter your PIN yourself in the system USSD dialog, then waits up to ${smsTimeoutSeconds}s for the confirmation SMS."
        }

        SelectableOptionCard(
            selected = selected,
            accentColor = c.accent,
            onClick = { onSelectPayment(method) },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                    ) {
                        Icon(
                            imageVector = if (isAirtime) RKBuyIcons.Bolt else RKBuyIcons.PinKey,
                            contentDescription = null,
                            tint = if (isAirtime) c.success else c.warning,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = formatPaymentMethodLabel(method),
                            style = t.title,
                            color = c.text,
                        )
                    }
                    Text(
                        text = description,
                        style = t.label,
                        color = c.text2,
                    )
                }
                Spacer(Modifier.width(RKBuySpacing.s12))
                SelectionIndicatorCircle(selected = selected)
            }
        }
    }
}

@Composable
private fun ReviewAndConfirmStep(
    request: RunRequest,
    simSummary: String?,
    setupStatus: SetupChecklistStatus,
    dryRunEnabled: Boolean,
    needsOfferDiscoveryForLive: Boolean,
    onSetDryRunEnabled: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val totalFormatted = RunRequest.formatPrice(request.computeTotalPrice())
    val totalDisplay = if (totalFormatted != null) {
        "GHS $totalFormatted"
    } else {
        "${request.repeatCount} × ${request.effectiveBundleLabel}"
    }

    // Dry run vs Real purchase mode switch card
    QwenCard(
        containerColor = if (dryRunEnabled) c.surface2 else c.warning.copy(alpha = 0.12f),
        borderColor = if (dryRunEnabled) c.outline else c.warning.copy(alpha = 0.6f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = RKBuySpacing.s12)) {
                Text(
                    text = if (dryRunEnabled) {
                        "Dry run · No payment will be made"
                    } else {
                        "Real purchase"
                    },
                    style = t.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (dryRunEnabled) c.accent else c.warning,
                )
                Text(
                    text = if (dryRunEnabled) {
                        "Tests menu navigation up to the payment screen, then cancels."
                    } else {
                        "Submits real USSD purchases. Stops immediately without retry on any failure."
                    },
                    style = t.caption,
                    color = c.text2,
                )
            }
            Switch(
                checked = dryRunEnabled,
                onCheckedChange = onSetDryRunEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = c.textOnPrimary,
                    checkedTrackColor = c.primary,
                    uncheckedThumbColor = c.textOnPrimary,
                    uncheckedTrackColor = c.warning,
                ),
            )
        }
    }

    // Order summary card with prominent Total Price (Section 14)
    QwenCard(
        containerColor = c.surface,
        borderColor = c.outline,
    ) {
        Text(
            text = "Purchase summary",
            style = t.title,
            color = c.text,
        )
        Spacer(Modifier.height(RKBuySpacing.s12))

        ReviewDetailRow("Network", request.network.displayName)
        ReviewDetailRow("Mapped SIM", simSummary ?: "Not mapped — set in Settings")
        ReviewDetailRow("Bundle type", "${request.flow.title} (${request.flow.dial})")
        ReviewDetailRow("Bundle", request.effectiveBundleLabel)
        ReviewDetailRow(
            "Repeat count",
            if (dryRunEnabled) "1 pass (dry run)" else "${request.repeatCount}×",
        )
        ReviewDetailRow("Payment", formatPaymentMethodLabel(request.paymentMethod))

        Spacer(Modifier.height(RKBuySpacing.s12))
        HorizontalDivider(color = c.outline)
        Spacer(Modifier.height(RKBuySpacing.s12))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Total price",
                style = t.title,
                color = c.text,
            )
            Text(
                text = if (dryRunEnabled) "GHS 0 (Dry run)" else totalDisplay,
                style = t.headline,
                color = if (dryRunEnabled) c.success else c.accent,
            )
        }
    }

    // PIN notice if Telecel Cash or MTN MoMo
    if (!dryRunEnabled && request.paymentMethod != RunEngine.PAYMENT_METHOD_AIRTIME) {
        QwenCard(
            containerColor = c.surface2,
            borderColor = c.outline,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = RKBuyIcons.PinKey,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "PIN safety: RK Buy will pause on each purchase and alert you to enter your PIN in the phone's USSD dialog. Your PIN is never typed, read, or stored.",
                    style = t.label,
                    color = c.text2,
                )
            }
        }
    }

    // MTN empty success pattern note
    if (!dryRunEnabled && request.network.patterns.success.isEmpty()) {
        QwenCard(
            containerColor = c.warning.copy(alpha = 0.10f),
            borderColor = c.warning.copy(alpha = 0.45f),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = RKBuyIcons.UnconfirmedShield,
                    contentDescription = null,
                    tint = c.warning,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "${request.network.displayName} confirmation pattern is not yet configured in catalog.json. After 1 purchase, RK Buy will capture the raw receipt text and stop safely as Unconfirmed without retrying.",
                    style = t.caption,
                    color = c.text2,
                )
            }
        }
    }

    if (needsOfferDiscoveryForLive) {
        QwenCard(
            containerColor = c.surface2,
            borderColor = c.warning.copy(alpha = 0.5f),
        ) {
            Text(
                text = "Run a quick dry-run offer discovery first so you can choose which ${request.flow.title} offer to buy.",
                style = t.label,
                color = c.warning,
            )
        }
    }

    val missingPrereq = when {
        simSummary == null -> "Assign ${request.network.displayName} to a SIM slot in Settings."
        !setupStatus.accessibilityReady -> "Turn on 'RK Buy USSD service' in Accessibility settings."
        !setupStatus.callPhoneGranted -> "Grant Phone permission in Settings."
        !dryRunEnabled &&
            request.paymentMethod != RunEngine.PAYMENT_METHOD_AIRTIME &&
            !setupStatus.receiveSmsGranted -> "Grant SMS permission in Settings for PIN confirmations."
        else -> null
    }
    if (missingPrereq != null) {
        QwenCard(
            containerColor = c.error.copy(alpha = 0.12f),
            borderColor = c.error.copy(alpha = 0.55f),
            onClick = onOpenSettings,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
            ) {
                Icon(
                    imageVector = RKBuyIcons.WarningTriangle,
                    contentDescription = null,
                    tint = c.error,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = missingPrereq,
                    style = t.label.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = RKBuyIcons.ChevronRight,
                    contentDescription = null,
                    tint = c.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmRealPurchaseBottomSheet(
    request: RunRequest,
    simDisplayLabel: String,
    onDismiss: () -> Unit,
    onConfirmStart: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var acknowledged by remember(request) { mutableStateOf(false) }

    val formattedTotal = RunRequest.formatPrice(request.computeTotalPrice())
    val totalDisplay = if (formattedTotal != null) {
        "GHS $formattedTotal"
    } else {
        "${request.repeatCount} × (${request.effectiveBundleLabel})"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.surface,
        contentColor = c.text,
        scrimColor = c.scrim, // Exact Section 14 scrim: black 55% in Dark, dark brown 45% in Light
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = RKBuySpacing.s24, vertical = RKBuySpacing.s12),
            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s16),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RKBuyRadius.r12)
                        .background(c.warning.copy(alpha = 0.16f)),
                ) {
                    Icon(
                        imageVector = RKBuyIcons.WarningTriangle,
                        contentDescription = null,
                        tint = c.warning,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column {
                    Text(
                        text = "Confirm real purchase",
                        style = t.headline,
                        color = c.text,
                    )
                    Text(
                        text = "Real money will be charged on this SIM.",
                        style = t.label,
                        color = c.text2,
                    )
                }
            }

            QwenCard(
                containerColor = c.surface2,
                borderColor = c.outline,
                contentPadding = PaddingValues(RKBuySpacing.s16),
            ) {
                ReviewDetailRow("Total price", totalDisplay, emphasize = true)
                Spacer(Modifier.height(RKBuySpacing.s8))
                HorizontalDivider(color = c.outline)
                Spacer(Modifier.height(RKBuySpacing.s8))
                ReviewDetailRow("SIM", simDisplayLabel)
                ReviewDetailRow("Payment method", formatPaymentMethodLabel(request.paymentMethod))
                ReviewDetailRow("Network & flow", "${request.network.displayName} · ${request.flow.title}")
                ReviewDetailRow("Bundle", "${request.repeatCount} × ${request.effectiveBundleLabel}")
            }

            // Mandatory acknowledgement checkbox — Start button stays disabled until ticked!
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clip(RKBuyRadius.r12)
                    .background(c.surface2)
                    .border(
                        width = 1.dp,
                        color = if (acknowledged) c.primary else c.outline,
                        shape = RKBuyRadius.r12,
                    )
                    .clickable { acknowledged = !acknowledged }
                    .padding(horizontal = RKBuySpacing.s12, vertical = RKBuySpacing.s8),
            ) {
                Checkbox(
                    checked = acknowledged,
                    onCheckedChange = { acknowledged = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = c.primary,
                        checkmarkColor = c.textOnPrimary,
                        uncheckedColor = c.text2,
                    ),
                )
                Spacer(Modifier.width(RKBuySpacing.s8))
                Text(
                    text = "I confirm spending $totalDisplay on $simDisplayLabel via ${formatPaymentMethodLabel(request.paymentMethod)}.",
                    style = t.label.copy(fontWeight = FontWeight.Medium),
                    color = c.text,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
            ) {
                QwenSecondaryButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                QwenPrimaryButton(
                    text = "Start",
                    enabled = acknowledged,
                    onClick = onConfirmStart,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(RKBuySpacing.s8))
        }
    }
}

@Composable
private fun ReviewDetailRow(
    label: String,
    value: String,
    emphasize: Boolean = false,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = if (emphasize) t.bodyMedium else t.label,
            color = c.text2,
        )
        Spacer(Modifier.width(RKBuySpacing.s12))
        Text(
            text = value,
            style = if (emphasize) t.headline else t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (emphasize) c.accent else c.text,
        )
    }
}

@Composable
private fun SelectableOptionCard(
    selected: Boolean,
    accentColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val c = RKBuyTheme.colors
    QwenCard(
        containerColor = if (selected) c.surface2 else c.surface,
        borderColor = if (selected) accentColor else c.outline,
        onClick = onClick,
    ) {
        content()
    }
}

@Composable
private fun SelectionIndicatorCircle(selected: Boolean) {
    val c = RKBuyTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(22.dp)
            .clip(RKBuyRadius.full)
            .background(if (selected) c.primary else c.surface3)
            .border(1.5.dp, if (selected) c.primary else c.outline, RKBuyRadius.full),
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(RKBuyRadius.full)
                    .background(c.textOnPrimary),
            )
        }
    }
}
