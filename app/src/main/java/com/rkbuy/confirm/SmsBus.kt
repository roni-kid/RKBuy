package com.rkbuy.confirm

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class IncomingSms(
    val sender: String,
    val body: String,
    val timestampMillis: Long = System.currentTimeMillis(),
)

/**
 * Lightweight in-process bus for incoming SMS confirmation messages during PIN-based purchases.
 *
 * Privacy & safety:
 * - [listeningForConfirmation] is enabled ONLY while an active PIN-flow purchase is in
 *   `HALT_FOR_PIN` / `WAIT_RESULT`. Unrelated personal SMS arriving when no run is waiting for
 *   confirmation are silently ignored and never buffered or logged.
 */
object SmsBus {
    @Volatile
    var listeningForConfirmation: Boolean = false

    private val _messages = MutableSharedFlow<IncomingSms>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val messages: SharedFlow<IncomingSms> = _messages.asSharedFlow()

    fun emitIfListening(sms: IncomingSms): Boolean {
        if (!listeningForConfirmation) return false
        return _messages.tryEmit(sms)
    }
}
