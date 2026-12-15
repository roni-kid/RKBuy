package com.rkbuy.confirm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/**
 * Receives incoming SMS broadcasts (`Telephony.SMS_RECEIVED`) so PIN-based flows (Telecel Cash
 * and MTN MoMo) can confirm purchases that finish via SMS after the USSD session closes.
 *
 * Privacy:
 * - Ignores broadcasts immediately when [SmsBus.listeningForConfirmation] is false.
 * - Never writes raw personal SMS text to persistent logs on its own; only [com.rkbuy.engine.RunEngine]
 *   inspects messages during an active `WAIT_RESULT` window.
 */
class SmsConfirmationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!SmsBus.listeningForConfirmation) return

        val parts = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (_: Exception) {
            null
        }
        if (parts.isNullOrEmpty()) return

        // Group multi-part SMS segments by originating address so long carrier messages stay intact.
        val grouped = LinkedHashMap<String, StringBuilder>()
        var timestamp = System.currentTimeMillis()
        for (msg in parts) {
            if (msg == null) continue
            val sender = msg.displayOriginatingAddress ?: msg.originatingAddress ?: "unknown"
            val bodyPart = msg.displayMessageBody ?: msg.messageBody ?: continue
            if (msg.timestampMillis > 0L) timestamp = msg.timestampMillis
            grouped.getOrPut(sender) { StringBuilder() }.append(bodyPart)
        }

        for ((sender, bodyBuilder) in grouped) {
            val fullBody = bodyBuilder.toString().trim()
            if (fullBody.isNotEmpty()) {
                SmsBus.emitIfListening(
                    IncomingSms(
                        sender = sender,
                        body = fullBody,
                        timestampMillis = timestamp,
                    )
                )
            }
        }
    }
}
