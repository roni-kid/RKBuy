package com.rkbuy.ussd

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.rkbuy.log.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PHASE 0: observe and log only.
 *
 * - No package filter (see res/xml/ussd_accessibility_service.xml) so we learn which app shows the USSD dialog.
 * - Logs: timestamp + screen state (via AppLog), event type, event package, window class, and all visible
 *   NON-EDITABLE text in the window tree.
 * - NEVER reads or logs the text of editable fields (a PIN could be typed there). It only logs
 *   "input field present: yes/no".
 * - NEVER clicks, types or performs any action.
 */
class UssdAccessibilityService : AccessibilityService() {

    companion object {
        private val _connected = MutableStateFlow(false)
        /** True while Android has this service bound and running. */
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        private const val CONTENT_DEBOUNCE_MS = 300L
        private const val MAX_NODES = 400
        private const val MAX_DEPTH = 40
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastDumpKey: String? = null
    private var skippedDuplicates = 0
    private val windowClassByPackage = HashMap<String, String>()
    private var pendingContentEvent: EventInfo? = null
    private var pendingContentSource: AccessibilityNodeInfo? = null
    private var screenReceiverRegistered = false

    private data class EventInfo(val type: String, val pkg: String, val className: String)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val what = when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> "SCREEN_OFF"
                Intent.ACTION_SCREEN_ON -> "SCREEN_ON"
                Intent.ACTION_USER_PRESENT -> "USER_PRESENT (unlocked)"
                else -> intent?.action ?: "?"
            }
            AppLog.log("Screen event: $what")
        }
    }

    private val flushPendingContent = Runnable {
        val info = pendingContentEvent ?: return@Runnable
        val source = pendingContentSource
        pendingContentEvent = null
        pendingContentSource = null
        dump(info, source)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        _connected.value = true
        AppLog.log("Accessibility service CONNECTED (log-only mode, no package filter)")
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        } catch (e: Exception) {
            AppLog.log("Could not register screen on/off receiver: ${e.message}")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        try {
            val pkg = event.packageName?.toString() ?: "(null)"
            if (pkg == packageName) return // never dump RK Buy's own screen (it shows this log)
            val cls = event.className?.toString() ?: "(null)"
            when (event.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    windowClassByPackage[pkg] = cls
                    handler.removeCallbacks(flushPendingContent)
                    pendingContentEvent = null
                    pendingContentSource = null
                    dump(EventInfo("WINDOW_STATE_CHANGED", pkg, cls), event.source)
                }
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                    // Content changes come in bursts; coalesce them into one dump.
                    pendingContentEvent = EventInfo("WINDOW_CONTENT_CHANGED", pkg, cls)
                    pendingContentSource = event.source
                    handler.removeCallbacks(flushPendingContent)
                    handler.postDelayed(flushPendingContent, CONTENT_DEBOUNCE_MS)
                }
            }
        } catch (e: Exception) {
            AppLog.log("Accessibility event error: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun dump(info: EventInfo, eventSource: AccessibilityNodeInfo?) {
        val root = try { rootInActiveWindow } catch (e: Exception) { null }
        val rootPkg = root?.packageName?.toString()
        if (rootPkg == packageName) {
            // RK Buy is in front: ignore background content noise (e.g. status-bar signal/clock ticks),
            // but still log if a non-SystemUI window opens over it (e.g. a transient USSD overlay).
            if (info.type != "WINDOW_STATE_CHANGED" || info.pkg == "com.android.systemui") return
        }

        val sb = StringBuilder()
        val rootTree = if (root != null && rootPkg != packageName) walk(root) else null

        // If the event came from a window that is not the active one (e.g. a dialog shown over the
        // lock screen or over RK Buy), dump that window too.
        var sourceTree: WalkResult? = null
        var sourcePkg: String? = null
        if (eventSource != null) {
            val top = topOf(eventSource)
            try { top.refresh() } catch (_: Exception) {}
            sourcePkg = top.packageName?.toString()
            if (sourcePkg != null && sourcePkg != rootPkg && sourcePkg != packageName) {
                sourceTree = walk(top)
            }
        }

        val key = listOf(rootPkg, rootTree?.text, sourcePkg, sourceTree?.text).joinToString("|")
        if (key == lastDumpKey) {
            skippedDuplicates++
            return
        }
        lastDumpKey = key

        sb.append("A11Y event=").append(info.type)
            .append(" pkg=").append(info.pkg)
            .append(" eventClass=").append(info.className)
            .append(" windowClass=").append(windowClassByPackage[info.pkg] ?: "?")
        if (skippedDuplicates > 0) sb.append(" (").append(skippedDuplicates).append(" identical dumps skipped)")
        skippedDuplicates = 0

        sb.append("\n  activeWindow pkg=").append(rootPkg ?: "(none)")
            .append(" class=").append(root?.className ?: "-")
        if (rootPkg == packageName) {
            sb.append(" (RK Buy window skipped)")
        } else if (rootTree == null) {
            sb.append("\n  (no active window content available)")
        } else {
            sb.append(" | input field present: ").append(if (rootTree.inputPresent) "yes" else "no")
            sb.append(rootTree.text)
        }
        if (sourceTree != null) {
            sb.append("\n  eventWindow pkg=").append(sourcePkg)
                .append(" | input field present: ").append(if (sourceTree.inputPresent) "yes" else "no")
            sb.append(sourceTree.text)
        }
        AppLog.log(sb.toString())
    }

    private fun topOf(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var current = node
        var guard = 0
        while (guard++ < MAX_DEPTH) {
            current = current.parent ?: break
        }
        return current
    }

    private class WalkResult(val text: String, val inputPresent: Boolean)

    /** Walks the tree and collects visible non-editable text. Editable fields are never read. */
    private fun walk(root: AccessibilityNodeInfo): WalkResult {
        val visiblePass = walkPass(root, requireVisible = true)
        // When the display is off, Android/One UI can mark every node isVisibleToUser=false even when
        // the USSD dialog window exists. Fall back to walking regardless of isVisibleToUser (still
        // never reading editable fields).
        if (visiblePass.text.isEmpty() && !visiblePass.inputPresent && !AppLog.isScreenOn()) {
            val screenOffPass = walkPass(root, requireVisible = false)
            if (screenOffPass.text.isNotEmpty() || screenOffPass.inputPresent) {
                return WalkResult(
                    text = "\n    (screen off: nodes reported isVisibleToUser=false)" + screenOffPass.text,
                    inputPresent = screenOffPass.inputPresent,
                )
            }
        }
        return visiblePass
    }

    private fun walkPass(root: AccessibilityNodeInfo, requireVisible: Boolean): WalkResult {
        val sb = StringBuilder()
        var input = false
        var count = 0

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (count >= MAX_NODES || depth > MAX_DEPTH) return
            count++
            if (requireVisible && !node.isVisibleToUser) return
            val cls = node.className?.toString().orEmpty()
            val shortCls = cls.substringAfterLast('.')
            val id = node.viewIdResourceName?.substringAfterLast('/')
            val tag = if (id.isNullOrEmpty()) shortCls else "$shortCls#$id"

            val hasSetTextAction = node.actionList.any {
                it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT.id
            }
            val editable = node.isEditable ||
                node.isPassword ||
                hasSetTextAction ||
                cls.contains("EditText", ignoreCase = true)
            if (editable) {
                input = true
                sb.append("\n    [").append(tag).append("] <input field - contents not read>")
                return // never read text of editable fields or their children
            }

            val text = node.text?.toString()?.trim()
            if (!text.isNullOrEmpty()) {
                sb.append("\n    [").append(tag).append("] ").append(text.replace("\n", "\n      "))
            } else {
                val desc = node.contentDescription?.toString()?.trim()
                if (!desc.isNullOrEmpty()) sb.append("\n    [").append(tag).append(" desc] ").append(desc)
            }
            for (i in 0 until node.childCount) {
                val child = try { node.getChild(i) } catch (e: Exception) { null } ?: continue
                visit(child, depth + 1)
            }
        }

        visit(root, 0)
        if (count >= MAX_NODES) sb.append("\n    (stopped after $MAX_NODES nodes)")
        return WalkResult(sb.toString(), input)
    }

    override fun onInterrupt() {
        AppLog.log("Accessibility service interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        _connected.value = false
        AppLog.log("Accessibility service UNBOUND (turned off)")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _connected.value = false
        handler.removeCallbacks(flushPendingContent)
        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
            screenReceiverRegistered = false
        }
        super.onDestroy()
    }
}
