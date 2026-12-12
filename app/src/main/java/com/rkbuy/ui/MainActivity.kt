package com.rkbuy.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.rkbuy.data.Network
import com.rkbuy.data.SettingsStore
import com.rkbuy.data.SimRef
import com.rkbuy.log.AppLog
import com.rkbuy.ussd.DelayedDialService
import com.rkbuy.ussd.DialMethod
import com.rkbuy.ussd.Dialer
import com.rkbuy.ussd.UssdAccessibilityService
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private lateinit var settings: SettingsStore

    /** Bumped on resume / permission results so the status section re-reads everything. */
    private var refreshTick by mutableIntStateOf(0)
    private var delayedMethod by mutableStateOf(DialMethod.ACTION_CALL)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            AppLog.log("Permission result: " + result.entries.joinToString { "${it.key.substringAfterLast('.')}=${if (it.value) "granted" else "denied"}" })
            refreshTick++
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(applicationContext)
        if (savedInstanceState == null) {
            // First launch: ask for notifications (Android 13+), phone state (SIM list) and call permission.
            requestMissingPermissions()
        }
        setContent {
            Phase0Screen(
                refreshTick = refreshTick,
                status = { readStatus() },
                sims = { Dialer.listSims(this) },
                mappingFlow = settings.simMapping,
                accessibilityConnected = UssdAccessibilityService.connected,
                logEntries = AppLog.entries,
                delayedMethod = delayedMethod,
                actions = Phase0Actions(
                    requestPermissions = { requestMissingPermissions(force = true) },
                    openAccessibilitySettings = { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    openAppInfo = {
                        openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                    },
                    openBatterySettings = { openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
                    assign = { network, sim -> assign(network, sim) },
                    clearAssignment = { network -> lifecycleScope.launch { settings.clear(network); AppLog.log("${network.displayName} SIM mapping cleared") } },
                    dialNow = { network, sim -> dialNow(network, sim) },
                    dialDelayed = { network, sim -> dialDelayed(network, sim) },
                    setDelayedMethod = { delayedMethod = it; AppLog.log("Delayed dial method set to ${it.displayName}") },
                    copyLog = { copyLog() },
                    shareLog = { shareLog() },
                    clearLog = { AppLog.clear() },
                ),
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshTick++
    }

    private fun requestMissingPermissions(force: Boolean = false) {
        val wanted = buildList {
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.CALL_PHONE)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = wanted.filter { !granted(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        } else if (force) {
            Toast.makeText(this, "All permissions already granted", Toast.LENGTH_SHORT).show()
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun readStatus(): SetupStatus {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return SetupStatus(
            accessibilityEnabled = isAccessibilityServiceEnabled(),
            callPhone = granted(Manifest.permission.CALL_PHONE),
            readPhoneState = granted(Manifest.permission.READ_PHONE_STATE),
            postNotifications = if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.POST_NOTIFICATIONS) else null,
            batteryUnrestricted = pm.isIgnoringBatteryOptimizations(packageName),
        )
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val component = ComponentName(this, UssdAccessibilityService::class.java)
        val full = component.flattenToString()
        val short = component.flattenToShortString()
        return enabled.split(':').any { it.equals(full, ignoreCase = true) || it.equals(short, ignoreCase = true) }
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open settings", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun assign(network: Network, sim: SimRef) {
        lifecycleScope.launch {
            settings.assign(network, sim)
            AppLog.log("${network.displayName} mapped by owner to account id=${sim.id}")
        }
    }

    private fun ensureCallPermission(): Boolean {
        if (granted(Manifest.permission.CALL_PHONE)) return true
        AppLog.log("CALL_PHONE not granted yet - asking")
        permissionLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE))
        return false
    }

    private fun dialNow(network: Network, sim: SimRef) {
        if (!ensureCallPermission()) return
        val info = Dialer.findSim(this, sim)
        if (info == null) {
            AppLog.log("${network.displayName} SIM not found among current SIMs. Re-map it.")
            return
        }
        Dialer.dial(this, network, info.handle, DialMethod.ACTION_CALL, "test button, immediate")
    }

    private fun dialDelayed(network: Network, sim: SimRef) {
        if (!ensureCallPermission()) return
        if (Dialer.findSim(this, sim) == null) {
            AppLog.log("${network.displayName} SIM not found among current SIMs. Re-map it.")
            return
        }
        try {
            DelayedDialService.start(this, network, sim, delayedMethod)
        } catch (e: Exception) {
            AppLog.log("Could not start delayed dial service: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun copyLog() {
        val text = AppLog.fullText()
        val clip = if (text.length > 400_000) "(log truncated to last 400k chars)\n" + text.takeLast(400_000) else text
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("RK Buy log", clip))
        Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
    }

    private fun shareLog() {
        try {
            val text = AppLog.fullText()
            val out = File(AppLog.file.parentFile, "rkbuy-phase0-log.txt")
            out.writeText(text)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", out)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "RK Buy Phase 0 log")
                clipData = ClipData.newRawUri("RK Buy log", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Share RK Buy log"))
        } catch (e: Exception) {
            AppLog.log("Share log failed: ${e.javaClass.simpleName}: ${e.message}")
            Toast.makeText(this, "Share failed - use Copy log instead", Toast.LENGTH_LONG).show()
        }
    }
}
