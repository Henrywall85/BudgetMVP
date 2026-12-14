package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.YearMonth

class BillScheduleUtilsTest {

    @Test
    fun biWeeklyMortgage_expandsToExactDatesAndTracksPaidStatusIndependently() {
        val mortgage = EnvelopeItem(
            id = "env_mortgage",
            name = "Mortgage",
            targetAmount = 3000.0,
            dueDay = 11,
            billFrequency = BillFrequency.BI_WEEKLY,
            billAnchorDate = "2026-12-11",
            billPaymentAmount = 1458.45
        )
        val dec = YearMonth.of(2026, 12)
        val occs = BillScheduleUtils.getOccurrencesForMonth(mortgage, dec)

        assertEquals(2, occs.size)
        assertEquals(11, occs[0].dayOfMonth)
        assertEquals(25, occs[1].dayOfMonth)
        assertEquals(1458.45, occs[0].expectedAmount, 0.01)
        assertEquals(1458.45, occs[1].expectedAmount, 0.01)

        val txs = listOf(
            BudgetTransaction(
                id = "tx_m1",
                date = "2026-12-11",
                amount = 1458.45,
                type = TransactionType.EXPENSE,
                merchant = "Mortgage Lender",
                itemId = "env_mortgage"
            )
        )
        val paidMap = BillScheduleUtils.paidAmountForOccurrences(occs, txs)
        // Dec 11 installment is paid; Dec 25 installment is still unpaid ($0.00)!
        assertEquals(1458.45, paidMap[occs[0].occurrenceKey] ?: 0.0, 0.01)
        assertEquals(0.0, paidMap[occs[1].occurrenceKey] ?: -1.0, 0.01)
    }

    @Test
    fun multiWeeklyBill_expandsMultipleDaysPerWeekInMonth() {
        // Mon (1) & Thu (4) in Dec 2026
        val daycare = EnvelopeItem(
            id = "env_daycare",
            name = "Daycare",
            targetAmount = 900.0,
            billFrequency = BillFrequency.MULTI_WEEKLY,
            billDaysOfWeek = "1,4",
            billPaymentAmount = 100.0
        )
        val dec = YearMonth.of(2026, 12)
        val occs = BillScheduleUtils.getOccurrencesForMonth(daycare, dec)

        // Dec 2026 has 4 Mondays (7,14,21,28) and 5 Thursdays (3,10,17,24,31) = 9 occurrences
        assertEquals(9, occs.size)
        assertTrue(occs.all { it.expectedAmount == 100.0 })
        assertEquals(3, occs.first().dayOfMonth)
        assertEquals(31, occs.last().dayOfMonth)
    }

    @Test
    fun weeklyBillWithoutExplicitPerPayment_dividesMonthlyTargetAcrossOccurrences() {
        val lawn = EnvelopeItem(
            id = "env_weekly",
            name = "Weekly Service",
            targetAmount = 400.0,
            billFrequency = BillFrequency.WEEKLY,
            billAnchorDate = "2026-12-04",
            billPaymentAmount = 0.0
        )
        val dec = YearMonth.of(2026, 12) // Fridays: 4, 11, 18, 25 (4 Fridays)
        val occs = BillScheduleUtils.getOccurrencesForMonth(lawn, dec)
        assertEquals(4, occs.size)
        assertEquals(100.0, occs[0].expectedAmount, 0.01)
    }

    @Test
    fun findTrackedPaymentForDate_autoFillsExactDateAndCarriesSameAmountToNextDueDate() {
        val txs = listOf(
            BudgetTransaction(
                id = "tx_1",
                date = "2026-12-11",
                amount = 1458.45,
                type = TransactionType.EXPENSE,
                merchant = "Mortgage",
                itemId = "env_mortgage"
            )
        )
        val tracked = BillScheduleUtils.findTrackedPaymentForDate(java.time.LocalDate.of(2026, 12, 11), txs)
        assertNotNull(tracked)
        assertEquals(1458.45, tracked!!.second, 0.01)

        // Build bi-weekly schedule using that auto-filled amount and verify Dec 25 uses the exact same amount
        val mortgage = EnvelopeItem(
            id = "env_mortgage",
            name = "Mortgage",
            targetAmount = 2916.90,
            dueDay = 11,
            billFrequency = BillFrequency.BI_WEEKLY,
            billAnchorDate = "2026-12-11",
            billPaymentAmount = tracked.second
        )
        val occs = BillScheduleUtils.getOccurrencesForMonth(mortgage, YearMonth.of(2026, 12))
        assertEquals(2, occs.size)
        assertEquals(1458.45, occs[0].expectedAmount, 0.01)
        assertEquals(1458.45, occs[1].expectedAmount, 0.01)
    }

    @Test
    fun computeBudgetRowStatus_biWeeklyMortgageShowsNextDueDateInsteadOfOverdue() {
        val mortgage = EnvelopeItem(
            id = "env_mortgage",
            name = "Mortgage",
            targetAmount = 2916.90,
            dueDay = 11,
            billFrequency = BillFrequency.BI_WEEKLY,
            billAnchorDate = "2026-12-11",
            billPaymentAmount = 1458.45
        )
        val dec14 = java.time.LocalDate.of(2026, 12, 14)
        val dec = YearMonth.of(2026, 12)
        val txsDec11Paid = listOf(
            BudgetTransaction(
                id = "tx_1",
                date = "2026-12-11",
                amount = 1458.45,
                type = TransactionType.EXPENSE,
                merchant = "Mortgage",
                itemId = "env_mortgage"
            )
        )

        // Dec 11 is paid, Dec 25 is 11 days away -> "Next: Dec 25" (NOT "Overdue"!)
        val status = BillScheduleUtils.computeBudgetRowStatus(mortgage, dec, txsDec11Paid, today = dec14)
        assertNotNull(status)
        assertEquals("Next: Dec 25", status!!.label)
        assertEquals(BillStatusTone.NEUTRAL, status.tone)

        // Unlogged past date -> calm "Pending (Dec 11)" (never "Overdue")
        val pendingStatus = BillScheduleUtils.computeBudgetRowStatus(mortgage, dec, emptyList(), today = dec14)
        assertEquals("Pending (Dec 11)", pendingStatus!!.label)
        assertEquals(BillStatusTone.PENDING, pendingStatus.tone)

        // Future month (Jan 2027) -> never shows Pending/Overdue
        val janStatus = BillScheduleUtils.computeBudgetRowStatus(mortgage, YearMonth.of(2027, 1), emptyList(), today = dec14)
        assertEquals("Due Jan 8", janStatus!!.label)
        assertEquals(BillStatusTone.NEUTRAL, janStatus.tone)
    }
}
