package com.rkbuy.confirm

import com.rkbuy.flow.PatternSet

/**
 * Result of classifying a USSD response or confirmation message per Section 9 & Section 10.
 */
sealed interface Classification {
    /** Screen asks for a PIN (`patterns.pin` or generic `"pin"` safety guard). */
    data class PinPrompt(val matchedPattern: String) : Classification

    /** Screen matched a known failure phrase (`patterns.failure`). */
    data class Failure(
        val isInsufficientBalance: Boolean,
        val matchedPattern: String,
    ) : Classification

    /** Screen positively matched a known confirmation phrase in `patterns.success`. */
    data class Success(val matchedPattern: String) : Classification

    /** Screen did not match any known pattern — caller must stop without guessing. */
    data object Unknown : Classification
}

/**
 * Pure-Kotlin USSD / confirmation screen classifier.
 *
 * Priority rules (Section 10 safety):
 * 1. PIN safety check ALWAYS runs first (`patterns.pin` + generic `"pin"` guard).
 * 2. Known failure patterns (`patterns.failure`) run second.
 * 3. Known success patterns (`patterns.success`) run third — if `patterns.success` is empty
 *    (such as MTN in Phase 4), [Success] is NEVER returned.
 * 4. Everything else returns [Classification.Unknown] (never guesses).
 */
object ResultClassifier {

    private val PIN_WORD_REGEX = Regex("""\b(?:m|e)?pin\d*\b""", RegexOption.IGNORE_CASE)

    private val INSUFFICIENT_BALANCE_CUES = listOf(
        "not enough",
        "enough airtime",
        "enough money",
        "insufficient",
        "low balance",
    )

    fun classify(text: String, patterns: PatternSet): Classification {
        if (text.isBlank()) return Classification.Unknown

        // 1. PIN prompt check always wins.
        val pinMatch = patterns.pin.firstOrNull { pat ->
            pat.isNotBlank() && text.contains(pat, ignoreCase = true)
        }
        if (pinMatch != null) {
            return Classification.PinPrompt(pinMatch)
        }
        if (PIN_WORD_REGEX.containsMatchIn(text)) {
            return Classification.PinPrompt("pin")
        }

        // 2. Failure check.
        val failureMatch = patterns.failure.firstOrNull { pat ->
            pat.isNotBlank() && text.contains(pat, ignoreCase = true)
        }
        if (failureMatch != null) {
            val isInsufficient = INSUFFICIENT_BALANCE_CUES.any { cue ->
                failureMatch.contains(cue, ignoreCase = true) || text.contains(cue, ignoreCase = true)
            }
            return Classification.Failure(
                isInsufficientBalance = isInsufficient,
                matchedPattern = failureMatch,
            )
        }

        // 3. Positive success check (never matches if patterns.success is empty).
        val successMatch = patterns.success.firstOrNull { pat ->
            pat.isNotBlank() && text.contains(pat, ignoreCase = true)
        }
        if (successMatch != null) {
            return Classification.Success(successMatch)
        }

        // 4. Unknown — never guess.
        return Classification.Unknown
    }
}
