package com.normans.financetracker.statement.pdf

import com.normans.financetracker.statement.pdf.PositionedPdf.Align
import com.normans.financetracker.statement.pdf.PositionedPdf.Cell
import com.normans.financetracker.statement.pdf.PositionedPdf.Column
import com.normans.financetracker.statement.pdf.PositionedPdf.Line
import com.normans.financetracker.statement.pdf.PositionedPdf.Page
import java.util.Locale

/**
 * Synthetic statements from made-up banks, drawn with columns at known positions (design.md,
 * "Testing"). Every name, number, and amount is invented.
 */
object TableFixtures {
    data class Expected(val date: String, val title: String, val amount: Long, val income: Boolean)

    private fun header(page: Page, bank: String, pageNo: Int, of: Int, statementDate: String) {
        page.text(40f, bank)
        page.text(40f, "Statement Date: $statementDate")
        page.text(40f, "Account No: 0000-0000-0000")
        page.text(40f, "Page $pageNo of $of")
        page.skip()
    }

    private fun footer(page: Page) {
        page.lines += Line(800f, listOf(Cell(40f, "Contoh Bank Berhad is a member of PIDM. Please check this statement carefully.")))
    }

    // --- 1. Savings: debit, credit, and balance columns, headings right-aligned over the figures ---

    private val savingsColumns = listOf(
        Column(40f), Column(100f), Column(380f, Align.RIGHT), Column(460f, Align.RIGHT), Column(550f, Align.RIGHT),
    )

    val savingsExpected = listOf(
        Expected("2026-11-02", "COFFEE CONTOH SDN BHD · KUALA LUMPUR", 1_250, false),
        Expected("2026-11-03", "SALARY CONTOH", 300_000, true),
        Expected("2026-11-05", "TRANSFER TO AHMAD CONTOH · Rent November", 25_000, false),
        Expected("2026-11-07", "ELECTRIC BILL CONTOH · ACCOUNT 0000 · Ref 12345", 12_000, false),
        Expected("2026-11-10", "REFUND CONTOH", 4_500, true),
        Expected("2026-11-12", "GROCER CONTOH", 8_820, false),
    )

    /**
     * Two pages; the heading repeats, and the 07/11 row's details carry over to page 2. [totalDebit]
     * is what the statement prints, so a test can make it disagree with the rows.
     */
    fun savings(totalDebit: String = "470.70"): List<List<Line>> {
        val p1 = Page(savingsColumns)
        header(p1, "CONTOH BANK BERHAD", 1, 2, "30/11/2026")
        // A summary box that also has a date and a balance name; the transaction table must still win.
        p1.cells(Cell(40f, "Date"), Cell(200f, "Balance"))
        p1.cells(Cell(40f, "30/11/2026"), Cell(200f, "3,574.30"))
        p1.skip()
        p1.row("Date", "Description", "Debit", "Credit", "Balance")
        p1.row("01/11/2026", "Balance B/F", null, null, "1,000.00")
        p1.row("02/11/2026", "COFFEE CONTOH SDN BHD", "12.50", null, "987.50")
        p1.row(null, "KUALA LUMPUR")
        p1.row("03/11/2026", "SALARY CONTOH", null, "3,000.00", "3,987.50")
        p1.row("05/11/2026", "TRANSFER TO AHMAD CONTOH", "250.00", null, "3,737.50")
        p1.row(null, "Rent November")
        p1.row("07/11/2026", "ELECTRIC BILL CONTOH", "120.00", null, "3,617.50")
        p1.row(null, "ACCOUNT 0000")
        footer(p1)

        val p2 = Page(savingsColumns)
        header(p2, "CONTOH BANK BERHAD", 2, 2, "30/11/2026")
        p2.row("Date", "Description", "Debit", "Credit", "Balance")
        p2.row(null, "Ref 12345")
        p2.row("10/11/2026", "REFUND CONTOH", null, "45.00", "3,662.50")
        p2.row("12/11/2026", "GROCER CONTOH", "88.20", null, "3,574.30")
        p2.row("15/11/2026", "PROFIT RATE REVISED TO 2.50% P.A.")
        p2.row(null, "Closing Balance", null, null, "3,574.30")
        p2.skip()
        p2.cells(Cell(100f, "Total Debit"), Cell(380f, totalDebit, Align.RIGHT))
        p2.cells(Cell(100f, "Total Credit"), Cell(460f, "3,045.00", Align.RIGHT))
        footer(p2)
        return listOf(p1.lines, p2.lines)
    }

    // --- 2. Malay headings, left-aligned over right-aligned figures; one signed column and a balance ---

    val malayExpected = listOf(
        Expected("2026-10-01", "BAYARAN KEDAI CONTOH", 4_550, false),
        Expected("2026-10-03", "GAJI CONTOH", 250_000, true),
        Expected("2026-10-14", "PINDAHAN KE SITI CONTOH · Sewa rumah", 60_000, false),
    )

