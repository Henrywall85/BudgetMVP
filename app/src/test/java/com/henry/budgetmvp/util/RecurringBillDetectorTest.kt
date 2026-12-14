package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.*
import org.junit.Assert.*
import org.junit.Test

class RecurringBillDetectorTest {

    @Test
    fun detect_findsFixedAndVariableMonthlyBillsAndIgnoresFrequentCoffeeNoise() {
        val samples = listOf(
            // Fixed monthly Telus internet bill across 3 months with noisy prefixes
            BillScanSample("2026-10-24", "PRE-AUTHORIZED DEBIT TELUS COMMUNICATIONS #1024", 95.40),
            BillScanSample("2026-11-24", "PRE-AUTH DEBIT TELUS COMMUNICATIONS #1124", 95.40),
            BillScanSample("2026-12-24", "ONLINE BILL PAYMENT TELUS COMMUNICATIONS", 95.40),
            // Fixed monthly Netflix subscription
            BillScanSample("2026-10-12", "NETFLIX.COM *12345", 20.99),
            BillScanSample("2026-11-12", "NETFLIX.COM *67890", 20.99),
            BillScanSample("2026-12-12", "NETFLIX.COM *99999", 20.99),
            // Variable monthly utility bill (same ~18th day, varying amount)
            BillScanSample("2026-10-18", "PRE-AUTHORIZED DEBIT ENMAX ENERGY", 122.50),
            BillScanSample("2026-11-19", "PRE-AUTHORIZED DEBIT ENMAX ENERGY", 148.00),
            BillScanSample("2026-12-18", "PRE-AUTHORIZED DEBIT ENMAX ENERGY", 165.20),
            // Frequent variable coffee purchases (should be filtered out!)
            BillScanSample("2026-10-02", "TIM HORTONS #441", 4.50),
            BillScanSample("2026-10-05", "TIM HORTONS #441", 8.20),
            BillScanSample("2026-10-11", "TIM HORTONS #441", 3.10),
            BillScanSample("2026-10-20", "TIM HORTONS #441", 12.45),
            BillScanSample("2026-11-03", "TIM HORTONS #441", 5.60),
            BillScanSample("2026-11-08", "TIM HORTONS #441", 9.80),
            BillScanSample("2026-11-15", "TIM HORTONS #441", 4.10),
            BillScanSample("2026-11-22", "TIM HORTONS #441", 11.00),
            // Occasional retail store visits across months (Dollarama must NOT be suggested as a bill!)
            BillScanSample("2026-10-14", "OTHER - Interac - Purchase - DOLLARAMA #1142", 14.25),
            BillScanSample("2026-11-15", "OTHER - Interac - Purchase - DOLLARAMA #1142", 18.60),
            BillScanSample("2026-12-14", "OTHER - Interac - Purchase - DOLLARAMA #1142", 12.10)
        )

        val internetItem = EnvelopeItem(
            id = "env_internet",
            categoryId = "cat_util",
            name = "Internet",
            targetAmount = 95.0,
            dueDay = null
        )
        val categories = listOf(
            CategoryWithItems(
                category = BudgetCategory(id = "cat_util", name = "Utilities"),
                items = listOf(internetItem)
            )
        )

        val report = RecurringBillDetector.detect(samples, categoriesWithItems = categories)

        assertEquals(3, report.distinctMonthsAnalyzed)
        assertEquals(3, report.bills.size)

        val telus = report.bills.first { it.displayName.contains("Telus", ignoreCase = true) }
        assertTrue(telus.isFixedAmount)
        assertEquals(95.40, telus.typicalAmount, 0.01)
        assertEquals(24, telus.typicalDayOfMonth)
        assertEquals(3, telus.monthsSeen)
        assertEquals("Monthly", telus.cadence)
        assertEquals("env_internet", telus.matchedItemId)
        assertFalse(telus.alreadyHasDueDate)

        val netflix = report.bills.first { it.displayName.contains("Netflix", ignoreCase = true) }
        assertTrue(netflix.isFixedAmount)
        assertEquals(20.99, netflix.typicalAmount, 0.01)
        assertEquals(12, netflix.typicalDayOfMonth)

        val enmax = report.bills.first { it.displayName.contains("Enmax", ignoreCase = true) }
        assertFalse(enmax.isFixedAmount)
        assertEquals(148.00, enmax.typicalAmount, 0.01)
        assertEquals(18, enmax.typicalDayOfMonth)

        // Coffee shop and retail store noise must not appear as recurring bills
        assertFalse(report.bills.any { it.displayName.contains("Tim", ignoreCase = true) })
        assertFalse(report.bills.any { it.displayName.contains("Dollarama", ignoreCase = true) })
    }

    @Test
    fun detect_recognizesBiWeeklyRecurringPayments() {
        val samples = listOf(
            BillScanSample("2026-11-01", "GOODLIFE FITNESS PAD", 34.99),
            BillScanSample("2026-11-15", "GOODLIFE FITNESS PAD", 34.99),
            BillScanSample("2026-11-29", "GOODLIFE FITNESS PAD", 34.99)
        )
        val report = RecurringBillDetector.detect(samples)
        assertEquals(1, report.bills.size)
        val gym = report.bills.first()
        assertEquals("Bi-Weekly", gym.cadence)
        assertEquals(BillFrequency.BI_WEEKLY, gym.billFrequency)
        assertTrue(gym.isFixedAmount)
        assertEquals(34.99, gym.typicalAmount, 0.01)
    }

    @Test
    fun detect_recognizesMultiWeeklyFixedBillsWithoutCappingFrequency() {
        // Fixed $100 payment every Mon & Thu across 3 weeks
        val samples = listOf(
            BillScanSample("2026-12-03", "PRE-AUTH DEBIT CHILD CARE", 100.0), // Thu
            BillScanSample("2026-12-07", "PRE-AUTH DEBIT CHILD CARE", 100.0), // Mon
            BillScanSample("2026-12-10", "PRE-AUTH DEBIT CHILD CARE", 100.0), // Thu
            BillScanSample("2026-12-14", "PRE-AUTH DEBIT CHILD CARE", 100.0), // Mon
            BillScanSample("2026-12-17", "PRE-AUTH DEBIT CHILD CARE", 100.0), // Thu
            BillScanSample("2026-12-21", "PRE-AUTH DEBIT CHILD CARE", 100.0)  // Mon
        )
        val report = RecurringBillDetector.detect(samples)
        assertEquals(1, report.bills.size)
        val bill = report.bills.first()
        assertEquals("Multi-Weekly", bill.cadence)
        assertEquals(BillFrequency.MULTI_WEEKLY, bill.billFrequency)
        assertEquals("1,4", bill.daysOfWeek)
        assertEquals(100.0, bill.typicalAmount, 0.01)
    }
}
