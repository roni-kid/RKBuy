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
import androidx.compose.material3.Card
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

class Phase0Actions(
    val requestPermissions: () -> Unit,
    val openAccessibilitySettings: () -> Unit,
    val openAppInfo: () -> Unit,
    val openBatterySettings: () -> Unit,
    val assign: (Network, SimRef) -> Unit,
    val clearAssignment: (Network) -> Unit,
    val dialNow: (Network, SimRef) -> Unit,
    val dialDelayed: (Network, SimRef) -> Unit,
    val setDelayedMethod: (DialMethod) -> Unit,
    val copyLog: () -> Unit,
    val shareLog: () -> Unit,
    val clearLog: () -> Unit,
)

private val Good = Color(0xFF2E7D32)
private val Bad = Color(0xFFC62828)

@Composable
fun Phase0Screen(
    refreshTick: Int,
    status: () -> SetupStatus,
    sims: () -> List<SimInfo>,
    mappingFlow: Flow<SimMapping>,
    accessibilityConnected: StateFlow<Boolean>,
    logEntries: StateFlow<List<String>>,
    delayedMethod: DialMethod,
    actions: Phase0Actions,
) {
    val connected by accessibilityConnected.collectAsState()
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
                Text("RK Buy - Phase 0 feasibility test", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "This build only dials *700# (Telecel) and *170# (MTN) and logs what appears. " +
                        "It never types or presses anything. Cancel the USSD dialog yourself after it appears.",
                    style = MaterialTheme.typography.bodySmall,
                )
                SetupSection(currentStatus, connected, actions)
                SimSection(currentStatus.readPhoneState, simList, mapping, actions)
                TestSection(Network.TELECEL, mapping.telecel, simList, currentStatus.callPhone, actions)
                TestSection(Network.MTN, mapping.mtn, simList, currentStatus.callPhone, actions)
                DelayedMethodSection(delayedMethod, actions)
                LogSection(entries, actions)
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
private fun SetupSection(s: SetupStatus, connected: Boolean, actions: Phase0Actions) {
    SectionCard("1. Setup status") {
        StatusRow("Accessibility service enabled", s.accessibilityEnabled)
        StatusRow("Accessibility service running", connected)
        StatusRow("CALL_PHONE (dial codes)", s.callPhone)
        StatusRow("READ_PHONE_STATE (list SIMs)", s.readPhoneState)
        StatusRow("POST_NOTIFICATIONS", s.postNotifications)
        StatusRow("Battery: unrestricted", s.batteryUnrestricted, badText = "optimized")
        Spacer(Modifier.height(4.dp))
        Button(onClick = actions.requestPermissions, modifier = Modifier.fillMaxWidth()) { Text("Grant permissions") }
        OutlinedButton(onClick = actions.openAccessibilitySettings, modifier = Modifier.fillMaxWidth()) { Text("Open Accessibility settings") }
        OutlinedButton(onClick = actions.openAppInfo, modifier = Modifier.fillMaxWidth()) { Text("Open app info (Allow restricted settings)") }
        OutlinedButton(onClick = actions.openBatterySettings, modifier = Modifier.fillMaxWidth()) { Text("Open battery optimization settings") }
        Text(
            "If the accessibility switch is greyed out: Open app info > three dots (top right) > Allow restricted settings, then try again.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SimSection(canRead: Boolean, sims: List<SimInfo>, mapping: SimMapping, actions: Phase0Actions) {
    SectionCard("2. Which SIM is which?") {
        Text(
            "Tap to assign. The labels below come from the phone and are shown as information only; the app never guesses.",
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
                    OutlinedButton(onClick = { actions.clearAssignment(Network.TELECEL) }) { Text("Unset Telecel") }
                } else {
                    Button(onClick = { actions.assign(Network.TELECEL, sim.ref) }) { Text("This is Telecel") }
                }
                if (isMtn) {
                    OutlinedButton(onClick = { actions.clearAssignment(Network.MTN) }) { Text("Unset MTN") }
                } else {
                    Button(onClick = { actions.assign(Network.MTN, sim.ref) }) { Text("This is MTN") }
                }
            }
        }
    }
}

@Composable
private fun TestSection(network: Network, ref: SimRef?, sims: List<SimInfo>, canCall: Boolean, actions: Phase0Actions) {
    val number = if (network == Network.TELECEL) 3 else 4
    SectionCard("$number. ${network.displayName} test (${network.testCode})") {
        val sim = sims.firstOrNull { it.ref == ref }
        when {
            ref == null -> Text("Assign the ${network.displayName} SIM in section 2 first.", color = Bad)
            sim == null -> Text("The assigned ${network.displayName} SIM is not available. Re-assign it in section 2.", color = Bad)
            else -> Text("Uses: ${sim.label}${if (sim.slotInfo.isNotBlank()) " (${sim.slotInfo})" else ""}", style = MaterialTheme.typography.bodySmall)
        }
        if (!canCall) Text("CALL_PHONE is not granted; tapping a button will ask for it.", style = MaterialTheme.typography.bodySmall)
        val enabled = ref != null && sim != null
        Button(onClick = { ref?.let { actions.dialNow(network, it) } }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text("Dial ${network.testCode} on ${network.displayName} SIM")
        }
        OutlinedButton(onClick = { ref?.let { actions.dialDelayed(network, it) } }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text("Dial after ${DelayedDialService.DELAY_SECONDS} s delay (screen-off test)")
        }
    }
}

@Composable
private fun DelayedMethodSection(method: DialMethod, actions: Phase0Actions) {
    SectionCard("5. Screen-off test dial method") {
        Text(
            "Used only by the 'after ${DelayedDialService.DELAY_SECONDS} s delay' buttons. Try ACTION_CALL first. " +
                "If the log shows the dial was handed to Android but no USSD dialog appeared with the screen off, repeat with placeCall.",
            style = MaterialTheme.typography.bodySmall,
        )
        DialMethod.entries.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = m == method, onClick = { actions.setDelayedMethod(m) })
                Text(m.displayName)
            }
        }
    }
}

@Composable
private fun LogSection(entries: List<String>, actions: Phase0Actions) {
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
                    Text(line, color = Color(0xFFE0E0E0), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
        }
    }
}
