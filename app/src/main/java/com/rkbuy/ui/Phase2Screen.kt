package com.rkbuy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rkbuy.data.Network
import com.rkbuy.data.SimMapping
import com.rkbuy.data.SimRef
import com.rkbuy.ussd.DelayedDialService
import com.rkbuy.ussd.DialMethod
import com.rkbuy.ussd.FlowTestStatus
import com.rkbuy.ussd.Phase2Scenario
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

class Phase2Actions(
    val requestPermissions: () -> Unit,
    val openAccessibilitySettings: () -> Unit,
    val openAppInfo: () -> Unit,
    val openBatterySettings: () -> Unit,
    val assign: (Network, SimRef) -> Unit,
    val clearAssignment: (Network) -> Unit,
    val runPhase2Immediate: (Phase2Scenario, SimRef) -> Unit,
    val runTelecelScreenOff: (SimRef) -> Unit,
    val stopNow: () -> Unit,
    val setDelayedMethod: (DialMethod) -> Unit,
    val copyLog: () -> Unit,
    val shareLog: () -> Unit,
    val clearLog: () -> Unit,
)

private val Good = Color(0xFF2E7D32)
private val Bad = Color(0xFFC62828)
private val ActiveBannerBg = Color(0xFFFFF3E0)

@Composable
fun Phase2Screen(
    refreshTick: Int,
    status: () -> SetupStatus,
    sims: () -> List<SimInfo>,
    mappingFlow: Flow<SimMapping>,
    accessibilityConnected: StateFlow<Boolean>,
    flowStatusFlow: StateFlow<FlowTestStatus>,
    logEntries: StateFlow<List<String>>,
    delayedMethod: DialMethod,
    actions: Phase2Actions,
) {
    val connected by accessibilityConnected.collectAsState()
    val flowStatus by flowStatusFlow.collectAsState()
    val mapping by mappingFlow.collectAsState(initial = SimMapping(null, null))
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
                    "RK Buy - Phase 2 Parser & Matcher Test",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Uses ScreenParser + Matcher (zero hardcoded option numbers, strict com.android.phone). " +
                        "Navigates 2 menu steps to capture Screen 3 bundle menus (or drills MENU_CHANGED on a " +
                        "missing label), then cancels automatically without buying anything.",
                    style = MaterialTheme.typography.bodySmall,
                )

                if (flowStatus.running || flowStatus.stepText != "Idle") {
                    ActiveTestBanner(flowStatus, actions)
                }

                SetupSection(currentStatus, connected, actions)
                SimSection(currentStatus.readPhoneState, simList, mapping, flowStatus.running, actions)
                TelecelPhase2Section(
                    ref = mapping.telecel,
                    sims = simList,
                    connected = connected,
                    running = flowStatus.running,
                    delayedMethod = delayedMethod,
                    actions = actions,
                )
                MtnPhase2Section(
                    ref = mapping.mtn,
                    sims = simList,
                    connected = connected,
                    running = flowStatus.running,
                    actions = actions,
                )
                SafetyDrillSection(
                    telecelRef = mapping.telecel,
                    sims = simList,
                    connected = connected,
                    running = flowStatus.running,
                    actions = actions,
                )
                LogSection(entries, actions)
            }
        }
    }
}

