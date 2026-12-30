package com.normans.financetracker.notification

import com.normans.financetracker.domain.ReviewReason
import com.normans.financetracker.domain.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for the parser, with invented payloads only (no real names, numbers, or banks). */
class NotificationParserTest {
    private val parser = NotificationParser()

    private fun clear(title: String?, text: String?) =
        parser.parse("any.app", title, text) as ParseOutcome.Clear

    private fun review(title: String?, text: String?) =
        parser.parse("any.app", title, text) as ParseOutcome.NeedsReview

    @Test fun successfulPaymentIsOneExpenseWithNoNamedPayee() {
        val out = clear("Pay", "Payment of RM 12.50 succeeded")
        assertEquals(TxType.EXPENSE, out.type)
        assertEquals(1250L, out.amountMinor)
        assertNull(out.title)
    }

    @Test fun genericDirectionWordsMatchThePrd() {
        listOf("Paid", "Sent", "Spent", "Deducted", "Successful payment").forEach { word ->
            assertEquals(word, TxType.EXPENSE, clear(null, "$word RM 5.00").type)
        }
        listOf("Received", "Refund", "Credited", "Incoming").forEach { word ->
            assertEquals(word, TxType.INCOME, clear(null, "$word RM 5.00").type)
        }
    }

    @Test fun merchantAfterToBecomesTheTitle() {
        assertEquals("Kedai A", clear(null, "Paid RM 12.50 to Kedai A.").title)
        assertEquals("Ali", clear(null, "Received RM 3.00 from Ali on 8 Dec").title)
    }

    @Test fun amountsWithThousandsSeparatorsAndNoSpace() {
        assertEquals(124_050L, clear(null, "Paid RM1,240.50 at Mall").amountMinor)
        assertEquals(1_200L, clear(null, "Paid RM12 at Mall").amountMinor)
    }

    @Test fun noAmountGoesToReview() {
        val out = review("Alert", "You have a new transfer.")
        assertEquals(ReviewReason.NO_AMOUNT, out.reason)
        assertTrue(out.amountsMinor.isEmpty())
    }

    @Test fun twoAmountsGoToReviewWithEveryAmountKept() {
        val out = review(null, "Paid RM 12.50 to Kedai A. Balance RM 88.10")
        assertEquals(ReviewReason.MULTIPLE_AMOUNTS, out.reason)
        assertEquals(listOf(1250L, 8810L), out.amountsMinor)
        assertEquals(TxType.EXPENSE, out.guessedType)
        assertEquals("Kedai A", out.title)
    }

    @Test fun noDirectionGoesToReview() {
        val out = review(null, "RM 12.50 Kedai A")
        assertEquals(ReviewReason.DIRECTION_UNCLEAR, out.reason)
        assertEquals(listOf(1250L), out.amountsMinor)
        assertNull(out.guessedType)
    }

    @Test fun bothDirectionsIsUnclear() {
        assertEquals(ReviewReason.DIRECTION_UNCLEAR, review(null, "Paid RM 5.00, refund pending").reason)
    }

    @Test fun otherCurrenciesAreNotAmounts() {
        assertEquals(ReviewReason.NO_AMOUNT, review(null, "Paid USD 12.50 to Shop").reason)
    }

    @Test fun zeroAndHugeAmountsAreNotAmounts() {
        assertEquals(ReviewReason.NO_AMOUNT, review(null, "Paid RM 0.00 to Shop").reason)
        assertEquals(ReviewReason.NO_AMOUNT, review(null, "Paid RM 99999999999999 to Shop").reason)
    }

    // Wording that names money which has not moved. A direction word alone must not save it.

    private fun assertHeld(text: String) {
        val out = review(null, text)
        assertEquals(text, ReviewReason.DIRECTION_UNCLEAR, out.reason)
        assertNull(text, out.guessedType)
    }

    @Test fun unsuccessfulPaymentGoesToReview() = assertHeld("Your payment of RM50.00 was not successful.")

    @Test fun amountNotYetPaidGoesToReview() = assertHeld("RM50.00 has not been paid. Please try again.")

    @Test fun paymentRequestGoesToReview() = assertHeld("You have received a payment request of RM20.00")

    @Test fun promotionalRefundGoesToReview() = assertHeld("Get RM5 refund when you shop this weekend!")

    @Test fun futureDeductionGoesToReview() = assertHeld("Your bill of RM120.00 will be deducted on 5 Jan.")

    @Test fun failedAndDeclinedPaymentsGoToReview() {
        assertHeld("Payment of RM 8.00 failed. No money was deducted.")
        assertHeld("Your RM 8.00 payment was declined.")
        assertHeld("Payment of RM 8.00 unsuccessful")
    }

    @Test fun completedPaymentsAreStillSaved() {
        assertEquals(TxType.EXPENSE, clear(null, "Paid RM 5.00 to Kedai A. Not you? Call us.").type)
        assertEquals(TxType.EXPENSE, clear(null, "Your payment of RM 5.00 was successful.").type)
        assertEquals(TxType.INCOME, clear(null, "You have received RM 5.00 from Ali.").type)
        assertEquals(TxType.INCOME, clear(null, "RM 1.00 cashback has been credited").type)
    }

    // Maybank-style wording (first provider rules). The "Maybank2u" titles are fixtures, not logic.

