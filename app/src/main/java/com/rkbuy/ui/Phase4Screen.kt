package com.rkbuy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rkbuy.data.SettingsStore
import com.rkbuy.data.SimRef
import com.rkbuy.engine.RunPhase
import com.rkbuy.engine.RunRequest
import com.rkbuy.engine.RunService
import com.rkbuy.engine.RunSnapshot
import com.rkbuy.engine.StopReason
import com.rkbuy.engine.UNCONFIRMED_WARNING_MESSAGE
import com.rkbuy.flow.Catalog
import com.rkbuy.flow.FlowDefinition
import com.rkbuy.flow.MenuOption
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.ussd.DialMethod
import com.rkbuy.ussd.SimInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class SetupStatus(
    val accessibilityEnabled: Boolean,
    val callPhone: Boolean,
    val readPhoneState: Boolean,
    val receiveSms: Boolean,
    /** null = not needed on this Android version */
    val postNotifications: Boolean?,
    val batteryUnrestricted: Boolean,
)

class Phase4Actions(
    val requestPermissions: () -> Unit,
    val openAccessibilitySettings: () -> Unit,
    val openAppInfo: () -> Unit,
    val openBatterySettings: () -> Unit,
    val setDryRunEnabled: (Boolean) -> Unit,
    val setMaxRepeatCap: (Int) -> Unit,
    val setSmsTimeoutSeconds: (Int) -> Unit,
    val assignSim: (NetworkCatalog, SimRef) -> Unit,
    val clearSim: (NetworkCatalog) -> Unit,
    val onOpenRealPurchaseSheet: (RunRequest) -> Unit,
    val onDismissRealPurchaseSheet: () -> Unit,
    val startRun: (RunRequest, SimRef) -> Unit,
    val startScreenOffDryRun: (RunRequest, SimRef) -> Unit,
    val stopRun: () -> Unit,
    val setDelayedMethod: (DialMethod) -> Unit,
    val copyLog: () -> Unit,
    val shareLog: () -> Unit,
    val clearLog: () -> Unit,
)

private data class PendingRealConfirmation(
    val request: RunRequest,
    val sim: SimRef,
    val simDisplayLabel: String,
)

private val Good = Color(0xFF2E7D32)
private val Bad = Color(0xFFC62828)
private val WarnAmber = Color(0xFFB06000)
private val DryRunBannerBg = Color(0xFFE8F5E9)
private val LiveModeBannerBg = Color(0xFFFFEBEE)
private val ActiveRunCardBg = Color(0xFFFFF8E1)
private val UnconfirmedCardBg = Color(0xFFFFF3E0)

