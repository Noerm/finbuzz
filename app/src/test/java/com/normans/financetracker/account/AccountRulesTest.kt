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

    // Requirement 67.2: 8 or more digits in a run are a full number.

    @Test fun sevenDigitsAreAllowedAndEightAreNot() {
        assertEquals(false, AccountRules.hasFullNumber("1234567"))
        assertEquals(true, AccountRules.hasFullNumber("12345678"))
        assertEquals(false, AccountRules.hasFullNumber("Card 1234567"))
        assertEquals(true, AccountRules.hasFullNumber("Card 12345678"))
        assertEquals(false, AccountRules.hasFullNumber("Savings 1234"))
        assertEquals(false, AccountRules.hasFullNumber(""))
    }

    @Test fun singleSeparatorsDoNotBreakARunAtTheSevenAndEightBoundary() {
        for (sep in listOf(" ", "\u00A0", "-", ".")) {
            assertEquals("7 digits, sep '$sep'", false, AccountRules.hasFullNumber("123" + sep + "4567"))
            assertEquals("8 digits, sep '$sep'", true, AccountRules.hasFullNumber("1234" + sep + "5678"))
            assertEquals("16 digits, sep '$sep'", true, AccountRules.hasFullNumber("1234${sep}5678${sep}9012${sep}3456"))
        }
        // Mixed single separators.
        assertEquals(true, AccountRules.hasFullNumber("1234-5678 9012"))
    }

    @Test fun twoSeparatorsInARowOrAnyOtherCharacterBreakTheRun() {
        assertEquals(false, AccountRules.hasFullNumber("1234  5678"))
        assertEquals(false, AccountRules.hasFullNumber("1234 - 5678"))
        assertEquals(false, AccountRules.hasFullNumber("1234/5678"))
        assertEquals(false, AccountRules.hasFullNumber("1234a5678"))
        assertEquals(false, AccountRules.hasFullNumber("-1234567"))
        assertEquals(false, AccountRules.hasFullNumber("1234567 "))
        // A broken run starts again: 4 + 4 digits split by two spaces, then 8 together.
        assertEquals(true, AccountRules.hasFullNumber("1234  5678 order 12345678"))
    }

    @Test fun nameProviderAndKeywordWithAFullNumberAreRefused() {
        assertEquals(listOf(AccountFieldError.NAME_HAS_FULL_NUMBER), errors(form(name = "Daily 12345678")))
        assertEquals(emptyList<AccountFieldError>(), errors(form(name = "Daily 1234567")))
        assertEquals(listOf(AccountFieldError.PROVIDER_HAS_FULL_NUMBER), errors(form(provider = "Bank 1234 5678")))
        assertEquals(emptyList<AccountFieldError>(), errors(form(provider = "Bank 123 4567")))
        val withKeyword = { value: String ->
            form().copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, value)))
        }
        assertEquals(listOf(AccountFieldError.KEYWORD_HAS_FULL_NUMBER), errors(withKeyword("acct 1234-5678")))
        assertEquals(emptyList<AccountFieldError>(), errors(withKeyword("acct 1234-567")))
        // On an edit too.
        assertEquals(
            listOf(AccountFieldError.NAME_HAS_FULL_NUMBER),
            errors(form(name = "Daily 12345678"), opening = null, requireOpening = false),
        )
    }

    @Test fun appAliasesArePackageNamesAndAreNotChecked() {
        val f = form().copy(aliases = listOf(AccountAlias(MatcherKind.APP, "com.example.app12345678")))
        assertEquals(emptyList<AccountFieldError>(), errors(f))
        assertEquals(false, AccountRules.hasFullNumberKeyword(f.aliases))
    }

    @Test fun blankNameStaysABlankErrorNotAFullNumberError() {
        assertEquals(listOf(AccountFieldError.NAME_BLANK), errors(form(name = "  ")))
    }

    // Requirement 66.6: which types an edit may choose.

    @Test fun withTransactionsOnlyTheSameFamilyIsAllowed() {
        assertEquals(
            listOf(AccountType.SAVINGS, AccountType.CURRENT, AccountType.CASH, AccountType.E_WALLET),
            AccountRules.allowedTypes(AccountType.CASH, hasTransactions = true, anchorMinor = 0),
        )
        assertEquals(
            listOf(AccountType.CREDIT_CARD, AccountType.BNPL),
            AccountRules.allowedTypes(AccountType.BNPL, hasTransactions = true, anchorMinor = 5_000),
        )
        assertEquals(listOf(AccountType.LOAN), AccountRules.allowedTypes(AccountType.LOAN, hasTransactions = true, anchorMinor = 0))
    }

    @Test fun withNoTransactionsAndANonZeroAnchorOnlyTheSameSideIsAllowed() {
        val assets = listOf(AccountType.SAVINGS, AccountType.CURRENT, AccountType.CASH, AccountType.E_WALLET)
        val debts = listOf(AccountType.CREDIT_CARD, AccountType.BNPL, AccountType.LOAN)
        for (anchor in listOf(1L, -1L, 100_000L)) {
            assertEquals(assets, AccountRules.allowedTypes(AccountType.SAVINGS, hasTransactions = false, anchorMinor = anchor))
            assertEquals(debts, AccountRules.allowedTypes(AccountType.CREDIT_CARD, hasTransactions = false, anchorMinor = anchor))
            assertEquals(debts, AccountRules.allowedTypes(AccountType.LOAN, hasTransactions = false, anchorMinor = anchor))
        }
    }

    @Test fun withNoTransactionsAndAZeroAnchorAnyTypeIsAllowed() {
        for (current in AccountType.entries) {
            assertEquals(
                AccountType.entries.toList(),
                AccountRules.allowedTypes(current, hasTransactions = false, anchorMinor = 0),
            )
        }
    }

    @Test fun typeChangeErrorsAreTheFamilyLockWithTransactionsAndTheSideLockWithout() {
        fun error(from: AccountType, to: AccountType, tx: Boolean, anchor: Long) =
            AccountRules.typeChangeError(from, to, tx, anchor)
        assertEquals(AccountFieldError.TYPE_FAMILY_LOCKED, error(AccountType.SAVINGS, AccountType.CREDIT_CARD, true, 0))
        assertEquals(AccountFieldError.TYPE_FAMILY_LOCKED, error(AccountType.CREDIT_CARD, AccountType.LOAN, true, 0))
        assertNull(error(AccountType.SAVINGS, AccountType.CASH, true, 100))
        assertEquals(AccountFieldError.TYPE_SIDE_LOCKED, error(AccountType.SAVINGS, AccountType.LOAN, false, 100))
        assertEquals(AccountFieldError.TYPE_SIDE_LOCKED, error(AccountType.BNPL, AccountType.CASH, false, -100))
        assertNull(error(AccountType.CREDIT_CARD, AccountType.LOAN, false, 100))
        assertNull(error(AccountType.LOAN, AccountType.BNPL, false, 100))
        assertNull(error(AccountType.SAVINGS, AccountType.E_WALLET, false, 100))
        assertNull(error(AccountType.SAVINGS, AccountType.LOAN, false, 0))
        assertNull(error(AccountType.LOAN, AccountType.CURRENT, false, 0))
    }

    @Test fun providerSuggestionsFilterPrefixFirstAndMergeUsedNames() {
        assertEquals(true, BankProviders.suggest("").containsAll(listOf("Maybank", "CIMB", "Cash")))
        val hits = BankProviders.suggest("bank", used = listOf("Bank of Nowhere", "maybank"))
        assertEquals("Bank of Nowhere", hits.first())
        assertEquals(1, hits.count { it.equals("Maybank", ignoreCase = true) })
        assertEquals(emptyList<String>(), BankProviders.suggest("zzzz"))
    }
}
