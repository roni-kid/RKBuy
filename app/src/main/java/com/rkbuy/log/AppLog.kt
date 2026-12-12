package com.rkbuy.log

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Phase 0 log. Every entry goes to:
 *  - Logcat (tag "RKBuy")
 *  - an app-private file (files/logs/rkbuy-log.txt), shareable through FileProvider
 *  - an in-memory StateFlow shown live in the app
 *
 * Every entry is stamped with the screen state at the moment it was written:
 * scr=ON/OFF (PowerManager.isInteractive) and kg=LOCKED/UNLOCKED (KeyguardManager.isKeyguardLocked).
 *
 * Never pass PINs or editable-field contents to this log.
 */
object AppLog {
    const val TAG = "RKBuy"
    private const val MAX_MEMORY_ENTRIES = 1500
    private const val MAX_FILE_BYTES = 2L * 1024 * 1024
    private const val KEEP_FILE_BYTES = 1L * 1024 * 1024
    private const val LOGCAT_CHUNK = 3500

    private lateinit var appContext: Context
    private lateinit var logFile: File
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "RKBuy-log") }
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    private val _entries = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = _entries.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        val dir = File(appContext.filesDir, "logs").apply { mkdirs() }
        logFile = File(dir, "rkbuy-log.txt")
        // Show the tail of the previous session in the UI.
        writer.execute {
            try {
                if (logFile.exists()) {
                    val previous = logFile.readText().split(ENTRY_SEPARATOR_REGEX)
                        .map { it.trimEnd() }.filter { it.isNotBlank() }
                        .takeLast(MAX_MEMORY_ENTRIES / 2)
                    synchronized(lock) { _entries.value = previous + _entries.value }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not read previous log", e)
            }
        }
    }

    val file: File get() = logFile

    /** Screen state string, e.g. "scr=ON kg=UNLOCKED". */
    fun screenState(): String {
        if (!::appContext.isInitialized) return "scr=? kg=?"
        return try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            val scr = if (pm.isInteractive) "ON" else "OFF"
            val kg = if (km.isKeyguardLocked) "LOCKED" else "UNLOCKED"
            "scr=$scr kg=$kg"
        } catch (e: Exception) {
            "scr=? kg=?"
        }
    }

    fun isScreenOn(): Boolean = try {
        (appContext.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
    } catch (e: Exception) {
        true
    }

    fun isKeyguardLocked(): Boolean = try {
        (appContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
    } catch (e: Exception) {
        false
    }

    fun log(message: String) {
        val stamp = synchronized(timeFormat) { timeFormat.format(Date()) }
        val entry = "$stamp [${screenState()}] $message"

        // Logcat: split long entries so nothing is cut off.
        var i = 0
        while (i < entry.length) {
            Log.i(TAG, entry.substring(i, minOf(entry.length, i + LOGCAT_CHUNK)))
            i += LOGCAT_CHUNK
        }

        synchronized(lock) {
            val next = _entries.value + entry
            _entries.value = if (next.size > MAX_MEMORY_ENTRIES) next.takeLast(MAX_MEMORY_ENTRIES) else next
        }

        if (::logFile.isInitialized) {
            writer.execute {
                try {
                    logFile.appendText(entry + "\n" + ENTRY_SEPARATOR + "\n")
                    trimFileIfNeeded()
                } catch (e: Exception) {
                    Log.w(TAG, "Could not write log file", e)
                }
            }
        }
    }

    private fun trimFileIfNeeded() {
        if (logFile.length() <= MAX_FILE_BYTES) return
        val text = logFile.readText()
        val tail = text.takeLast(KEEP_FILE_BYTES.toInt())
        val cut = tail.indexOf(ENTRY_SEPARATOR)
        logFile.writeText("(older log lines trimmed)\n" + if (cut >= 0) tail.substring(cut) else tail)
    }

    /** Waits for pending file writes (used before Copy/Share). */
    fun flush() {
        try {
            writer.submit {}.get(3, TimeUnit.SECONDS)
        } catch (_: Exception) {
        }
    }

    /** Full log text with a short device header, for Copy/Share. */
    fun fullText(): String {
        flush()
        val body = try {
            if (logFile.exists()) logFile.readText() else ""
        } catch (e: Exception) {
            _entries.value.joinToString("\n")
        }
        return deviceHeader() + "\n" + body
    }

    fun deviceHeader(): String =
        "RK Buy Phase 4 log | ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | build ${Build.DISPLAY}"

    fun clear() {
        synchronized(lock) { _entries.value = emptyList() }
        writer.execute {
            try {
                logFile.writeText("")
            } catch (e: Exception) {
                Log.w(TAG, "Could not clear log file", e)
            }
        }
        log("Log cleared")
    }

    private const val ENTRY_SEPARATOR = "--"
    private val ENTRY_SEPARATOR_REGEX = Regex("\n--\n")
}
