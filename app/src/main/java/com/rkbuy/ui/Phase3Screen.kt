package com.rkbuy.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.rkbuy.data.SimRef
import com.rkbuy.flow.BundleOption
import com.rkbuy.flow.Catalog
import com.rkbuy.flow.DryRunOutcome
import com.rkbuy.flow.FlowDefinition
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.ussd.DelayedDialService
import com.rkbuy.ussd.DialMethod
import com.rkbuy.ussd.DryRunStatus
import com.rkbuy.ussd.SimInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class SetupStatus(
    val accessibilityEnabled: Boolean,
    val callPhone: Boolean,
    val readPhoneState: Boolean,
    /** null = not needed on this Android version */
    val postNotifications: Boolean?,
    val batteryUnrestricted: Boolean,
)

class Phase3Actions(
    val requestPermissions: () -> Unit,
    val openAccessibilitySettings: () -> Unit,
    val openAppInfo: () -> Unit,
    val openBatterySettings: () -> Unit,
    val assignSim: (NetworkCatalog, SimRef) -> Unit,
    val clearSim: (NetworkCatalog) -> Unit,
    val startDryRun: (NetworkCatalog, FlowDefinition, SimRef, BundleOption?, String?) -> Unit,
    val startScreenOffDryRun: (NetworkCatalog, FlowDefinition, SimRef, BundleOption?, String?) -> Unit,
    val stopNow: () -> Unit,
    val setDelayedMethod: (DialMethod) -> Unit,
    val copyLog: () -> Unit,
    val shareLog: () -> Unit,
    val clearLog: () -> Unit,
)

private val Good = Color(0xFF2E7D32)
private val Bad = Color(0xFFC62828)
private val DryRunBannerBg = Color(0xFFE8F5E9)
private val ActiveRunBannerBg = Color(0xFFFFF3E0)

@Composable
fun Phase3Screen(
    catalog: Catalog,
    refreshTick: Int,
    status: () -> SetupStatus,
    sims: () -> List<SimInfo>,
    mappingFlow: Flow<Map<String, SimRef>>,
    accessibilityConnected: StateFlow<Boolean>,
    dryRunStatusFlow: StateFlow<DryRunStatus>,
    logEntries: StateFlow<List<String>>,
    delayedMethod: DialMethod,
    actions: Phase3Actions,
) {
    val connected by accessibilityConnected.collectAsState()
    val dryRunStatus by dryRunStatusFlow.collectAsState()
    val mapping by mappingFlow.collectAsState(initial = emptyMap())
    val entries by logEntries.collectAsState()
    val currentStatus = remember(refreshTick, connected) { status() }
    val simList = remember(refreshTick, currentStatus.readPhoneState) { sims() }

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
                    "RK Buy - Phase 3 Catalog & Dry Runs",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )

                DryRunModeBanner()

                if (dryRunStatus.running || dryRunStatus.stepText != "Idle") {
                    ActiveDryRunCard(dryRunStatus, actions)
                }

                SetupSection(currentStatus, connected, actions)
                SimMappingSection(
                    networks = catalog.networkList,
                    canRead = currentStatus.readPhoneState,
                    sims = simList,
                    mapping = mapping,
                    running = dryRunStatus.running,
                    actions = actions,
                )

                catalog.networkList.forEachIndexed { netIdx, network ->
                    NetworkFlowsSection(
                        sectionNumber = 3 + netIdx,
                        network = network,
                        simRef = mapping[network.id],
                        sims = simList,
                        connected = connected,
                        running = dryRunStatus.running,
                        actions = actions,
                    )
                }

                ScreenOffMethodSection(
                    sectionNumber = 3 + catalog.networkList.size,
                    delayedMethod = delayedMethod,
                    running = dryRunStatus.running,
                    actions = actions,
                )

                LogSection(
                    sectionNumber = 4 + catalog.networkList.size,
                    entries = entries,
                    actions = actions,
                )
            }
        }
    }
}

