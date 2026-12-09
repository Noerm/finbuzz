package com.normans.financetracker.statement

import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.csv.AmountColumns
import com.normans.financetracker.statement.csv.ColumnMapping
import com.normans.financetracker.statement.csv.CsvHeaders
import com.normans.financetracker.statement.csv.CsvReader
import com.normans.financetracker.statement.csv.CsvStatementParser
import com.normans.financetracker.statement.csv.CsvTable
import com.normans.financetracker.statement.csv.StatementFailure
import com.normans.financetracker.statement.csv.TextDecoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

class CsvParsingTest {
    private val myr = CurrencyCatalog.get("MYR")
    private val today = LocalDate.of(2026, 12, 9)

    private fun table(text: String): CsvTable = CsvStatementParser.readTable(text.toByteArray()).getOrThrow()

    private fun parse(text: String, currency: String = "MYR"): ParsedStatement {
        val t = table(text)
        // When every day is 12 or less the order is ambiguous; confirm DD/MM as the person would.
        val detected = CsvHeaders.detect(t, DateOrder.DMY)
        val mapping = detected.copy(dateOrder = detected.dateOrder ?: DateOrder.DMY).toMapping() ?: error("mapping not clear")
        return CsvStatementParser.parse(t, mapping, "test.csv", CurrencyCatalog.get(currency), '.', today)
    }

    // --- Reader ---

    @Test fun quotedFieldsKeepCommasNewlinesAndDoubledQuotes() {
        val rows = CsvReader.parse("a,\"b, c\",\"line1\nline2\",\"say \"\"hi\"\"\"\r\nx,y,z,w\n", ',')
        assertEquals(listOf("a", "b, c", "line1\nline2", "say \"hi\""), rows[0])
        assertEquals(listOf("x", "y", "z", "w"), rows[1])
    }