    fun malaySigned(): List<List<Line>> {
        val p = Page(listOf(Column(40f), Column(110f), Column(412f, Align.RIGHT), Column(520f, Align.RIGHT)))
        header(p, "BANK CONTOH BERHAD", 1, 1, "31/10/26")
        // Left-aligned names: each figure ends right of its own name, a few points before the next one.
        p.cells(Cell(40f, "Tarikh"), Cell(110f, "Keterangan"), Cell(330f, "Amaun (RM)"), Cell(420f, "Baki (RM)"))
        p.row("01/10/26", "BAYARAN KEDAI CONTOH", "45.50-", "954.50")
        p.row("03/10/26", "GAJI CONTOH", "2,500.00", "3,454.50")
        p.row("14/10/26", "PINDAHAN KE SITI CONTOH", "600.00-", "2,854.50")
        p.row(null, "Sewa rumah")
        p.row(null, "Baki Akhir", null, "2,854.50")
        return listOf(p.lines)
    }

    // --- 3. Two-line bilingual headings, unmarked amounts, and a balance column ---

    val bilingualExpected = listOf(
        Expected("2026-09-02", "CASH DEPOSIT", 50_000, true),
        Expected("2026-09-04", "ONLINE PURCHASE CONTOH", 7_990, false),
        Expected("2026-09-09", "ATM WITHDRAWAL", 20_000, false),
    )

    fun bilingualBalance(): List<List<Line>> {
        val p = Page(listOf(Column(40f), Column(120f), Column(420f, Align.RIGHT), Column(530f, Align.RIGHT)))
        header(p, "CONTOH ISLAMIC BANK", 1, 1, "30 Sep 2026")
        // "Transaction" over "Date" is one name; "Description" over "Butiran" is two names in two languages.
        p.cells(Cell(40f, "Transaction"), Cell(120f, "Description"), Cell(420f, "Amount", Align.RIGHT), Cell(530f, "Balance", Align.RIGHT))
        p.cells(Cell(40f, "Date"), Cell(120f, "Butiran"), Cell(420f, "Amaun", Align.RIGHT), Cell(530f, "Baki", Align.RIGHT))
        p.cells(Cell(120f, "BEGINNING BALANCE"), Cell(530f, "1,200.00", Align.RIGHT))
        p.row("02 Sep", "CASH DEPOSIT", "500.00", "1,700.00")
        p.row("04 Sep", "ONLINE PURCHASE CONTOH", "79.90", "1,620.10")
        p.row("09 Sep", "ATM WITHDRAWAL", "200.00", "1,420.10")
        p.row(null, "ENDING BALANCE", null, "1,420.10")
        return listOf(p.lines)
    }

    // --- 4. A card statement: posting and transaction dates, CR credits, no balance column ---

    val cardExpected = listOf(
        Expected("2026-10-12", "BOOKSHOP CONTOH KUALA LUMPUR · USD 25.00", 11_520, false),
        Expected("2026-10-27", "PAYMENT RECEIVED THANK YOU", 50_000, true),
        Expected("2026-10-31", "CASHBACK", 500, true),
        Expected("2026-11-03", "PETROL CONTOH IPOH", 6_000, false),
        Expected("2026-11-05", "RESTORAN CONTOH", 4_210, false),
    )

    fun card(): List<List<Line>> {
        val columns = listOf(Column(40f), Column(110f), Column(190f), Column(540f, Align.RIGHT))
        val p1 = Page(columns)
        p1.text(40f, "CONTOH BANK CREDIT CARD STATEMENT")
        p1.cells(Cell(40f, "Statement Date"), Cell(200f, "Payment Due Date"))
        p1.cells(Cell(40f, "08 NOV 26"), Cell(200f, "28 NOV 26"))
        p1.cells(Cell(40f, "Minimum Payment"), Cell(200f, "50.00"))
        p1.skip()
        p1.row("Posting Date /", "Transaction Date /", "Transaction Description /", "Amount (RM) /")
        p1.row("Tarikh Pos", "Tarikh Transaksi", "Huraian Transaksi", "Amaun (RM)")
        p1.row(null, null, "YOUR PREVIOUS STATEMENT BALANCE", "500.00")
        p1.row("13/10", "12/10", "BOOKSHOP CONTOH KUALA LUMPUR", "115.20")
        p1.row(null, null, "USD 25.00")
        p1.row("27/10", "27/10", "PAYMENT RECEIVED THANK YOU", "500.00 CR")
        p1.row("01/11", "31/10", "CASHBACK", "5.00CR")
        p1.row("04/11", "03/11", "PETROL CONTOH IPOH", "60.00")
        footer(p1)
        val p2 = Page(columns)
        p2.text(40f, "CONTOH BANK CREDIT CARD STATEMENT")
        p2.skip()
        p2.row("Posting Date /", "Transaction Date /", "Transaction Description /", "Amount (RM) /")
        p2.row("Tarikh Pos", "Tarikh Transaksi", "Huraian Transaksi", "Amaun (RM)")
        p2.row("06/11", "05/11", "RESTORAN CONTOH", "42.10")
        p2.row(null, null, "SUB TOTAL", "212.30")
        p2.skip()
        p2.cells(Cell(190f, "TOTAL CREDIT THIS MONTH"), Cell(540f, "505.00", Align.RIGHT))
        p2.cells(Cell(190f, "TOTAL DEBIT THIS MONTH"), Cell(540f, "217.30", Align.RIGHT))
        footer(p2)
        return listOf(p1.lines, p2.lines)
    }

