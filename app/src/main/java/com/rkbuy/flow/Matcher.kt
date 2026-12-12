package com.rkbuy.flow

/** Why [Matcher] rejected a screen with `MENU_CHANGED`. */
enum class FailureReason {
    NO_MATCH,
    MULTIPLE_MATCHES,
}

/**
 * Outcome of matching a USSD menu screen by label (never by hardcoded option number).
 */
sealed interface MatchResult {
    /** Exactly one menu option matched all required terms and none of the excluded terms. */
    data class Matched(val option: MenuOption) : MatchResult

    /**
     * Zero or multiple options matched — the caller must stop with `MENU_CHANGED` (or page forward
     * via [nextPageReply] when [reason] is [FailureReason.NO_MATCH] and [nextPageReply] is non-null).
     */
    data class MenuChanged(
        val reason: FailureReason,
        val matches: List<MenuOption>,
        val rawScreen: String,
        val nextPageReply: String?,
    ) : MatchResult
}

/**
 * Matches parsed [MenuOption] labels against catalog/flow criteria per Sections 6, 8, and 10:
 * - Matches strictly against [MenuOption.label] (never header lines, never fixed option numbers).
 * - Supports `target` alone, `target` + `exclude`, `include` + `exclude`, or `target` + `include` + `exclude`.
 * - Case-insensitive substring matching: keeps options containing ALL required terms and NONE of [exclude].
 * - Excludes `Back` / `0. Back` / `Main Menu` and `More` / `Next` pagination options unless explicitly targeted.
 */
object Matcher {

    fun match(
        rawScreen: String,
        target: String? = null,
        include: List<String> = emptyList(),
        exclude: List<String> = emptyList(),
    ): MatchResult = match(
        screen = ScreenParser.parse(rawScreen),
        target = target,
        include = include,
        exclude = exclude,
    )

    fun match(
        screen: ParsedScreen,
        target: String? = null,
        include: List<String> = emptyList(),
        exclude: List<String> = emptyList(),
    ): MatchResult {
        if (target != null && target.isBlank()) {
            return noMatch(screen)
        }
        if (include.any { it.isBlank() }) {
            return noMatch(screen)
        }

        val required = buildList {
            if (target != null) add(target.trim())
            addAll(include.map { it.trim() })
        }
        if (required.isEmpty()) {
            return noMatch(screen)
        }

        val cleanExcludes = exclude.map { it.trim() }.filter { it.isNotEmpty() }

        val targetsBack = required.any {
            it.equals("back", ignoreCase = true) ||
                it.equals("go back", ignoreCase = true) ||
                it.equals("main menu", ignoreCase = true)
        }
        val targetsPagination = required.any {
            it.equals("more", ignoreCase = true) ||
                it.equals("next", ignoreCase = true) ||
                it.equals("next page", ignoreCase = true)
        }

        val matchedOptions = screen.options.filter { option ->
            if (!targetsBack && ScreenParser.isBackOrMainMenuOption(option)) {
                return@filter false
            }
            if (!targetsPagination && ScreenParser.isForwardPaginationOption(option)) {
                return@filter false
            }
            val hasAllRequired = required.all { req ->
                option.label.contains(req, ignoreCase = true)
            }
            val hasAnyExcluded = cleanExcludes.any { ex ->
                option.label.contains(ex, ignoreCase = true)
            }
            hasAllRequired && !hasAnyExcluded
        }

        return when (matchedOptions.size) {
            1 -> MatchResult.Matched(matchedOptions.single())
            0 -> noMatch(screen)
            else -> MatchResult.MenuChanged(
                reason = FailureReason.MULTIPLE_MATCHES,
                matches = matchedOptions,
                rawScreen = screen.rawText,
                nextPageReply = screen.nextPageReply,
            )
        }
    }

    private fun noMatch(screen: ParsedScreen): MatchResult.MenuChanged =
        MatchResult.MenuChanged(
            reason = FailureReason.NO_MATCH,
            matches = emptyList(),
            rawScreen = screen.rawText,
            nextPageReply = screen.nextPageReply,
        )
}
