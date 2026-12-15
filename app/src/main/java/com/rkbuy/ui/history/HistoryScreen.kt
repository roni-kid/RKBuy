package com.rkbuy.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rkbuy.data.HistoryFilter
import com.rkbuy.data.PurchaseEntity
import com.rkbuy.data.RunOutcome
import com.rkbuy.data.RunWithPurchases
import com.rkbuy.engine.RunRequest
import com.rkbuy.engine.UNCONFIRMED_WARNING_MESSAGE
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.ui.components.NetworkBadgePill
import com.rkbuy.ui.components.OutcomePill
import com.rkbuy.ui.components.QwenCard
import com.rkbuy.ui.components.RKBuyIcons
import com.rkbuy.ui.components.ThemeToggleIconButton
import com.rkbuy.ui.components.formatNetworkDisplayName
import com.rkbuy.ui.components.formatPaymentMethodLabel
import com.rkbuy.ui.components.formatPurchaseTimestamp
import com.rkbuy.ui.components.formatRunTimestamp
import com.rkbuy.ui.components.rememberOutcomeVisual
import com.rkbuy.ui.theme.RKBuyRadius
import com.rkbuy.ui.theme.RKBuySpacing
import com.rkbuy.ui.theme.RKBuyTheme

@Composable
fun HistoryScreen(
    runs: List<RunWithPurchases>,
    selectedFilter: HistoryFilter,
    networks: List<NetworkCatalog>,
    darkTheme: Boolean,
    onSelectFilter: (HistoryFilter) -> Unit,
    onToggleTheme: () -> Unit,
    onDeleteRun: (Long) -> Unit,
    onClearAllHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    var confirmClearAll by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        // Header + 4 Filter Chips (Section 14: All, Confirmed, Failed, Unconfirmed)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = RKBuySpacing.s20,
                    end = RKBuySpacing.s20,
                    top = RKBuySpacing.s16,
                    bottom = RKBuySpacing.s12,
                ),
            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "History",
                        style = t.display,
                        color = c.text,
                    )
                    Text(
                        text = "Every run & individual purchase receipt",
                        style = t.label,
                        color = c.text2,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                ) {
                    if (runs.isNotEmpty() || selectedFilter != HistoryFilter.ALL) {
                        IconButton(
                            onClick = { confirmClearAll = true },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RKBuyRadius.r12)
                                .background(c.surface2)
                                .border(1.dp, c.outline, RKBuyRadius.r12),
                        ) {
                            Icon(
                                imageVector = RKBuyIcons.Trash,
                                contentDescription = "Clear history",
                                tint = c.text2,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    ThemeToggleIconButton(
                        darkTheme = darkTheme,
                        onToggle = onToggleTheme,
                    )
                }
            }

            // Filter chips row: All, Confirmed, Failed, Unconfirmed
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
            ) {
                HistoryFilter.entries.forEach { filter ->
                    val selected = filter == selectedFilter
                    HistoryFilterChip(
                        filter = filter,
                        selected = selected,
                        onClick = { onSelectFilter(filter) },
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = RKBuySpacing.s20,
                end = RKBuySpacing.s20,
                top = RKBuySpacing.s4,
                bottom = RKBuySpacing.s32,
            ),
            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
        ) {
            if (runs.isEmpty()) {
                item(key = "empty") {
                    QwenCard(
                        containerColor = c.surface,
                        borderColor = c.outline,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = RKBuySpacing.s20),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                        ) {
                            Icon(
                                imageVector = when (selectedFilter) {
                                    HistoryFilter.CONFIRMED -> RKBuyIcons.CheckCircle
                                    HistoryFilter.FAILED -> RKBuyIcons.ErrorCircle
                                    HistoryFilter.UNCONFIRMED -> RKBuyIcons.UnconfirmedShield
                                    HistoryFilter.ALL -> RKBuyIcons.History
                                },
                                contentDescription = null,
                                tint = c.text3,
                                modifier = Modifier.size(30.dp),
                            )
                            Text(
                                text = if (selectedFilter == HistoryFilter.ALL) {
                                    "No history recorded yet"
                                } else {
                                    "No ${selectedFilter.label.lowercase()} runs"
                                },
                                style = t.title,
                                color = c.text2,
                            )
                            Text(
                                text = "Completed purchases, dry runs, and any unconfirmed or failed stops are saved here with raw USSD/SMS text.",
                                style = t.label,
                                color = c.text3,
                            )
                        }
                    }
                }
            } else {
                items(runs, key = { it.run.id }) { entry ->
                    HistoryRunCard(
                        entry = entry,
                        networks = networks,
                        onDelete = { onDeleteRun(entry.run.id) },
                    )
                }
            }
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            containerColor = c.surface,
            titleContentColor = c.text,
            textContentColor = c.text2,
            title = { Text("Clear all history?", style = t.title) },
            text = {
                Text(
                    "This removes all saved run and purchase records from local storage.",
                    style = t.body,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearAll = false
                        onClearAllHistory()
                    }
                ) {
                    Text("Clear all", color = c.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) {
                    Text("Cancel", color = c.text2)
                }
            },
        )
    }
}

@Composable
private fun HistoryFilterChip(
    filter: HistoryFilter,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val icon = when (filter) {
        HistoryFilter.ALL -> null
        HistoryFilter.CONFIRMED -> RKBuyIcons.CheckCircle
        HistoryFilter.FAILED -> RKBuyIcons.ErrorCircle
        HistoryFilter.UNCONFIRMED -> RKBuyIcons.UnconfirmedShield
    }
    val bg = if (selected) c.primary else c.surface2
    val fg = if (selected) c.textOnPrimary else c.text2
    val border = if (selected) c.primary else c.outline

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RKBuyRadius.full)
            .clickable(onClick = onClick)
            .background(bg)
            .border(1.dp, border, RKBuyRadius.full)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = filter.label,
            style = t.label.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = fg,
        )
    }
}

