package com.rkbuy.ussd

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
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
 * Phase 1 USSD accessibility driver, strictly restricted to [TARGET_USSD_PACKAGE] (`com.android.phone`).
 *
 * Jobs:
 * 1. Read USSD dialogs from `com.android.phone` into [UssdScreen] (never reading editable fields)
 *    and emit them on [UssdBus] + log to [AppLog].
 * 2. [reply]: find the input field by capability and the "Send" button by text (never hardcoded view IDs),
 *    refusing blank replies or any screen containing "pin" (case-insensitive).
 * 3. [dismiss]: click "Cancel" or "OK" by text (or GLOBAL_ACTION_BACK only if neither button exists
 *    on an active `com.android.phone` window).
 */
class UssdAccessibilityService : AccessibilityService() {

    companion object {
        const val TARGET_USSD_PACKAGE = "com.android.phone"

        private val _connected = MutableStateFlow(false)
        /** True while Android has this service bound and running. */
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        @Volatile
        var instance: UssdAccessibilityService? = null
            private set

        /** Clears consecutive-dump deduplication before a new dial, reply, or dismiss. */
        fun resetDedup() {
            instance?.clearLastDumpKey()
        }

        private const val CONTENT_DEBOUNCE_MS = 180L
        private const val MAX_NODES = 400
        private const val MAX_DEPTH = 40
        private val PIN_WORD_REGEX = Regex("""\b(?:m|e)?pin\d*\b""", RegexOption.IGNORE_CASE)
    }

    private val handler = Handler(Looper.getMainLooper())
    @Volatile
    private var lastDumpKey: String? = null
    private var skippedDuplicates = 0
    private var lastWindowClass: String = "?"
    private var pendingContentEvent: EventInfo? = null
    private var pendingContentSource: AccessibilityNodeInfo? = null
    private var screenReceiverRegistered = false

    private data class EventInfo(val type: String, val pkg: String, val className: String)

