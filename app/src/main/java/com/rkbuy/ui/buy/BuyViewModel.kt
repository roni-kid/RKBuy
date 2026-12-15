package com.rkbuy.ui.buy

import androidx.lifecycle.ViewModel
import com.rkbuy.data.SettingsStore
import com.rkbuy.engine.RunRequest
import com.rkbuy.engine.RunService
import com.rkbuy.flow.BundleOption
import com.rkbuy.flow.Catalog
import com.rkbuy.flow.FlowDefinition
import com.rkbuy.flow.MenuOption
import com.rkbuy.flow.NetworkCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Step-by-step Buy Wizard stages (Section 5 & Section 14):
 * Network -> Type -> Bundle -> How many times -> Payment -> Review & confirm.
 */
enum class BuyWizardStep(val stepNumber: Int, val title: String) {
    NETWORK(1, "Choose network"),
    FLOW_TYPE(2, "Choose bundle type"),
    BUNDLE(3, "Choose bundle"),
    COUNT(4, "How many times"),
    PAYMENT(5, "Payment method"),
    REVIEW(6, "Review & confirm"),
}

data class BuyWizardUiState(
    val step: BuyWizardStep = BuyWizardStep.NETWORK,
    val startedWithPreselectedNetwork: Boolean = false,
    val networkId: String = "",
    val flowId: String = "",
    val selectedBundleIndex: Int = 0,
    val selectedOfferLabel: String = "",
    val amountText: String = "",
    val repeatCount: Int = 1,
    val paymentMethod: String = "",
    val showRealMoneySheet: Boolean = false,
)

class BuyViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(BuyWizardUiState())
    val uiState: StateFlow<BuyWizardUiState> = _uiState.asStateFlow()

    /** Opens the wizard, jumping straight to [BuyWizardStep.FLOW_TYPE] when [preselectedNetworkId] is given. */
    fun openWizard(catalog: Catalog, preselectedNetworkId: String?) {
        val network = preselectedNetworkId?.let { catalog.network(it) }
            ?: catalog.networkList.firstOrNull()
            ?: return
        val firstFlow = network.flows.firstOrNull() ?: return

        _uiState.value = buildInitialStateForFlow(
            network = network,
            flow = firstFlow,
            step = if (preselectedNetworkId != null) BuyWizardStep.FLOW_TYPE else BuyWizardStep.NETWORK,
            startedWithPreselected = preselectedNetworkId != null,
        )
    }

    /** Re-opens the wizard directly on [BuyWizardStep.BUNDLE] after dynamic offer discovery (e.g. M4M). */
    fun resumeAtBundleStep() {
        _uiState.update { it.copy(step = BuyWizardStep.BUNDLE, showRealMoneySheet = false) }
    }

    fun selectNetwork(catalog: Catalog, networkId: String, advance: Boolean = false) {
        val network = catalog.network(networkId) ?: return
        val firstFlow = network.flows.firstOrNull() ?: return
        _uiState.update { prev ->
            buildInitialStateForFlow(
                network = network,
                flow = firstFlow,
                step = if (advance) BuyWizardStep.FLOW_TYPE else prev.step,
                startedWithPreselected = prev.startedWithPreselectedNetwork,
            )
        }
    }

    fun jumpToStep(targetStep: BuyWizardStep) {
        _uiState.update { it.copy(step = targetStep, showRealMoneySheet = false) }
    }

    fun selectFlow(catalog: Catalog, flowId: String, advance: Boolean = false) {
        val cur = _uiState.value
        val network = catalog.network(cur.networkId) ?: return
        val flow = network.flows.firstOrNull { it.id == flowId } ?: return
        _uiState.update { prev ->
            prev.copy(
                flowId = flow.id,
                selectedBundleIndex = 0,
                selectedOfferLabel = "",
                amountText = flow.amountInput?.minDisplay.orEmpty(),
                paymentMethod = if (prev.paymentMethod in flow.payments) {
                    prev.paymentMethod
                } else {
                    flow.payments.first()
                },
                step = if (advance) BuyWizardStep.BUNDLE else prev.step,
                showRealMoneySheet = false,
            )
        }
    }

    fun selectBundleIndex(index: Int) {
        _uiState.update { it.copy(selectedBundleIndex = index) }
    }

    fun selectDiscoveredOffer(label: String) {
        _uiState.update { it.copy(selectedOfferLabel = label) }
    }

    fun setAmountText(text: String) {
        _uiState.update { it.copy(amountText = text) }
    }

    fun setRepeatCount(count: Int, maxCap: Int) {
        val clamped = count.coerceIn(1, maxCap.coerceAtLeast(1))
        _uiState.update { it.copy(repeatCount = clamped) }
    }

    fun syncMaxRepeatCap(maxCap: Int) {
        val safeCap = maxCap.coerceAtLeast(1)
        _uiState.update { prev ->
            if (prev.repeatCount > safeCap) prev.copy(repeatCount = safeCap) else prev
        }
    }

    fun selectPaymentMethod(method: String) {
        _uiState.update { it.copy(paymentMethod = method) }
    }

    fun nextStep() {
        _uiState.update { prev ->
            val next = when (prev.step) {
                BuyWizardStep.NETWORK -> BuyWizardStep.FLOW_TYPE
                BuyWizardStep.FLOW_TYPE -> BuyWizardStep.BUNDLE
                BuyWizardStep.BUNDLE -> BuyWizardStep.COUNT
                BuyWizardStep.COUNT -> BuyWizardStep.PAYMENT
                BuyWizardStep.PAYMENT -> BuyWizardStep.REVIEW
                BuyWizardStep.REVIEW -> BuyWizardStep.REVIEW
            }
            prev.copy(step = next, showRealMoneySheet = false)
        }
    }

    /**
     * Steps backward by one wizard screen. Returns `true` if handled inside the wizard,
     * or `false` if the user is at the entry step and should return to Home.
     */
    fun previousStep(): Boolean {
        val cur = _uiState.value
        if (cur.showRealMoneySheet) {
            _uiState.update { it.copy(showRealMoneySheet = false) }
            return true
        }
        val prev = when (cur.step) {
            BuyWizardStep.NETWORK -> return false
            BuyWizardStep.FLOW_TYPE -> {
                if (cur.startedWithPreselectedNetwork) return false else BuyWizardStep.NETWORK
            }
            BuyWizardStep.BUNDLE -> BuyWizardStep.FLOW_TYPE
            BuyWizardStep.COUNT -> BuyWizardStep.BUNDLE
            BuyWizardStep.PAYMENT -> BuyWizardStep.COUNT
            BuyWizardStep.REVIEW -> BuyWizardStep.PAYMENT
        }
        _uiState.update { it.copy(step = prev) }
        return true
    }

    fun openRealMoneyConfirmation() {
        _uiState.update { it.copy(showRealMoneySheet = true) }
    }

    fun dismissRealMoneyConfirmation() {
        _uiState.update { it.copy(showRealMoneySheet = false) }
    }

    companion object {
        private fun buildInitialStateForFlow(
            network: NetworkCatalog,
            flow: FlowDefinition,
            step: BuyWizardStep,
            startedWithPreselected: Boolean,
        ) = BuyWizardUiState(
            step = step,
            startedWithPreselectedNetwork = startedWithPreselected,
            networkId = network.id,
            flowId = flow.id,
            selectedBundleIndex = 0,
            selectedOfferLabel = "",
            amountText = flow.amountInput?.minDisplay.orEmpty(),
            repeatCount = 1,
            paymentMethod = flow.payments.first(),
            showRealMoneySheet = false,
        )

        fun resolveNetworkAndFlow(
            catalog: Catalog,
            state: BuyWizardUiState,
        ): Pair<NetworkCatalog, FlowDefinition>? {
            val net = catalog.network(state.networkId) ?: catalog.networkList.firstOrNull() ?: return null
            val flow = net.flows.firstOrNull { it.id == state.flowId } ?: net.flows.firstOrNull() ?: return null
            return net to flow
        }

        fun resolveSelectedBundle(flow: FlowDefinition, state: BuyWizardUiState): BundleOption? =
            if (flow.bundles.isEmpty()) {
                null
            } else {
                flow.bundles.getOrNull(state.selectedBundleIndex) ?: flow.bundles.firstOrNull()
            }

        fun resolveActiveDiscoveredOffer(
            state: BuyWizardUiState,
            discoveredForFlow: List<MenuOption>,
        ): String? {
            if (discoveredForFlow.isEmpty()) return null
            val exact = state.selectedOfferLabel.takeIf { lbl ->
                lbl.isNotBlank() && discoveredForFlow.any { it.label == lbl }
            }
            return exact ?: discoveredForFlow.first().label
        }

        fun isBundleStepValid(
            flow: FlowDefinition,
            state: BuyWizardUiState,
            discoveredForFlow: List<MenuOption>,
            dryRunEnabled: Boolean,
        ): Boolean = when {
            flow.bundles.isNotEmpty() -> resolveSelectedBundle(flow, state) != null
            flow.amountInput != null -> flow.amountInput.validate(state.amountText) != null
            else -> {
                // Dynamic offer flow (e.g. M4M): valid if an offer was discovered & selected,
                // OR if Dry Run is ON (which discovers offers safely without spending).
                resolveActiveDiscoveredOffer(state, discoveredForFlow) != null || dryRunEnabled
            }
        }

        fun buildRunRequest(
            catalog: Catalog,
            state: BuyWizardUiState,
            discoveredOffersByFlow: Map<String, List<MenuOption>>,
            dryRunEnabled: Boolean,
            maxRepeatCap: Int,
            smsTimeoutSeconds: Int,
        ): RunRequest? {
            val (network, flow) = resolveNetworkAndFlow(catalog, state) ?: return null
            val discovered = discoveredOffersByFlow[RunService.flowKey(network.id, flow.id)].orEmpty()
            val bundle = resolveSelectedBundle(flow, state)
            val activeOffer = if (flow.bundles.isEmpty() && flow.amountInput == null) {
                resolveActiveDiscoveredOffer(state, discovered)
            } else {
                null
            }
            val validAmount = flow.amountInput?.validate(state.amountText)
            val payment = if (state.paymentMethod in flow.payments) {
                state.paymentMethod
            } else {
                flow.payments.first()
            }
            val safeCap = maxRepeatCap.coerceIn(
                SettingsStore.MIN_REPEAT_CAP,
                SettingsStore.MAX_REPEAT_CAP_LIMIT,
            )
            val count = state.repeatCount.coerceIn(1, safeCap)

            return RunRequest(
                network = network,
                flow = flow,
                selectedBundle = bundle,
                selectedOfferLabel = activeOffer,
                amountInput = validAmount,
                paymentMethod = payment,
                repeatCount = count,
                maxRepeatCap = safeCap,
                dryRun = dryRunEnabled,
                smsConfirmationTimeoutSeconds = smsTimeoutSeconds,
            )
        }
    }
}
