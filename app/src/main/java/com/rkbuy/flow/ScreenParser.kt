package com.rkbuy.flow

/** One numbered option parsed from a USSD menu line (e.g. `1. Buy Data` or `3) Airtime&Bundles`). */
data class MenuOption(
    val number: String,
    val label: String,
)

/**
 * Structured representation of a USSD screen's text:
 * - [rawText]: untouched text from the USSD dialog
 * - [headerLines]: trimmed non-empty lines that are neither numbered options nor `#` pagination lines
 * - [options]: ordered numbered options (`number` and `label` trimmed)
 * - [nextPageReply]: reply token to advance to the next page (e.g. `"#"` for `# for next` or `"99"`
 *   for `99. More`), or `null` when no forward pagination prompt/option is present
 */
data class ParsedScreen(
    val rawText: String,
    val headerLines: List<String>,
    val options: List<MenuOption>,
    val nextPageReply: String?,
)

/**
 * Turns raw USSD dialog text into [ParsedScreen] per Section 8 of the build guide.
 */
object ScreenParser {

    /**
     * Matches numbered menu lines such as `1. Buy Data`, `3) Airtime&Bundles`, `2: Flexi`, `4- Weekly`.
     * Uses `\.(?!\d)` and `-(?!\d)` when no space follows `.` or `-` so decimal headers (`10.03GB`)
     * or ranges (`0.02 - 999.99`) are not misparsed as numbered menu options.
     */
    private val NUMBERED_OPTION_REGEX =
        Regex("""^\s*(\d+)(?:\s*[):]\s*|\s*-\s+|\s*-(?!\d)\s*|\s*\.\s+|\s*\.(?!\d)\s*)(.+)$""")

    /** Matches `#` forward-pagination prompts such as `# for next`, `#. Next`, `#) More`. */
    private val HASH_FORWARD_PAGE_REGEX = Regex(
        """^#\s*(?:[.):\-]\s*)?(?:for\s+)?(?:next(?:\s+page)?|more(?:\s+options)?)[.…]*$""",
        RegexOption.IGNORE_CASE,
    )

    /** Matches numbered option labels that represent forward pagination (`More`, `Next`, `Next Page`). */
    private val NUMBERED_FORWARD_LABEL_REGEX = Regex(
        """^(?:for\s+)?(?:next(?:\s+page)?|more(?:\s+options)?|see\s+more|view\s+more)[.…]*$""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(rawText: String): ParsedScreen {
        val headers = mutableListOf<String>()
        val options = mutableListOf<MenuOption>()
        var nextPageReply: String? = null

        for (rawLine in rawText.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            if (HASH_FORWARD_PAGE_REGEX.matches(trimmed)) {
                if (nextPageReply == null) {
                    nextPageReply = "#"
                }
                continue
            }

            val match = NUMBERED_OPTION_REGEX.matchEntire(rawLine)
            if (match != null) {
                val number = match.groupValues[1].trim()
                val label = match.groupValues[2].trim()
                if (label.isNotEmpty()) {
                    val option = MenuOption(number = number, label = label)
                    options.add(option)
                    if (nextPageReply == null && isForwardPaginationOption(option)) {
                        nextPageReply = option.number
                    }
                    continue
                }
            }

            headers.add(trimmed)
        }

        return ParsedScreen(
            rawText = rawText,
            headerLines = headers,
            options = options,
            nextPageReply = nextPageReply,
        )
    }

    internal fun isForwardPaginationOption(option: MenuOption): Boolean {
        if (isBackOrMainMenuOption(option)) return false
        return NUMBERED_FORWARD_LABEL_REGEX.matches(option.label)
    }

    internal fun isBackOrMainMenuOption(option: MenuOption): Boolean {
        val label = option.label.trim()
        if (label.equals("Back", ignoreCase = true) ||
            label.equals("Go Back", ignoreCase = true) ||
            label.equals("Return", ignoreCase = true) ||
            label.equals("Previous", ignoreCase = true) ||
            label.equals("Main Menu", ignoreCase = true) ||
            label.equals("Home", ignoreCase = true)
        ) {
            return true
        }
        return (option.number == "0" || option.number == "00") &&
            (label.contains("back", ignoreCase = true) || label.contains("main menu", ignoreCase = true))
    }
}
