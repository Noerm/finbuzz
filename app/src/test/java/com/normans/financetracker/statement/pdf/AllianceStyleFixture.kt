package com.normans.financetracker.statement.pdf

import com.normans.financetracker.statement.pdf.PositionedPdf.Align
import com.normans.financetracker.statement.pdf.PositionedPdf.Cell
import com.normans.financetracker.statement.pdf.PositionedPdf.Line

/**
 * A made-up credit card statement laid out like the one reported on 2026-12-11 (a bank whose table
 * has boxed cells): headings centred over their columns with a second line in Malay, one heading
 * name the vocabulary doesn't know, dates centred in their cells and drawn a point or two off the
 * description's baseline, a balance line and a card header inside the table, two cards in one table,
 * "CHARGES THIS MONTH" lines, and an amount whose CR sits after it. Every name, number, and amount is
 * invented.
 */
object AllianceStyleFixture {
    data class Expected(val date: String, val title: String, val amount: Long, val income: Boolean)

    val expected = listOf(
        Expected("2026-10-27", "FPX PAYMENT- THANK YOU", 50_000, true),
        Expected("2026-10-14", "Kedai Buku Contoh Seller Pulau Pinang MYS", 2_300, false),
        Expected("2026-10-15", "5172-KLINIK-CONTOH PUTRAJAYA MYS", 2_000, false),
        Expected("2026-10-19", "GUARDIAN-CONTOH-7569 SEPANG MYS", 3_025, false),
        Expected("2026-10-28", "MY TNB-EC BANGSAR MYS", 50_000, false),
        Expected("2026-10-29", "INSTL IPP 05 OF 12", 9_209, false),
        Expected("2026-11-08", "SEVEN SEAS & SUMMITS CHERAS MYS", 10_480, false),
        Expected("2026-10-30", "ATOME* ALL IT HYPERMAR KUALA LUMPUR MYS", 21_967, false),
    )

    private const val DATE1 = 74f
    private const val DATE2 = 142f
    private const val TEXT = 181f
    private const val AMOUNT_RIGHT = 496f

    /** One table row: dates sit [dateOffset] points lower than the text, as in vertically centred cells. */
    private fun row(y: Float, d1: String?, d2: String?, text: String, place: String?, amount: String?, dateOffset: Float = 1.5f): List<Line> {
        val lines = mutableListOf<Line>()
        lines += Line(y, buildList {
            add(Cell(TEXT, text))
            place?.let { add(Cell(300f, it)) }
            amount?.let { add(Cell(AMOUNT_RIGHT, it, Align.RIGHT)) }
        })
        if (d1 != null) lines += Line(y + dateOffset, listOf(Cell(DATE1, d1, Align.CENTRE), Cell(DATE2, d2!!, Align.CENTRE)))
        return lines
    }

