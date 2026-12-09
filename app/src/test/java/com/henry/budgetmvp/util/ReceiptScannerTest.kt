package com.henry.budgetmvp.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ReceiptScannerTest {

    @Test
    fun parsesGroceryReceiptWithSubtotalTaxAndTotal() {
        val sample = """
            WELCOME TO
            COSTCO WHOLESALE
            1234 MACLEOD TRAIL SE
            403-555-0192
            12/08/2026 14:22
            ORGANIC MILK         5.99
            AVOCADOS             7.49
            SUBTOTAL            13.48
            GST 5%               0.67
            TOTAL               14.15
            VISA TEND           14.15
        """.trimIndent()

        val result = ReceiptScanner.parseReceiptText(sample)
        assertEquals("Costco Wholesale", result.merchant)
        assertNotNull(result.amount)
        assertEquals(14.15, result.amount!!, 0.001)
        assertEquals("2026-12-08", result.dateIso)
    }

    @Test
    fun parsesTwoLineTotalAndNamedMonthDate() {
        val sample = """
            Trader Joe's
            Store #412
            Nov 18, 2026
            Items 4
            Sub-Total $42.10
            Tax $2.11
            Balance Due
            $44.21
        """.trimIndent()

        val result = ReceiptScanner.parseReceiptText(sample)
        assertEquals("Trader Joe's", result.merchant)
        assertNotNull(result.amount)
        assertEquals(44.21, result.amount!!, 0.001)
        assertEquals("2026-11-18", result.dateIso)
    }
}
