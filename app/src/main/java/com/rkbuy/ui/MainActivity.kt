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
import android.view.WindowManager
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rkbuy.data.Network
import com.rkbuy.data.SettingsStore
import com.rkbuy.data.SimRef
import com.rkbuy.log.AppLog
import com.rkbuy.ussd.DelayedDialService
import com.rkbuy.ussd.DialMethod
import com.rkbuy.ussd.Dialer
import com.rkbuy.ussd.Phase2FlowTest
import com.rkbuy.ussd.Phase2Scenario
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
            AppLog.log(
                "Permission result: " + result.entries.joinToString {
                    "${it.key.substringAfterLast('.')}=${if (it.value) "granted" else "denied"}"
                }
            )
            refreshTick++
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(applicationContext)
        if (savedInstanceState == null) {
            requestMissingPermissions()
        }

        // Per Section 15: keep screen awake during active foreground tests, clear during
        // screen-off tests and when idle so the screen can turn off normally.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                Phase2FlowTest.status.collect { status ->
                    if (status.keepScreenAwake) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            }
        }

        setContent {
            Phase2Screen(
                refreshTick = refreshTick,
                status = { readStatus() },
                sims = { Dialer.listSims(this) },
                mappingFlow = settings.simMapping,
                accessibilityConnected = UssdAccessibilityService.connected,
                flowStatusFlow = Phase2FlowTest.status,
                logEntries = AppLog.entries,
                delayedMethod = delayedMethod,
                actions = Phase2Actions(
                    requestPermissions = { requestMissingPermissions(force = true) },
                    openAccessibilitySettings = { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    openAppInfo = {
                        openSettings(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", packageName, null),
                            )
                        )
                    },
                    openBatterySettings = { openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
                    assign = { network, sim -> assign(network, sim) },
                    clearAssignment = { network ->
                        lifecycleScope.launch {
                            settings.clear(network)
                            AppLog.log("${network.displayName} SIM mapping cleared")
                        }
                    },
                    runPhase2Immediate = { scenario, sim -> runPhase2Immediate(scenario, sim) },
                    runTelecelScreenOff = { sim -> runTelecelScreenOff(sim) },
                    stopNow = { Phase2FlowTest.stopNow(this) },
                    setDelayedMethod = {
                        delayedMethod = it
                        AppLog.log("Screen-off delayed dial method set to ${it.displayName}")
                    },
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
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val component = ComponentName(this, UssdAccessibilityService::class.java)
        val full = component.flattenToString()
        val short = component.flattenToShortString()
        return enabled.split(':').any { it.equals(full, ignoreCase = true) || it.equals(short, ignoreCase = true) }
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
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

    private fun ensurePrerequisites(network: Network, sim: SimRef): Boolean {
        if (!granted(Manifest.permission.CALL_PHONE)) {
            AppLog.log("CALL_PHONE not granted yet - asking")
            permissionLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE))
            return false
        }
        if (!UssdAccessibilityService.connected.value || UssdAccessibilityService.instance == null) {
            val msg = "Enable 'RK Buy USSD service (Phase 2)' in Accessibility settings first."
            AppLog.log("PHASE 2 TEST BLOCKED: $msg")
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return false
        }
        if (Dialer.findSim(this, sim) == null) {
            val msg = "${network.displayName} SIM not found among current SIMs. Re-map it."
            AppLog.log(msg)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return false
        }
        return true
    }

    private fun runPhase2Immediate(scenario: Phase2Scenario, sim: SimRef) {
        if (!ensurePrerequisites(scenario.network, sim)) return
        Phase2FlowTest.startImmediate(this, scenario, sim)
    }

    private fun runTelecelScreenOff(sim: SimRef) {
        if (!ensurePrerequisites(Network.TELECEL, sim)) return
        try {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            DelayedDialService.startPhase2ScreenOffTest(
                context = this,
                scenario = Phase2Scenario.TELECEL_NIGHT_KING,
                sim = sim,
                method = delayedMethod,
            )
            Toast.makeText(this, "15 s countdown started — lock the screen now!", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            AppLog.log("Could not start delayed Phase 2 service: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun copyLog() {
        val text = AppLog.fullText()
        val clip = if (text.length > 400_000) "(log truncated to last 400k chars)\n" + text.takeLast(400_000) else text
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("RK Buy Phase 2 log", clip))
        Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
    }

    private fun shareLog() {
        try {
            val text = AppLog.fullText()
            val out = File(AppLog.file.parentFile, "rkbuy-phase2-log.txt")
            out.writeText(text)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", out)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "RK Buy Phase 2 log")
                clipData = ClipData.newRawUri("RK Buy Phase 2 log", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Share RK Buy Phase 2 log"))
        } catch (e: Exception) {
            AppLog.log("Share log failed: ${e.javaClass.simpleName}: ${e.message}")
            Toast.makeText(this, "Share failed - use Copy log instead", Toast.LENGTH_LONG).show()
        }
    }
}
