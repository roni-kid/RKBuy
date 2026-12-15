package com.rkbuy.ussd

import com.rkbuy.confirm.IncomingSms
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Abstract USSD + SMS confirmation transport used by [com.rkbuy.engine.RunEngine].
 * Keeps the engine 100% network-agnostic and unit-testable on the JVM without Android mocks.
 */
interface UssdDriver {
    val screens: Flow<UssdScreen>

    /** Optional signal emitted if the underlying USSD dialog/session drops unexpectedly. */
    val sessionDrops: Flow<String>
        get() = emptyFlow()

    /** Incoming SMS stream used during PIN-flow `WAIT_RESULT` confirmation windows. */
    val smsMessages: Flow<IncomingSms>
        get() = emptyFlow()

    /** Enables or disables SMS confirmation capture on [com.rkbuy.confirm.SmsBus]. */
    fun setSmsListening(listening: Boolean) {}

    /** Notifies the owner (high-priority channel) that the USSD dialog is waiting for their PIN. */
    fun onPinNeeded(flowTitle: String, purchaseIndex: Int, targetCount: Int) {}

    /** Clears any active "PIN needed" alert once the PIN step ends. */
    fun onPinPromptCleared() {}

    suspend fun dial(dialCode: String): Boolean
    suspend fun reply(text: String): Boolean
    suspend fun dismiss(): Boolean
    suspend fun isDialogOpen(): Boolean
    fun log(message: String)
}