    fun pages(): List<List<Line>> {
        val cover = listOf(
            Line(60f, listOf(Cell(40f, "MR CONTOH ANAK NAMA"), Cell(400f, "Statement of Credit Card Account", Align.LEFT))),
            Line(90f, listOf(Cell(40f, "Statement Date"), Cell(300f, "Payment Due Date"))),
            Line(101f, listOf(Cell(40f, "Tarikh Penyata"), Cell(120f, "12/11/26"), Cell(300f, "Tarikh Bayaran Perlu Dibuat"), Cell(480f, "02/12/26"))),
            Line(130f, listOf(Cell(60f, "Account No.", Align.LEFT), Cell(300f, "Current Balance"), Cell(400f, "Minimum Payment"))),
            Line(141f, listOf(Cell(40f, "VISA CONTOH CARD"), Cell(120f, "1111 2222 3333 4444"), Cell(340f, "1,987.60", Align.RIGHT), Cell(440f, "186.87", Align.RIGHT))),
        )
        val notes = listOf(Line(100f, listOf(Cell(40f, "Important Information on Your Credit Card Account Statement / Maklumat Penting"))))

        val table = mutableListOf<Line>()
        table += Line(60f, listOf(Cell(40f, "MR CONTOH ANAK NAMA")))
        // Heading: names centred over their columns, the Malay line under them. "Tarikh Bil Diterima"
        // is not one of the names the reader knows.
        table += Line(300f, listOf(
            Cell(74f, "Transaction Date", Align.CENTRE), Cell(142f, "Posting Date", Align.CENTRE),
            Cell(290f, "Transaction Description", Align.CENTRE), Cell(448f, "Amount (RM)", Align.CENTRE),
        ))
        table += Line(309f, listOf(
            Cell(74f, "Tarikh Transaksi", Align.CENTRE), Cell(142f, "Tarikh Bil Diterima", Align.CENTRE),
            Cell(290f, "Keterangan Urusniaga", Align.CENTRE), Cell(448f, "Amaun (RM)", Align.CENTRE),
        ))
        var y = 325f
        fun next(gap: Float = 11f) = y.also { y += gap }
        table += Line(next(), listOf(Cell(TEXT, "VISA CONTOH CARD")))
        table += Line(y, listOf(Cell(TEXT, "PREVIOUS STATEMENT BALANCE"), Cell(AMOUNT_RIGHT, "500.00", Align.RIGHT))).also { y += 11f }
        table += row(next(), "27/10/26", "27/10/26", "FPX PAYMENT- THANK YOU", null, "500.00 CR")
        y += 22f
        table += Line(next(), listOf(Cell(TEXT, "VISA CONTOH CARD : 1111 2222 3333 4444")))
        table += Line(next(), listOf(Cell(TEXT, "HOLDER NAME")))
        table += row(next(), "14/10/26", "15/10/26", "Kedai Buku Contoh Seller", "Pulau Pinang MYS", "23.00")
        table += row(next(), "15/10/26", "17/10/26", "5172-KLINIK-CONTOH PUTRAJAYA MYS", null, "20.00")
        table += row(next(), "19/10/26", "21/10/26", "GUARDIAN-CONTOH-7569 SEPANG MYS", null, "30.25")
        table += row(next(), "28/10/26", "30/10/26", "MY TNB-EC BANGSAR MYS", null, "500.00")
        table += row(next(), "29/10/26", "29/10/26", "INSTL IPP 05 OF 12", null, "92.09")
        table += row(next(), "08/11/26", "11/11/26", "SEVEN SEAS & SUMMITS CHERAS MYS", null, "104.80")
        table += Line(next(), listOf(Cell(TEXT, "CHARGES THIS MONTH: 1,987.60")))
        y += 22f
        table += Line(next(), listOf(Cell(TEXT, "VISA CONTOH PLATINUM")))
        table += Line(next(), listOf(Cell(TEXT, "PREVIOUS STATEMENT BALANCE"), Cell(AMOUNT_RIGHT, "26.58 CR", Align.RIGHT)))
        table += Line(next(), listOf(Cell(TEXT, "VISA CONTOH PLATINUM : 5555 6666 7777 8888")))
        table += row(next(), "30/10/26", "01/11/26", "ATOME* ALL IT HYPERMAR", "KUALA LUMPUR MYS", "219.67")
        table += Line(next(), listOf(Cell(TEXT, "CHARGES THIS MONTH: 219.67")))
        y += 22f
        table += Line(next(), listOf(Cell(TEXT, "CURRENT BALANCE"), Cell(AMOUNT_RIGHT, "2,180.69", Align.RIGHT)))
        table += Line(next(), listOf(Cell(TEXT, "TOTAL MINIMUM PAYMENT"), Cell(AMOUNT_RIGHT, "236.87", Align.RIGHT)))

        val points = listOf(
            Line(60f, listOf(Cell(40f, "STATEMENT DATE"), Cell(300f, "12/11/26"))),
            Line(80f, listOf(Cell(40f, "Brought Forward from Previous Month"), Cell(480f, "439,697", Align.RIGHT))),
        )
        return listOf(cover, notes, table, points)
    }
}