    // --- 5. No heading at all: only the line reader can read it ---

    fun noHeading(): List<List<Line>> {
        val p = Page(listOf(Column(40f), Column(100f), Column(380f, Align.RIGHT), Column(480f, Align.RIGHT)))
        header(p, "CONTOH CREDIT UNION", 1, 1, "30/11/2026")
        p.row("02/11/2026", "COFFEE CONTOH", "12.50-", "987.50")
        p.row("03/11/2026", "SALARY CONTOH", "3,000.00+", "3,987.50")
        return listOf(p.lines)
    }

    // --- 6. A table the App can't settle: one unmarked amount column, no balance, not a card ---

    fun unsettled(): List<List<Line>> {
        val p = Page(listOf(Column(40f), Column(110f), Column(450f, Align.RIGHT)))
        header(p, "CONTOH SAVINGS BANK", 1, 1, "30/11/2026")
        p.row("Date", "Details", "Amount")
        p.row("02/11/2026", "COFFEE CONTOH", "12.50")
        p.row("03/11/2026", "SALARY CONTOH", "3,000.00")
        return listOf(p.lines)
    }

    // --- 7. Looks like Maybank, but its rows aren't in the Maybank savings format ---

    val maybankLookingExpected = listOf(
        Expected("2026-11-02", "KEDAI CONTOH", 1_000, false),
        Expected("2026-11-04", "GAJI CONTOH", 150_000, true),
    )

    fun maybankLooking(): List<List<Line>> {
        val p = Page(listOf(Column(40f), Column(110f), Column(420f, Align.RIGHT), Column(540f, Align.RIGHT)))
        p.text(40f, "Malayan Banking Berhad (3813-K)")
        p.text(40f, "STATEMENT DATE : 30/11/26")
        p.skip()
        p.row("ENTRY DATE", "TRANSACTION DESCRIPTION", "TRANSACTION AMOUNT", "STATEMENT BALANCE")
        p.row(null, "BEGINNING BALANCE", null, "500.00")
        p.row("02/11/2026", "KEDAI CONTOH", "10.00", "490.00")
        p.row("04/11/2026", "GAJI CONTOH", "1,500.00", "1,990.00")
        p.row(null, "ENDING BALANCE", null, "1,990.00")
        return listOf(p.lines)
    }

    // --- 8. Names centred over right-aligned figures, newest row first, opening balance at the end ---

    val centredExpected = listOf(
        Expected("2026-11-20", "INSURANCE CONTOH", 15_000, false),
        Expected("2026-11-15", "DIVIDEND CONTOH", 125_000, true),
        Expected("2026-11-02", "MOBILE TOP UP", 500, false),
    )

    fun centredNewestFirst(): List<List<Line>> {
        val p = Page(listOf(Column(60f, Align.CENTRE), Column(120f), Column(395f, Align.RIGHT), Column(475f, Align.RIGHT), Column(555f, Align.RIGHT)))
        header(p, "CONTOH FINANCE BANK", 1, 1, "30-11-2026")
        p.cells(
            Cell(60f, "Date", Align.CENTRE), Cell(120f, "Description"), Cell(360f, "Withdrawal (RM)", Align.CENTRE),
            Cell(440f, "Deposit (RM)", Align.CENTRE), Cell(520f, "Balance (RM)", Align.CENTRE),
        )
        p.row("20-11-2026", "INSURANCE CONTOH", "150.00", null, "2,345.00")
        p.row("15-11-2026", "DIVIDEND CONTOH", null, "1,250.00", "2,495.00")
        p.row("02-11-2026", "MOBILE TOP UP", "5.00", null, "1,245.00")
        p.row(null, "Opening Balance", null, null, "1,250.00")
        return listOf(p.lines)
    }

    /** [rows] rows of a debit, credit, and balance table over as many pages as they need. */
    fun large(rows: Int): List<List<Line>> {
        val pages = mutableListOf<List<Line>>()
        var balance = 10_000_000L
        var page: Page? = null
        for (i in 0 until rows) {
            if (page == null || page.y > 760f) {
                page?.let { footer(it); pages += it.lines }
                page = Page(savingsColumns)
                header(page, "CONTOH BANK BERHAD", pages.size + 1, 99, "31/12/2026")
                page.row("Date", "Description", "Debit", "Credit", "Balance")
            }
            val amount = 100L + (i * 37L) % 9_000L
            val income = i % 5 == 0
            balance += if (income) amount else -amount
            val day = 1 + i % 28
            val money = String.format(Locale.US, "%,d.%02d", amount / 100, amount % 100)
            page.row(
                String.format(Locale.US, "%02d/12/2026", day),
                "PAYEE CONTOH ${i % 40}",
                if (income) null else money,
                if (income) money else null,
                String.format(Locale.US, "%,d.%02d", balance / 100, balance % 100),
            )
        }
        page?.let { footer(it); pages += it.lines }
        return pages
    }
}