@Composable
fun Phase4Screen(
    catalog: Catalog,
    refreshTick: Int,
    status: () -> SetupStatus,
    sims: () -> List<SimInfo>,
    mappingFlow: Flow<Map<String, SimRef>>,
    dryRunEnabledFlow: Flow<Boolean>,
    maxRepeatCapFlow: Flow<Int>,
    smsTimeoutSecondsFlow: Flow<Int>,
    accessibilityConnected: StateFlow<Boolean>,
    runSnapshotFlow: StateFlow<RunSnapshot>,
    discoveredOffersFlow: StateFlow<Map<String, List<MenuOption>>>,
    logEntries: StateFlow<List<String>>,
    delayedMethod: DialMethod,
    actions: Phase4Actions,
) {
    val connected by accessibilityConnected.collectAsState()
    val snapshot by runSnapshotFlow.collectAsState()
    val discoveredOffersByFlow by discoveredOffersFlow.collectAsState()
    val mapping by mappingFlow.collectAsState(initial = emptyMap())
    val dryRunEnabled by dryRunEnabledFlow.collectAsState(initial = SettingsStore.DEFAULT_DRY_RUN_ENABLED)
    val maxRepeatCap by maxRepeatCapFlow.collectAsState(initial = SettingsStore.DEFAULT_MAX_REPEAT_CAP)
    val smsTimeoutSeconds by smsTimeoutSecondsFlow.collectAsState(initial = SettingsStore.DEFAULT_SMS_TIMEOUT_SECONDS)
    val entries by logEntries.collectAsState()

    val currentStatus = remember(refreshTick, connected) { status() }
    val simList = remember(refreshTick, currentStatus.readPhoneState) { sims() }

    var pendingConfirmation by remember { mutableStateOf<PendingRealConfirmation?>(null) }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "RK Buy - Phase 5 & 7 Engine",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )

                RunModeHeaderBanner(dryRunEnabled = dryRunEnabled)

                if (snapshot.isRunning || snapshot.phase != RunPhase.IDLE) {
                    RunStatusCard(snapshot = snapshot, actions = actions)
                }

                RunSettingsCard(
                    dryRunEnabled = dryRunEnabled,
                    maxRepeatCap = maxRepeatCap,
                    smsTimeoutSeconds = smsTimeoutSeconds,
                    running = snapshot.isRunning,
                    actions = actions,
                )

                SetupSection(currentStatus, connected, actions)

                SimMappingSection(
                    networks = catalog.networkList,
                    canRead = currentStatus.readPhoneState,
                    sims = simList,
                    mapping = mapping,
                    running = snapshot.isRunning,
                    actions = actions,
                )

                catalog.networkList.forEachIndexed { netIdx, network ->
                    NetworkFlowsSection(
                        sectionNumber = 4 + netIdx,
                        network = network,
                        simRef = mapping[network.id],
                        sims = simList,
                        connected = connected,
                        dryRunEnabled = dryRunEnabled,
                        maxRepeatCap = maxRepeatCap,
                        smsTimeoutSeconds = smsTimeoutSeconds,
                        running = snapshot.isRunning,
                        discoveredOffersByFlow = discoveredOffersByFlow,
                        onRequestStart = { request, sim, simDisplay ->
                            if (request.dryRun) {
                                actions.startRun(request, sim)
                            } else {
                                actions.onOpenRealPurchaseSheet(request)
                                pendingConfirmation = PendingRealConfirmation(
                                    request = request,
                                    sim = sim,
                                    simDisplayLabel = simDisplay,
                                )
                            }
                        },
                        onRequestScreenOffDryRun = { request, sim ->
                            actions.startScreenOffDryRun(request, sim)
                        },
                    )
                }

                ScreenOffMethodSection(
                    sectionNumber = 4 + catalog.networkList.size,
                    delayedMethod = delayedMethod,
                    running = snapshot.isRunning,
                    actions = actions,
                )

                LogSection(
                    sectionNumber = 5 + catalog.networkList.size,
                    entries = entries,
                    actions = actions,
                )
            }
        }

        val pending = pendingConfirmation
        if (pending != null) {
            ConfirmRealPurchaseSheet(
                pending = pending,
                onDismiss = {
                    pendingConfirmation = null
                    actions.onDismissRealPurchaseSheet()
                },
                onConfirmStart = {
                    val toStart = pending
                    pendingConfirmation = null
                    actions.startRun(toStart.request, toStart.sim)
                },
            )
        }
    }
}

