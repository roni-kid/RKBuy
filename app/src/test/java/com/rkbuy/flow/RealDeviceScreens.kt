package com.rkbuy.flow

/**
 * Exact USSD screen texts captured on the owner's Samsung Galaxy A25 5G (SM-A256U1, Android 16)
 * during Phase 0 and Phase 1 testing.
 */
object RealDeviceScreens {

    const val TELECEL_700_SCREEN_1 = """Telecel Data Bundles
1. Buy Data
2. Check Bundle
3. Stop Autorenewal
4. Bundle For Someone
5. SMS Pack
6. Smartphone4All
7. PAYG Browsing
8. Borrow Credit"""

    const val TELECEL_700_SCREEN_2 = """1. Flexi
2. 2Moorch No Expiry
3. Daily/Bossu
4. Weekly
5. Monthly/Jumbo
6. Hour Bundles
7. Night King
8. Bossu Data
9. Data Roaming
10. Boss Plan
0. Back"""

    const val TELECEL_FLEXI_AMOUNT_PROMPT = """Enter amount GHs(0.02 - 999.99)
0. Back"""

    const val TELECEL_FLEXI_BUNDLE_OPTIONS = """Select preferred bundle
1. 594 MB - 1 day
2. 520 MB - No expiry
0. Back"""

    // Note trailing space on "5) Financial " and "# for next" pagination line from real device log.
    const val MTN_170_SCREEN_1 =
        "Unlock more deals, try our new MoMo App\n" +
            "1) Transfer Money\n" +
            "2) MoMoPay&Pay Bill\n" +
            "3) Airtime&Bundles\n" +
            "4) Allow Cash Out\n" +
            "5) Financial \n" +
            "# for next"

    // Note "bonus airtime" in the promotional header above "1) Airtime" / "2) Internet Bundles".
    const val MTN_170_SCREEN_2 = """Enjoy exclusive 100% bonus airtime only on the MoMo App
1) Airtime
2) Internet Bundles
3) Fixed Broadband
4) Schedule Airtime
0) Back"""
}
