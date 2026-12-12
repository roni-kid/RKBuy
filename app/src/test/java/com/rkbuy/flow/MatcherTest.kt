package com.rkbuy.flow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatcherTest {

    // --- Telecel Night King (*700# -> Buy Data -> Night King -> 10.03GB / 4.02GB) ---

    @Test
    fun telecelNightKingFlow_matchesStepsAndBundlesByLabelNotFixedPosition() {
        val step1 = Matcher.match(RealDeviceScreens.TELECEL_700_SCREEN_1, target = "Buy Data")
        assertEquals(MatchResult.Matched(MenuOption("1", "Buy Data")), step1)

        val step2 = Matcher.match(RealDeviceScreens.TELECEL_700_SCREEN_2, target = "Night King")
        assertEquals(MatchResult.Matched(MenuOption("7", "Night King")), step2)

        // Verify matching still works if carrier renumbers options.
        val renumbered = """
            Night King Bundles
            1. 4.02GB (GHS 2)
            2. 10.03GB (GHS 3)
            0. Back
        """.trimIndent()
        assertEquals(
            MatchResult.Matched(MenuOption("2", "10.03GB (GHS 3)")),
            Matcher.match(renumbered, target = "10.03GB"),
        )
        assertEquals(
            MatchResult.Matched(MenuOption("1", "4.02GB (GHS 2)")),
            Matcher.match(renumbered, target = "4.02GB"),
        )
    }

    // --- Telecel Daily M4M (*530#, include=["GB"], exclude=["mins"]) ---

    @Test
    fun telecelDailyM4mFlow_includesGbAndExcludesComboMins() {
        val singleDataGbScreen = """
            Made 4 Me Offers
            1. 500MB (GHS 1)
            2. 1.5GB + 30 mins (GHS 3)
            3. 2.5GB Data (GHS 3)
            4. 40 mins (GHS 2)
            0. Back
        """.trimIndent()

        val result = Matcher.match(
            rawScreen = singleDataGbScreen,
            include = listOf("GB"),
            exclude = listOf("mins"),
        )
        assertEquals(MatchResult.Matched(MenuOption("3", "2.5GB Data (GHS 3)")), result)
    }

    @Test
    fun telecelDailyM4mFlow_multipleGbOnlyBundlesRequireSpecificTargetOrStopAmbiguous() {
        val multiGbScreen = """
            Made 4 Me Offers
            1. 1.2GB (GHS 2)
            2. 2.5GB (GHS 3)
            3. 2.5GB + 25 mins (GHS 4)
            0. Back
        """.trimIndent()

        // Without a specific bundle target, multiple GB-only options must stop as MULTIPLE_MATCHES.
        val broad = Matcher.match(
            rawScreen = multiGbScreen,
            include = listOf("GB"),
            exclude = listOf("mins"),
        )
        assertTrue(broad is MatchResult.MenuChanged)
        broad as MatchResult.MenuChanged
        assertEquals(FailureReason.MULTIPLE_MATCHES, broad.reason)
        assertEquals(2, broad.matches.size)
        assertEquals(multiGbScreen, broad.rawScreen)

        // With target="2.5GB" + include=["GB"] + exclude=["mins"], combo option 3 is excluded and option 2 wins.
        val specific = Matcher.match(
            rawScreen = multiGbScreen,
            target = "2.5GB",
            include = listOf("GB"),
            exclude = listOf("mins"),
        )
        assertEquals(MatchResult.Matched(MenuOption("2", "2.5GB (GHS 3)")), specific)
    }

    // --- Telecel Voice Flexi (Flexi -> amount prompt -> include=["Mins only"], exclude=["MB", "GB"]) ---

    @Test
    fun telecelVoiceFlexiFlow_amountPromptHasNoMenuMatchAndRejectsDataBundles() {
        // Step 1 on *700# Screen 2: picks Flexi.
        assertEquals(
            MatchResult.Matched(MenuOption("1", "Flexi")),
            Matcher.match(RealDeviceScreens.TELECEL_700_SCREEN_2, target = "Flexi"),
        )

        // Amount input prompt only has "0. Back" -> Matcher returns NO_MATCH (never picks Back).
        val onAmountPrompt = Matcher.match(
            rawScreen = RealDeviceScreens.TELECEL_FLEXI_AMOUNT_PROMPT,
            include = listOf("Mins only"),
            exclude = listOf("MB", "GB"),
        )
        assertTrue(onAmountPrompt is MatchResult.MenuChanged)
        assertEquals(FailureReason.NO_MATCH, (onAmountPrompt as MatchResult.MenuChanged).reason)

        // Data Flexi bundle list ("594 MB", "520 MB") must be rejected by Voice Flexi matcher.
        val onDataBundles = Matcher.match(
            rawScreen = RealDeviceScreens.TELECEL_FLEXI_BUNDLE_OPTIONS,
            include = listOf("Mins only"),
            exclude = listOf("MB", "GB"),
        )
        assertTrue(onDataBundles is MatchResult.MenuChanged)
        assertEquals(FailureReason.NO_MATCH, (onDataBundles as MatchResult.MenuChanged).reason)

        // Voice Flexi bundle list: picks "Mins only" and excludes combo MB/GB options.
        val voiceFlexiBundles = """
            Select preferred bundle
            1. 35 Mins + 50 MB - 3 days
            2. 55 Mins only - 7 days
            3. 1.2 GB Data only
            0. Back
        """.trimIndent()
        val voiceMatch = Matcher.match(
            rawScreen = voiceFlexiBundles,
            include = listOf("Mins only"),
            exclude = listOf("MB", "GB"),
        )
        assertEquals(MatchResult.Matched(MenuOption("2", "55 Mins only - 7 days")), voiceMatch)
    }

    // --- MTN Data (*170# -> Airtime&Bundles -> Internet Bundles [exclude Airtime...] -> GHS 3) ---

    @Test
    fun mtnDataFlow_matchesRealScreensAndIgnoresHeaderBonusAirtimeText() {
        val step1 = Matcher.match(RealDeviceScreens.MTN_170_SCREEN_1, target = "Airtime&Bundles")
        assertEquals(MatchResult.Matched(MenuOption("3", "Airtime&Bundles")), step1)

        val mtnExcludes = listOf("Airtime", "Fixed Broadband", "Schedule Airtime")
        val step2 = Matcher.match(
            rawScreen = RealDeviceScreens.MTN_170_SCREEN_2,
            target = "Internet Bundles",
            exclude = mtnExcludes,
        )
        assertEquals(MatchResult.Matched(MenuOption("2", "Internet Bundles")), step2)

        // Header line "Enjoy exclusive 100% bonus airtime only on the MoMo App" is never matched as an option.
        val headerProbe = Matcher.match(RealDeviceScreens.MTN_170_SCREEN_2, target = "bonus airtime")
        assertTrue(headerProbe is MatchResult.MenuChanged)
        assertEquals(FailureReason.NO_MATCH, (headerProbe as MatchResult.MenuChanged).reason)

        // Safety (Section 10): if MTN ever merged Airtime into the Internet Bundles option label,
        // the exclude list prevents selecting it.
        val unsafeMergedScreen = """
            1) Airtime
            2) Internet Bundles & Airtime
            3) Fixed Broadband
            0) Back
        """.trimIndent()
        val blocked = Matcher.match(
            rawScreen = unsafeMergedScreen,
            target = "Internet Bundles",
            exclude = mtnExcludes,
        )
        assertTrue(blocked is MatchResult.MenuChanged)
        assertEquals(FailureReason.NO_MATCH, (blocked as MatchResult.MenuChanged).reason)

        // Step 3 bundle match ("GHS 3").
        val mtnBundleScreen = """
            Select Bundle
            1) 44.65MB (GHS 1)
            2) 470.82MB (GHS 3)
            3) 1.2GB (GHS 10)
            0) Back
        """.trimIndent()
        assertEquals(
            MatchResult.Matched(MenuOption("2", "470.82MB (GHS 3)")),
            Matcher.match(mtnBundleScreen, target = "GHS 3"),
        )
    }

    // --- Missing label, forward pagination hook, ambiguity, case-insensitivity, safety guards ---

    @Test
    fun missingLabel_returnsMenuChangedWithRawScreenAndNextPageReplyWhenPresent() {
        // Unpaginated screen -> nextPageReply is null.
        val missingTelecel = Matcher.match(RealDeviceScreens.TELECEL_700_SCREEN_1, target = "NonExistentLabel")
        assertTrue(missingTelecel is MatchResult.MenuChanged)
        missingTelecel as MatchResult.MenuChanged
        assertEquals(FailureReason.NO_MATCH, missingTelecel.reason)
        assertTrue(missingTelecel.matches.isEmpty())
        assertEquals(RealDeviceScreens.TELECEL_700_SCREEN_1, missingTelecel.rawScreen)
        assertNull(missingTelecel.nextPageReply)

        // Paginated MTN Screen 1 ("# for next") -> nextPageReply is "#".
        val missingMtn = Matcher.match(RealDeviceScreens.MTN_170_SCREEN_1, target = "Insurance")
        assertTrue(missingMtn is MatchResult.MenuChanged)
        missingMtn as MatchResult.MenuChanged
        assertEquals(FailureReason.NO_MATCH, missingMtn.reason)
        assertEquals(RealDeviceScreens.MTN_170_SCREEN_1, missingMtn.rawScreen)
        assertEquals("#", missingMtn.nextPageReply)

        // Paginated numbered option ("99. More") -> nextPageReply is "99".
        val numberedMoreScreen = "1. Bundle A\n2. Bundle B\n99. More\n0. Back"
        val missingNumberedMore = Matcher.match(numberedMoreScreen, target = "Bundle Z")
        assertTrue(missingNumberedMore is MatchResult.MenuChanged)
        assertEquals("99", (missingNumberedMore as MatchResult.MenuChanged).nextPageReply)
    }

    @Test
    fun ambiguousLabel_returnsMultipleMatchesWithRawScreen() {
        // On Telecel Screen 2, both "3. Daily/Bossu" and "8. Bossu Data" contain "Bossu".
        val result = Matcher.match(RealDeviceScreens.TELECEL_700_SCREEN_2, target = "Bossu")

        assertTrue(result is MatchResult.MenuChanged)
        result as MatchResult.MenuChanged
        assertEquals(FailureReason.MULTIPLE_MATCHES, result.reason)
        assertEquals(
            listOf(MenuOption("3", "Daily/Bossu"), MenuOption("8", "Bossu Data")),
            result.matches,
        )
        assertEquals(RealDeviceScreens.TELECEL_700_SCREEN_2, result.rawScreen)
    }

    @Test
    fun matchingIsCaseInsensitiveAndExcludesBackAndBlankCriteria() {
        assertEquals(
            MatchResult.Matched(MenuOption("7", "Night King")),
            Matcher.match(RealDeviceScreens.TELECEL_700_SCREEN_2, target = "nIgHt kInG"),
        )
        assertEquals(
            MatchResult.Matched(MenuOption("3", "Airtime&Bundles")),
            Matcher.match(RealDeviceScreens.MTN_170_SCREEN_1, target = "airtime&bundles"),
        )

        // Broad substring "ck" on MTN Screen 2 ("0) Back") must NOT match "0) Back".
        val backNotMatched = Matcher.match(RealDeviceScreens.MTN_170_SCREEN_2, target = "ck")
        assertTrue(backNotMatched is MatchResult.MenuChanged)
        assertEquals(FailureReason.NO_MATCH, (backNotMatched as MatchResult.MenuChanged).reason)

        // Empty or blank criteria must fail closed with NO_MATCH (never match everything).
        val blankTarget = Matcher.match(RealDeviceScreens.TELECEL_700_SCREEN_1, target = "   ")
        assertTrue(blankTarget is MatchResult.MenuChanged)
        assertEquals(FailureReason.NO_MATCH, (blankTarget as MatchResult.MenuChanged).reason)

        val noCriteria = Matcher.match(RealDeviceScreens.TELECEL_700_SCREEN_1)
        assertTrue(noCriteria is MatchResult.MenuChanged)
        assertEquals(FailureReason.NO_MATCH, (noCriteria as MatchResult.MenuChanged).reason)
    }
}
