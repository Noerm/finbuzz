package com.normans.financetracker.statement

import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.StatementHeaders.Field
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Shared column names (task 6.2) and money in/out rules (task 6.4, Requirement 61). */
class TableRulesTest {
    private val myr = CurrencyCatalog.get("MYR")
    private val today = LocalDate.of(2026, 12, 11)

    private fun parse(table: StatementTable, amounts: AmountColumns, anchor: LocalDate? = null) =
        TableParser.parse(table, ColumnMapping(0, 1, amounts, DateOrder.DMY), "t.pdf", myr, '.', today, StatementKind.PDF, anchor)

    // --- Column names ---

    @Test fun malayHeadingsAreRecognised() {
        val header = listOf("Tarikh", "Keterangan", "Pengeluaran", "Kredit", "Baki")
        assertEquals(listOf(Field.DATE, Field.DESCRIPTION, Field.DEBIT, Field.CREDIT, Field.BALANCE), header.map { StatementHeaders.fieldOf(it)?.first })
        assertTrue(StatementHeaders.isPdfHeading(header))
        val d = StatementHeaders.detect(StatementTable(header, listOf(listOf("13/11/2026", "A", "1.00", "", "9.00"))), DateOrder.DMY)
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(d.date, d.description, d.debit, d.credit, d.balance))
    }

    @Test fun bilingualHeadingsMatchOnEitherHalf() {
        assertEquals(Field.DATE, StatementHeaders.fieldOf("Posting Date / Tarikh Pos")?.first)
        assertEquals(Field.DESCRIPTION, StatementHeaders.fieldOf("Transaction Description / Huraian Transaksi")?.first)
        assertEquals(Field.AMOUNT, StatementHeaders.fieldOf("Amount(RM) / Amaun(RM)")?.first)
        assertEquals(Field.BALANCE, StatementHeaders.fieldOf("BAKI PENYATA / STATEMENT BALANCE")?.first)
    }

    @Test fun transactionDateWinsOverPostingDate() {
        val header = listOf("Posting Date / Tarikh Pos", "Transaction Date / Tarikh Transaksi", "Description", "Amount")
        val d = StatementHeaders.detect(StatementTable(header, listOf(listOf("01/11", "31/10", "A", "1.00"))), DateOrder.DMY)
        assertEquals(1, d.date)
    }

    @Test fun jumlahAloneIsNotAnAmount() {
        assertNull(StatementHeaders.fieldOf("Jumlah"))
        assertEquals(Field.AMOUNT, StatementHeaders.fieldOf("Jumlah Urusniaga")?.first)
        assertFalse(StatementHeaders.isPdfHeading(listOf("Tarikh", "Jumlah")))
    }

    @Test fun signatureIgnoresCaseSpacingAndPunctuation() {
        assertEquals(
            StatementHeaders.signature(listOf("Date", "Description /  Butiran", "Amount(RM)")),
            StatementHeaders.signature(listOf("DATE", "description / butiran", "Amount (RM)")),
        )
    }

    // --- Direction rules ---

    private fun table(vararg amounts: String, balances: List<String>? = null) = StatementTable(
        header = listOfNotNull("Date", "Description", "Amount", balances?.let { "Balance" }),
        rows = amounts.mapIndexed { i, a -> listOfNotNull("%02d/11/2026".format(i + 1), "Row $i", a, balances?.get(i)) },
    )

    @Test fun minusOnlyMeansUnmarkedAmountsAreIncome() {
        val t = table("-4.50", "100.00")
        val rule = StatementHeaders.direction(t, 2, null, cardStatement = false)
        assertEquals(AmountColumns.Signed(2), rule)
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME), parse(t, rule!!).rows.map { it.type })
    }

    @Test fun crOnlyMeansUnmarkedAmountsAreCharges() {
        val t = table("12.00", "500.00CR", "3.00")
        val rule = StatementHeaders.direction(t, 2, null, cardStatement = false)
        assertEquals(AmountColumns.ChargesUnlessCredit(2), rule)
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME, TxType.EXPENSE), parse(t, rule!!).rows.map { it.type })
    }

    @Test fun bothKindsMakeUnmarkedAmountsUnreadable() {
        val t = table("12.00 DR", "5.00 CR", "3.00")
        val rule = StatementHeaders.direction(t, 2, null, cardStatement = false)
        assertEquals(AmountColumns.Signed(2, strict = true), rule)
        val s = parse(t, rule!!)
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME), s.rows.map { it.type })
        assertEquals(1, s.unreadable)
    }

    @Test fun balanceDecidesUnmarkedAmounts() {
        val t = table("100.00", "40.00", "15.00", balances = listOf("1,100.00", "1,060.00", "1,075.00")).copy(openingBalance = "1,000.00")
        val rule = StatementHeaders.direction(t, 2, 3, cardStatement = false)
        assertEquals(AmountColumns.Balance(2, 3), rule)
        assertEquals(listOf(TxType.INCOME, TxType.EXPENSE, TxType.INCOME), parse(t, rule!!).rows.map { it.type })
    }

    @Test fun balanceWorksOnNewestFirstStatements() {
        // Newest first: row 0 is the latest. Opening balance before the oldest row is 1,000.00.
        val t = StatementTable(
            listOf("Date", "Description", "Amount", "Balance"),
            listOf(
                listOf("03/11/2026", "Shop", "15.00", "1,045.00"),
                listOf("02/11/2026", "Rent", "40.00", "1,060.00"),
                listOf("01/11/2026", "Salary", "100.00", "1,100.00"),
            ),
            openingBalance = "1,000.00",
        )
        assertEquals(listOf(TxType.EXPENSE, TxType.EXPENSE, TxType.INCOME), parse(t, AmountColumns.Balance(2, 3)).rows.map { it.type })
    }

    @Test fun aBalanceChangeThatDoesNotMatchIsUnreadable() {
        val t = table("100.00", "40.00", balances = listOf("1,100.00", "1,070.00")).copy(openingBalance = "1,000.00")
        val s = parse(t, AmountColumns.Balance(2, 3))
        assertEquals(listOf(TxType.INCOME), s.rows.map { it.type })
        assertEquals(1, s.unreadable)
    }

    @Test fun firstRowWithoutAnOpeningBalanceIsUnreadable() {
        val t = table("100.00", "40.00", balances = listOf("1,100.00", "1,060.00"))
        val s = parse(t, AmountColumns.Balance(2, 3))
        assertEquals(listOf(TxType.EXPENSE), s.rows.map { it.type })
        assertEquals(1, s.unreadable)
    }

    @Test fun noMarkersAndNoBalanceMeansAsk() {
        assertNull(StatementHeaders.direction(table("12.00", "3.00"), 2, null, cardStatement = false))
    }

    @Test fun cardStatementsTreatUnmarkedAmountsAsCharges() {
        assertEquals(AmountColumns.ChargesUnlessCredit(2), StatementHeaders.direction(table("12.00", "3.00"), 2, null, cardStatement = true))
        assertTrue(StatementKinds.isCardStatement("STATEMENT OF CREDIT CARD ACCOUNT"))
        assertTrue(StatementKinds.isCardStatement("Minimum Payment ... Payment Due Date"))
        assertFalse(StatementKinds.isCardStatement("Savings account statement. Statement date 31/10/26"))
    }

    @Test fun splitColumnsStillWork() {
        val t = StatementTable(listOf("Date", "Description", "Debit", "Credit"), listOf(listOf("01/11/2026", "A", "4.00", ""), listOf("02/11/2026", "B", "", "9.00")))
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME), parse(t, AmountColumns.Split(2, 3)).rows.map { it.type })
    }

    @Test fun yearAnchorResolvesDatesWithoutAYear() {
        val t = StatementTable(listOf("Date", "Description", "Amount"), listOf(listOf("28/12", "A", "-1.00"), listOf("02/01", "B", "-2.00")))
        val s = parse(t, AmountColumns.Signed(2), anchor = LocalDate.of(2027, 1, 8))
        assertEquals(listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 2)), s.rows.map { it.date })
    }
}
