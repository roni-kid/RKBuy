package com.rkbuy.ui.run

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rkbuy.engine.RunRequest
import com.rkbuy.engine.RunSnapshot
import com.rkbuy.engine.UNCONFIRMED_WARNING_MESSAGE
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.ui.components.NetworkBadgePill
import com.rkbuy.ui.components.QwenCard
import com.rkbuy.ui.components.QwenPrimaryButton
import com.rkbuy.ui.components.QwenSecondaryButton
import com.rkbuy.ui.components.RKBuyIcons
import com.rkbuy.ui.components.formatNetworkDisplayName
import com.rkbuy.ui.components.formatPaymentMethodLabel
import com.rkbuy.ui.theme.RKBuyRadius
import com.rkbuy.ui.theme.RKBuySpacing
import com.rkbuy.ui.theme.RKBuyTheme

@Composable
fun RunScreen(
    snapshot: RunSnapshot,
    rawLogEntries: List<String>,
    networks: List<NetworkCatalog>,
    onStopRun: () -> Unit,
    onCopyLog: () -> Unit,
    onShareLog: () -> Unit,
    onReturnToOfferPicker: () -> Unit,
    onOpenHistory: () -> Unit,
    onExitToHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    // Section 15: "Keep the screen awake while the Run screen is open."
    val view = LocalView.current
    DisposableEffect(view) {
        val prev = view.keepScreenOn
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = prev
        }
    }

    // Only allow Back navigation directly when no run is actively executing;
    // while running, the user uses the always-visible Stop button (or back to Home while keeping banner).
    BackHandler(enabled = !snapshot.isRunning) {
        onExitToHome()
    }

    val visualState = RunViewModel.deriveVisualState(snapshot)
    val modeHeaderLabel = RunViewModel.runModeHeaderLabel(snapshot.dryRun)
    val netDisplay = formatNetworkDisplayName(snapshot.networkId, networks)

    val classifiedLogs = remember(rawLogEntries) {
        rawLogEntries.takeLast(160).map { RunViewModel.classifyLogLine(it) }
    }
    val logListState = rememberLazyListState()
    LaunchedEffect(classifiedLogs.size) {
        if (classifiedLogs.isNotEmpty()) {
            logListState.scrollToItem(classifiedLogs.size - 1)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        // Top Header with exact Section 14 Run mode label:
        // "Dry run · No payment will be made" or "Real purchase"
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = RKBuySpacing.s20,
                    end = RKBuySpacing.s20,
                    top = RKBuySpacing.s16,
                    bottom = RKBuySpacing.s12,
                ),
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
                ) {
                    if (!snapshot.isRunning) {
                        IconButton(
                            onClick = onExitToHome,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RKBuyRadius.r12)
                                .background(c.surface2)
                                .border(1.dp, c.outline, RKBuyRadius.r12),
                        ) {
                            Icon(
                                imageVector = RKBuyIcons.ArrowBack,
                                contentDescription = "Back to Home",
                                tint = c.text,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RKBuyRadius.full)
                            .background(
                                if (snapshot.dryRun) c.accent.copy(alpha = 0.16f)
                                else c.warning.copy(alpha = 0.16f)
                            )
                            .border(
                                1.dp,
                                if (snapshot.dryRun) c.accent.copy(alpha = 0.45f)
                                else c.warning.copy(alpha = 0.55f),
                                RKBuyRadius.full,
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = modeHeaderLabel,
                            style = t.caption.copy(fontWeight = FontWeight.Bold),
                            color = if (snapshot.dryRun) c.accent else c.warning,
                        )
                    }
                }

                if (snapshot.networkId != null) {
                    NetworkBadgePill(
                        networkId = snapshot.networkId,
                        displayName = netDisplay,
                    )
                }
            }

            // Bundle & total summary line
            val metaParts = buildList {
                snapshot.flowTitle?.let { add(it) }
                snapshot.bundleLabel?.let { add(it) }
                snapshot.paymentMethod?.let { add(formatPaymentMethodLabel(it)) }
                RunRequest.formatPrice(snapshot.totalPrice)?.let {
                    if (!snapshot.dryRun) add("GHS $it total")
                }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" · "),
                    style = t.label,
                    color = c.text2,
                )
            }
        }

        // Scrollable middle: Progress card, State banner (PIN / Unconfirmed / Failed / Complete), Live monospace log
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = RKBuySpacing.s20),
            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
        ) {
            // Progress Card ("2 of 3 confirmed" + current step in plain words)
            RunProgressHeroCard(
                snapshot = snapshot,
                visualState = visualState,
            )

            // Dedicated State Callout Banner (strongest colors + icon + words per Section 14 UI rules)
            RunStateCalloutBanner(
                snapshot = snapshot,
                visualState = visualState,
                onReturnToOfferPicker = onReturnToOfferPicker,
            )

            // Monospace Live Log (INFO / SUCCESS / WARN / ERROR)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RKBuyRadius.r16)
                    .background(c.surface)
                    .border(1.dp, c.outline, RKBuyRadius.r16),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = RKBuySpacing.s16, vertical = RKBuySpacing.s8),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Live log",
                        style = t.label.copy(fontWeight = FontWeight.SemiBold),
                        color = c.text2,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s4)) {
                        IconButton(onClick = onCopyLog, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = RKBuyIcons.Copy,
                                contentDescription = "Copy log",
                                tint = c.text2,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        IconButton(onClick = onShareLog, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = RKBuyIcons.Share,
                                contentDescription = "Share log",
                                tint = c.text2,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(color = c.outline)

                SelectionContainer {
                    LazyColumn(
                        state = logListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(c.background.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(RKBuySpacing.s12),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(classifiedLogs) { _, entry ->
                            MonospaceLogLine(entry = entry)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(RKBuySpacing.s12))

        // Always-Visible Stop Button Footer (Section 10 & Section 14: "The Stop button is visible on the Run screen at all times.")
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
                verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
            ) {
                // Stop button is ALWAYS visible on the Run screen
                QwenPrimaryButton(
                    text = if (snapshot.isRunning) "Stop run" else "Stop (run ended)",
                    icon = RKBuyIcons.StopOctagon,
                    enabled = snapshot.isRunning,
                    onClick = onStopRun,
                    containerColor = c.error,
                    contentColor = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!snapshot.isRunning) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                    ) {
                        QwenSecondaryButton(
                            text = "Home",
                            onClick = onExitToHome,
                            modifier = Modifier.weight(1f),
                        )
                        QwenSecondaryButton(
                            text = "History",
                            icon = RKBuyIcons.History,
                            onClick = onOpenHistory,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RunProgressHeroCard(
    snapshot: RunSnapshot,
    visualState: RunVisualState,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    val (stateIcon: ImageVector, stateColor: Color, stateTag: String) = when (visualState) {
        RunVisualState.RUNNING -> Triple(RKBuyIcons.Bolt, c.accent, "Running")
        RunVisualState.WAITING_FOR_PIN -> Triple(RKBuyIcons.PinKey, c.warning, "Waiting for PIN")
        RunVisualState.COMPLETE -> Triple(RKBuyIcons.CheckCircle, c.success, "Complete")
        RunVisualState.UNCONFIRMED -> Triple(RKBuyIcons.UnconfirmedShield, c.warning, "Unconfirmed")
        RunVisualState.FAILED -> Triple(RKBuyIcons.ErrorCircle, c.error, "Stopped")
    }

    val target = snapshot.targetCount.coerceAtLeast(1)
    val headlineText = if (snapshot.dryRun) {
        if (visualState == RunVisualState.COMPLETE) {
            "Dry run complete"
        } else {
            "Dry run · ${snapshot.flowTitle ?: "Navigating"}"
        }
    } else {
        "${snapshot.confirmedCount} of $target confirmed"
    }

    QwenCard(
        containerColor = c.surface,
        borderColor = stateColor.copy(alpha = 0.55f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headlineText,
                    style = t.display,
                    color = c.text,
                )
                Spacer(Modifier.height(RKBuySpacing.s4))
                Text(
                    text = snapshot.phase.plainLabel,
                    style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = stateColor,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RKBuyRadius.full)
                    .background(stateColor.copy(alpha = 0.15f))
                    .border(1.dp, stateColor.copy(alpha = 0.45f), RKBuyRadius.full)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = stateIcon,
                    contentDescription = stateTag,
                    tint = stateColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stateTag,
                    style = t.caption.copy(fontWeight = FontWeight.Bold),
                    color = stateColor,
                )
            }
        }

        if (!snapshot.dryRun) {
            Spacer(Modifier.height(RKBuySpacing.s12))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (i in 1..target) {
                    val segColor = when {
                        i <= snapshot.confirmedCount -> c.success
                        i == snapshot.confirmedCount + 1 && visualState == RunVisualState.WAITING_FOR_PIN -> c.warning
                        i == snapshot.confirmedCount + 1 && visualState == RunVisualState.UNCONFIRMED -> c.warning
                        i == snapshot.confirmedCount + 1 && visualState == RunVisualState.FAILED -> c.error
                        i == snapshot.confirmedCount + 1 && snapshot.isRunning -> c.accent
                        else -> c.surface3
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RKBuyRadius.full)
                            .background(segColor),
                    )
                }
            }
        }

        Spacer(Modifier.height(RKBuySpacing.s8))
        Text(
            text = snapshot.statusMessage,
            style = t.label,
            color = c.text2,
        )
    }
}

@Composable
private fun RunStateCalloutBanner(
    snapshot: RunSnapshot,
    visualState: RunVisualState,
    onReturnToOfferPicker: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    when (visualState) {
        // Section 14 PIN Waiting rule: NEVER shows its own PIN field!
        RunVisualState.WAITING_FOR_PIN -> {
            QwenCard(
                containerColor = c.warning.copy(alpha = 0.16f),
                borderColor = c.warning,
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                ) {
                    Icon(
                        imageVector = RKBuyIcons.PinKey,
                        contentDescription = "PIN needed",
                        tint = c.warning,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Enter your PIN in the phone's USSD dialog",
                            style = t.title,
                            color = c.text,
                        )
                        Text(
                            text = "Type your PIN directly into the system USSD popup and tap Send. RK Buy never shows a PIN box and never reads, types, or stores your PIN.",
                            style = t.label,
                            color = c.text2,
                        )
                    }
                }
            }
        }

        // Section 14 5th Unconfirmed state: separate from Failed, exact mandatory copy!
        RunVisualState.UNCONFIRMED -> {
            QwenCard(
                containerColor = c.warning.copy(alpha = 0.15f),
                borderColor = c.warning,
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                ) {
                    Icon(
                        imageVector = RKBuyIcons.UnconfirmedShield,
                        contentDescription = "Unconfirmed",
                        tint = c.warning,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Purchase unconfirmed — no automatic retry",
                            style = t.title,
                            color = c.warning,
                        )
                        Text(
                            text = UNCONFIRMED_WARNING_MESSAGE,
                            style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = c.text,
                        )
                        if (!snapshot.rawFinalText.isNullOrBlank()) {
                            Text(
                                text = "Latest message: ${snapshot.rawFinalText}",
                                style = t.monoLog,
                                color = c.text2,
                            )
                        }
                    }
                }
            }
        }

        RunVisualState.FAILED -> {
            if (snapshot.discoveredOffers.isNotEmpty()) {
                QwenCard(
                    containerColor = c.accent.copy(alpha = 0.14f),
                    borderColor = c.accent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8)) {
                        Text(
                            text = "${snapshot.discoveredOffers.size} SIM offers discovered",
                            style = t.title,
                            color = c.text,
                        )
                        Text(
                            text = "Return to the wizard to pick the exact offer you want to buy.",
                            style = t.label,
                            color = c.text2,
                        )
                        QwenPrimaryButton(
                            text = "Choose offer in Buy wizard",
                            onClick = onReturnToOfferPicker,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                QwenCard(
                    containerColor = c.error.copy(alpha = 0.14f),
                    borderColor = c.error,
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                    ) {
                        Icon(
                            imageVector = RKBuyIcons.ErrorCircle,
                            contentDescription = "Run failed",
                            tint = c.error,
                            modifier = Modifier.size(24.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Run stopped (${snapshot.stopReason?.name ?: "STOPPED"}) · No retry",
                                style = t.title,
                                color = c.error,
                            )
                            Text(
                                text = snapshot.statusMessage,
                                style = t.label,
                                color = c.text,
                            )
                        }
                    }
                }
            }
        }

        RunVisualState.COMPLETE -> {
            QwenCard(
                containerColor = c.success.copy(alpha = 0.14f),
                borderColor = c.success,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                ) {
                    Icon(
                        imageVector = RKBuyIcons.CheckCircle,
                        contentDescription = "Complete",
                        tint = c.success,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (snapshot.dryRun) {
                                "Dry run verified — cancelled before payment"
                            } else {
                                "All ${snapshot.confirmedCount} purchase(s) confirmed"
                            },
                            style = t.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = c.text,
                        )
                        if (!snapshot.rawFinalText.isNullOrBlank()) {
                            Text(
                                text = snapshot.rawFinalText,
                                style = t.caption,
                                color = c.text2,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }

        RunVisualState.RUNNING -> Unit
    }
}

@Composable
private fun MonospaceLogLine(entry: ClassifiedLogEntry) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val levelColor = when (entry.level) {
        RunLogLevel.INFO -> c.text3
        RunLogLevel.SUCCESS -> c.success
        RunLogLevel.WARN -> c.warning
        RunLogLevel.ERROR -> c.error
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        if (entry.timestamp.isNotEmpty()) {
            Text(
                text = entry.timestamp,
                style = t.monoLog,
                color = c.text3,
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = "[${entry.level.badge}]",
            style = t.monoLog.copy(fontWeight = FontWeight.Bold),
            color = levelColor,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = entry.message,
            style = t.monoLog,
            color = if (entry.level == RunLogLevel.INFO) c.text2 else c.text,
            modifier = Modifier.weight(1f),
        )
    }
}