@Composable
private fun RunModeHeaderBanner(dryRunEnabled: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (dryRunEnabled) DryRunBannerBg else LiveModeBannerBg
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = if (dryRunEnabled) {
                    "Dry run · No payment will be made"
                } else {
                    "Real purchase"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (dryRunEnabled) Good else Bad,
            )
            Text(
                text = if (dryRunEnabled) {
                    "Dry run mode navigates all menus up to the payment screen and cancels automatically."
                } else {
                    "Live mode is ON. Every run requires confirming the summary & total price before dialing, " +
                        "and stops immediately on any unknown or failed response without automatic retry."
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun RunStatusCard(snapshot: RunSnapshot, actions: Phase4Actions) {
    val isUnconfirmed = snapshot.stopReason == StopReason.UNCONFIRMED
    val cardBg = when {
        isUnconfirmed -> UnconfirmedCardBg
        snapshot.isRunning -> ActiveRunCardBg
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = cardBg),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val modeTag = if (snapshot.dryRun) "Dry run · No payment will be made" else "Real purchase"
            Text(modeTag, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)

            val progressHeadline = when {
                snapshot.dryRun && snapshot.phase == RunPhase.DONE ->
                    "Dry run complete (cancelled at payment)"
                snapshot.dryRun ->
                    "Dry run · ${snapshot.flowTitle.orEmpty()}"
                isUnconfirmed ->
                    "UNCONFIRMED · ${snapshot.confirmedCount} of ${snapshot.targetCount} confirmed"
                else ->
                    "${snapshot.confirmedCount} of ${snapshot.targetCount} confirmed"
            }
            val headlineColor = when {
                isUnconfirmed -> WarnAmber
                snapshot.isRunning -> Color(0xFFE65100)
                snapshot.phase == RunPhase.DONE -> Good
                snapshot.phase == RunPhase.STOPPED -> Bad
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(
                progressHeadline,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = headlineColor,
            )

            Text(
                "State: ${snapshot.phase.plainLabel} (${snapshot.phase.name})" +
                    (snapshot.stopReason?.let { " · Stop reason: ${it.name}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )

            if (snapshot.phase == RunPhase.HALT_FOR_PIN) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFCDD2)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "🔑 PIN NEEDED: Enter your PIN in the phone's USSD dialog now and tap Send. RK Buy never reads, types, or stores your PIN.",
                        color = Color(0xFF7F0000),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            if (isUnconfirmed) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE0B2)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "⚠ UNCONFIRMED: $UNCONFIRMED_WARNING_MESSAGE",
                        color = Color(0xFF4E2600),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            } else {
                Text(snapshot.statusMessage, style = MaterialTheme.typography.bodyMedium)
            }

            if (!snapshot.rawFinalText.isNullOrBlank() && !snapshot.isRunning) {
                Text(
                    "Last USSD screen:\n${snapshot.rawFinalText}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }

            if (snapshot.isRunning) {
                Button(
                    onClick = actions.stopRun,
                    colors = ButtonDefaults.buttonColors(containerColor = Bad, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Stop", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun RunSettingsCard(
    dryRunEnabled: Boolean,
    maxRepeatCap: Int,
    smsTimeoutSeconds: Int,
    running: Boolean,
    actions: Phase4Actions,
) {
    SectionCard("1. Run Mode & Safety Limits") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Dry run mode", fontWeight = FontWeight.SemiBold)
                Text(
                    "ON = stops at payment screen & cancels. OFF = live purchase.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = dryRunEnabled,
                onCheckedChange = actions.setDryRunEnabled,
                enabled = !running,
            )
        }
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Maximum repeat cap: $maxRepeatCap", fontWeight = FontWeight.SemiBold)
                Text("Hard limit on purchases per run (1–${SettingsStore.MAX_REPEAT_CAP_LIMIT}).", style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { actions.setMaxRepeatCap(maxRepeatCap - 1) },
                    enabled = !running && maxRepeatCap > SettingsStore.MIN_REPEAT_CAP,
                ) { Text("-") }
                Text("$maxRepeatCap", fontWeight = FontWeight.Bold)
                OutlinedButton(
                    onClick = { actions.setMaxRepeatCap(maxRepeatCap + 1) },
                    enabled = !running && maxRepeatCap < SettingsStore.MAX_REPEAT_CAP_LIMIT,
                ) { Text("+") }
            }
        }
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("SMS confirmation wait: ${smsTimeoutSeconds}s", fontWeight = FontWeight.SemiBold)
                Text(
                    "Wait time after PIN entry (${SettingsStore.MIN_SMS_TIMEOUT_SECONDS}–${SettingsStore.MAX_SMS_TIMEOUT_SECONDS}s).",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { actions.setSmsTimeoutSeconds(smsTimeoutSeconds - 15) },
                    enabled = !running && smsTimeoutSeconds > SettingsStore.MIN_SMS_TIMEOUT_SECONDS,
                ) { Text("-15s") }
                OutlinedButton(
                    onClick = { actions.setSmsTimeoutSeconds(smsTimeoutSeconds + 15) },
                    enabled = !running && smsTimeoutSeconds < SettingsStore.MAX_SMS_TIMEOUT_SECONDS,
                ) { Text("+15s") }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun StatusRow(label: String, ok: Boolean?, okText: String = "yes", badText: String = "NO") {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        when (ok) {
            null -> Text("not needed", color = Color.Gray)
            true -> Text(okText, color = Good, fontWeight = FontWeight.Bold)
            false -> Text(badText, color = Bad, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SetupSection(s: SetupStatus, connected: Boolean, actions: Phase4Actions) {
    SectionCard("2. Setup status") {
        StatusRow("Accessibility service enabled", s.accessibilityEnabled)
        StatusRow("RK Buy USSD service running", connected)
        StatusRow("CALL_PHONE (dial codes)", s.callPhone)
        StatusRow("READ_PHONE_STATE (list SIMs)", s.readPhoneState)
        StatusRow("RECEIVE_SMS (PIN confirmations)", s.receiveSms)
        StatusRow("POST_NOTIFICATIONS", s.postNotifications)
        StatusRow("Battery: unrestricted", s.batteryUnrestricted, badText = "optimized")
        Spacer(Modifier.height(4.dp))
        Button(onClick = actions.requestPermissions, modifier = Modifier.fillMaxWidth()) {
            Text("Grant permissions")
        }
        OutlinedButton(onClick = actions.openAccessibilitySettings, modifier = Modifier.fillMaxWidth()) {
            Text("Open Accessibility settings")
        }
        OutlinedButton(onClick = actions.openAppInfo, modifier = Modifier.fillMaxWidth()) {
            Text("Open app info (Allow restricted settings)")
        }
        OutlinedButton(onClick = actions.openBatterySettings, modifier = Modifier.fillMaxWidth()) {
            Text("Open battery optimization settings")
        }
        Text(
            "After updating the APK: verify 'RK Buy USSD service running' says yes. If enabled=yes " +
                "but running=NO, toggle the service off and back on once in Accessibility settings.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SimMappingSection(
    networks: List<NetworkCatalog>,
    canRead: Boolean,
    sims: List<SimInfo>,
    mapping: Map<String, SimRef>,
    running: Boolean,
    actions: Phase4Actions,
) {
    SectionCard("3. Which SIM is which?") {
        Text(
            "Tap to assign each catalog network to a SIM. Phone labels are shown as info only; RK Buy never guesses.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (!canRead) {
            Text("Grant READ_PHONE_STATE to see the SIM list.", color = Bad)
            return@SectionCard
        }
        if (sims.isEmpty()) {
            Text("No call-capable SIMs found.", color = Bad)
            return@SectionCard
        }
        sims.forEachIndexed { index, sim ->
            if (index > 0) HorizontalDivider()
            val assignedNetwork = networks.firstOrNull { mapping[it.id] == sim.ref }
            Text("Account ${index + 1}: ${sim.label}", fontWeight = FontWeight.SemiBold)
            if (sim.description.isNotBlank()) Text(sim.description, style = MaterialTheme.typography.bodySmall)
            if (sim.slotInfo.isNotBlank()) Text(sim.slotInfo, style = MaterialTheme.typography.bodySmall)
            Text("id=${sim.ref.id}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            Text(
                "Assigned to: ${assignedNetwork?.displayName ?: "nothing"}",
                fontWeight = FontWeight.Bold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                networks.forEach { network ->
                    val isAssigned = mapping[network.id] == sim.ref
                    if (isAssigned) {
                        OutlinedButton(
                            onClick = { actions.clearSim(network) },
                            enabled = !running,
                        ) {
                            Text("Unset ${network.displayName}")
                        }
                    } else {
                        Button(
                            onClick = { actions.assignSim(network, sim.ref) },
                            enabled = !running,
                        ) {
                            Text("This is ${network.displayName}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkFlowsSection(
    sectionNumber: Int,
    network: NetworkCatalog,
    simRef: SimRef?,
    sims: List<SimInfo>,
    connected: Boolean,
    dryRunEnabled: Boolean,
    maxRepeatCap: Int,
    smsTimeoutSeconds: Int,
    running: Boolean,
    discoveredOffersByFlow: Map<String, List<MenuOption>>,
    onRequestStart: (RunRequest, SimRef, String) -> Unit,
    onRequestScreenOffDryRun: (RunRequest, SimRef) -> Unit,
) {
    SectionCard("$sectionNumber. ${network.displayName} Flows (${network.flows.size})") {
        val sim = sims.firstOrNull { it.ref == simRef }
        val simDisplay = if (sim != null) {
            "${sim.label}${if (sim.slotInfo.isNotBlank()) " (${sim.slotInfo})" else ""}"
        } else {
            ""
        }
        when {
            simRef == null -> Text("Assign the ${network.displayName} SIM in section 3 first.", color = Bad)
            sim == null -> Text("The assigned ${network.displayName} SIM is not available. Re-assign in section 3.", color = Bad)
            else -> Text("SIM: $simDisplay", style = MaterialTheme.typography.bodySmall)
        }
        if (!connected) {
            Text(
                "Enable 'RK Buy USSD service' in section 2 before running.",
                color = Bad,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        network.flows.forEachIndexed { idx, flow ->
            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            val discoveredOffers = discoveredOffersByFlow[RunService.flowKey(network.id, flow.id)].orEmpty()
            CatalogFlowCard(
                network = network,
                flow = flow,
                simReady = simRef != null && sim != null,
                simRef = simRef,
                simDisplay = simDisplay,
                dryRunEnabled = dryRunEnabled,
                maxRepeatCap = maxRepeatCap,
                smsTimeoutSeconds = smsTimeoutSeconds,
                running = running,
                discoveredOffers = discoveredOffers,
                onRequestStart = onRequestStart,
                onRequestScreenOffDryRun = onRequestScreenOffDryRun,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogFlowCard(
    network: NetworkCatalog,
    flow: FlowDefinition,
    simReady: Boolean,
    simRef: SimRef?,
    simDisplay: String,
    dryRunEnabled: Boolean,
    maxRepeatCap: Int,
    smsTimeoutSeconds: Int,
    running: Boolean,
    discoveredOffers: List<MenuOption>,
    onRequestStart: (RunRequest, SimRef, String) -> Unit,
    onRequestScreenOffDryRun: (RunRequest, SimRef) -> Unit,
) {
    var selectedBundleIndex by rememberSaveable(network.id, flow.id) { mutableIntStateOf(0) }
    var selectedOfferLabel by rememberSaveable(network.id, flow.id) { mutableStateOf("") }
    var amountText by rememberSaveable(network.id, flow.id) {
        mutableStateOf(flow.amountInput?.minDisplay.orEmpty())
    }
    var repeatCount by rememberSaveable(network.id, flow.id) { mutableIntStateOf(1) }
    var paymentIndex by rememberSaveable(network.id, flow.id) { mutableIntStateOf(0) }

    // Keep repeatCount clamped within 1..maxRepeatCap whenever the cap changes.
    LaunchedEffect(maxRepeatCap) {
        if (repeatCount > maxRepeatCap) repeatCount = maxRepeatCap
        if (repeatCount < 1) repeatCount = 1
    }

    // Auto-select the first discovered offer if the current choice isn't among discoveredOffers.
    LaunchedEffect(discoveredOffers) {
        if (discoveredOffers.isNotEmpty() && discoveredOffers.none { it.label == selectedOfferLabel }) {
            selectedOfferLabel = discoveredOffers.first().label
        }
    }

    val selectedBundle = flow.bundles.getOrNull(selectedBundleIndex) ?: flow.bundles.firstOrNull()
    val activeOfferLabel = selectedOfferLabel.takeIf { lbl ->
        lbl.isNotBlank() && discoveredOffers.any { it.label == lbl }
    }
    val validatedAmount = flow.amountInput?.validate(amountText)
    val amountValid = flow.amountInput == null || validatedAmount != null
    val selectedPayment = flow.payments.getOrNull(paymentIndex) ?: flow.payments.first()

    val effectiveRepeat = if (dryRunEnabled) 1 else repeatCount.coerceIn(1, maxRepeatCap)

    val candidateRequest = RunRequest(
        network = network,
        flow = flow,
        selectedBundle = selectedBundle,
        selectedOfferLabel = activeOfferLabel,
        amountInput = validatedAmount,
        paymentMethod = selectedPayment,
        repeatCount = effectiveRepeat,
        maxRepeatCap = maxRepeatCap,
        dryRun = dryRunEnabled,
        smsConfirmationTimeoutSeconds = smsTimeoutSeconds,
    )

    val needsOfferDiscoveryFirst = !dryRunEnabled &&
        flow.bundles.isEmpty() &&
        flow.amountInput == null &&
        activeOfferLabel == null

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "${flow.title}  (${flow.dial})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )

        if (flow.bundles.isNotEmpty()) {
            Text("Bundle:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                flow.bundles.forEachIndexed { bIdx, bundle ->
                    FilterChip(
                        selected = bIdx == selectedBundleIndex,
                        onClick = { selectedBundleIndex = bIdx },
                        enabled = !running,
                        label = { Text("${bundle.match} (GHS ${bundle.priceDisplay})") },
                    )
                }
            }
        }

        // Interactive offer picker for dynamic menus such as Daily M4M (*530#)
        if (flow.bundles.isEmpty() && discoveredOffers.isNotEmpty()) {
            Text(
                "Which ${flow.title} offer do you want?",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = Good,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                discoveredOffers.forEach { opt ->
                    FilterChip(
                        selected = opt.label == activeOfferLabel,
                        onClick = { selectedOfferLabel = opt.label },
                        enabled = !running,
                        label = { Text(opt.label) },
                    )
                }
            }
            TextButton(
                onClick = {
                    simRef?.let { sim ->
                        val refreshRequest = candidateRequest.copy(
                            selectedOfferLabel = null,
                            dryRun = true,
                            repeatCount = 1,
                        )
                        onRequestStart(refreshRequest, sim, simDisplay)
                    }
                },
                enabled = simReady && !running && amountValid,
            ) {
                Text("Refresh ${flow.title} offers (dry run)")
            }
        } else if (flow.bundles.isEmpty() && flow.amountInput == null) {
            Text(
                "Dynamic offers (${flow.dial}): run once to load your SIM's current offers, then pick which one you want.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (flow.amountInput != null) {
            val range = flow.amountInput
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                enabled = !running,
                singleLine = true,
                isError = !amountValid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = { Text("Amount GHS (${range.minDisplay} – ${range.maxDisplay})") },
                supportingText = {
                    if (!amountValid) {
                        Text(
                            "Enter an amount between ${range.minDisplay} and ${range.maxDisplay}",
                            color = Bad,
                        )
                    } else {
                        Text("Tip: ${range.minDisplay} GHS is the smallest bundle test.")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Payment method chips
        Text("Payment method:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            flow.payments.forEachIndexed { pIdx, payment ->
                FilterChip(
                    selected = pIdx == paymentIndex,
                    onClick = { paymentIndex = pIdx },
                    enabled = !running,
                    label = { Text(formatPaymentMethod(payment)) },
                )
            }
        }

        // Repeat count & total price preview for Real Purchase mode
        if (!dryRunEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("How many times (cap $maxRepeatCap):", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { if (repeatCount > 1) repeatCount-- },
                        enabled = !running && repeatCount > 1,
                    ) { Text("-") }
                    Text("$effectiveRepeat", fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = { if (repeatCount < maxRepeatCap) repeatCount++ },
                        enabled = !running && repeatCount < maxRepeatCap,
                    ) { Text("+") }
                }
            }

            val totalFormatted = RunRequest.formatPrice(candidateRequest.computeTotalPrice())
            Text(
                text = if (totalFormatted != null) {
                    "Total price: GHS $totalFormatted ($effectiveRepeat x ${candidateRequest.effectiveBundleLabel})"
                } else {
                    "Total price: $effectiveRepeat x (${candidateRequest.effectiveBundleLabel})"
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
        }

        val baseReady = simReady && !running && amountValid && (flow.bundles.isEmpty() || selectedBundle != null)

        when {
            dryRunEnabled -> {
                Button(
                    onClick = {
                        simRef?.let { onRequestStart(candidateRequest, it, simDisplay) }
                    },
                    enabled = baseReady,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Dry Run (stops before payment & cancels)")
                }
                OutlinedButton(
                    onClick = {
                        simRef?.let { onRequestScreenOffDryRun(candidateRequest, it) }
                    },
                    enabled = baseReady,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Dry Run after ${RunService.SCREEN_OFF_DELAY_SECONDS} s delay (screen-off)")
                }
            }

            needsOfferDiscoveryFirst -> {
                OutlinedButton(
                    onClick = {
                        simRef?.let { sim ->
                            val discoverReq = candidateRequest.copy(
                                selectedOfferLabel = null,
                                dryRun = true,
                                repeatCount = 1,
                            )
                            onRequestStart(discoverReq, sim, simDisplay)
                        }
                    },
                    enabled = baseReady,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Discover ${flow.title} offers first (Dry run · no payment)")
                }
            }

            else -> {
                Button(
                    onClick = {
                        simRef?.let { onRequestStart(candidateRequest, it, simDisplay) }
                    },
                    enabled = baseReady,
                    colors = ButtonDefaults.buttonColors(containerColor = Bad, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val totalStr = RunRequest.formatPrice(candidateRequest.computeTotalPrice())
                    val priceSuffix = if (totalStr != null) " · GHS $totalStr" else ""
                    Text("Review & Buy ($effectiveRepeat x$priceSuffix)", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfirmRealPurchaseSheet(
    pending: PendingRealConfirmation,
    onDismiss: () -> Unit,
    onConfirmStart: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var acknowledged by remember(pending) { mutableStateOf(false) }

    val req = pending.request
    val formattedTotal = RunRequest.formatPrice(req.computeTotalPrice())
    val totalDisplay = if (formattedTotal != null) {
        "GHS $formattedTotal"
    } else {
        "${req.repeatCount} x (${req.effectiveBundleLabel})"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Confirm real purchase",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Bad,
            )
            Text(
                "This run will submit real USSD purchases and charge your account. Please check every detail below.",
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider()
            SummaryDetailRow("Network", req.network.displayName)
            SummaryDetailRow("SIM", pending.simDisplayLabel)
            SummaryDetailRow("Flow", "${req.flow.title} (${req.flow.dial})")
            SummaryDetailRow("Bundle / Amount", req.effectiveBundleLabel)
            SummaryDetailRow("Repeat count", "${req.repeatCount}")
            SummaryDetailRow("Payment method", formatPaymentMethod(req.paymentMethod))
            SummaryDetailRow("Total price", totalDisplay, emphasize = true)
            HorizontalDivider()

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { acknowledged = !acknowledged }
                    .padding(vertical = 4.dp),
            ) {
                Checkbox(
                    checked = acknowledged,
                    onCheckedChange = { acknowledged = it },
                )
                Text(
                    "I confirm this real purchase ($totalDisplay) and understand my account will be charged.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = onConfirmStart,
                    enabled = acknowledged,
                    colors = ButtonDefaults.buttonColors(containerColor = Bad, contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Start", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SummaryDetailRow(label: String, value: String, emphasize: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
        Text(
            value,
            style = if (emphasize) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = if (emphasize) FontWeight.Bold else FontWeight.SemiBold,
            color = if (emphasize) Bad else Color.Unspecified,
        )
    }
}

private fun formatPaymentMethod(paymentId: String): String =
    paymentId.split('_').joinToString(" ") { part ->
        when {
            part.equals("momo", ignoreCase = true) -> "MoMo"
            else -> part.replaceFirstChar { it.uppercase() }
        }
    }

@Composable
private fun ScreenOffMethodSection(
    sectionNumber: Int,
    delayedMethod: DialMethod,
    running: Boolean,
    actions: Phase4Actions,
) {
    SectionCard("$sectionNumber. Screen-off delayed dial method") {
        Text(
            "Used only by the 'after ${RunService.SCREEN_OFF_DELAY_SECONDS} s delay' dry-run buttons.",
            style = MaterialTheme.typography.bodySmall,
        )
        DialMethod.entries.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = m == delayedMethod,
                    onClick = { actions.setDelayedMethod(m) },
                    enabled = !running,
                )
                Text(m.displayName, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun LogSection(sectionNumber: Int, entries: List<String>, actions: Phase4Actions) {
    SectionCard("$sectionNumber. Live log (${entries.size} entries)") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = actions.copyLog) { Text("Copy log") }
            Button(onClick = actions.shareLog) { Text("Share log") }
            TextButton(onClick = actions.clearLog) { Text("Clear log") }
        }
        val listState = rememberLazyListState()
        LaunchedEffect(entries.size) {
            if (entries.isNotEmpty()) listState.scrollToItem(entries.size - 1)
        }
        SelectionContainer {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .background(Color(0xFF111111))
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(entries) { line ->
                    Text(
                        line,
                        color = Color(0xFFE0E0E0),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                    )
                }
            }
        }
    }
}
