package com.normans.financetracker.statement.pdf

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * A synthetic Maybank credit card statement that copies the structure of the card statement shared
 * on 2026-12-11, with invented names, card number, merchants, and amounts. No real account data.
 * Text order follows that statement's extraction: header block, the transaction table, totals,
 * then the page footer; page 2 carries the sub total and page 3 the TreatsPoints tables.
 */
object MaybankCardFixture {
    data class Row(
        val posting: String,
        val transaction: String,
        val description: String,
        val amount: String,
        val credit: Boolean,
        val expectedTitle: String,
    )

    const val PREVIOUS = "500.00"
    const val CARD = "5555 0000 0000 1234"

    val rows = listOf(
        Row("09/10", "09/10", "KEDAI ELEKTRIK CONTOH-E12 :010/012", "120.00", false, "KEDAI ELEKTRIK CONTOH-E12 :010/012"),
        Row("12/10", "12/10", "KEDAI BUKU CONTOH SP KUALA LUMPUR MY", "1,245.90", false, "KEDAI BUKU CONTOH SP KUALA LUMPUR"),
        Row("27/10", "27/10", "PYMT@MAYBANK2U.COM", "500.00", true, "PYMT@MAYBANK2U.COM"),
        Row("01/11", "31/10", "CASH BACK", "2.50", true, "CASH BACK"),
        Row("02/11", "01/11", "STESEN MINYAK CONTOH SP IPOH MY", "60.00", false, "STESEN MINYAK CONTOH SP IPOH"),
        Row("06/11", "04/11", "KEDAI RUNCIT CONTOH SP SEPANG MY", "18.75", false, "KEDAI RUNCIT CONTOH SP SEPANG"),
        Row("08/11", "06/11", "PARKING CONTOH SP PUTRAJAYA MY", "3.00", false, "PARKING CONTOH SP PUTRAJAYA"),
    )

    /** A dated line with no amount, like the statement's profit rate notice. */
    const val RATE_LINE = "09/10 09/10 RTL PROFIT CHRG RATE 15.00%"

    private val format = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
    private fun value(s: String) = BigDecimal(s.replace(",", ""))
    private fun money(v: BigDecimal) = format.format(v)

    val totalCredit: BigDecimal get() = rows.filter { it.credit }.sumOf { value(it.amount) }
    val totalDebit: BigDecimal get() = rows.filter { !it.credit }.sumOf { value(it.amount) }
    val subTotal: BigDecimal get() = value(PREVIOUS) + totalDebit - totalCredit

    private fun footer(page: Int) = listOf(
        "003",
        "STATEMENT OF CREDIT CARD ACCOUNT",
        "PENYATA AKAUN KAD KREDIT",
        " Maybank Islamic Berhad (787435-M)",
        "Page/Halaman 00$page OF 003",
    )

    private val tableHeader = listOf(
        "Posting Date /",
        "Tarikh Pos",
        "Transaction Date /",
        "Tarikh Transaksi",
        "Transaction Description /",
        "Huraian Transaksi",
        "Amount(RM) /",
        "Amaun(RM)",
    )

    /** Extracted text, one string per page. [statementDate] is written as "08 NOV 26". */
    fun pageTexts(statementDate: String = "08 NOV 26", rowsOverride: List<Row> = rows, rateLine: Boolean = true): List<String> {
        val credit = rowsOverride.filter { it.credit }.sumOf { value(it.amount) }
        val debit = rowsOverride.filter { !it.credit }.sumOf { value(it.amount) }
        val sub = value(PREVIOUS) + debit - credit
        val page1 = buildList {
            addAll(listOf("PEMEGANG KAD CONTOH", "NO 1", "JALAN CONTOH 1/1", "TAMAN CONTOH", "50000 KUALA LUMPUR"))
            addAll(listOf("Statement Date/", "Tarikh Penyata", "Payment Due Date/", "Tarikh Akhir Pembayaran"))
            add("$statementDate 28 NOV 26")
            addAll(listOf("15th Floor, Tower A,", "Dataran Maybank,", "1, Jalan Maarof,", "59000 Kuala Lumpur"))
            add("MAYBANK CARD - CONVENIENCE, SAVINGS AND REWARDS")
            add("Account Number/Nombor Akaun Current Balance/Baki Semasa Minimum Payment/Bayaran Minima Amount To Be Paid/Amaun dibayar")
            add("$CARD ${money(sub)} 30.00")
            add("WARNING ON PAYING ONLY MINIMUM MONTHLY REPAYMENT /")
            add("If you make only the minimum payment each period, you will pay more in charges.")
            addAll(tableHeader)
            add("PEMEGANG")
            add("contoh Card MC Plat : $CARD")
            add("YOUR COMBINED FACILITY LIMIT (RM) 8,000")
            add("KOMBINASI HAD KEMUDAHAN ANDA (RM)")
            add("YOUR PREVIOUS STATEMENT BALANCE $PREVIOUS")
            add("JUMLAH PENYATA TERAKHIR")
            rowsOverride.forEachIndexed { i, r ->
                add("${r.posting} ${r.transaction} ${r.description} ${r.amount}${if (r.credit) "CR" else ""}")
                if (i == 0 && rateLine) add(RATE_LINE)
            }
            add("TOTAL CREDIT THIS MONTH")
            add("(JUMLAH KREDIT)")
            add(money(credit))
            add("TOTAL DEBIT THIS MONTH")
            add("(JUMLAH DEBIT)")
            add(money(debit))
            addAll(footer(1))
        }
        val page2 = tableHeader + listOf("SUB TOTAL/JUMLAH ${money(sub)}") + footer(2)
        val page3 = listOf(
            "Maybank Card TreatsPoints earned for the month",
            "0",
            "Card No/Nombor Kad Previous Points/",
            "$CARD 1,000 8 8 0 1,000",
            "NOV",
            "2026",
            "$CARD   0   0   10   20   30   40   50",
        ) + footer(3)
        return listOf(page1, page2, page3).map { it.joinToString("\n") }
    }
}