@Composable
private fun HistoryRunCard(
    entry: RunWithPurchases,
    networks: List<NetworkCatalog>,
    onDelete: () -> Unit,
) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val run = entry.run
    val visual = rememberOutcomeVisual(run.outcome)
    val isUnconfirmed = run.outcome == RunOutcome.UNCONFIRMED
    var expanded by rememberSaveable(run.id) { mutableStateOf(isUnconfirmed) }

    val netName = formatNetworkDisplayName(run.networkId, networks)
    val totalStr = RunRequest.formatPrice(run.totalPrice)

    QwenCard(
        containerColor = c.surface,
        borderColor = if (isUnconfirmed) c.warning.copy(alpha = 0.65f) else c.outline,
        onClick = { expanded = !expanded },
    ) {
        // Top row: Network pill + timestamp + outcome badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
            ) {
                NetworkBadgePill(networkId = run.networkId, displayName = netName)
                Text(
                    text = formatRunTimestamp(run.startedAtMillis),
                    style = t.caption,
                    color = c.text3,
                )
            }
            OutcomePill(outcome = run.outcome)
        }

        Spacer(Modifier.height(RKBuySpacing.s12))

        // Main headline: distinct outcome icon + flow/bundle + price
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s12),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RKBuyRadius.r12)
                    .background(visual.color.copy(alpha = 0.14f)),
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = visual.label,
                    tint = visual.color,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${run.flowTitle} · ${run.bundleLabel}",
                    style = t.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
                val summaryMeta = buildList {
                    if (run.dryRun) {
                        add("Dry run")
                    } else {
                        add("${run.confirmedCount} of ${run.targetCount} confirmed")
                    }
                    add(formatPaymentMethodLabel(run.paymentMethod))
                    if (totalStr != null && !run.dryRun) {
                        add("GHS $totalStr")
                    }
                    run.stopReason?.let { add(it) }
                }
                Text(
                    text = summaryMeta.joinToString(" · "),
                    style = t.label,
                    color = c.text2,
                )
            }
            Icon(
                imageVector = if (expanded) RKBuyIcons.ChevronUp else RKBuyIcons.ChevronDown,
                contentDescription = if (expanded) "Collapse purchases" else "Expand purchases",
                tint = c.text3,
                modifier = Modifier.size(20.dp),
            )
        }

        // Section 14 separate Unconfirmed state warning callout
        if (isUnconfirmed) {
            Spacer(Modifier.height(RKBuySpacing.s12))
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(RKBuySpacing.s8),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RKBuyRadius.r12)
                    .background(c.warning.copy(alpha = 0.14f))
                    .border(1.dp, c.warning.copy(alpha = 0.45f), RKBuyRadius.r12)
                    .padding(RKBuySpacing.s12),
            ) {
                Icon(
                    imageVector = RKBuyIcons.UnconfirmedShield,
                    contentDescription = null,
                    tint = c.warning,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = UNCONFIRMED_WARNING_MESSAGE,
                    style = t.label.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
            }
        }

        // Expanded individual PurchaseEntity list (1..N) + rawFinalText
        if (expanded) {
            Spacer(Modifier.height(RKBuySpacing.s12))
            HorizontalDivider(color = c.outline)
            Spacer(Modifier.height(RKBuySpacing.s12))

            if (entry.purchases.isEmpty()) {
                if (!run.rawFinalText.isNullOrBlank()) {
                    RawFinalTextBlock(rawText = run.rawFinalText)
                } else {
                    Text(
                        text = "No individual purchase attempts recorded.",
                        style = t.label,
                        color = c.text3,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(RKBuySpacing.s8)) {
                    entry.purchases.forEach { purchase ->
                        PurchaseAttemptItem(purchase = purchase)
                    }
                }
            }

            Spacer(Modifier.height(RKBuySpacing.s8))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDelete) {
                    Icon(
                        imageVector = RKBuyIcons.Trash,
                        contentDescription = null,
                        tint = c.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Delete run",
                        style = t.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = c.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun PurchaseAttemptItem(purchase: PurchaseEntity) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    val priceStr = RunRequest.formatPrice(purchase.price)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RKBuyRadius.r12)
            .background(c.surface2)
            .border(1.dp, c.outline, RKBuyRadius.r12)
            .padding(RKBuySpacing.s12),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Purchase #${purchase.index} · ${formatPurchaseTimestamp(purchase.timestampMillis)}",
                style = t.label.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
            OutcomePill(outcome = purchase.outcome)
        }

        val subParts = buildList {
            add(purchase.bundleLabel)
            if (priceStr != null) add("GHS $priceStr")
            add(formatPaymentMethodLabel(purchase.paymentMethod))
            purchase.stopReason?.let { add(it) }
        }
        Text(
            text = subParts.joinToString(" · "),
            style = t.caption,
            color = c.text2,
        )

        if (!purchase.rawFinalText.isNullOrBlank()) {
            RawFinalTextBlock(rawText = purchase.rawFinalText)
        }
    }
}

@Composable
private fun RawFinalTextBlock(rawText: String) {
    val c = RKBuyTheme.colors
    val t = RKBuyTheme.typography
    SelectionContainer {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RKBuyRadius.r8)
                .background(c.background)
                .border(1.dp, c.outline, RKBuyRadius.r8)
                .padding(RKBuySpacing.s8),
        ) {
            Text(
                text = rawText,
                style = t.monoLog,
                color = c.text2,
            )
        }
    }
}
