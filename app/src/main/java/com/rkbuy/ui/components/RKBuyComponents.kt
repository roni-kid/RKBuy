package com.rkbuy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rkbuy.data.RunOutcome
import com.rkbuy.data.SimRef
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.ui.theme.RKBuyRadius
import com.rkbuy.ui.theme.RKBuySpacing
import com.rkbuy.ui.theme.RKBuyTheme
import com.rkbuy.ussd.SimInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Snapshot of the 7-item device setup checklist required by Section 14 & Section 15.
 */
data class SetupChecklistStatus(
    val accessibilityEnabled: Boolean,
    val accessibilityConnected: Boolean,
    val callPhoneGranted: Boolean,
    val readPhoneStateGranted: Boolean,
    val receiveSmsGranted: Boolean,
    /** True on API < 33 where runtime POST_NOTIFICATIONS does not apply. */
    val postNotificationsGranted: Boolean,
    val batteryUnrestricted: Boolean,
    val allCatalogSimsMapped: Boolean,
) {
    val accessibilityReady: Boolean
        get() = accessibilityEnabled && accessibilityConnected

    /**
     * On Android 13–16 (Samsung One UI 8.5), sideloaded APKs have Accessibility and SMS locked
     * behind "Allow restricted settings" in App Info until unlocked once. Once Accessibility or
     * RECEIVE_SMS is active, restricted settings have been allowed.
     */
    val restrictedSettingsAllowed: Boolean
        get() = accessibilityEnabled || accessibilityConnected || receiveSmsGranted

    val phonePermissionsReady: Boolean
        get() = callPhoneGranted && readPhoneStateGranted

    val completedCount: Int
        get() = listOf(
            accessibilityReady,
            restrictedSettingsAllowed,
            receiveSmsGranted,
            phonePermissionsReady,
            postNotificationsGranted,
            batteryUnrestricted,
            allCatalogSimsMapped,
        ).count { it }

    val totalCount: Int = 7

    val isAllReady: Boolean
        get() = completedCount == totalCount
}

@Composable
fun QwenCard(
    modifier: Modifier = Modifier,
    containerColor: Color = RKBuyTheme.colors.surface,
    borderColor: Color = RKBuyTheme.colors.outline,
    shape: Shape = RKBuyRadius.r16,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(RKBuySpacing.s16),
    content: @Composable ColumnScope.() -> Unit,
) {
    val clickMod = if (onClick != null) {
        Modifier
            .clip(shape)
            .clickable(onClick = onClick)
    } else {
        Modifier
    }
    Surface(
        modifier = modifier.then(clickMod),
        color = containerColor,
        contentColor = RKBuyTheme.colors.text,
        shape = shape,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun QwenPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    containerColor: Color = RKBuyTheme.colors.primary,
    contentColor: Color = RKBuyTheme.colors.textOnPrimary,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RKBuyRadius.r12,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = RKBuyTheme.colors.surface3,
            disabledContentColor = RKBuyTheme.colors.text3,
        ),
        contentPadding = PaddingValues(horizontal = RKBuySpacing.s20, vertical = RKBuySpacing.s12),
        modifier = modifier.defaultMinSize(minHeight = 48.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(RKBuySpacing.s8))
        }
        Text(
            text = text,
            style = RKBuyTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        )
    }
}

@Composable
fun QwenSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    borderColor: Color = RKBuyTheme.colors.outline,
    contentColor: Color = RKBuyTheme.colors.text,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RKBuyRadius.r12,
        border = BorderStroke(1.dp, if (enabled) borderColor else RKBuyTheme.colors.outline.copy(alpha = 0.5f)),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = contentColor,
            disabledContentColor = RKBuyTheme.colors.text3,
        ),
        contentPadding = PaddingValues(horizontal = RKBuySpacing.s16, vertical = RKBuySpacing.s12),
        modifier = modifier.defaultMinSize(minHeight = 48.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(RKBuySpacing.s8))
        }
        Text(
            text = text,
            style = RKBuyTheme.typography.bodyMedium,
        )
    }
}

@Composable
fun NetworkAccentDot(
    networkId: String?,
    modifier: Modifier = Modifier,
    sizeDp: Int = 10,
) {
    val accent = RKBuyTheme.colors.networkAccent(networkId)
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(RKBuyRadius.full)
            .background(accent),
    )
}

@Composable
fun NetworkBadgePill(
    networkId: String?,
    displayName: String,
    modifier: Modifier = Modifier,
) {
    val colors = RKBuyTheme.colors
    val accent = colors.networkAccent(networkId)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .clip(RKBuyRadius.full)
            .background(colors.surface2)
            .border(1.dp, colors.outline, RKBuyRadius.full)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        NetworkAccentDot(networkId = networkId, sizeDp = 8)
        Text(
            text = displayName,
            style = RKBuyTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
            color = if (accent == colors.telecelRed || accent == colors.mtnYellow) colors.text else accent,
        )
    }
}

