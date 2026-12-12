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
import com.rkbuy.data.SettingsStore
import com.rkbuy.data.SimRef
import com.rkbuy.flow.BundleOption
import com.rkbuy.flow.Catalog
import com.rkbuy.flow.FlowDefinition
import com.rkbuy.flow.NetworkCatalog
import com.rkbuy.log.AppLog
import com.rkbuy.ussd.DelayedDialService
import com.rkbuy.ussd.DialMethod
import com.rkbuy.ussd.Dialer
import com.rkbuy.ussd.DryRunController
import com.rkbuy.ussd.UssdAccessibilityService
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private lateinit var settings: SettingsStore
    private lateinit var catalog: Catalog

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
        catalog = Catalog.loadFromAssets(applicationContext)

        if (savedInstanceState == null) {
            requestMissingPermissions()
        }

        // Per Section 15: keep screen awake during active foreground dry runs, clear during
        // screen-off tests and when idle so the screen can turn off normally.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DryRunController.status.collect { status ->
                    if (status.keepScreenAwake) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            }
        }

        val networkIds = catalog.networks.keys
        setContent {
            Phase3Screen(
                catalog = catalog,
                refreshTick = refreshTick,
                status = { readStatus() },
                sims = { Dialer.listSims(this) },
                mappingFlow = settings.simMapping(networkIds),
                accessibilityConnected = UssdAccessibilityService.connected,
                dryRunStatusFlow = DryRunController.status,
                logEntries = AppLog.entries,
                delayedMethod = delayedMethod,
                actions = Phase3Actions(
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
                    assignSim = { network, sim -> assignSim(network, sim) },
                    clearSim = { network ->
                        lifecycleScope.launch {
                            settings.clear(network.id)
                            AppLog.log("${network.displayName} SIM mapping cleared")
                        }
                    },
                    startDryRun = { network, flow, sim, bundle, amount ->
                        startDryRun(network, flow, sim, bundle, amount)
                    },
                    startScreenOffDryRun = { network, flow, sim, bundle, amount ->
                        startScreenOffDryRun(network, flow, sim, bundle, amount)
                    },
                    stopNow = { DryRunController.stopNow(this) },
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

    private fun assignSim(network: NetworkCatalog, sim: SimRef) {
        lifecycleScope.launch {
            settings.assign(network.id, catalog.networks.keys, sim)
            AppLog.log("${network.displayName} mapped by owner to account id=${sim.id}")
        }
    }

    private fun ensurePrerequisites(network: NetworkCatalog, sim: SimRef): Boolean {
        if (!granted(Manifest.permission.CALL_PHONE)) {
            AppLog.log("CALL_PHONE not granted yet - asking")
            permissionLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE))
            return false
        }
        if (!UssdAccessibilityService.connected.value || UssdAccessibilityService.instance == null) {
            val msg = "Enable 'RK Buy USSD service (Phase 3)' in Accessibility settings first."
            AppLog.log("DRY RUN BLOCKED: $msg")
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

    private fun startDryRun(
        network: NetworkCatalog,
        flow: FlowDefinition,
        sim: SimRef,
        bundle: BundleOption?,
        amount: String?,
    ) {
        if (!ensurePrerequisites(network, sim)) return
        DryRunController.startImmediate(
            context = this,
            catalog = catalog,
            network = network,
            flow = flow,
            sim = sim,
            selectedBundle = bundle,
            amountInput = amount,
        )
    }

    private fun startScreenOffDryRun(
        network: NetworkCatalog,
        flow: FlowDefinition,
        sim: SimRef,
        bundle: BundleOption?,
        amount: String?,
    ) {
        if (!ensurePrerequisites(network, sim)) return
        if (flow.amountInput != null && flow.amountInput.validate(amount) == null) {
            val msg = "Enter an amount between ${flow.amountInput.minDisplay} and ${flow.amountInput.maxDisplay}"
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return
        }
        try {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val bundleIdx = if (bundle != null) flow.bundles.indexOf(bundle) else -1
            DelayedDialService.startDelayedDryRun(
                context = this,
                networkId = network.id,
                flowId = flow.id,
                bundleIndex = bundleIdx,
                amountInput = amount,
                sim = sim,
                method = delayedMethod,
            )
            Toast.makeText(this, "15 s countdown started — lock the screen now!", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            AppLog.log("Could not start delayed dry-run service: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun copyLog() {
        val text = AppLog.fullText()
        val clip = if (text.length > 400_000) "(log truncated to last 400k chars)\n" + text.takeLast(400_000) else text
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("RK Buy Phase 3 log", clip))
        Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
    }

    private fun shareLog() {
        try {
            val text = AppLog.fullText()
            val out = File(AppLog.file.parentFile, "rkbuy-phase3-log.txt")
            out.writeText(text)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", out)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "RK Buy Phase 3 log")
                clipData = ClipData.newRawUri("RK Buy Phase 3 log", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Share RK Buy Phase 3 log"))
        } catch (e: Exception) {
            AppLog.log("Share log failed: ${e.javaClass.simpleName}: ${e.message}")
            Toast.makeText(this, "Share failed - use Copy log instead", Toast.LENGTH_LONG).show()
        }
    }
}
