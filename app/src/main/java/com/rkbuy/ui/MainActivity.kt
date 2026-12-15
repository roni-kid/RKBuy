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
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rkbuy.data.RunRepository
import com.rkbuy.data.SettingsStore
import com.rkbuy.data.SimRef
import com.rkbuy.engine.RunEngine
import com.rkbuy.engine.RunRequest
import com.rkbuy.engine.RunService
import com.rkbuy.flow.Catalog
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.log.AppLog
import com.rkbuy.ui.settings.SettingsActions
import com.rkbuy.ussd.DialMethod
import com.rkbuy.ussd.Dialer
import com.rkbuy.ussd.UssdAccessibilityService
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private lateinit var settings: SettingsStore
    private lateinit var catalog: Catalog
    private lateinit var repository: RunRepository

    /** Bumped on resume / permission callbacks so checklist & SIM status refresh immediately. */
    private var refreshTick by mutableIntStateOf(0)
    private var explicitPermissionRequest: Boolean = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            AppLog.log(
                "Permission result: " + result.entries.joinToString {
                    "${it.key.substringAfterLast('.')}=${if (it.value) "granted" else "denied"}"
                }
            )
            refreshTick++

            if (explicitPermissionRequest) {
                explicitPermissionRequest = false
                val permanentlyBlocked = result.entries.any { (perm, isGranted) ->
                    !isGranted && !ActivityCompat.shouldShowRequestPermissionRationale(this, perm)
                }
                if (permanentlyBlocked) {
                    Toast.makeText(
                        this,
                        "Allow permission in App Info (tap ⋮ -> Allow restricted settings if greyed out)",
                        Toast.LENGTH_LONG,
                    ).show()
                    openAppInfo()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(applicationContext)
        catalog = Catalog.loadFromAssets(applicationContext)
        repository = RunRepository.from(applicationContext)

        // Section 15: ask for notification (and runtime phone/SMS) permissions on first launch.
        if (savedInstanceState == null) {
            requestAllMissingPermissions(fromUserTap = false)
        }

        // Section 15: keep screen awake while an active foreground run is executing.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(RunService.snapshot, RunService.isScreenOffRun) { snap, screenOff ->
                    snap.isRunning && !screenOff
                }.collect { keepAwake ->
                    if (keepAwake) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            }
        }

        val networkIds = catalog.networks.keys
        setContent {
            RKBuyAppShell(
                catalog = catalog,
                repository = repository,
                refreshTick = refreshTick,
                readDevicePermissions = { readDevicePermissions() },
                listSims = { Dialer.listSims(this) },
                simMappingFlow = settings.simMapping(networkIds),
                dryRunEnabledFlow = settings.dryRunEnabled,
                maxRepeatCapFlow = settings.maxRepeatCap,
                smsTimeoutSecondsFlow = settings.smsConfirmationTimeoutSeconds,
                darkThemeFlow = settings.darkTheme,
                accessibilityConnectedFlow = UssdAccessibilityService.connected,
                onStartRun = { request, sim -> startRun(request, sim) },
                onStopRun = { RunService.stopRun(this) },
                onDeleteRun = { runId ->
                    lifecycleScope.launch { repository.deleteRun(runId) }
                },
                onClearHistory = {
                    lifecycleScope.launch { repository.clearHistory() }
                },
                settingsActions = SettingsActions(
                    openAccessibilitySettings = {
                        openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    openAppInfoRestrictedSettings = { openAppInfo() },
                    requestSmsPermission = {
                        requestSpecificPermissions(listOf(Manifest.permission.RECEIVE_SMS))
                    },
                    requestPhonePermissions = {
                        requestSpecificPermissions(
                            listOf(
                                Manifest.permission.READ_PHONE_STATE,
                                Manifest.permission.CALL_PHONE,
                            )
                        )
                    },
                    requestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= 33) {
                            requestSpecificPermissions(listOf(Manifest.permission.POST_NOTIFICATIONS))
                        } else {
                            openNotificationSettings()
                        }
                    },
                    openBatterySettings = {
                        openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    },
                    assignSim = { network, sim -> assignSim(network, sim) },
                    clearSim = { network ->
                        lifecycleScope.launch {
                            settings.clear(network.id)
                            AppLog.log("${network.displayName} SIM mapping cleared")
                        }
                    },
                    setDryRunEnabled = { enabled ->
                        lifecycleScope.launch {
                            settings.setDryRunEnabled(enabled)
                            AppLog.log("Mode changed: dryRun=$enabled")
                        }
                    },
                    setMaxRepeatCap = { cap ->
                        lifecycleScope.launch {
                            settings.setMaxRepeatCap(cap)
                            AppLog.log("Max repeat cap set to $cap")
                        }
                    },
                    setSmsTimeoutSeconds = { sec ->
                        lifecycleScope.launch {
                            settings.setSmsConfirmationTimeoutSeconds(sec)
                            AppLog.log("SMS confirmation timeout set to ${sec}s")
                        }
                    },
                    setDarkTheme = { dark ->
                        lifecycleScope.launch {
                            settings.setDarkTheme(dark)
                        }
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

    private fun requestAllMissingPermissions(fromUserTap: Boolean) {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.RECEIVE_SMS)
        }
        val missing = wanted.filter { !granted(it) }
        if (missing.isNotEmpty()) {
            explicitPermissionRequest = fromUserTap
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun requestSpecificPermissions(permissions: List<String>) {
        val missing = permissions.filter { !granted(it) }
        if (missing.isEmpty()) {
            Toast.makeText(this, "Permission is already granted", Toast.LENGTH_SHORT).show()
            openAppInfo()
            return
        }
        explicitPermissionRequest = true
        permissionLauncher.launch(missing.toTypedArray())
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun readDevicePermissions(): DevicePermissionSnapshot {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val notificationsOk = if (Build.VERSION.SDK_INT >= 33) {
            granted(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        return DevicePermissionSnapshot(
            accessibilityEnabled = isAccessibilityServiceEnabled(),
            callPhoneGranted = granted(Manifest.permission.CALL_PHONE),
            readPhoneStateGranted = granted(Manifest.permission.READ_PHONE_STATE),
            receiveSmsGranted = granted(Manifest.permission.RECEIVE_SMS),
            postNotificationsGranted = notificationsOk,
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
        return enabled.split(':').any {
            it.equals(full, ignoreCase = true) || it.equals(short, ignoreCase = true)
        }
    }

    private fun openAppInfo() {
        openSettings(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            )
        )
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        openSettings(intent)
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

    private fun assignSim(network: NetworkCatalog, sim: SimRef) {
        lifecycleScope.launch {
            settings.assign(network.id, catalog.networks.keys, sim)
            AppLog.log("${network.displayName} mapped by owner to account id=${sim.id}")
        }
    }

    private fun ensurePrerequisites(request: RunRequest, sim: SimRef): Boolean {
        val network = request.network
        if (!granted(Manifest.permission.CALL_PHONE)) {
            AppLog.log("CALL_PHONE not granted yet - asking")
            explicitPermissionRequest = true
            permissionLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE))
            return false
        }
        if (!request.dryRun &&
            request.paymentMethod != RunEngine.PAYMENT_METHOD_AIRTIME &&
            !granted(Manifest.permission.RECEIVE_SMS)
        ) {
            val msg = "Grant RECEIVE_SMS permission so RK Buy can read the carrier confirmation SMS."
            AppLog.log("RUN BLOCKED: $msg")
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            explicitPermissionRequest = true
            permissionLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS))
            return false
        }
        if (!UssdAccessibilityService.connected.value || UssdAccessibilityService.instance == null) {
            val msg = "Enable 'RK Buy USSD service' in Accessibility settings first."
            AppLog.log("RUN BLOCKED: $msg")
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return false
        }
        if (Dialer.findSim(this, sim) == null) {
            val msg = "${network.displayName} SIM not found among current SIMs. Re-map it in Settings."
            AppLog.log(msg)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return false
        }
        return true
    }

    private fun startRun(request: RunRequest, sim: SimRef): Boolean {
        if (!ensurePrerequisites(request, sim)) return false
        val range = request.flow.amountInput
        if (range != null && range.validate(request.amountInput) == null) {
            Toast.makeText(
                this,
                "Enter an amount between ${range.minDisplay} and ${range.maxDisplay}",
                Toast.LENGTH_LONG,
            ).show()
            return false
        }
        return RunService.startRun(
            context = this,
            request = request,
            sim = sim,
            dialMethod = DialMethod.ACTION_CALL,
            delaySeconds = 0,
            isScreenOffTest = false,
        )
    }

    private fun copyLog() {
        val text = AppLog.fullText()
        val clip = if (text.length > 400_000) {
            "(log truncated to last 400k chars)\n" + text.takeLast(400_000)
        } else {
            text
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("RK Buy log", clip))
        Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
    }

    private fun shareLog() {
        try {
            val text = AppLog.fullText()
            val out = File(AppLog.file.parentFile, "rkbuy-log-share.txt")
            out.writeText(text)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", out)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "RK Buy log")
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