/**
 * Resolves the distinct icon, color, and label for a saved run/purchase outcome.
 * Section 14 rule: Unconfirmed gets its own distinct icon ([RKBuyIcons.UnconfirmedShield]),
 * separate from Failed ([RKBuyIcons.ErrorCircle]) and Confirmed ([RKBuyIcons.CheckCircle]).
 */
data class OutcomeVisual(
    val label: String,
    val icon: ImageVector,
    val color: Color,
)

@Composable
fun rememberOutcomeVisual(outcome: String): OutcomeVisual {
    val c = RKBuyTheme.colors
    return when (outcome) {
        RunOutcome.CONFIRMED -> OutcomeVisual("Confirmed", RKBuyIcons.CheckCircle, c.success)
        RunOutcome.UNCONFIRMED -> OutcomeVisual("Unconfirmed", RKBuyIcons.UnconfirmedShield, c.warning)
        RunOutcome.DRY_RUN -> OutcomeVisual("Dry run", RKBuyIcons.DryRunEye, c.accent)
        else -> OutcomeVisual("Failed", RKBuyIcons.ErrorCircle, c.error)
    }
}

@Composable
fun OutcomePill(
    outcome: String,
    modifier: Modifier = Modifier,
) {
    val visual = rememberOutcomeVisual(outcome)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .clip(RKBuyRadius.full)
            .background(visual.color.copy(alpha = 0.14f))
            .border(1.dp, visual.color.copy(alpha = 0.40f), RKBuyRadius.full)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(
            imageVector = visual.icon,
            contentDescription = visual.label,
            tint = visual.color,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = visual.label,
            style = RKBuyTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
            color = visual.color,
        )
    }
}

@Composable
fun ThemeToggleIconButton(
    darkTheme: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RKBuyTheme.colors
    IconButton(
        onClick = onToggle,
        modifier = modifier
            .size(44.dp)
            .clip(RKBuyRadius.r12)
            .background(colors.surface2)
            .border(1.dp, colors.outline, RKBuyRadius.r12),
    ) {
        Icon(
            imageVector = if (darkTheme) RKBuyIcons.Sun else RKBuyIcons.Moon,
            contentDescription = if (darkTheme) "Switch to light theme" else "Switch to dark theme",
            tint = colors.text,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun ModePillBadge(
    dryRunEnabled: Boolean,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = RKBuyTheme.colors
    val tint = if (dryRunEnabled) c.accent else c.warning
    val label = if (dryRunEnabled) "Dry run" else "Live mode"
    val icon = if (dryRunEnabled) RKBuyIcons.DryRunEye else RKBuyIcons.Bolt
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .clip(RKBuyRadius.full)
            .then(clickMod)
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.4f), RKBuyRadius.full)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = RKBuyTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
            color = tint,
        )
    }
}

fun formatPaymentMethodLabel(paymentId: String?): String {
    if (paymentId.isNullOrBlank()) return "—"
    return paymentId.split('_').joinToString(" ") { part ->
        when {
            part.equals("momo", ignoreCase = true) -> "MoMo"
            else -> part.replaceFirstChar { it.uppercase() }
        }
    }
}

fun formatSimSummary(simRef: SimRef?, sims: List<SimInfo>): String? {
    if (simRef == null) return null
    val sim = sims.firstOrNull { it.ref == simRef } ?: return null
    val slotPrefix = Regex("""slot\s+\d+""", RegexOption.IGNORE_CASE)
        .find(sim.slotInfo)
        ?.value
        ?.replaceFirstChar { it.uppercase() }
    return if (slotPrefix != null) {
        "$slotPrefix · ${sim.label}"
    } else {
        sim.label
    }
}

fun formatNetworkDisplayName(networkId: String?, networks: List<NetworkCatalog>): String {
    val found = networks.firstOrNull { it.id == networkId }
    if (found != null) return found.displayName
    val raw = networkId.orEmpty()
    return if (raw.length <= 3) raw.uppercase() else raw.replaceFirstChar { it.uppercase() }
}

private val HISTORY_TIME_FORMAT = SimpleDateFormat("MMM d, HH:mm", Locale.US)
private val DETAIL_TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale.US)

fun formatRunTimestamp(millis: Long): String =
    synchronized(HISTORY_TIME_FORMAT) { HISTORY_TIME_FORMAT.format(Date(millis)) }

fun formatPurchaseTimestamp(millis: Long): String =
    synchronized(DETAIL_TIME_FORMAT) { DETAIL_TIME_FORMAT.format(Date(millis)) }
