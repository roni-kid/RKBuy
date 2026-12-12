package com.rkbuy.ussd

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Abstract USSD transport used by [com.rkbuy.engine.RunEngine].
 * Keeps the engine 100% network-agnostic and unit-testable on the JVM without Android mocks.
 */
interface UssdDriver {
    val screens: Flow<UssdScreen>

    /** Optional signal emitted if the underlying USSD dialog/session drops unexpectedly. */
    val sessionDrops: Flow<String>
        get() = emptyFlow()

    suspend fun dial(dialCode: String): Boolean
    suspend fun reply(text: String): Boolean
    suspend fun dismiss(): Boolean
    suspend fun isDialogOpen(): Boolean
    fun log(message: String)
}
