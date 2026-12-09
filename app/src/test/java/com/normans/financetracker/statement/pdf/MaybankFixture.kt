package com.normans.financetracker.statement.pdf

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * A synthetic statement that copies the structure of the Maybank sample (review 2026-12-09) with
 * invented names, references, and amounts. No real account data. Text order follows the sample's
 * extraction: table header, rows, then the bank header block and notes on every page.
 */
object MaybankFixture {
    data class Row(
        val date: String,
        val type: String,
        val amount: String,
        val sign: Char,
        val details: List<String>,
        val expectedTitle: String,
        /** Glue the last detail line onto the next row's header, as some extractors do. */
        val glueNext: Boolean = false,
        /** Move this many trailing detail lines to the top of the next page. */
        val carryToNextPage: Int = 0,
    )

    const val BEGINNING = "5,000.00"

    val pages: List<List<Row>> = listOf(
        listOf(
            Row("02/03/26", "IBK FUND TFR FR A/C", "100.00", '-', listOf("AHMAD BIN ALI *", "Rent", "MBB CT"), "AHMAD BIN ALI · Rent"),
            Row("02/03/26", "SALE DEBIT", "18.40", '-', listOf("KEDAI MAKAN SERI     *", "IPOH, MY", "SALE DEBIT"), "KEDAI MAKAN SERI"),
            Row("03/03/26", "FPX PAYMENT FR A/", "40.00", '-', listOf("T2026000012345 *", "SHOPEEPAY TOP UP", "2603031234567890"), "SHOPEEPAY TOP UP"),
            Row("04/03/26", "TRANSFER FROM A/C", "3.50", '-', listOf("MBBQR1234567     *", "11112222333344", "123456789Q"), "TRANSFER FROM A/C"),
            Row("05/03/26", "IBK FUND TFR FR A/C", "25.00", '-', listOf("KOPITIAM CONTOH *", "QR12345678", "DUITNOW QR"), "KOPITIAM CONTOH", carryToNextPage = 1),
        ),
        listOf(
            Row("06/03/26", "MAS PAYMENT CREDIT", "2,150.00", '+', listOf("JABATAN CONTOH", "12345REF"), "JABATAN CONTOH"),
            Row("07/03/26", "SALE DEBIT", "7.20", '-', listOf("KUANTAN, MY", "SALE DEBIT"), "SALE DEBIT · KUANTAN"),
            Row("07/03/26", "IBK FUND TFR TO A/C", "250.00", '+', listOf("SITI BINTI OMAR *", "Payback", "MBB CT"), "SITI BINTI OMAR · Payback", glueNext = true),
            Row("08/03/26", "SALE DEBIT", "12.00", '-', listOf("PASAR MALAM *", "SHAH ALAM, MY", "SALE DEBIT"), "PASAR MALAM"),
            Row("09/03/26", "REFUND SALE", "12.00", '+', listOf("SHAH ALAM    MY", "REFUND SALE"), "REFUND SALE · SHAH ALAM"),
            Row("10/03/26", "DEBIT ADVICE", "78.00", '-', listOf("INSURANS CONTOH          *", "DL12345678901", "AUTODEBIT 00509"), "INSURANS CONTOH"),
        ),
        listOf(
            Row("11/03/26", "PRE-AUTH DEBIT", "54.90", '-', listOf("STREAMING.COM      *", "Singapore, SG", "SALE DEBIT"), "STREAMING.COM"),
            Row("12/03/26", "CMS-DIRECT DEBIT", "200.00", '-', listOf("PERBADANAN TABUNG PE", "Y2026000011564"), "PERBADANAN TABUNG PE"),
        ),
    )

    val rows: List<Row> get() = pages.flatten()

    private val format = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
    private fun money(v: BigDecimal) = format.format(v)
    private fun value(s: String) = BigDecimal(s.replace(",", ""))

    val totalCredit: BigDecimal get() = rows.filter { it.sign == '+' }.sumOf { value(it.amount) }
    val totalDebit: BigDecimal get() = rows.filter { it.sign == '-' }.sumOf { value(it.amount) }
    val ending: BigDecimal get() = value(BEGINNING) + totalCredit - totalDebit

    private fun furniture(page: Int) = listOf(
        "Malayan Banking Berhad (3813-K)",
        "14th Floor,Menara Maybank,100 Jalan Tun Perak,50050,Kuala Lumpur,Malaysia",
        "00000$page CAWANGAN CONTOH",
        "PEMEGANG AKAUN CONTOH",
        "NO 1 ,JALAN CONTOH 1/1 ,TAMAN CONTOH",
        "KUALA LUMPUR ,50000 ,WP ,MYS",
        "MUKA/ 頁/PAGE : $page",
        "TARIKH PENYATA",
        "結單日期",
        "STATEMENT DATE",
        ": 31/03/26",
        "NOMBOR AKAUN",
        "戶號",
        "ACCOUNT",
        "NUMBER",
        ": 000000-000000",
        "PROTECTED BY PIDM UP TO RM250,000 FOR EACH DEPOSITOR SAVINGS ACCOUNT",
        "Perhation / Note",
        "(1) Semua maklumat dan baki yang dinyatakan di sini akan dianggap betul.",
        "All items and balances shown will be considered correct unless the Bank is notified in writing of any discrepancies within 21 days.",
    )

    private val tableHeader = listOf(
        "URUSNIAGA AKAUN/ 戶口進支項 /ACCOUNT TRANSACTIONS",
        "TARIKH MASUK BUTIR URUSNIAGA JUMLAH URUSNIAGA BAKI PENYATA",
        "進支日期 進支項說明 银碼 結單存餘",
        "ENTRY DATE TRANSACTION DESCRIPTION TRANSACTION AMOUNT STATEMENT BALANCE",
    )

    /** Extracted text, one string per page. */
    fun pageTexts(): List<String> {
        var balance = value(BEGINNING)
        val out = mutableListOf<String>()
        var carried: List<String> = emptyList()
        pages.forEachIndexed { p, pageRows ->
            val lines = mutableListOf<String>()
            lines += tableHeader
            carried.forEach { lines += " $it" }
            carried = emptyList()
            if (p == 0) lines += "BEGINNING BALANCE $BEGINNING"
            var glue: String? = null
            pageRows.forEachIndexed { i, row ->
                balance = if (row.sign == '+') balance + value(row.amount) else balance - value(row.amount)
                val header = "${row.date} ${row.type} ${row.amount}${row.sign} ${money(balance)}"
                lines += if (glue != null) " $glue$header" else header
                glue = null
                val keep = row.details.dropLast(row.carryToNextPage)
                carried = row.details.takeLast(row.carryToNextPage)
                if (row.glueNext && i < pageRows.lastIndex) {
                    keep.dropLast(1).forEach { lines += " $it" }
                    glue = keep.last()
                } else {
                    keep.forEach { lines += " $it" }
                }
            }
            if (p == pages.lastIndex) {
                lines += "ENDING BALANCE : ${money(ending)}"
                lines += "TOTAL CREDIT : ${money(totalCredit)}"
                lines += "TOTAL DEBIT : ${money(totalDebit)}"
            }
            lines += furniture(p + 1)
            out += lines.joinToString("\n")
        }
        return out
    }
}
