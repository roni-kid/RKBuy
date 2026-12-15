package com.rkbuy.ui.settings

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rkbuy.data.SettingsStore
import com.rkbuy.data.SimRef
import com.rkbuy.flow.Catalog
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.ui.components.NetworkAccentDot
import com.rkbuy.ui.components.QwenCard
import com.rkbuy.ui.components.QwenPrimaryButton
import com.rkbuy.ui.components.QwenSecondaryButton
import com.rkbuy.ui.components.RKBuyIcons
import com.rkbuy.ui.components.SetupChecklistStatus
import com.rkbuy.ui.components.ThemeToggleIconButton
import com.rkbuy.ui.theme.RKBuyRadius
import com.rkbuy.ui.theme.RKBuySpacing
import com.rkbuy.ui.theme.RKBuyTheme
import com.rkbuy.ussd.SimInfo
import kotlinx.coroutines.launch

class SettingsActions(
    val openAccessibilitySettings: () -> Unit,
    val openAppInfoRestrictedSettings: () -> Unit,
    val requestSmsPermission: () -> Unit,
    val requestPhonePermissions: () -> Unit,
    val requestNotificationPermission: () -> Unit,
    val openBatterySettings: () -> Unit,
    val assignSim: (NetworkCatalog, SimRef) -> Unit,
    val clearSim: (NetworkCatalog) -> Unit,
    val setDryRunEnabled: (Boolean) -> Unit,
    val setMaxRepeatCap: (Int) -> Unit,
    val setSmsTimeoutSeconds: (Int) -> Unit,
    val setDarkTheme: (Boolean) -> Unit,
    val copyLog: () -> Unit,
    val shareLog: () -> Unit,
    val clearLog: () -> Unit,
)

@Composable
fun SettingsScreen(
    catalog: Catalog,
    setupStatus: SetupChecklistStatus,
    sims: List<SimInfo>,
    simMapping: Map<String, SimRef>,
    dryRunEnabled: Boolean,
    maxRepeatCap: Int,
    smsTimeoutSeconds: Int,
    darkTheme: Boolean,
    runActive: Boolean,
    logEntryCount: Int,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(c.background),
        contentPadding = PaddingValues(
            start = RKBuySpacing.s20,
            end = RKBuySpacing.s20,
            top = RKBuySpacing.s16,
            bottom = RKBuySpacing.s32,
        ),
        verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s16),
    ) {
        // Header
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Settings",
                        style = t.display,
                        color = c.text,
                    )
                    Text(
                        text = "Device checklist, SIM mapping & safety limits",
                        style = t.label,
                        color = c.text2,
                    )
                }
                ThemeToggleIconButton(
                    darkTheme = darkTheme,
                    onToggle = { actions.setDarkTheme(!darkTheme) },
                )
            }
        }

        // 1. Full 7-Row Setup Checklist (Section 14 & Section 15)
        item(key = "setup_checklist") {
            SetupChecklistCard(
                setup = setupStatus,
                actions = actions,
                onScrollToSims = {
                    coroutineScope.launch { listState.animateScrollToItem(2) }
                },
            )
        }

        // 2. SIM Mapping (explicit owner assignment; never guessed from carrier names)
        item(key = "sim_mapping") {
            SimMappingCard(
                networks = catalog.networkList,
                canReadPhoneState = setupStatus.readPhoneStateGranted,
                sims = sims,
                mapping = simMapping,
                runActive = runActive,
                onRequestPhonePermissions = actions.requestPhonePermissions,
                onAssign = actions.assignSim,
                onClear = actions.clearSim,
            )
        }

        // 3. Run & Safety Limits + Appearance
        item(key = "safety_and_preferences") {
            SafetyAndPreferencesCard(
                dryRunEnabled = dryRunEnabled,
                maxRepeatCap = maxRepeatCap,
                smsTimeoutSeconds = smsTimeoutSeconds,
                darkTheme = darkTheme,
                runActive = runActive,
                actions = actions,
            )
        }

        // 4. Diagnostics & Logs
        item(key = "diagnostics") {
            DiagnosticsLogCard(
                logEntryCount = logEntryCount,
                actions = actions,
            )
        }
    }
}

