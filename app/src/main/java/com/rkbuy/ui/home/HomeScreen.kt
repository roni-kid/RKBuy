package com.rkbuy.ui.home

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rkbuy.data.PurchaseEntity
import com.rkbuy.data.RunOutcome
import com.rkbuy.data.RunWithPurchases
import com.rkbuy.data.SimRef
import com.rkbuy.engine.RunPhase
import com.rkbuy.engine.RunRequest
import com.rkbuy.engine.RunSnapshot
import com.rkbuy.flow.Catalog
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.ui.components.ModePillBadge
import com.rkbuy.ui.components.NetworkAccentDot
import com.rkbuy.ui.components.OutcomePill
import com.rkbuy.ui.components.QwenCard
import com.rkbuy.ui.components.QwenPrimaryButton
import com.rkbuy.ui.components.QwenSecondaryButton
import com.rkbuy.ui.components.RKBuyIcons
import com.rkbuy.ui.components.SetupChecklistStatus
import com.rkbuy.ui.components.ThemeToggleIconButton
import com.rkbuy.ui.components.formatNetworkDisplayName
import com.rkbuy.ui.components.formatPaymentMethodLabel
import com.rkbuy.ui.components.formatRunTimestamp
import com.rkbuy.ui.components.formatSimSummary
import com.rkbuy.ui.theme.RKBuyRadius
import com.rkbuy.ui.theme.RKBuySpacing
import com.rkbuy.ui.theme.RKBuyTheme
import com.rkbuy.ussd.SimInfo

@Composable
fun HomeScreen(
    catalog: Catalog,
    sims: List<SimInfo>,
    simMapping: Map<String, SimRef>,
    setupStatus: SetupChecklistStatus,
    dryRunEnabled: Boolean,
    darkTheme: Boolean,
    activeSnapshot: RunSnapshot,
    recentRuns: List<RunWithPurchases>,
    onToggleTheme: () -> Unit,
    onStartBuyForNetwork: (String) -> Unit,
    onOpenActiveRun: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography

    LazyColumn(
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
        // Header bar
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "RK Buy",
                        style = t.display,
                        color = c.text,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Automated USSD bundle purchases",
                        style = t.label,
                        color = c.text2,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                ) {
                    ModePillBadge(
                        dryRunEnabled = dryRunEnabled,
                        onClick = onOpenSettings,
                    )
                    ThemeToggleIconButton(
                        darkTheme = darkTheme,
                        onToggle = onToggleTheme,
                    )
                }
            }
        }

        // Active run banner (or PIN needed callout)
        if (activeSnapshot.isRunning) {
            item(key = "active_run") {
                ActiveRunHomeBanner(
                    snapshot = activeSnapshot,
                    onClick = onOpenActiveRun,
                )
            }
        }

        // Setup readiness banner when any of the 7 setup items is incomplete
        if (!setupStatus.isAllReady) {
            item(key = "setup_banner") {
                QwenCard(
                    containerColor = c.surface2,
                    borderColor = c.warning.copy(alpha = 0.55f),
                    onClick = onOpenSettings,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RKBuyRadius.r12)
                                .background(c.warning.copy(alpha = 0.16f)),
                        ) {
                            Icon(
                                imageVector = RKBuyIcons.WarningTriangle,
                                contentDescription = "Setup needed",
                                tint = c.warning,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Finish setup (${setupStatus.completedCount} of ${setupStatus.totalCount} ready)",
                                style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                            )
                            Text(
                                text = "Complete permissions, accessibility, and SIM mapping in Settings.",
                                style = t.label,
                                color = c.text2,
                            )
                        }
                        Icon(
                            imageVector = RKBuyIcons.ChevronRight,
                            contentDescription = null,
                            tint = c.text2,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // Section heading: Networks
        item(key = "networks_title") {
            Text(
                text = "Choose network",
                style = t.title,
                color = c.text,
            )
        }

        // Network cards (Telecel & MTN from catalog.json)
        items(catalog.networkList, key = { "net_${it.id}" }) { network ->
            val mappedRef = simMapping[network.id]
            val simSummary = formatSimSummary(mappedRef, sims)
            HomeNetworkCard(
                network = network,
                simSummary = simSummary,
                runActive = activeSnapshot.isRunning,
                onBuyClick = { onStartBuyForNetwork(network.id) },
                onMapSimClick = onOpenSettings,
            )
        }

        // Section heading: Recent runs
        item(key = "recent_header") {
            Spacer(Modifier.height(RKBuySpacing.s4))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Recent runs",
                    style = t.title,
                    color = c.text,
                )
                if (recentRuns.isNotEmpty()) {
                    TextButton(onClick = onOpenHistory) {
                        Text(
                            text = "View all",
                            style = t.label.copy(fontWeight = FontWeight.SemiBold),
                            color = c.accent,
                        )
                    }
                }
            }
        }

        if (recentRuns.isEmpty()) {
            item(key = "recent_empty") {
                QwenCard(
                    containerColor = c.surface,
                    borderColor = c.outline,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = RKBuySpacing.s8),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                    ) {
                        Icon(
                            imageVector = RKBuyIcons.History,
                            contentDescription = null,
                            tint = c.text3,
                            modifier = Modifier.size(26.dp),
                        )
                        Text(
                            text = "No runs yet",
                            style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = c.text2,
                        )
                        Text(
                            text = "Start a dry run or bundle purchase above to see history here.",
                            style = t.label,
                            color = c.text3,
                        )
                    }
                }
            }
        } else {
            items(recentRuns, key = { "run_${it.run.id}" }) { entry ->
                RecentRunRowCard(
                    entry = entry,
                    networks = catalog.networkList,
                    onClick = onOpenHistory,
                )
            }
        }
    }
}

