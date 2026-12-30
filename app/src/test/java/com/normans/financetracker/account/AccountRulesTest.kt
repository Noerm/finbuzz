package com.normans.financetracker.account

import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Add and edit rules (Requirements 66 to 69). Plain JVM, invented data. */
class AccountRulesTest {
    private fun form(
        type: AccountType = AccountType.SAVINGS,
        name: String = "Daily",
        provider: String = "Maybank",
        last4: String? = null,
        limit: Long? = null,
        principal: Long? = null,
        statement: LocalDate? = null,
        dueDay: Int? = null,
    ) = AccountForm(name, type, provider, last4, limit, principal, statement, dueDay)

    private fun errors(f: AccountForm, opening: OpeningBalance? = OpeningBalance(0), requireOpening: Boolean = true) =
        AccountRules.validate(AccountRules.clean(f), opening, requireOpening)

    @Test fun validAssetAccountHasNoErrorsAndZeroOrNegativeBalanceIsAllowed() {
        assertEquals(emptyList<AccountFieldError>(), errors(form(), OpeningBalance(0)))
        assertEquals(emptyList<AccountFieldError>(), errors(form(), OpeningBalance(-5_000)))
    }

    @Test fun nameAndProviderAreRequiredAfterTrimming() {
        assertEquals(
            listOf(AccountFieldError.NAME_BLANK, AccountFieldError.PROVIDER_BLANK),
            errors(form(name = "  ", provider = "")),
        )
    }

    @Test fun last4MustBeExactlyFourAsciiDigits() {
        for (bad in listOf("123", "12345", "12a4", "١٢٣٤", "12 4")) {
            assertEquals(listOf(AccountFieldError.LAST4_NOT_FOUR_DIGITS), errors(form(last4 = bad)))
        }
        assertEquals(emptyList<AccountFieldError>(), errors(form(last4 = "0042")))
        assertEquals(emptyList<AccountFieldError>(), errors(form(last4 = "  ")))
        assertNull(AccountRules.clean(form(last4 = "  ")).last4)
    }

    @Test fun maskedNumberShowsFourDigitsOnly() {
        assertEquals("**** 1234", AccountRules.maskedNumber("1234"))
        assertNull(AccountRules.maskedNumber(null))
    }

    @Test fun openingBalanceIsRequiredOnAddOnly() {
        assertEquals(listOf(AccountFieldError.BALANCE_MISSING), errors(form(), opening = null))
        assertEquals(emptyList<AccountFieldError>(), errors(form(), opening = null, requireOpening = false))
    }

    @Test fun revolvingNeedsALimitAboveZero() {
        val card = form(type = AccountType.CREDIT_CARD)
        assertEquals(listOf(AccountFieldError.CREDIT_LIMIT_INVALID), errors(card))
        assertEquals(listOf(AccountFieldError.CREDIT_LIMIT_INVALID), errors(card.copy(creditLimitMinor = 0)))
        assertEquals(emptyList<AccountFieldError>(), errors(card.copy(creditLimitMinor = 500_000)))
        assertEquals(emptyList<AccountFieldError>(), errors(card.copy(type = AccountType.BNPL, creditLimitMinor = 1)))
    }

    @Test fun availableCreditIsAcceptedForRevolvingOnly() {
        val card = form(type = AccountType.CREDIT_CARD, limit = 500_000)
        assertEquals(emptyList<AccountFieldError>(), errors(card, OpeningBalance(320_000, isAvailableCredit = true)))
        assertEquals(
            listOf(AccountFieldError.AVAILABLE_CREDIT_NOT_FOR_TYPE),
            errors(form(type = AccountType.LOAN), OpeningBalance(1, isAvailableCredit = true)),
        )
        assertEquals(
            listOf(AccountFieldError.AVAILABLE_CREDIT_NOT_FOR_TYPE),
            errors(form(), OpeningBalance(1, isAvailableCredit = true)),
        )
    }