@Composable
private fun SetupChecklistCard(
    setup: SetupChecklistStatus,
    actions: SettingsActions,
    onScrollToSims: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    QwenCard(
        containerColor = c.surface,
        borderColor = if (setup.isAllReady) c.success.copy(alpha = 0.45f) else c.outline,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Setup checklist",
                    style = t.title,
                    color = c.text,
                )
                Text(
                    text = "${setup.completedCount} of ${setup.totalCount} items complete",
                    style = t.label,
                    color = if (setup.isAllReady) c.success else c.text2,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RKBuyRadius.full)
                    .background(
                        if (setup.isAllReady) c.success.copy(alpha = 0.16f)
                        else c.warning.copy(alpha = 0.16f)
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = if (setup.isAllReady) "All ready" else "Action needed",
                    style = t.caption.copy(fontWeight = FontWeight.Bold),
                    color = if (setup.isAllReady) c.success else c.warning,
                )
            }
        }

        Spacer(Modifier.height(RKBuySpacing.s12))

        // Row 1: Accessibility service on
        ChecklistRow(
            title = "1. Accessibility service on",
            subtitle = when {
                setup.accessibilityReady -> "RK Buy USSD service is enabled and connected."
                setup.accessibilityEnabled -> "Enabled in Settings, but not connected — toggle off and back on once."
                else -> "Tap to enable 'RK Buy USSD service' in Accessibility settings."
            },
            done = setup.accessibilityReady,
            onClick = actions.openAccessibilitySettings,
        )
        HorizontalDivider(color = c.outline)

        // Row 2: Restricted settings allowed
        ChecklistRow(
            title = "2. Restricted settings allowed",
            subtitle = if (setup.restrictedSettingsAllowed) {
                "Restricted settings unlocked (tap to open App Info if a toggle is ever greyed out)."
            } else {
                "Samsung / Android 16: open App Info -> tap ⋮ (top right) -> Allow restricted settings."
            },
            done = setup.restrictedSettingsAllowed,
            onClick = actions.openAppInfoRestrictedSettings,
        )
        HorizontalDivider(color = c.outline)

        // Row 3: SMS permission
        ChecklistRow(
            title = "3. SMS permission",
            subtitle = if (setup.receiveSmsGranted) {
                "RECEIVE_SMS granted for Telecel Cash and MTN MoMo confirmations."
            } else {
                "Required to read purchase confirmation SMS after PIN entry."
            },
            done = setup.receiveSmsGranted,
            onClick = actions.requestSmsPermission,
        )
        HorizontalDivider(color = c.outline)

        // Row 4: Phone permission
        ChecklistRow(
            title = "4. Phone permission",
            subtitle = if (setup.phonePermissionsReady) {
                "CALL_PHONE and READ_PHONE_STATE granted."
            } else {
                "Required to list SIM slots and dial catalog USSD codes."
            },
            done = setup.phonePermissionsReady,
            onClick = actions.requestPhonePermissions,
        )
        HorizontalDivider(color = c.outline)

        // Row 5: Notification permission
        ChecklistRow(
            title = "5. Notification permission",
            subtitle = if (setup.postNotificationsGranted) {
                "Run progress, PIN alerts, and completion notifications enabled."
            } else {
                "Required on Android 13+ for PIN prompts and run results."
            },
            done = setup.postNotificationsGranted,
            onClick = actions.requestNotificationPermission,
        )
        HorizontalDivider(color = c.outline)

        // Row 6: Battery set to Unrestricted
        ChecklistRow(
            title = "6. Battery set to Unrestricted",
            subtitle = if (setup.batteryUnrestricted) {
                "Unrestricted battery use enabled so foreground USSD runs aren't killed."
            } else {
                "Set RK Buy to Unrestricted battery use (One UI 8.5)."
            },
            done = setup.batteryUnrestricted,
            onClick = actions.openBatterySettings,
        )
        HorizontalDivider(color = c.outline)

        // Row 7: Both SIMs mapped
        ChecklistRow(
            title = "7. Both SIMs mapped",
            subtitle = if (setup.allCatalogSimsMapped) {
                "Both Telecel and MTN SIM slots are mapped below."
            } else {
                "Assign which SIM is Telecel and which is MTN in the SIM card section below."
            },
            done = setup.allCatalogSimsMapped,
            onClick = onScrollToSims,
        )
    }
}