    @Test fun transferToOwnAccountKeepsTheEndingButNotAsAnAmount() {
        val out = clear(
            "Maybank2u: Transfer",
            "You’ve transferred RM 12.50 to your own account ending 0000. Did not perform this…",
        )
        assertEquals(TxType.EXPENSE, out.type)
        assertEquals(1250L, out.amountMinor)
        assertEquals("Own account ending 0000", out.title)
    }

    @Test fun transferWithReferenceTakesTheNameAndIgnoresTheRef() {
        val out = clear("Maybank2u: Scan & Pay", "You’ve transferred RM 25.00 to AHMAD BIN ALI. REF: 123456789Q.")
        assertEquals(TxType.EXPENSE, out.type)
        assertEquals(2500L, out.amountMinor)
        assertEquals("AHMAD BIN ALI", out.title)
    }

    @Test fun straightApostropheAndNoReferenceAlsoWork() {
        val out = clear(null, "You've transferred RM 8.00 to SITI AMINAH")
        assertEquals("SITI AMINAH", out.title)
        assertEquals(800L, out.amountMinor)
    }

    @Test fun nameWithAnAbbreviationDotIsNotCut() {
        assertEquals("MOHD. ALI", clear(null, "You’ve transferred RM 8.00 to MOHD. ALI. REF: 1.").title)
    }

    // The registry is open: a rule for another provider needs no parser change.

    @Test fun aSecondProviderIsJustAnotherRule() {
        val other = ProviderRule(
            name = "wallet top-up",
            pattern = Regex("""(?i)top-?up of RM [\d.]+ to wallet (\w+)"""),
            type = TxType.EXPENSE,
            titleTemplate = "Wallet {1}",
        )
        val custom = NotificationParser(ProviderRegistry.rules + other)
        val out = custom.parse("any.app", null, "Top-up of RM 30.00 to wallet GREEN") as ParseOutcome.Clear
        assertEquals(TxType.EXPENSE, out.type)
        assertEquals(3000L, out.amountMinor)
        assertEquals("Wallet GREEN", out.title)
        // Without the extra rule the same text has no direction words.
        assertEquals(ReviewReason.DIRECTION_UNCLEAR, review(null, "Top-up of RM 30.00 to wallet GREEN").reason)
    }

    @Test fun aRuleWithPackagesOnlyAppliesToThem() {
        val scoped = ProviderRule("scoped", Regex("""(?i)moved RM [\d.]+"""), TxType.INCOME, packages = setOf("pkg.one"))
        val custom = NotificationParser(listOf(scoped))
        assertTrue(custom.parse("pkg.one", null, "Moved RM 4.00") is ParseOutcome.Clear)
        assertTrue(custom.parse("pkg.two", null, "Moved RM 4.00") is ParseOutcome.NeedsReview)
    }

    // Money coming in, under a title that says "Sent".

    @Test fun moneyReceivedIsIncomeEvenUnderAMoneySentTitle() {
        val out = clear("Maybank2u: Money Sent", "You've just received RM 1,234.00 from SITI A. REF: XX000000000M")
        assertEquals(TxType.INCOME, out.type)
        assertEquals(123_400L, out.amountMinor)
        assertEquals("SITI A", out.title)
    }

    @Test fun someoneSendingMoneyToThePersonIsNotAnExpense() {
        assertHeld("Ali sent you RM20.00")
        assertHeld("RM20.00 has been sent to your wallet")
    }

    @Test fun approvalPromptWithAnAmountIsNotSpending() =
        assertHeld("RM250.00 sent for checking: tap to approve this transfer.")

    // Security codes are confidential: whatever else the message says, nothing is taken from it.

    @Test fun messagesWithASecurityCodeAreIgnored() {
        assertIgnored(null, "TAC 000000 sent for RM500.00 transfer.")
        assertIgnored("Your OTP", "000000. RM250.00 at Kedai A.")
        assertIgnored(null, "Your one-time password is 000000")
        assertIgnored(null, "000000 is your verification code")
        assertIgnored(null, "Transaction Authorisation Code: 000000")
        assertIgnored("Maybank2u", "You've transferred RM 8.00 to SITI AMINAH. Never share your TAC.")
        assertIgnored(null, "You've just received RM 5.00 from ALI. otp: 000000")
    }

    @Test fun wordsThatOnlyContainThoseLettersAreNotCodes() {
        assertEquals(TxType.EXPENSE, clear(null, "Paid RM 5.00 to Tactical Shop").type)
    }

    // Messages with no amount that record nothing.

    private fun assertIgnored(title: String?, text: String) =
        assertEquals(text, ParseOutcome.Ignore, parser.parse("any.app", title, text))

    @Test fun approvalPromptWithoutAnAmountIsIgnored() =
        assertIgnored("Maybank", "You have a Maybank2u transaction to be approved")

    @Test fun promotionWithoutAnAmountIsIgnored() = assertIgnored(
        "Bigger saving with indoor fun!",
        "Enjoy exclusive deals with our Cards/Wallet on exciting experiences all year round. T&Cs apply.",
    )

    @Test fun paymentWithoutAnAmountIsStillReviewedDespitePromoWording() {
        assertEquals(ReviewReason.NO_AMOUNT, review(null, "Payment successful. T&Cs apply.").reason)
    }
}
