package com.rkbuy.flow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenParserTest {

    @Test
    fun parseTelecel700Screen1_extractsHeaderAndEightOptions() {
        val parsed = ScreenParser.parse(RealDeviceScreens.TELECEL_700_SCREEN_1)

        assertEquals(RealDeviceScreens.TELECEL_700_SCREEN_1, parsed.rawText)
        assertEquals(listOf("Telecel Data Bundles"), parsed.headerLines)
        assertEquals(8, parsed.options.size)
        assertEquals(MenuOption("1", "Buy Data"), parsed.options[0])
        assertEquals(MenuOption("4", "Bundle For Someone"), parsed.options[3])
        assertEquals(MenuOption("8", "Borrow Credit"), parsed.options[7])
        assertNull(parsed.nextPageReply)
    }

    @Test
    fun parseTelecel700Screen2_handlesTwoDigitOptionAndZeroBackWithoutFalsePagination() {
        val parsed = ScreenParser.parse(RealDeviceScreens.TELECEL_700_SCREEN_2)

        assertTrue(parsed.headerLines.isEmpty())
        assertEquals(11, parsed.options.size)
        assertEquals(MenuOption("1", "Flexi"), parsed.options.first())
        assertEquals(MenuOption("7", "Night King"), parsed.options[6])
        assertEquals(MenuOption("10", "Boss Plan"), parsed.options[9])
        assertEquals(MenuOption("0", "Back"), parsed.options.last())
        assertNull(parsed.nextPageReply)
    }

    @Test
    fun parseTelecelFlexiAmountPrompt_keepsRangeAsHeaderAndBackAsOption() {
        val parsed = ScreenParser.parse(RealDeviceScreens.TELECEL_FLEXI_AMOUNT_PROMPT)

        assertEquals(listOf("Enter amount GHs(0.02 - 999.99)"), parsed.headerLines)
        assertEquals(listOf(MenuOption("0", "Back")), parsed.options)
        assertNull(parsed.nextPageReply)
    }

    @Test
    fun parseTelecelFlexiBundleOptions_preservesHyphenatedLabels() {
        val parsed = ScreenParser.parse(RealDeviceScreens.TELECEL_FLEXI_BUNDLE_OPTIONS)

        assertEquals(listOf("Select preferred bundle"), parsed.headerLines)
        assertEquals(
            listOf(
                MenuOption("1", "594 MB - 1 day"),
                MenuOption("2", "520 MB - No expiry"),
                MenuOption("0", "Back"),
            ),
            parsed.options,
        )
        assertNull(parsed.nextPageReply)
    }

    @Test
    fun parseMtn170Screen1_trimsTrailingSpacesAndDetectsHashForNextPagination() {
        val parsed = ScreenParser.parse(RealDeviceScreens.MTN_170_SCREEN_1)

        assertEquals(listOf("Unlock more deals, try our new MoMo App"), parsed.headerLines)
        assertEquals(
            listOf(
                MenuOption("1", "Transfer Money"),
                MenuOption("2", "MoMoPay&Pay Bill"),
                MenuOption("3", "Airtime&Bundles"),
                MenuOption("4", "Allow Cash Out"),
                MenuOption("5", "Financial"),
            ),
            parsed.options,
        )
        assertEquals("#", parsed.nextPageReply)
    }

    @Test
    fun parseMtn170Screen2_separatesPromoAirtimeHeaderFromOptions() {
        val parsed = ScreenParser.parse(RealDeviceScreens.MTN_170_SCREEN_2)

        assertEquals(
            listOf("Enjoy exclusive 100% bonus airtime only on the MoMo App"),
            parsed.headerLines,
        )
        assertEquals(
            listOf(
                MenuOption("1", "Airtime"),
                MenuOption("2", "Internet Bundles"),
                MenuOption("3", "Fixed Broadband"),
                MenuOption("4", "Schedule Airtime"),
                MenuOption("0", "Back"),
            ),
            parsed.options,
        )
        assertNull(parsed.nextPageReply)
    }

    @Test
    fun parseAllFourDelimiters_dotParenColonHyphen() {
        val raw = """
            Choose an item:
              1. First with dot
              2) Second with paren
              3: Third with colon
              4- Fourth with hyphen
              5 - Fifth with spaced hyphen
        """.trimIndent()

        val parsed = ScreenParser.parse(raw)

        assertEquals(listOf("Choose an item:"), parsed.headerLines)
        assertEquals(
            listOf(
                MenuOption("1", "First with dot"),
                MenuOption("2", "Second with paren"),
                MenuOption("3", "Third with colon"),
                MenuOption("4", "Fourth with hyphen"),
                MenuOption("5", "Fifth with spaced hyphen"),
            ),
            parsed.options,
        )
    }

    @Test
    fun paginationDetection_supportsHashVariantsAndNumberedMoreOrNext() {
        assertEquals("#", ScreenParser.parse("1. Item A\n#. Next").nextPageReply)
        assertEquals("#", ScreenParser.parse("1) Item A\n#) More").nextPageReply)
        assertEquals("99", ScreenParser.parse("1. Item A\n99. More\n0. Back").nextPageReply)
        assertEquals("9", ScreenParser.parse("1) Item A\n9) Next").nextPageReply)
    }

    @Test
    fun paginationDetection_neverMistakesBackOrMainMenuForNextPage() {
        val raw = """
            1. Option One
            0. Back
            00. Main Menu
        """.trimIndent()

        val parsed = ScreenParser.parse(raw)
        assertNull(parsed.nextPageReply)
    }

    @Test
    fun parseEmptyAndProgressScreens_returnsNoOptionsAndNoPagination() {
        val empty = ScreenParser.parse("   \n  ")
        assertTrue(empty.headerLines.isEmpty())
        assertTrue(empty.options.isEmpty())
        assertNull(empty.nextPageReply)

        val progress = ScreenParser.parse("USSD code running…")
        assertEquals(listOf("USSD code running…"), progress.headerLines)
        assertTrue(progress.options.isEmpty())
        assertNull(progress.nextPageReply)
    }

    @Test
    fun decimalHeaderLine_isNotMisparsedAsNumberedOption() {
        val raw = """
            10.03GB Night King for GHS 3
            1. Airtime
            2. Telecel Cash
        """.trimIndent()

        val parsed = ScreenParser.parse(raw)
        assertEquals(listOf("10.03GB Night King for GHS 3"), parsed.headerLines)
        assertEquals(
            listOf(MenuOption("1", "Airtime"), MenuOption("2", "Telecel Cash")),
            parsed.options,
        )
    }
}
