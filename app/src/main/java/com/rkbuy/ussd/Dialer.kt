package com.rkbuy.ussd

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.rkbuy.data.SimRef
import com.rkbuy.flow.Catalog
import com.rkbuy.log.AppLog

/** One call-capable phone account (normally one per SIM). Labels are shown as info only. */
data class SimInfo(
    val handle: PhoneAccountHandle,
    val ref: SimRef,
    val label: String,
    val description: String,
    val slotInfo: String,
)

enum class DialMethod(val displayName: String) {
    ACTION_CALL("ACTION_CALL intent"),
    PLACE_CALL("TelecomManager.placeCall"),
}

object Dialer {

    fun hasCallPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    fun hasPhoneStatePermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    fun refOf(handle: PhoneAccountHandle) = SimRef(handle.id, handle.componentName.flattenToString())

    /** Validates that [code] is explicitly declared in [catalog] (no arbitrary USSD dialing). */
    fun isAllowedDialCode(code: String, catalog: Catalog): Boolean =
        code.isNotBlank() && code in catalog.allowedDialCodes

    @SuppressLint("MissingPermission")
    fun listSims(context: Context): List<SimInfo> {
        if (!hasPhoneStatePermission(context)) return emptyList()
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        val handles = try {
            telecom.callCapablePhoneAccounts
        } catch (e: SecurityException) {
            AppLog.log("SIM list: SecurityException ${e.message}")
            return emptyList()
        }
        return handles.map { h ->
            val account = try { telecom.getPhoneAccount(h) } catch (_: Exception) { null }
            SimInfo(
                handle = h,
                ref = refOf(h),
                label = account?.label?.toString().orEmpty().ifBlank { "(no label)" },
                description = account?.shortDescription?.toString().orEmpty(),
                slotInfo = slotInfo(context, h),
            )
        }
    }

    /** Informational only: SIM slot and the carrier text the phone reports. Never used to pick a network. */
    @SuppressLint("MissingPermission")
    private fun slotInfo(context: Context, handle: PhoneAccountHandle): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ""
        return try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            val subId = tm.getSubscriptionId(handle)
            if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) return "subId=invalid"
            val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val info = sm.getActiveSubscriptionInfo(subId)
            if (info == null) {
                "subId=$subId"
            } else {
                "slot ${info.simSlotIndex + 1}, subId=$subId, name='${info.displayName}', carrier='${info.carrierName}'"
            }
        } catch (_: Exception) {
            ""
        }
    }

    fun findSim(context: Context, ref: SimRef?): SimInfo? =
        ref?.let { r -> listSims(context).firstOrNull { it.ref == r } }

    /**
     * Dials [code] on [sim], validating strictly against the dial codes loaded from [catalog].
     * Returns true if the dial request was handed to Android without error.
     */
    @SuppressLint("MissingPermission")
    fun dial(
        context: Context,
        code: String,
        sim: PhoneAccountHandle,
        method: DialMethod = DialMethod.ACTION_CALL,
        reason: String,
        catalog: Catalog = Catalog.loadFromAssets(context),
    ): Boolean {
        if (!isAllowedDialCode(code, catalog)) {
            AppLog.log("DIAL BLOCKED '$code': USSD code is not present in catalog.json")
            return false
        }
        if (!hasCallPermission(context)) {
            AppLog.log("DIAL BLOCKED $code: CALL_PHONE permission not granted")
            return false
        }
        val uri = Uri.parse("tel:" + Uri.encode(code))
        UssdBus.clearLatest()
        UssdAccessibilityService.resetDedup()
        AppLog.log("DIAL $code via ${method.displayName} on account id=${sim.id} ($reason)")
        return try {
            when (method) {
                DialMethod.ACTION_CALL -> {
                    val intent = Intent(Intent.ACTION_CALL, uri).apply {
                        putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sim)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }
                DialMethod.PLACE_CALL -> {
                    val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                    val extras = Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sim) }
                    telecom.placeCall(uri, extras)
                }
            }
            AppLog.log("DIAL handed to Android OK (${method.displayName}). Waiting for USSD dialog events...")
            true
        } catch (e: Exception) {
            AppLog.log("DIAL FAILED $code via ${method.displayName}: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }
}
