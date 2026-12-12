package com.rkbuy.flow

import com.rkbuy.ussd.Dialer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogTest {

    companion object {
        fun loadRealCatalog(): Catalog {
            val file = listOf(
                File("src/main/assets/catalog.json"),
                File("app/src/main/assets/catalog.json"),
            ).firstOrNull { it.isFile }
                ?: error("Could not locate src/main/assets/catalog.json from ${System.getProperty("user.dir")}")
            return Catalog.parse(file.readText(Charsets.UTF_8))
        }
    }

    @Test
    fun realAssetsCatalog_parsesNetworksAndAllowedDialCodes() {
        val catalog = loadRealCatalog()

        assertEquals(listOf("telecel", "mtn"), catalog.networks.keys.toList())
        assertEquals(setOf("*700#", "*530#", "*200#", "*170#"), catalog.allowedDialCodes)

        assertTrue(Dialer.isAllowedDialCode("*700#", catalog))
        assertTrue(Dialer.isAllowedDialCode("*530#", catalog))
        assertTrue(Dialer.isAllowedDialCode("*200#", catalog))
        assertTrue(Dialer.isAllowedDialCode("*170#", catalog))
        assertFalse(Dialer.isAllowedDialCode("*124#", catalog))
        assertFalse(Dialer.isAllowedDialCode("*999#", catalog))
        assertFalse(Dialer.isAllowedDialCode("", catalog))
    }

    @Test
    fun realAssetsCatalog_verifiesTelecelFlowsAndPatterns() {
        val telecel = loadRealCatalog().network("telecel")
        assertNotNull(telecel)
        telecel!!

        assertEquals("Telecel", telecel.displayName)
        assertEquals(3, telecel.flows.size)

        val nightKing = telecel.flows[0]
        assertEquals("night_king", nightKing.id)
        assertEquals("Night data", nightKing.title)
        assertEquals("*700#", nightKing.dial)
        assertEquals(
            listOf(MenuStep("Buy Data"), MenuStep("Night King")),
            nightKing.steps,
        )
        assertEquals(
            listOf(BundleOption("10.03GB", 3.0), BundleOption("4.02GB", 2.0)),
            nightKing.bundles,
        )
        assertNull(nightKing.amountInput)
        assertTrue(nightKing.include.isEmpty())
        assertTrue(nightKing.exclude.isEmpty())
        assertEquals(listOf("airtime", "telecel_cash"), nightKing.payments)

        val dailyM4m = telecel.flows[1]
        assertEquals("daily_m4m", dailyM4m.id)
        assertEquals("Daily data (M4M)", dailyM4m.title)
        assertEquals("*530#", dailyM4m.dial)
        assertTrue(dailyM4m.steps.isEmpty())
        assertTrue(dailyM4m.bundles.isEmpty())
        assertNull(dailyM4m.amountInput)
        assertEquals(listOf("GB"), dailyM4m.include)
        assertEquals(listOf("mins"), dailyM4m.exclude)
        assertEquals(listOf("airtime", "telecel_cash"), dailyM4m.payments)

        val voiceFlexi = telecel.flows[2]
        assertEquals("voice_flexi", voiceFlexi.id)
        assertEquals("Voice only (Flexi)", voiceFlexi.title)
        assertEquals("*200#", voiceFlexi.dial)
        assertEquals(listOf(MenuStep("Flexi")), voiceFlexi.steps)
        assertTrue(voiceFlexi.bundles.isEmpty())
        assertEquals(AmountRange(0.07, 29.99), voiceFlexi.amountInput)
        assertEquals(listOf("Mins only"), voiceFlexi.include)
        assertEquals(listOf("MB", "GB"), voiceFlexi.exclude)
        assertEquals(listOf("airtime", "telecel_cash"), voiceFlexi.payments)

        assertEquals(
            mapOf(
                "airtime" to "Pay with Airtime",
                "telecel_cash" to "Pay with Telecel Cash",
            ),
            telecel.paymentLabels,
        )
        assertEquals(listOf("enter your pin"), telecel.patterns.pin)
        assertEquals(
            listOf("successfully bought", "successfully subscribed"),
            telecel.patterns.success,
        )
        assertEquals(
            listOf("not enough airtime", "request was not successful"),
            telecel.patterns.failure,
        )
    }

    @Test
    fun realAssetsCatalog_verifiesMtnFlowAndEmptySuccessPatterns() {
        val mtn = loadRealCatalog().network("mtn")
        assertNotNull(mtn)
        mtn!!

        assertEquals("MTN", mtn.displayName)
        assertEquals(1, mtn.flows.size)

        val dataMomo = mtn.flows.single()
        assertEquals("data_momo", dataMomo.id)
        assertEquals("Data bundle", dataMomo.title)
        assertEquals("*170#", dataMomo.dial)
        assertEquals(
            listOf(
                MenuStep("Airtime&Bundles"),
                MenuStep(
                    match = "Internet Bundles",
                    exclude = listOf("Airtime", "Fixed Broadband", "Schedule Airtime"),
                ),
                MenuStep("Data Bundle"),
            ),
            dataMomo.steps,
        )
        assertEquals(listOf(BundleOption("GHS 3", 3.0)), dataMomo.bundles)
        assertNull(dataMomo.amountInput)
        assertEquals(listOf("momo"), dataMomo.payments)

        // Non-negotiable spec rule: MTN success list must stay empty until owner supplies real text.
        assertTrue(mtn.patterns.success.isEmpty())
        assertEquals(listOf("enter your pin"), mtn.patterns.pin)
        assertEquals(
            listOf("do not have enough money", "request was not successful"),
            mtn.patterns.failure,
        )
    }

    @Test
    fun amountRangeValidation_enforcesExactBoundsAndDecimalFormat() {
        val range = AmountRange(min = 0.07, max = 29.99)

        assertEquals("0.07", range.validate("0.07"))
        assertEquals("29.99", range.validate(" 29.99 "))
        assertEquals("1", range.validate("1"))
        assertEquals("2.5", range.validate("2.5"))

        assertNull(range.validate("0.06"))
        assertNull(range.validate("30.00"))
        assertNull(range.validate("0"))
        assertNull(range.validate("-1"))
        assertNull(range.validate("1.234"))
        assertNull(range.validate("abc"))
        assertNull(range.validate(""))
        assertNull(range.validate(null))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseMalformedJson_throwsIllegalArgumentException() {
        Catalog.parse("""{"telecel": {"flows": [}""")
    }
}