@Composable
private fun ActiveTestBanner(flowStatus: FlowTestStatus, actions: Phase2Actions) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (flowStatus.running) ActiveBannerBg else MaterialTheme.colorScheme.surfaceVariant
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val header = when {
                flowStatus.running && flowStatus.isScreenOffTest -> "PHASE 2 SCREEN-OFF TEST IN PROGRESS"
                flowStatus.running -> "PHASE 2 FLOW TEST IN PROGRESS (screen kept awake)"
                flowStatus.lastOutcomeOk == true -> "LAST TEST RESULT: PASS"
                flowStatus.lastOutcomeOk == false -> "LAST TEST RESULT: STOPPED / FAILED"
                else -> "FLOW TEST STATUS"
            }
            val headerColor = when {
                flowStatus.running -> Color(0xFFE65100)
                flowStatus.lastOutcomeOk == true -> Good
                flowStatus.lastOutcomeOk == false -> Bad
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(header, fontWeight = FontWeight.Bold, color = headerColor)
            Text(flowStatus.stepText, style = MaterialTheme.typography.bodyMedium)
            if (flowStatus.running) {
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
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
private fun SetupSection(s: SetupStatus, connected: Boolean, actions: Phase2Actions) {
    SectionCard("1. Setup status") {
        StatusRow("Accessibility service enabled", s.accessibilityEnabled)
        StatusRow("RK Buy USSD service (Phase 2) running", connected)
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
            "After updating the APK: verify 'RK Buy USSD service (Phase 2) running' says yes. If enabled=yes " +
                "but running=NO, open Accessibility settings and toggle the service off and back on once.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SimSection(
    canRead: Boolean,
    sims: List<SimInfo>,
    mapping: SimMapping,
    running: Boolean,
    actions: Phase2Actions,
) {
    SectionCard("2. Which SIM is which?") {
        Text(
            "Tap to assign. Phone labels are shown as information only; the app never guesses.",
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
            val isTelecel = mapping.telecel == sim.ref
            val isMtn = mapping.mtn == sim.ref
            Text("Account ${index + 1}: ${sim.label}", fontWeight = FontWeight.SemiBold)
            if (sim.description.isNotBlank()) Text(sim.description, style = MaterialTheme.typography.bodySmall)
            if (sim.slotInfo.isNotBlank()) Text(sim.slotInfo, style = MaterialTheme.typography.bodySmall)
            Text("id=${sim.ref.id}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            Text(
                "Assigned to: " + when {
                    isTelecel -> "TELECEL"
                    isMtn -> "MTN"
                    else -> "nothing"
                },
                fontWeight = FontWeight.Bold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isTelecel) {
                    OutlinedButton(
                        onClick = { actions.clearAssignment(Network.TELECEL) },
                        enabled = !running,
                    ) { Text("Unset Telecel") }
                } else {
                    Button(
                        onClick = { actions.assign(Network.TELECEL, sim.ref) },
                        enabled = !running,
                    ) { Text("This is Telecel") }
                }
                if (isMtn) {
                    OutlinedButton(
                        onClick = { actions.clearAssignment(Network.MTN) },
                        enabled = !running,
                    ) { Text("Unset MTN") }
                } else {
                    Button(
                        onClick = { actions.assign(Network.MTN, sim.ref) },
                        enabled = !running,
                    ) { Text("This is MTN") }
                }
            }
        }
    }
}

@Composable
private fun TelecelPhase2Section(
    ref: SimRef?,
    sims: List<SimInfo>,
    connected: Boolean,
    running: Boolean,
    delayedMethod: DialMethod,
    actions: Phase2Actions,
) {
    SectionCard("3. Telecel 2-Step Parser & Matcher Test (*700#)") {
        val sim = sims.firstOrNull { it.ref == ref }
        when {
            ref == null -> Text("Assign the Telecel SIM in section 2 first.", color = Bad)
            sim == null -> Text("The assigned Telecel SIM is not available. Re-assign in section 2.", color = Bad)
            else -> Text(
                "Uses: ${sim.label}${if (sim.slotInfo.isNotBlank()) " (${sim.slotInfo})" else ""}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!connected) {
            Text(
                "Enable 'RK Buy USSD service (Phase 2)' in section 1 before running.",
                color = Bad,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val canStart = ref != null && sim != null && !running
        Button(
            onClick = { ref?.let { actions.runPhase2Immediate(Phase2Scenario.TELECEL_NIGHT_KING, it) } },
            enabled = canStart,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(Phase2Scenario.TELECEL_NIGHT_KING.buttonTitle)
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            "Optional screen-off test: starts a ${DelayedDialService.DELAY_SECONDS} s countdown without " +
                "keeping the screen awake so you can press the side key immediately to lock the phone.",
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
        OutlinedButton(
            onClick = { ref?.let { actions.runTelecelScreenOff(it) } },
            enabled = canStart,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Run after ${DelayedDialService.DELAY_SECONDS} s delay (screen-off test)")
        }
    }
}

@Composable
private fun MtnPhase2Section(
    ref: SimRef?,
    sims: List<SimInfo>,
    connected: Boolean,
    running: Boolean,
    actions: Phase2Actions,
) {
    SectionCard("4. MTN 2-Step Parser & Matcher Test (*170#)") {
        val sim = sims.firstOrNull { it.ref == ref }
        when {
            ref == null -> Text("Assign the MTN SIM in section 2 first.", color = Bad)
            sim == null -> Text("The assigned MTN SIM is not available. Re-assign in section 2.", color = Bad)
            else -> Text(
                "Uses: ${sim.label}${if (sim.slotInfo.isNotBlank()) " (${sim.slotInfo})" else ""}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!connected) {
            Text(
                "Enable 'RK Buy USSD service (Phase 2)' in section 1 before running.",
                color = Bad,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            "Matches 'Airtime&Bundles' -> 'Internet Bundles' (excluding Airtime, Fixed Broadband, " +
                "Schedule Airtime), logs MTN Screen 3 bundle menu, then cancels.",
            style = MaterialTheme.typography.bodySmall,
        )
        val canStart = ref != null && sim != null && !running
        Button(
            onClick = { ref?.let { actions.runPhase2Immediate(Phase2Scenario.MTN_INTERNET_BUNDLES, it) } },
            enabled = canStart,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(Phase2Scenario.MTN_INTERNET_BUNDLES.buttonTitle)
        }
    }
}

@Composable
private fun SafetyDrillSection(
    telecelRef: SimRef?,
    sims: List<SimInfo>,
    connected: Boolean,
    running: Boolean,
    actions: Phase2Actions,
) {
    SectionCard("5. MENU_CHANGED Safety Drill (*700#)") {
        val sim = sims.firstOrNull { it.ref == telecelRef }
        Text(
            "Dials *700# on Telecel SIM, looks for 'NonExistentBundleXYZ' via Matcher, verifies " +
                "MatchResult.MenuChanged(NO_MATCH) is returned with the raw screen text, and immediately cancels.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (telecelRef == null || sim == null) {
            Text("Assign the Telecel SIM in section 2 first.", color = Bad, style = MaterialTheme.typography.bodySmall)
        } else if (!connected) {
            Text(
                "Enable 'RK Buy USSD service (Phase 2)' in section 1 before running.",
                color = Bad,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val canStart = telecelRef != null && sim != null && !running
        OutlinedButton(
            onClick = { telecelRef?.let { actions.runPhase2Immediate(Phase2Scenario.SAFETY_DRILL_MISSING_LABEL, it) } },
            enabled = canStart,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(Phase2Scenario.SAFETY_DRILL_MISSING_LABEL.buttonTitle)
        }
    }
}

@Composable
private fun LogSection(entries: List<String>, actions: Phase2Actions) {
    SectionCard("6. Live log (${entries.size} entries)") {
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