    @Test fun bomIsStrippedAndWindows1252IsTheFallback() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Date,Amount".toByteArray()
        assertEquals("Date,Amount", TextDecoding.decode(bom))
        val latin = byteArrayOf('C'.code.toByte(), 0xE9.toByte()) // "Cé" in Windows-1252, invalid UTF-8
        assertEquals("Cé", TextDecoding.decode(latin))
    }

    @Test fun delimiterIsDetectedFromConsistentColumns() {
        assertEquals(';', CsvReader.detectDelimiter("Datum;Text;Betrag\n03.11.2026;Kaffee;-12,50\n04.11.2026;Lohn;3000,00"))
        assertEquals('\t', CsvReader.detectDelimiter("Date\tDescription\tAmount\n2026-11-03\tCoffee\t-1.50"))
        assertEquals(',', CsvReader.detectDelimiter("Date,Description,Amount\n2026-11-03,Coffee,-1.50"))
    }

    @Test fun headerIsFoundBelowAPreamble() {
        val t = table("Account statement\nAccount: 1234\n\nDate,Description,Debit,Credit\n03/11/2026,GRAB FOOD,12.50,\n")
        assertEquals(listOf("Date", "Description", "Debit", "Credit"), t.header)
        assertEquals(1, t.rows.size)
    }

    @Test fun fileWithoutHeaderOrRowsHasNoTransactions() {
        val noHeader = CsvStatementParser.readTable("03/11/2026,Coffee,-1.50\n".toByteArray())
        assertTrue((noHeader.exceptionOrNull() as StatementFailure).error is StatementError.NoTransactions)
        val noRows = CsvStatementParser.readTable("Date,Description,Amount\n".toByteArray())
        assertTrue((noRows.exceptionOrNull() as StatementFailure).error is StatementError.NoTransactions)
    }

    // --- Columns and types ---

    @Test fun debitAndCreditColumnsGiveExpenseAndIncome() {
        val s = parse(
            """
            Date,Description,Withdrawal,Deposit,Balance
            13/11/2026,GRAB FOOD,12.50,,987.50
            15/11/2026,SALARY NOV,,"3,000.00","3,987.50"
            """.trimIndent(),
        )
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME), s.rows.map { it.type })
        assertEquals(listOf(1_250L, 300_000L), s.rows.map { it.amountMinor })
        assertEquals(LocalDate.of(2026, 11, 13), s.rows[0].date)
    }

    @Test fun signedColumnGivesExpenseForNegativeAndIncomeForPositive() {
        val s = parse("Date,Narration,Amount\n2026-11-03,Coffee,-4.50\n2026-11-04,Refund,+10.00\n2026-11-05,Fee,(1.20)\n2026-11-06,Card,7.00 DR\n")
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME, TxType.EXPENSE, TxType.EXPENSE), s.rows.map { it.type })
        assertEquals(listOf(450L, 1_000L, 120L, 700L), s.rows.map { it.amountMinor })
    }

    @Test fun bothDebitAndCreditOnOneRowIsUnreadable() {
        val s = parse("Date,Description,Debit,Credit\n13/11/2026,ODD,1.00,2.00\n14/11/2026,OK,1.00,\n")
        assertEquals(1, s.rows.size)
        assertEquals(1, s.unreadable)
    }

    @Test fun unparseableDateIsCountedUnreadableAndLeftOut() {
        val s = parse("Date,Description,Amount\n13/11/2026,Coffee,-4.50\nTotal,,-4.50\n32/11/2026,Bad,-1.00\n")
        assertEquals(1, s.rows.size)
        assertEquals(2, s.unreadable)
    }

    @Test fun zeroAmountRowsAreDroppedWithoutBeingCounted() {
        val s = parse("Date,Description,Debit,Credit\n01/11/2026,BALANCE B/F,,\n02/11/2026,ZERO,0.00,\n03/11/2026,Coffee,4.50,\n")
        assertEquals(listOf("Coffee"), s.rows.map { it.description })
        assertEquals(0, s.unreadable)
    }

    @Test fun twoCurrenciesInOneFileAreRecordedWithoutConversion() {
        val s = parse("Date,Description,Amount,Currency\n03/11/2026,Coffee,-4.50,MYR\n04/11/2026,Hotel,-100.00,USD\n")
        assertEquals(setOf("MYR", "USD"), s.currenciesSeen)
        assertEquals(10_000L, s.rows[1].amountMinor) // 100.00 stays 100.00 in the active currency
    }

    @Test fun currencyMarkersInsideAmountCellsAreSeen() {
        val s = parse("Date,Description,Amount\n03/11/2026,Coffee,-RM4.50\n04/11/2026,Hotel,USD -10.00\n")
        assertEquals(setOf("RM", "USD"), s.currenciesSeen)
        assertEquals(listOf(450L, 1_000L), s.rows.map { it.amountMinor })
    }

    @Test fun decimalPlacesFollowTheActiveCurrency() {
        val s = parse("Date,Description,Amount\n03/11/2026,Ramen,-1240\n04/11/2026,Odd,-12.50\n05/11/2026,Even,-1240.00\n", currency = "JPY")
        assertEquals(listOf(1_240L, 1_240L), s.rows.map { it.amountMinor })
        assertEquals(1, s.unreadable)
    }

    @Test fun moreThanTwelveDigitsIsUnreadable() {
        val s = parse("Date,Description,Amount\n03/11/2026,Huge,-10000000000.00\n")
        assertEquals(0, s.rows.size)
        assertEquals(1, s.unreadable)
    }

    @Test fun decimalCommaColumnsParseExactly() {
        val t = table("Datum;Beschreibung;Betrag\n03.11.2026;Kaffee;-12,50\n04.11.2026;Lohn;3.000,00\n")
        val mapping = ColumnMapping(0, 1, AmountColumns.Signed(2), DateOrder.DMY)
        val s = CsvStatementParser.parse(t, mapping, "de.csv", CurrencyCatalog.get("EUR"), ',', today)
        assertEquals(listOf(1_250L, 300_000L), s.rows.map { it.amountMinor })
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME), s.rows.map { it.type })
    }

    @Test fun emptyDescriptionGetsAPlaceholderTitle() {
        val s = parse("Date,Description,Amount\n03/11/2026,,-4.50\n")
        assertEquals(CsvStatementParser.NO_DESCRIPTION, s.rows.single().description)
    }

    // --- Detection ---

    @Test fun recognisedHeadersGiveAClearMapping() {
        val t = table("Transaction Date,Value Date,Description,Reference,Debit,Credit,Balance\n03/11/2026,03/11/2026,A,R1,1.00,,9\n15/11/2026,15/11/2026,B,R2,,2.00,11\n")
        val m = CsvHeaders.detect(t, DateOrder.DMY).toMapping()!!
        assertEquals(0, m.date)
        assertEquals(2, m.description)
        assertEquals(AmountColumns.Split(4, 5), m.amounts)
    }

    @Test fun unknownHeadersAreNotMapped() {
        val t = table("Txn Dt,Particulars,Out,In\n03/11,GRAB*FOOD,12.50,\n05/11,SALARY NOV,,3000\n")
        val d = CsvHeaders.detect(t, DateOrder.DMY)
        assertNull(d.toMapping())
        assertEquals(1, d.description)
        assertNull(d.date)
    }

    @Test fun ambiguousDayMonthOrderNeedsConfirmationAndSuggestsTheLocaleOrder() {
        val t = table("Date,Description,Amount\n03/11/2026,A,-1.00\n05/11/2026,B,-2.00\n")
        val d = CsvHeaders.detect(t, DateOrder.DMY)
        assertNull(d.dateOrder)
        assertEquals(DateOrder.DMY, d.suggestedOrder)
        assertEquals(DateOrder.MDY, CsvHeaders.detect(t, DateOrder.MDY).suggestedOrder)
        assertNull(d.toMapping())
    }

    @Test fun dayAboveTwelveSettlesTheOrder() {
        val t = table("Date,Description,Amount\n03/11/2026,A,-1.00\n25/11/2026,B,-2.00\n")
        assertEquals(DateOrder.DMY, CsvHeaders.detect(t, DateOrder.MDY).dateOrder)
    }

    @Test fun localeOrderComesFromTheShortDatePattern() {
        assertEquals(DateOrder.MDY, DateOrder.forLocale(Locale.US))
        assertEquals(DateOrder.DMY, DateOrder.forLocale(Locale.UK))
        assertEquals(DateOrder.YMD, DateOrder.forLocale(Locale.JAPAN))
    }

    // --- Dates and amounts ---

    @Test fun dateFormatsAndTrailingTimes() {
        assertEquals(PartialDate(3, 11, 2026), DateParsing.parse("03/11/2026", DateOrder.DMY))
        assertEquals(PartialDate(3, 11, 2026), DateParsing.parse("11/03/2026", DateOrder.MDY))
        assertEquals(PartialDate(3, 11, 2026), DateParsing.parse("2026-11-03 14:22:01", DateOrder.YMD))
        assertEquals(PartialDate(3, 11, 2026), DateParsing.parse("2026-11-03T14:22:01Z", DateOrder.YMD))
        assertEquals(PartialDate(3, 11, 2026), DateParsing.parse("3 Nov 2026", DateOrder.MDY))
        assertEquals(PartialDate(3, 11, 2026), DateParsing.parse("Nov 3, 2026", DateOrder.DMY))
        assertEquals(PartialDate(3, 11, 2026), DateParsing.parse("03-Nov-26", DateOrder.DMY))
        assertEquals(PartialDate(3, 11, null), DateParsing.parse("03/11", DateOrder.DMY))
        assertNull(DateParsing.parse("31/02/2026", DateOrder.DMY))
        assertNull(DateParsing.parse("Total", DateOrder.DMY))
    }

    @Test fun yearLessDatesTakeTheAnchorYearAndRollBackOverNewYear() {
        val anchor = LocalDate.of(2027, 1, 5)
        assertEquals(LocalDate.of(2027, 1, 2), PartialDate(2, 1, null).resolve(anchor))
        assertEquals(LocalDate.of(2026, 12, 28), PartialDate(28, 12, null).resolve(anchor))
    }

    @Test fun amountGrammar() {
        fun p(s: String) = AmountParsing.parse(s, '.')
        assertEquals(AmountCell(BigDecimal("1240.50"), false, null), p("1,240.50"))
        assertEquals(AmountCell(BigDecimal("12.50"), true, null), p("12.50-"))
        assertEquals(AmountCell(BigDecimal("12.50"), true, null), p("\u221212.50"))
        assertEquals(AmountCell(BigDecimal("12.50"), false, null), p("12.50 CR"))
        assertEquals(AmountCell(BigDecimal("12.50"), true, "MYR"), p("MYR -12.50"))
        assertNull(p("abc"))
        assertNull(p(""))
    }

    @Test fun decimalSeparatorIsDecidedPerColumn() {
        assertEquals(',', AmountParsing.inferDecimalSeparator(listOf("12,50", "3.000,00", "1,20"), 2, '.'))
        assertEquals('.', AmountParsing.inferDecimalSeparator(listOf("12.50", "3,000.00"), 2, ','))
        assertEquals('.', AmountParsing.inferDecimalSeparator(listOf("1,240", "5,300"), 2, ','))
        assertEquals(',', AmountParsing.inferDecimalSeparator(listOf("100"), 2, ','))
    }

    @Test fun toMinorIsExactAndBounded() {
        assertEquals(1_250L, AmountParsing.toMinor(BigDecimal("12.5"), 2))
        assertNull(AmountParsing.toMinor(BigDecimal("12.505"), 2))
        assertEquals(1_240L, AmountParsing.toMinor(BigDecimal("1240.00"), 0))
        assertNull(AmountParsing.toMinor(BigDecimal("10000000000.00"), 2))
    }
}
