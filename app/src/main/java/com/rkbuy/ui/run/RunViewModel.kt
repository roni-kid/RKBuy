package com.rkbuy.ui.run

import androidx.lifecycle.ViewModel
import com.rkbuy.engine.RunPhase
import com.rkbuy.engine.RunService
import com.rkbuy.engine.RunSnapshot
import com.rkbuy.engine.StopReason
import com.rkbuy.log.AppLog
import kotlinx.coroutines.flow.StateFlow

/**
 * The 5 Run screen states mandated by Section 14:
 * 1. [RUNNING]: active USSD navigation / confirmation wait
 * 2. [WAITING_FOR_PIN]: paused at `HALT_FOR_PIN` for owner PIN entry in system USSD dialog
 * 3. [COMPLETE]: all N purchases positively confirmed (or Dry Run reached payment & cancelled)
 * 4. [UNCONFIRMED]: separate 5th state when confirmation never arrived after payment/PIN submit
 * 5. [FAILED]: stopped due to failure, menu change, low balance, timeout before submit, or user stop
 */
enum class RunVisualState {
    RUNNING,
    WAITING_FOR_PIN,
    COMPLETE,
    UNCONFIRMED,
    FAILED,
}

enum class RunLogLevel(val badge: String) {
    INFO("INFO"),
    SUCCESS("SUCCESS"),
    WARN("WARN"),
    ERROR("ERROR"),
}

data class ClassifiedLogEntry(
    val timestamp: String,
    val level: RunLogLevel,
    val message: String,
)

class RunViewModel : ViewModel() {

    val snapshot: StateFlow<RunSnapshot> = RunService.snapshot
    val logEntries: StateFlow<List<String>> = AppLog.entries

    companion object {
        const val DRY_RUN_HEADER_LABEL = "Dry run · No payment will be made"
        const val REAL_PURCHASE_HEADER_LABEL = "Real purchase"

        /** Exact Section 14 Run screen mode header label. */
        fun runModeHeaderLabel(dryRun: Boolean): String =
            if (dryRun) DRY_RUN_HEADER_LABEL else REAL_PURCHASE_HEADER_LABEL

        /** Maps a live [RunSnapshot] into one of the 5 Section 14 visual states. */
        fun deriveVisualState(snapshot: RunSnapshot): RunVisualState = when {
            snapshot.phase == RunPhase.HALT_FOR_PIN -> RunVisualState.WAITING_FOR_PIN
            snapshot.isRunning -> RunVisualState.RUNNING
            snapshot.phase == RunPhase.DONE -> RunVisualState.COMPLETE
            snapshot.stopReason == StopReason.UNCONFIRMED -> RunVisualState.UNCONFIRMED
            snapshot.phase == RunPhase.STOPPED -> RunVisualState.FAILED
            else -> RunVisualState.RUNNING
        }

        private val LOG_PREFIX_REGEX =
            Regex("""^\d{4}-\d{2}-\d{2}\s+(\d{2}:\d{2}:\d{2})\.\d+\s+\[[^\]]*]\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)

        /** Formats a raw [AppLog] line into a compact monospace `[INFO]`/`[SUCCESS]`/`[WARN]`/`[ERROR]` entry. */
        fun classifyLogLine(rawLine: String): ClassifiedLogEntry {
            val match = LOG_PREFIX_REGEX.matchEntire(rawLine.trim())
            val time = match?.groupValues?.getOrNull(1).orEmpty()
            val body = (match?.groupValues?.getOrNull(2) ?: rawLine).trim()

            val level = when {
                body.contains("PURCHASE CONFIRMED", ignoreCase = true) ||
                    body.contains("RUN DONE", ignoreCase = true) ||
                    body.contains("DRY RUN COMPLETE", ignoreCase = true) ||
                    body.contains("SMS confirmation matched", ignoreCase = true) -> RunLogLevel.SUCCESS

                body.contains("RUN UNCONFIRMED", ignoreCase = true) ||
                    body.contains("HALT_FOR_PIN", ignoreCase = true) ||
                    body.contains("OFFERS DISCOVERED", ignoreCase = true) ||
                    body.contains("USER_STOPPED", ignoreCase = true) -> RunLogLevel.WARN

                body.contains("RUN STOPPED", ignoreCase = true) ||
                    body.contains("RUN BLOCKED", ignoreCase = true) ||
                    body.contains("SAFETY STOP", ignoreCase = true) ||
                    body.contains("SAFETY BLOCK", ignoreCase = true) ||
                    body.contains("DIAL FAILED", ignoreCase = true) ||
                    body.contains("SMS failure matched", ignoreCase = true) ||
                    body.contains("unexpected error", ignoreCase = true) -> RunLogLevel.ERROR

                else -> RunLogLevel.INFO
            }

            // Collapse verbose accessibility tree dumps to their concise headline in the Run screen log
            val conciseBody = if (body.startsWith("USSD event=")) {
                body.lineSequence().take(3).joinToString(" ").trim()
            } else {
                body
            }

            return ClassifiedLogEntry(
                timestamp = time,
                level = level,
                message = conciseBody,
            )
        }
    }
}