    @Test fun anchorFromAvailableCreditIsLimitMinusAvailable() {
        val card = form(type = AccountType.CREDIT_CARD, limit = 500_000)
        assertEquals(180_000, AccountRules.anchorMinor(card, OpeningBalance(320_000, isAvailableCredit = true)))
        assertEquals(120_000, AccountRules.anchorMinor(card, OpeningBalance(120_000)))
        // Over the limit: available credit is negative, outstanding is above the limit.
        assertEquals(510_000, AccountRules.anchorMinor(card, OpeningBalance(-10_000, isAvailableCredit = true)))
    }

    @Test fun loanPrincipalIsOptionalButAboveZeroWhenSet() {
        val loan = form(type = AccountType.LOAN)
        assertEquals(emptyList<AccountFieldError>(), errors(loan))
        assertEquals(listOf(AccountFieldError.PRINCIPAL_NOT_POSITIVE), errors(loan.copy(principalMinor = 0)))
        assertEquals(emptyList<AccountFieldError>(), errors(loan.copy(principalMinor = 9_000_000)))
    }

    @Test fun dueDayIsOneToThirtyOne() {
        val card = form(type = AccountType.CREDIT_CARD, limit = 100)
        assertEquals(listOf(AccountFieldError.DUE_DAY_OUT_OF_RANGE), errors(card.copy(dueDay = 0)))
        assertEquals(listOf(AccountFieldError.DUE_DAY_OUT_OF_RANGE), errors(card.copy(dueDay = 32)))
        assertEquals(emptyList<AccountFieldError>(), errors(card.copy(dueDay = 31)))
        assertEquals(emptyList<AccountFieldError>(), errors(card.copy(dueDay = 1)))
    }

    @Test fun fieldsThatDoNotApplyToTheTypeAreCleared() {
        val asset = AccountRules.clean(
            form(limit = 1, principal = 2, statement = LocalDate.of(2026, 12, 1), dueDay = 40),
        )
        assertNull(asset.creditLimitMinor)
        assertNull(asset.principalMinor)
        assertNull(asset.statementDate)
        assertNull(asset.dueDay)
        val loan = AccountRules.clean(form(type = AccountType.LOAN, limit = 1, principal = 2, dueDay = 5))
        assertNull(loan.creditLimitMinor)
        assertEquals(2L, loan.principalMinor)
        assertEquals(5, loan.dueDay)
        val card = AccountRules.clean(form(type = AccountType.CREDIT_CARD, limit = 1, principal = 2))
        assertNull(card.principalMinor)
        assertEquals(1L, card.creditLimitMinor)
    }

    @Test fun aliasesAreTrimmedAndRepeatsAndBlanksDropped() {
        val cleaned = AccountRules.cleanAliases(
            listOf(
                AccountAlias(MatcherKind.KEYWORD, "  Daily   Spend "),
                AccountAlias(MatcherKind.KEYWORD, "daily spend"),
                AccountAlias(MatcherKind.KEYWORD, "   "),
                AccountAlias(MatcherKind.APP, "com.example.bank"),
                AccountAlias(MatcherKind.APP, "com.example.bank"),
                AccountAlias(MatcherKind.APP, "com.example.Bank"),
            ),
        )
        assertEquals(
            listOf(
                AccountAlias(MatcherKind.KEYWORD, "Daily Spend"),
                AccountAlias(MatcherKind.APP, "com.example.bank"),
                AccountAlias(MatcherKind.APP, "com.example.Bank"),
            ),
            cleaned,
        )
    }

    @Test fun providerSuggestionsFilterPrefixFirstAndMergeUsedNames() {
        assertEquals(true, BankProviders.suggest("").containsAll(listOf("Maybank", "CIMB", "Cash")))
        val hits = BankProviders.suggest("bank", used = listOf("Bank of Nowhere", "maybank"))
        assertEquals("Bank of Nowhere", hits.first())
        assertEquals(1, hits.count { it.equals("Maybank", ignoreCase = true) })
        assertEquals(emptyList<String>(), BankProviders.suggest("zzzz"))
    }
}
