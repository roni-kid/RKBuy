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
import com.rkbuy.ussd.DriverTestStatus
import com.rkbuy.ussd.Phase1Target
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

class Phase1Actions(
    val requestPermissions: () -> Unit,
    val openAccessibilitySettings: () -> Unit,
    val openAppInfo: () -> Unit,
    val openBatterySettings: () -> Unit,
    val assign: (Network, SimRef) -> Unit,
    val clearAssignment: (Network) -> Unit,
    val runPhase1Immediate: (Phase1Target, SimRef) -> Unit,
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
fun Phase1Screen(
    refreshTick: Int,
    status: () -> SetupStatus,
    sims: () -> List<SimInfo>,
    mappingFlow: Flow<SimMapping>,
    accessibilityConnected: StateFlow<Boolean>,
    driverStatusFlow: StateFlow<DriverTestStatus>,
    logEntries: StateFlow<List<String>>,
    delayedMethod: DialMethod,
    actions: Phase1Actions,
) {
    val connected by accessibilityConnected.collectAsState()
    val driverStatus by driverStatusFlow.collectAsState()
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
                    "RK Buy - Phase 1 USSD Driver Test",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Restricted strictly to com.android.phone. Dials *700# or *170#, selects one top-level " +
                        "menu option by label, logs Screen 2, then cancels automatically. Never reads editable " +
                        "fields and never types on a PIN prompt.",
                    style = MaterialTheme.typography.bodySmall,
                )

                if (driverStatus.running || driverStatus.stepText != "Idle") {
                    ActiveTestBanner(driverStatus, actions)
                }

                SetupSection(currentStatus, connected, actions)
                SimSection(currentStatus.readPhoneState, simList, mapping, driverStatus.running, actions)
                TelecelPhase1Section(
                    ref = mapping.telecel,
                    sims = simList,
                    connected = connected,
                    running = driverStatus.running,
                    delayedMethod = delayedMethod,
                    actions = actions,
                )
                MtnPhase1Section(
                    ref = mapping.mtn,
                    sims = simList,
                    connected = connected,
                    running = driverStatus.running,
                    actions = actions,
                )
                LogSection(entries, actions)
            }
        }
    }
}

@Composable
private fun ActiveTestBanner(driverStatus: DriverTestStatus, actions: Phase1Actions) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (driverStatus.running) ActiveBannerBg else MaterialTheme.colorScheme.surfaceVariant
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val header = when {
                driverStatus.running && driverStatus.isScreenOffTest -> "PHASE 1 SCREEN-OFF TEST IN PROGRESS"
                driverStatus.running -> "PHASE 1 DRIVER TEST IN PROGRESS (screen kept awake)"
                driverStatus.lastOutcomeOk == true -> "LAST TEST RESULT: PASS"
                driverStatus.lastOutcomeOk == false -> "LAST TEST RESULT: STOPPED / FAILED"
                else -> "DRIVER STATUS"
            }
            val headerColor = when {
                driverStatus.running -> Color(0xFFE65100)
                driverStatus.lastOutcomeOk == true -> Good
                driverStatus.lastOutcomeOk == false -> Bad
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(header, fontWeight = FontWeight.Bold, color = headerColor)
            Text(driverStatus.stepText, style = MaterialTheme.typography.bodyMedium)
            if (driverStatus.running) {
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
private fun SetupSection(s: SetupStatus, connected: Boolean, actions: Phase1Actions) {
    SectionCard("1. Setup status") {
        StatusRow("Accessibility service enabled", s.accessibilityEnabled)
        StatusRow("RK Buy USSD service (Phase 1) running", connected)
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
            "After updating the APK: verify 'RK Buy USSD service (Phase 1) running' says yes. If enabled=yes " +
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
    actions: Phase1Actions,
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
private fun TelecelPhase1Section(
    ref: SimRef?,
    sims: List<SimInfo>,
    connected: Boolean,
    running: Boolean,
    delayedMethod: DialMethod,
    actions: Phase1Actions,
) {
    SectionCard("3. Telecel Phase 1 Driver Test (*700#)") {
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
            Text("Enable 'RK Buy USSD service (Phase 1)' in section 1 before running.", color = Bad, style = MaterialTheme.typography.bodySmall)
        }
        val canStart = ref != null && sim != null && !running
        Button(
            onClick = { ref?.let { actions.runPhase1Immediate(Phase1Target.TELECEL_BUY_DATA, it) } },
            enabled = canStart,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(Phase1Target.TELECEL_BUY_DATA.buttonTitle)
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
private fun MtnPhase1Section(
    ref: SimRef?,
    sims: List<SimInfo>,
    connected: Boolean,
    running: Boolean,
    actions: Phase1Actions,
) {
    SectionCard("4. MTN Phase 1 Driver Test (*170#)") {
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
            Text("Enable 'RK Buy USSD service (Phase 1)' in section 1 before running.", color = Bad, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "Zero-cost check: matches 'Airtime&Bundles' by label, logs MTN Screen 2 text, then cancels.",
            style = MaterialTheme.typography.bodySmall,
        )
        val canStart = ref != null && sim != null && !running
        Button(
            onClick = { ref?.let { actions.runPhase1Immediate(Phase1Target.MTN_AIRTIME_BUNDLES, it) } },
            enabled = canStart,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(Phase1Target.MTN_AIRTIME_BUNDLES.buttonTitle)
        }
    }
}

@Composable
private fun LogSection(entries: List<String>, actions: Phase1Actions) {
    SectionCard("5. Live log (${entries.size} entries)") {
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