@Composable
private fun ChecklistRow(
    title: String,
    subtitle: String,
    done: Boolean,
    onClick: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val statusColor = if (done) c.success else c.warning

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        Icon(
            imageVector = if (done) RKBuyIcons.CheckCircle else RKBuyIcons.WarningTriangle,
            contentDescription = if (done) "Done" else "Not done",
            tint = statusColor,
            modifier = Modifier.size(22.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
            Text(
                text = subtitle,
                style = t.caption,
                color = c.text2,
            )
        }
        Text(
            text = if (done) "Done" else "Open",
            style = t.caption.copy(fontWeight = FontWeight.Bold),
            color = statusColor,
        )
        Icon(
            imageVector = RKBuyIcons.ChevronRight,
            contentDescription = null,
            tint = c.text3,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SimMappingCard(
    networks: List<NetworkCatalog>,
    canReadPhoneState: Boolean,
    sims: List<SimInfo>,
    mapping: Map<String, SimRef>,
    runActive: Boolean,
    onRequestPhonePermissions: () -> Unit,
    onAssign: (NetworkCatalog, SimRef) -> Unit,
    onClear: (NetworkCatalog) -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    QwenCard(
        containerColor = c.surface,
        borderColor = c.outline,
    ) {
        Text(
            text = "SIM slot mapping",
            style = t.title,
            color = c.text,
        )
        Spacer(Modifier.height(RKBuySpacing.s4))
        Text(
            text = "Map each network once. Carrier text reported by Android is shown as info only — RK Buy never guesses.",
            style = t.label,
            color = c.text2,
        )
        Spacer(Modifier.height(RKBuySpacing.s12))

        if (!canReadPhoneState) {
            QwenPrimaryButton(
                text = "Grant phone permission to list SIMs",
                onClick = onRequestPhonePermissions,
                modifier = Modifier.fillMaxWidth(),
            )
            return@QwenCard
        }

        if (sims.isEmpty()) {
            Text(
                text = "No call-capable SIM cards detected on this device.",
                style = t.body,
                color = c.error,
            )
            return@QwenCard
        }

        Column(verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s12)) {
            sims.forEachIndexed { idx, sim ->
                val assignedNetwork = networks.firstOrNull { mapping[it.id] == sim.ref }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RKBuyRadius.r12)
                        .background(c.surface2)
                        .border(1.dp, c.outline, RKBuyRadius.r12)
                        .padding(RKBuySpacing.s12),
                    verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = RKBuyIcons.SimCard,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "SIM account ${idx + 1}: ${sim.label}",
                                style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                            )
                        }
                        if (assignedNetwork != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                NetworkAccentDot(networkId = assignedNetwork.id, sizeDp = 8)
                                Text(
                                    text = assignedNetwork.displayName,
                                    style = t.caption.copy(fontWeight = FontWeight.Bold),
                                    color = c.text,
                                )
                            }
                        } else {
                            Text(
                                text = "Unassigned",
                                style = t.caption,
                                color = c.text3,
                            )
                        }
                    }

                    if (sim.slotInfo.isNotBlank()) {
                        Text(
                            text = sim.slotInfo,
                            style = t.caption,
                            color = c.text2,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                        verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                    ) {
                        networks.forEach { net ->
                            val isThisAssigned = mapping[net.id] == sim.ref
                            if (isThisAssigned) {
                                QwenSecondaryButton(
                                    text = "Unset ${net.displayName}",
                                    onClick = { onClear(net) },
                                    enabled = !runActive,
                                )
                            } else {
                                QwenPrimaryButton(
                                    text = "Assign ${net.displayName}",
                                    onClick = { onAssign(net, sim.ref) },
                                    enabled = !runActive,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SafetyAndPreferencesCard(
    dryRunEnabled: Boolean,
    maxRepeatCap: Int,
    smsTimeoutSeconds: Int,
    darkTheme: Boolean,
    runActive: Boolean,
    actions: SettingsActions,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = c.textOnPrimary,
        checkedTrackColor = c.primary,
        uncheckedThumbColor = c.text2,
        uncheckedTrackColor = c.surface3,
        uncheckedBorderColor = c.outline,
    )

    QwenCard(
        containerColor = c.surface,
        borderColor = c.outline,
    ) {
        Text(
            text = "Safety & preferences",
            style = t.title,
            color = c.text,
        )
        Spacer(Modifier.height(RKBuySpacing.s12))

        // Dry Run toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = RKBuySpacing.s12)) {
                Text(
                    text = "Dry run mode",
                    style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
                Text(
                    text = "Navigates menus up to the payment screen and cancels without spending money.",
                    style = t.caption,
                    color = c.text2,
                )
            }
            Switch(
                checked = dryRunEnabled,
                onCheckedChange = actions.setDryRunEnabled,
                enabled = !runActive,
                colors = switchColors,
            )
        }

        Spacer(Modifier.height(RKBuySpacing.s12))
        HorizontalDivider(color = c.outline)
        Spacer(Modifier.height(RKBuySpacing.s12))

        // Maximum repeat cap stepper
        StepperSettingRow(
            title = "Maximum repeat cap",
            subtitle = "Hard cap on repeats per run (${SettingsStore.MIN_REPEAT_CAP}–${SettingsStore.MAX_REPEAT_CAP_LIMIT}).",
            valueDisplay = "$maxRepeatCap",
            canDecrement = !runActive && maxRepeatCap > SettingsStore.MIN_REPEAT_CAP,
            canIncrement = !runActive && maxRepeatCap < SettingsStore.MAX_REPEAT_CAP_LIMIT,
            onDecrement = { actions.setMaxRepeatCap(maxRepeatCap - 1) },
            onIncrement = { actions.setMaxRepeatCap(maxRepeatCap + 1) },
        )

        Spacer(Modifier.height(RKBuySpacing.s12))
        HorizontalDivider(color = c.outline)
        Spacer(Modifier.height(RKBuySpacing.s12))

        // SMS confirmation timeout stepper
        StepperSettingRow(
            title = "SMS confirmation wait",
            subtitle = "How long Telecel Cash and MTN MoMo wait for confirmation SMS (${SettingsStore.MIN_SMS_TIMEOUT_SECONDS}–${SettingsStore.MAX_SMS_TIMEOUT_SECONDS} s).",
            valueDisplay = "${smsTimeoutSeconds}s",
            canDecrement = !runActive && smsTimeoutSeconds > SettingsStore.MIN_SMS_TIMEOUT_SECONDS,
            canIncrement = !runActive && smsTimeoutSeconds < SettingsStore.MAX_SMS_TIMEOUT_SECONDS,
            onDecrement = { actions.setSmsTimeoutSeconds(smsTimeoutSeconds - 15) },
            onIncrement = { actions.setSmsTimeoutSeconds(smsTimeoutSeconds + 15) },
        )

        Spacer(Modifier.height(RKBuySpacing.s12))
        HorizontalDivider(color = c.outline)
        Spacer(Modifier.height(RKBuySpacing.s12))

        // Dark / Light theme switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = RKBuySpacing.s12)) {
                Text(
                    text = "Dark theme",
                    style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
                Text(
                    text = if (darkTheme) "Warm near-black Qwen palette" else "Warm cream light Qwen palette",
                    style = t.caption,
                    color = c.text2,
                )
            }
            Switch(
                checked = darkTheme,
                onCheckedChange = actions.setDarkTheme,
                colors = switchColors,
            )
        }
    }
}

@Composable
private fun StepperSettingRow(
    title: String,
    subtitle: String,
    valueDisplay: String,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = RKBuySpacing.s12)) {
            Text(
                text = title,
                style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
            Text(
                text = subtitle,
                style = t.caption,
                color = c.text2,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
        ) {
            SmallStepButton(label = "−", enabled = canDecrement, onClick = onDecrement)
            Text(
                text = valueDisplay,
                style = t.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = c.text,
            )
            SmallStepButton(label = "+", enabled = canIncrement, onClick = onIncrement)
        }
    }
}

@Composable
private fun SmallStepButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(RKBuyRadius.r12)
            .background(if (enabled) c.surface2 else c.surface2.copy(alpha = 0.4f))
            .border(1.dp, c.outline, RKBuyRadius.r12)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Text(
            text = label,
            style = t.title,
            color = if (enabled) c.text else c.text3,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiagnosticsLogCard(
    logEntryCount: Int,
    actions: SettingsActions,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    QwenCard(
        containerColor = c.surface,
        borderColor = c.outline,
    ) {
        Text(
            text = "Diagnostics & log",
            style = t.title,
            color = c.text,
        )
        Spacer(Modifier.height(RKBuySpacing.s4))
        Text(
            text = "$logEntryCount log entries recorded (PINs and input fields are never read or logged).",
            style = t.label,
            color = c.text2,
        )
        Spacer(Modifier.height(RKBuySpacing.s12))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
        ) {
            QwenSecondaryButton(
                text = "Copy log",
                icon = RKBuyIcons.Copy,
                onClick = actions.copyLog,
            )
            QwenSecondaryButton(
                text = "Share log",
                icon = RKBuyIcons.Share,
                onClick = actions.shareLog,
            )
            QwenSecondaryButton(
                text = "Clear log",
                icon = RKBuyIcons.Trash,
                onClick = actions.clearLog,
                contentColor = c.error,
            )
        }
    }
}
