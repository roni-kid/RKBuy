package com.rkbuy.confirm

import com.rkbuy.flow.CatalogTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultClassifierTest {

    @Test
    fun pinSafetyAlwaysTakesPriorityOverFailureAndSuccess() {
        val telecelPatterns = CatalogTest.loadRealCatalog().network("telecel")!!.patterns

        // Exact catalog PIN pattern
        val exactPin = ResultClassifier.classify("Please enter your PIN to confirm:", telecelPatterns)
        assertEquals(Classification.PinPrompt("enter your pin"), exactPin)

        // Generic "pin" guard even when wording differs from catalog pattern
        val genericPin = ResultClassifier.classify("Input MoMo PIN:", telecelPatterns)
        assertEquals(Classification.PinPrompt("pin"), genericPin)

        // PIN wins even if text also mentions a success or failure phrase
        val mixedWithSuccess = ResultClassifier.classify(
            "To be successfully subscribed, enter your PIN now",
            telecelPatterns,
        )
        assertTrue(mixedWithSuccess is Classification.PinPrompt)

        val mixedWithFailure = ResultClassifier.classify(
            "Request was not successful without PIN",
            telecelPatterns,
        )
        assertTrue(mixedWithFailure is Classification.PinPrompt)

        // Variants like mPIN / ePIN / PIN1 still trigger PinPrompt
        assertTrue(ResultClassifier.classify("Enter mPIN:", telecelPatterns) is Classification.PinPrompt)
        assertTrue(ResultClassifier.classify("Enter PIN1 to confirm", telecelPatterns) is Classification.PinPrompt)

        // Words merely containing "pin" inside them ("shopping", "topping", "keeping") must NOT false-trigger PinPrompt!
        val smsWithToppingAndShopping = ResultClassifier.classify(
            "Thanks for topping up and shopping with us! You have successfully bought 4.02GB.",
            telecelPatterns,
        )
        assertEquals(Classification.Success("successfully bought"), smsWithToppingAndShopping)
    }

    @Test
    fun telecelSuccessAndFailurePatternsClassifyAccurately() {
        val telecelPatterns = CatalogTest.loadRealCatalog().network("telecel")!!.patterns

        val bought = ResultClassifier.classify(
            "Congratulations! You have successfully bought 4.02GB Night King.",
            telecelPatterns,
        )
        assertEquals(Classification.Success("successfully bought"), bought)

        val subscribed = ResultClassifier.classify(
            "You have SUCCESSFULLY SUBSCRIBED to Flexi Voice.",
            telecelPatterns,
        )
        assertEquals(Classification.Success("successfully subscribed"), subscribed)

        val lowAirtime = ResultClassifier.classify(
            "Sorry, you do not have not enough airtime for this bundle.",
            telecelPatterns,
        )
        assertTrue(lowAirtime is Classification.Failure)
        lowAirtime as Classification.Failure
        assertTrue(lowAirtime.isInsufficientBalance)
        assertEquals("not enough airtime", lowAirtime.matchedPattern)

        val genericFail = ResultClassifier.classify(
            "Sorry, your request was not successful. Please try again later.",
            telecelPatterns,
        )
        assertTrue(genericFail is Classification.Failure)
        genericFail as Classification.Failure
        assertFalse(genericFail.isInsufficientBalance)
        assertEquals("request was not successful", genericFail.matchedPattern)
    }

    @Test
    fun mtnEmptySuccessPatternsNeverReturnSuccess() {
        val mtnPatterns = CatalogTest.loadRealCatalog().network("mtn")!!.patterns
        assertTrue(mtnPatterns.success.isEmpty())

        // Even a celebratory sentence must return Unknown while MTN success patterns are empty.
        val result = ResultClassifier.classify(
            "You have successfully bought 470MB Data Bundle.",
            mtnPatterns,
        )
        assertEquals(Classification.Unknown, result)

        val lowMoMo = ResultClassifier.classify(
            "You do not have enough money in your wallet.",
            mtnPatterns,
        )
        assertEquals(
            Classification.Failure(
                isInsufficientBalance = true,
                matchedPattern = "do not have enough money",
            ),
            lowMoMo,
        )
    }

    @Test
    fun interimAndBlankTextsClassifyAsUnknown() {
        val telecelPatterns = CatalogTest.loadRealCatalog().network("telecel")!!.patterns

        // Section 9 rule: "Your request will be processed shortly" is NOT a success!
        assertEquals(
            Classification.Unknown,
            ResultClassifier.classify("Your request will be processed shortly.", telecelPatterns),
        )
        assertEquals(Classification.Unknown, ResultClassifier.classify("   ", telecelPatterns))
    }
}
