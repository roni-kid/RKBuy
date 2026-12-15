package com.rkbuy.engine

import com.rkbuy.data.SettingsStore
import com.rkbuy.flow.BundleOption
import com.rkbuy.flow.FlowDefinition
import com.rkbuy.flow.MenuOption
import com.rkbuy.flow.NetworkCatalog
import java.math.BigDecimal

/** Exact Section 7 run state machine phases. */
enum class RunPhase(val plainLabel: String) {
    IDLE("Idle"),
    CONFIRMING("Reviewing purchase summary"),
    DIALING("Dialing USSD code"),
    WAIT_SCREEN("Waiting for USSD screen"),
    NAVIGATING("Selecting menu option"),
    AT_PAYMENT("At payment screen"),
    SUBMITTING("Submitting payment"),
    HALT_FOR_PIN("Enter your PIN in the phone's USSD dialog"),
    WAIT_RESULT("Waiting for purchase confirmation"),
    SUCCESS("Purchase confirmed"),
    DONE("Run complete"),
    STOPPED("Run stopped"),
}

/** Exact Section 7 stop reasons. */
enum class StopReason {
    MENU_CHANGED,
    INSUFFICIENT_BALANCE,
    REQUEST_FAILED,
    TIMEOUT,
    UNKNOWN_SCREEN,
    SESSION_DROPPED,
    UNCONFIRMED,
    USER_STOPPED,
}

/** Exact Section 14 warning message shown whenever a purchase is UNCONFIRMED. */
const val UNCONFIRMED_WARNING_MESSAGE =
    "No confirmation received. Check your SMS and balance before buying again."

/** Parameters for a single dry-run or live purchase loop. */
data class RunRequest(
    val network: NetworkCatalog,
    val flow: FlowDefinition,
    val selectedBundle: BundleOption? = null,
    /** Specific offer label chosen by the owner when a flow (e.g. M4M) presents multiple offers. */
    val selectedOfferLabel: String? = null,
    val amountInput: String? = null,
    val paymentMethod: String,
    val repeatCount: Int = 1,
    val maxRepeatCap: Int = SettingsStore.DEFAULT_MAX_REPEAT_CAP,
    val dryRun: Boolean = true,
    val smsConfirmationTimeoutSeconds: Int = SettingsStore.DEFAULT_SMS_TIMEOUT_SECONDS,
) {
    val effectiveBundleLabel: String
        get() = when {
            selectedBundle != null -> "${selectedBundle.match} (GHS ${selectedBundle.priceDisplay})"
            !selectedOfferLabel.isNullOrBlank() -> selectedOfferLabel
            !amountInput.isNullOrBlank() -> "GHS ${amountInput.trim()}"
            else -> flow.title
        }

    fun computeUnitPrice(): Double? = computeUnitDecimal()?.toDouble()

    /** Computes total price across [repeatCount] purchases when unit price is known, else null. */
    fun computeTotalPrice(): Double? {
        val count = repeatCount.coerceAtLeast(1)
        return computeUnitDecimal()?.multiply(BigDecimal.valueOf(count.toLong()))?.toDouble()
    }

    private fun computeUnitDecimal(): BigDecimal? = when {
        selectedBundle != null -> BigDecimal.valueOf(selectedBundle.price)
        flow.amountInput != null -> flow.amountInput.validate(amountInput)?.toBigDecimalOrNull()
        !selectedOfferLabel.isNullOrBlank() -> extractPriceFromOfferLabel(selectedOfferLabel)
        else -> null
    }

    companion object {
        private val OFFER_PRICE_REGEX =
            Regex("""(?:@\s*)?GH[Ss]\s*(\d+(?:\.\d{1,2})?)""")

        fun extractPriceFromOfferLabel(label: String): BigDecimal? =
            OFFER_PRICE_REGEX.find(label)?.groupValues?.getOrNull(1)?.toBigDecimalOrNull()

        fun formatPrice(price: Double?): String? =
            price?.let { BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }
    }
}

/** Live run snapshot exposed via `StateFlow` to the UI and foreground notification. */
data class RunSnapshot(
    val isRunning: Boolean = false,
    val dryRun: Boolean = true,
    val phase: RunPhase = RunPhase.IDLE,
    val networkId: String? = null,
    val flowId: String? = null,
    val flowTitle: String? = null,
    val bundleLabel: String? = null,
    val paymentMethod: String? = null,
    val confirmedCount: Int = 0,
    val targetCount: Int = 0,
    val totalPrice: Double? = null,
    val statusMessage: String = "Idle",
    val stopReason: StopReason? = null,
    val rawFinalText: String? = null,
    val discoveredOffers: List<MenuOption> = emptyList(),
)