@Composable
private fun ActiveRunHomeBanner(
    snapshot: RunSnapshot,
    onClick: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val isPinNeeded = snapshot.phase == RunPhase.HALT_FOR_PIN
    val accent = if (isPinNeeded) c.warning else c.success

    QwenCard(
        containerColor = accent.copy(alpha = 0.14f),
        borderColor = accent,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
        ) {
            Icon(
                imageVector = if (isPinNeeded) RKBuyIcons.PinKey else RKBuyIcons.Bolt,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(24.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isPinNeeded) {
                        "PIN needed in system USSD dialog"
                    } else if (snapshot.dryRun) {
                        "Dry run in progress · ${snapshot.flowTitle.orEmpty()}"
                    } else {
                        "Run active · ${snapshot.confirmedCount} of ${snapshot.targetCount} confirmed"
                    },
                    style = t.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = c.text,
                )
                Text(
                    text = "${snapshot.phase.plainLabel} — tap to open Run screen",
                    style = t.label,
                    color = c.text2,
                )
            }
            Icon(
                imageVector = RKBuyIcons.ChevronRight,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun HomeNetworkCard(
    network: NetworkCatalog,
    simSummary: String?,
    runActive: Boolean,
    onBuyClick: () -> Unit,
    onMapSimClick: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val brandColor = c.networkAccent(network.id)
    val flowsSummary = network.flows.joinToString(" · ") { it.title }

    QwenCard(
        containerColor = c.surface,
        borderColor = c.outline,
        contentPadding = PaddingValues(0.dp),
    ) {
        // Subtle top brand accent bar (#E30613 for Telecel, #FFCC00 for MTN)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(brandColor),
        )
        Column(
            modifier = Modifier.padding(RKBuySpacing.s20),
            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s16),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s4),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                    ) {
                        NetworkAccentDot(networkId = network.id, sizeDp = 12)
                        Text(
                            text = network.displayName,
                            style = t.headline,
                            color = c.text,
                        )
                    }
                    Text(
                        text = flowsSummary,
                        style = t.label,
                        color = c.text2,
                    )
                }

                // SIM badge
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RKBuyRadius.r8)
                        .background(c.surface2)
                        .border(
                            width = 1.dp,
                            color = if (simSummary != null) c.outline else c.warning.copy(alpha = 0.55f),
                            shape = RKBuyRadius.r8,
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = RKBuyIcons.SimCard,
                        contentDescription = null,
                        tint = if (simSummary != null) c.accent else c.warning,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = simSummary ?: "No SIM mapped",
                        style = t.caption.copy(fontWeight = FontWeight.Medium),
                        color = if (simSummary != null) c.text2 else c.warning,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QwenPrimaryButton(
                    text = "Buy ${network.displayName}",
                    onClick = onBuyClick,
                    enabled = !runActive,
                    modifier = Modifier.weight(1f),
                )
                if (simSummary == null) {
                    QwenSecondaryButton(
                        text = "Map SIM",
                        onClick = onMapSimClick,
                        enabled = !runActive,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentRunRowCard(
    entry: RunWithPurchases,
    networks: List<NetworkCatalog>,
    onClick: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val run = entry.run
    val netName = formatNetworkDisplayName(run.networkId, networks)
    val totalStr = RunRequest.formatPrice(run.totalPrice)

    QwenCard(
        containerColor = c.surface,
        borderColor = c.outline,
        onClick = onClick,
        contentPadding = PaddingValues(RKBuySpacing.s16),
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
                    NetworkAccentDot(networkId = run.networkId, sizeDp = 8)
                    Text(
                        text = "$netName · ${run.flowTitle}",
                        style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val detailParts = buildList {
                    add(run.bundleLabel)
                    if (!run.dryRun) {
                        add("${run.confirmedCount}/${run.targetCount} confirmed")
                    }
                    if (totalStr != null && !run.dryRun) {
                        add("GHS $totalStr")
                    }
                    add(formatPaymentMethodLabel(run.paymentMethod))
                }
                Text(
                    text = detailParts.joinToString(" · "),
                    style = t.label,
                    color = c.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatRunTimestamp(run.startedAtMillis),
                    style = t.caption,
                    color = c.text3,
                )
            }
            Spacer(Modifier.width(RKBuySpacing.s12))
            OutcomePill(outcome = run.outcome)
        }
    }
}