    private data class ParsedDialog(
        val screen: UssdScreen,
        val allNonEditableText: String,
        val treeDump: String,
    )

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
        processUssdWindow(info, source)
    }

    private fun clearLastDumpKey() {
        lastDumpKey = null
        skippedDuplicates = 0
        handler.removeCallbacks(flushPendingContent)
        pendingContentEvent = null
        pendingContentSource = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
        AppLog.log("Accessibility service CONNECTED (USSD driver, restricted to $TARGET_USSD_PACKAGE)")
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
            val pkg = event.packageName?.toString() ?: return
            // Strict code-level guard matching android:packageNames="com.android.phone".
            if (pkg != TARGET_USSD_PACKAGE) return
            val cls = event.className?.toString() ?: "(null)"
            when (event.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    lastWindowClass = cls
                    handler.removeCallbacks(flushPendingContent)
                    pendingContentEvent = null
                    pendingContentSource = null
                    processUssdWindow(EventInfo("WINDOW_STATE_CHANGED", pkg, cls), event.source)
                }
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                    pendingContentEvent = EventInfo("WINDOW_CONTENT_CHANGED", pkg, cls)
                    pendingContentSource = event.source
                    handler.removeCallbacks(flushPendingContent)
                    handler.postDelayed(flushPendingContent, CONTENT_DEBOUNCE_MS)
                }
                else -> Unit
            }
        } catch (e: Exception) {
            AppLog.log("Accessibility event error: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Resolves the current `com.android.phone` root window, rejecting any other package. */
    private fun resolvePhoneRoot(eventSource: AccessibilityNodeInfo? = null): AccessibilityNodeInfo? {
        val active = try { rootInActiveWindow } catch (_: Exception) { null }
        if (active?.packageName?.toString() == TARGET_USSD_PACKAGE) {
            return active
        }
        // Fallback: find com.android.phone among interactive windows in case a keyboard overlay
        // (e.g. IME floating bar) or lock screen temporarily holds active-window focus.
        val interactiveRoot = try {
            windows?.firstNotNullOfOrNull { window ->
                val r = try { window.root } catch (_: Exception) { null }
                r?.takeIf { it.packageName?.toString() == TARGET_USSD_PACKAGE }
            }
        } catch (_: Exception) {
            null
        }
        if (interactiveRoot != null) {
            return interactiveRoot
        }
        if (eventSource != null) {
            val top = topOf(eventSource)
            try { top.refresh() } catch (_: Exception) {}
            if (top.packageName?.toString() == TARGET_USSD_PACKAGE) {
                return top
            }
        }
        return null
    }

    fun isUssdWindowOpen(): Boolean = resolvePhoneRoot() != null

    private fun processUssdWindow(info: EventInfo, eventSource: AccessibilityNodeInfo?) {
        val root = resolvePhoneRoot(eventSource) ?: return
        // Double-check root package so we NEVER read or log any non-phone app window.
        if (root.packageName?.toString() != TARGET_USSD_PACKAGE) return

        val effectiveWindowClass = if (info.type == "WINDOW_STATE_CHANGED") info.className else lastWindowClass
        val parsed = readUssdDialog(root, info.className, effectiveWindowClass) ?: return
        val screen = parsed.screen

        val key = listOf(
            screen.windowClass,
            screen.isProgress,
            screen.hasInputField,
            screen.buttons.joinToString(","),
            screen.messageText,
        ).joinToString("|")

        if (key == lastDumpKey) {
            skippedDuplicates++
            return
        }
        lastDumpKey = key

        val sb = StringBuilder()
        sb.append("USSD event=").append(info.type)
            .append(" pkg=").append(screen.packageName)
            .append(" windowClass=").append(screen.windowClass)
            .append(" progress=").append(screen.isProgress)
            .append(" | input field present: ").append(if (screen.hasInputField) "yes" else "no")
            .append(" | buttons=").append(screen.buttons)
        if (skippedDuplicates > 0) {
            sb.append(" (").append(skippedDuplicates).append(" identical dumps skipped)")
        }
        skippedDuplicates = 0
        sb.append(parsed.treeDump)

        AppLog.log(sb.toString())
        UssdBus.emit(screen)
    }

    /**
     * Reads a `com.android.phone` USSD dialog root into a structured [ParsedDialog].
     * Returns null if [root] does not belong to [TARGET_USSD_PACKAGE] or contains no dialog content.
     *
     * Safety: editable input fields (`isEditable`, `isPassword`, `ACTION_SET_TEXT`, `EditText`)
     * and their children are NEVER read.
     */
    private fun readUssdDialog(
        root: AccessibilityNodeInfo,
        eventClass: String,
        windowClass: String,
    ): ParsedDialog? {
        if (root.packageName?.toString() != TARGET_USSD_PACKAGE) return null

        val screenOn = AppLog.isScreenOn()
        val keyguardLocked = AppLog.isKeyguardLocked()

        var pass = walkDialogPass(root, requireVisible = true)
        var screenOffFallbackNote = ""
        if (pass.isEmpty && !screenOn) {
            val fallback = walkDialogPass(root, requireVisible = false)
            if (!fallback.isEmpty) {
                pass = fallback
                screenOffFallbackNote = "\n    (screen off: nodes reported isVisibleToUser=false)"
            }
        }
        if (pass.isEmpty) return null

        val messageText = pass.messageParts.joinToString("\n").trim()
        val hasResponseAction = pass.hasInputField || pass.buttons.any {
            it.equals("Send", ignoreCase = true) || it.equals("OK", ignoreCase = true)
        }
        val isProgressDialogClass = eventClass.contains("ProgressDialog", ignoreCase = true) ||
            windowClass.contains("ProgressDialog", ignoreCase = true)
        val isRunningBanner = messageText.contains("USSD code running", ignoreCase = true)
        val isProgress = !hasResponseAction &&
            (isProgressDialogClass || pass.hasProgressBar || isRunningBanner)

        val resolvedWindowClass = when {
            windowClass != "?" && windowClass != "(null)" -> windowClass
            else -> eventClass
        }

        val screen = UssdScreen(
            packageName = TARGET_USSD_PACKAGE,
            windowClass = resolvedWindowClass,
            messageText = messageText,
            hasInputField = pass.hasInputField,
            buttons = pass.buttons,
            isProgress = isProgress,
            screenInteractive = screenOn,
            keyguardLocked = keyguardLocked,
        )
        return ParsedDialog(
            screen = screen,
            allNonEditableText = pass.allNonEditableText.toString(),
            treeDump = screenOffFallbackNote + pass.treeDump.toString(),
        )
    }

    private class DialogWalkPass(
        val messageParts: List<String>,
        val buttons: List<String>,
        val hasInputField: Boolean,
        val hasProgressBar: Boolean,
        val allNonEditableText: StringBuilder,
        val treeDump: StringBuilder,
    ) {
        val isEmpty: Boolean
            get() = messageParts.isEmpty() && buttons.isEmpty() && !hasInputField && !hasProgressBar
    }

    private fun walkDialogPass(root: AccessibilityNodeInfo, requireVisible: Boolean): DialogWalkPass {
        val messageParts = mutableListOf<String>()
        val buttons = mutableListOf<String>()
        var hasInputField = false
        var hasProgressBar = false
        val allNonEditableText = StringBuilder()
        val treeDump = StringBuilder()
        var count = 0

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (count >= MAX_NODES || depth > MAX_DEPTH) return
            count++
            if (requireVisible && !node.isVisibleToUser) return
            val cls = node.className?.toString().orEmpty()
            val shortCls = cls.substringAfterLast('.')
            val id = node.viewIdResourceName?.substringAfterLast('/')
            val tag = if (id.isNullOrEmpty()) shortCls else "$shortCls#$id"

            if (isEditableNode(node, cls)) {
                hasInputField = true
                treeDump.append("\n    [").append(tag).append("] <input field - contents not read>")
                return // NEVER read text, hintText, contentDescription, or children of editable nodes
            }

            if (cls.contains("ProgressBar", ignoreCase = true)) {
                hasProgressBar = true
            }

            val text = node.text?.toString()?.trim()
            val desc = if (text.isNullOrEmpty()) node.contentDescription?.toString()?.trim() else null
            val label = text ?: desc
            if (!label.isNullOrEmpty()) {
                allNonEditableText.append(label).append('\n')
            }

            val isKnownButtonLabel = label != null && (
                label.equals("Send", ignoreCase = true) ||
                    label.equals("Cancel", ignoreCase = true) ||
                    label.equals("OK", ignoreCase = true)
                )
            val isButton = cls.contains("Button", ignoreCase = true) || (node.isClickable && isKnownButtonLabel)

            if (isButton && !label.isNullOrEmpty()) {
                if (buttons.none { it.equals(label, ignoreCase = true) }) {
                    buttons.add(label)
                }
                treeDump.append("\n    [").append(tag).append("] ").append(label)
            } else if (!text.isNullOrEmpty()) {
                messageParts.add(text)
                treeDump.append("\n    [").append(tag).append("] ").append(text.replace("\n", "\n      "))
            } else if (!desc.isNullOrEmpty()) {
                treeDump.append("\n    [").append(tag).append(" desc] ").append(desc)
            }

            for (i in 0 until node.childCount) {
                val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
                visit(child, depth + 1)
            }
        }

        visit(root, 0)
        if (count >= MAX_NODES) treeDump.append("\n    (stopped after $MAX_NODES nodes)")
        return DialogWalkPass(
            messageParts = messageParts,
            buttons = buttons,
            hasInputField = hasInputField,
            hasProgressBar = hasProgressBar,
            allNonEditableText = allNonEditableText,
            treeDump = treeDump,
        )
    }

    private fun isEditableNode(
        node: AccessibilityNodeInfo,
        cls: String = node.className?.toString().orEmpty(),
    ): Boolean {
        val hasSetTextAction = node.actionList.any {
            it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT.id
        }
        return node.isEditable ||
            node.isPassword ||
            hasSetTextAction ||
            cls.contains("EditText", ignoreCase = true)
    }

    /**
     * Types [text] into the active `com.android.phone` USSD dialog's editable field and taps "Send".
     *
     * Safety rules (Section 10):
     * - Never reads or logs existing editable field contents.
     * - Refuses blank [text].
     * - Refuses to run if the visible USSD dialog contains "pin" (case-insensitive).
     * - Finds the input node by capability and the "Send" button by text (never hardcoded view IDs).
     */
    fun reply(text: String): Boolean {
        if (text.isBlank()) {
            AppLog.log("SAFETY BLOCK: reply() refused blank reply text -> false")
            return false
        }
        val root = resolvePhoneRoot()
        if (root == null || root.packageName?.toString() != TARGET_USSD_PACKAGE) {
            val activePkg = try { rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }
            AppLog.log("DRIVER reply('$text') -> false (no active $TARGET_USSD_PACKAGE window; active=${activePkg ?: "(none)"})")
            return false
        }

        val parsed = readUssdDialog(root, lastWindowClass, lastWindowClass)
        if (parsed == null) {
            AppLog.log("DRIVER reply('$text') -> false (could not read USSD dialog content)")
            return false
        }
        if (PIN_WORD_REGEX.containsMatchIn(parsed.allNonEditableText) ||
            PIN_WORD_REGEX.containsMatchIn(parsed.screen.messageText)
        ) {
            AppLog.log("SAFETY BLOCK: reply() refused — PIN prompt detected on USSD screen -> false")
            return false
        }

        val inputNode = findEditableInputNode(root)
        if (inputNode == null) {
            AppLog.log("DRIVER reply('$text') -> false (no editable input field found)")
            return false
        }

        // Verify "Send" button exists before setting text so we never leave partial input if Send is missing.
        if (findClickableButtonByText(root, "Send") == null) {
            AppLog.log("DRIVER reply('$text') -> false ('Send' button not found)")
            return false
        }

        clearLastDumpKey()
        inputNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val setOk = inputNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!setOk) {
            AppLog.log("DRIVER reply('$text') -> false (ACTION_SET_TEXT failed)")
            return false
        }

        val sendRoot = resolvePhoneRoot() ?: root
        val sendTarget = findClickableButtonByText(sendRoot, "Send")
        val clicked = sendTarget?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        AppLog.log("DRIVER reply('$text') -> $clicked (setText=$setOk, clickSend=$clicked)")
        return clicked
    }

    /**
     * Dismisses the active `com.android.phone` USSD dialog by clicking "Cancel" if present,
     * otherwise "OK", or falling back to [GLOBAL_ACTION_BACK] only if neither button exists on
     * the `com.android.phone` window.
     */
    fun dismiss(): Boolean {
        clearLastDumpKey()
        val root = resolvePhoneRoot()
        if (root == null || root.packageName?.toString() != TARGET_USSD_PACKAGE) {
            val activePkg = try { rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }
            AppLog.log("DRIVER dismiss() -> false (no active $TARGET_USSD_PACKAGE window; active=${activePkg ?: "(none)"})")
            return false
        }

        val cancelTarget = findClickableButtonByText(root, "Cancel")
        if (cancelTarget != null) {
            val ok = cancelTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            AppLog.log("DRIVER dismiss() -> $ok (clicked 'Cancel')")
            return ok
        }

        val okTarget = findClickableButtonByText(root, "OK")
        if (okTarget != null) {
            val ok = okTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            AppLog.log("DRIVER dismiss() -> $ok (clicked 'OK')")
            return ok
        }

        val backOk = performGlobalAction(GLOBAL_ACTION_BACK)
        AppLog.log("DRIVER dismiss() -> $backOk (no 'Cancel' or 'OK' button; used GLOBAL_ACTION_BACK)")
        return backOk
    }

    private fun findEditableInputNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        findEditablePass(root, requireVisible = true)?.let { return it }
        if (!AppLog.isScreenOn()) {
            return findEditablePass(root, requireVisible = false)
        }
        return null
    }

    private fun findEditablePass(
        root: AccessibilityNodeInfo,
        requireVisible: Boolean,
    ): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        var count = 0

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (found != null || count >= MAX_NODES || depth > MAX_DEPTH) return
            count++
            if (requireVisible && !node.isVisibleToUser) return
            if (isEditableNode(node)) {
                if (node.isEnabled) found = node
                return
            }
            for (i in 0 until node.childCount) {
                val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
                visit(child, depth + 1)
            }
        }

        visit(root, 0)
        return found
    }

    private fun findClickableButtonByText(
        root: AccessibilityNodeInfo,
        targetText: String,
    ): AccessibilityNodeInfo? {
        findClickablePass(root, targetText, requireVisible = true)?.let { return it }
        if (!AppLog.isScreenOn()) {
            return findClickablePass(root, targetText, requireVisible = false)
        }
        return null
    }

    private fun findClickablePass(
        root: AccessibilityNodeInfo,
        targetText: String,
        requireVisible: Boolean,
    ): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        var count = 0

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (found != null || count >= MAX_NODES || depth > MAX_DEPTH) return
            count++
            if (requireVisible && !node.isVisibleToUser) return
            if (isEditableNode(node)) return // never read editable fields

            val text = node.text?.toString()?.trim()
            val desc = node.contentDescription?.toString()?.trim()
            if (text.equals(targetText, ignoreCase = true) || desc.equals(targetText, ignoreCase = true)) {
                var clickable: AccessibilityNodeInfo? = node
                var hops = 0
                while (clickable != null && !clickable.isClickable && hops++ < 6) {
                    clickable = clickable.parent
                }
                if (clickable != null && clickable.isClickable && clickable.isEnabled) {
                    found = clickable
                    return
                }
            }

            for (i in 0 until node.childCount) {
                val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
                visit(child, depth + 1)
            }
        }

        visit(root, 0)
        return found
    }

    private fun topOf(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var current = node
        var guard = 0
        while (guard++ < MAX_DEPTH) {
            current = current.parent ?: break
        }
        return current
    }

    override fun onInterrupt() {
        AppLog.log("Accessibility service interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        _connected.value = false
        AppLog.log("Accessibility service UNBOUND (turned off)")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        _connected.value = false
        handler.removeCallbacks(flushPendingContent)
        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
            screenReceiverRegistered = false
        }
        super.onDestroy()
    }
}