@Composable
private fun DryRunModeBanner() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DryRunBannerBg),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "Dry run · No payment will be made",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Good,
            )
            Text(
                "All flows below are rendered dynamically from assets/catalog.json. Each dry run navigates " +
                    "menus up to the payment screen, logs the screen text, and taps Cancel automatically.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ActiveDryRunCard(dryRunStatus: DryRunStatus, actions: Phase3Actions) {
    val passed = dryRunStatus.lastOutcome is DryRunOutcome.ReachedPaymentAndCancelled
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (dryRunStatus.running) ActiveRunBannerBg else MaterialTheme.colorScheme.surfaceVariant
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val header = when {
                dryRunStatus.running && dryRunStatus.isScreenOffTest ->
                    "DRY RUN IN PROGRESS (screen-off test)"
                dryRunStatus.running ->
                    "DRY RUN IN PROGRESS (screen kept awake)"
                passed ->
                    "LAST DRY RUN: REACHED PAYMENT SCREEN & CANCELLED"
                dryRunStatus.lastOutcome is DryRunOutcome.Stopped ->
                    "LAST DRY RUN: STOPPED"
                else ->
                    "DRY RUN STATUS"
            }
            val headerColor = when {
                dryRunStatus.running -> Color(0xFFE65100)
                passed -> Good
                dryRunStatus.lastOutcome is DryRunOutcome.Stopped -> Bad
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(header, fontWeight = FontWeight.Bold, color = headerColor)
            Text(dryRunStatus.stepText, style = MaterialTheme.typography.bodyMedium)
            if (dryRunStatus.running) {
                Button(
                    onClick = actions.stopNow,
                    colors = ButtonDefaults.buttonColors(containerColor = Bad, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Stop / Cancel Now", fontWeight = FontWeight.Bold)
                }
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
private fun SetupSection(s: SetupStatus, connected: Boolean, actions: Phase3Actions) {
    SectionCard("1. Setup status") {
        StatusRow("Accessibility service enabled", s.accessibilityEnabled)
        StatusRow("RK Buy USSD service (Phase 3) running", connected)
        StatusRow("CALL_PHONE (dial codes)", s.callPhone)
        StatusRow("READ_PHONE_STATE (list SIMs)", s.readPhoneState)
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
            "After updating the APK: verify 'RK Buy USSD service (Phase 3) running' says yes. If enabled=yes " +
                "but running=NO, open Accessibility settings and toggle the service off and back on once.",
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
    actions: Phase3Actions,
) {
    SectionCard("2. Which SIM is which?") {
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
    running: Boolean,
    actions: Phase3Actions,
) {
    SectionCard("$sectionNumber. ${network.displayName} Catalog Flows (${network.flows.size})") {
        val sim = sims.firstOrNull { it.ref == simRef }
        when {
            simRef == null -> Text("Assign the ${network.displayName} SIM in section 2 first.", color = Bad)
            sim == null -> Text("The assigned ${network.displayName} SIM is not available. Re-assign in section 2.", color = Bad)
            else -> Text(
                "SIM: ${sim.label}${if (sim.slotInfo.isNotBlank()) " (${sim.slotInfo})" else ""}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!connected) {
            Text(
                "Enable 'RK Buy USSD service (Phase 3)' in section 1 before running.",
                color = Bad,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        network.flows.forEachIndexed { idx, flow ->
            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            CatalogFlowItem(
                network = network,
                flow = flow,
                simReady = simRef != null && sim != null,
                simRef = simRef,
                running = running,
                actions = actions,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogFlowItem(
    network: NetworkCatalog,
    flow: FlowDefinition,
    simReady: Boolean,
    simRef: SimRef?,
    running: Boolean,
    actions: Phase3Actions,
) {
    var selectedBundleIndex by rememberSaveable(network.id, flow.id) { mutableIntStateOf(0) }
    var amountText by rememberSaveable(network.id, flow.id) {
        mutableStateOf(flow.amountInput?.minDisplay.orEmpty())
    }

    val selectedBundle = flow.bundles.getOrNull(selectedBundleIndex) ?: flow.bundles.firstOrNull()
    val validatedAmount = flow.amountInput?.validate(amountText)
    val amountValid = flow.amountInput == null || validatedAmount != null

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "${flow.title}  (${flow.dial})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )

        val stepsDescription = if (flow.steps.isEmpty()) {
            "Root menu (0 pre-steps)"
        } else {
            flow.steps.joinToString(" -> ") { step ->
                if (step.exclude.isEmpty()) "'${step.match}'"
                else "'${step.match}' (exclude: ${step.exclude.joinToString()})"
            }
        }
        Text("Steps: $stepsDescription", style = MaterialTheme.typography.bodySmall)

        if (flow.include.isNotEmpty() || flow.exclude.isNotEmpty()) {
            Text(
                "Filter: include=${flow.include}, exclude=${flow.exclude}",
                style = MaterialTheme.typography.bodySmall,
            )
        }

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

        if (flow.amountInput != null) {
            val range = flow.amountInput
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                enabled = !running,
                singleLine = true,
                isError = !amountValid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = { Text("Amount (${range.minDisplay} – ${range.maxDisplay})") },
                supportingText = {
                    if (!amountValid) {
                        Text(
                            "Enter a valid amount between ${range.minDisplay} and ${range.maxDisplay}",
                            color = Bad,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        val canRun = simReady && !running && amountValid && (flow.bundles.isEmpty() || selectedBundle != null)
        Button(
            onClick = {
                simRef?.let {
                    actions.startDryRun(network, flow, it, selectedBundle, validatedAmount)
                }
            },
            enabled = canRun,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Dry Run (stops before payment & cancels)")
        }
        OutlinedButton(
            onClick = {
                simRef?.let {
                    actions.startScreenOffDryRun(network, flow, it, selectedBundle, validatedAmount)
                }
            },
            enabled = canRun,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Dry Run after ${DelayedDialService.DELAY_SECONDS} s delay (screen-off)")
        }
    }
}

@Composable
private fun ScreenOffMethodSection(
    sectionNumber: Int,
    delayedMethod: DialMethod,
    running: Boolean,
    actions: Phase3Actions,
) {
    SectionCard("$sectionNumber. Screen-off delayed dial method") {
        Text(
            "Used only by the 'after ${DelayedDialService.DELAY_SECONDS} s delay' buttons.",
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
private fun LogSection(sectionNumber: Int, entries: List<String>, actions: Phase3Actions) {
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
