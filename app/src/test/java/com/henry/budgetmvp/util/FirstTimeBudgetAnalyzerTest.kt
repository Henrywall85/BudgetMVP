package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.BillFrequency
import com.henry.budgetmvp.data.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class FirstTimeBudgetAnalyzerTest {

    private fun row(
        date: String,
        merchant: String,
        amount: Double,
        type: TransactionType = TransactionType.EXPENSE
    ): ParsedCsvTransaction = ParsedCsvTransaction(
        rowIndex = 0,
        date = date,
        merchant = merchant,
        amount = amount,
        type = type
    )

    @Test
    fun analyze_3MonthStatementExtractsBiWeeklyPaychecksBillsAndAverageVariableExpenses() {
        val rows = listOf(
            // Bi-weekly paycheck (every 14 days on Thursdays across Oct–Dec 2026)
            row("2026-10-01", "DIRECT DEPOSIT - PAYROLL - MODINE", 2900.00, TransactionType.INCOME),
            row("2026-10-15", "DIRECT DEPOSIT - PAYROLL - MODINE", 2900.00, TransactionType.INCOME),
            row("2026-10-29", "DIRECT DEPOSIT - PAYROLL - MODINE", 2900.00, TransactionType.INCOME),
            row("2026-11-12", "DIRECT DEPOSIT - PAYROLL - MODINE", 2900.00, TransactionType.INCOME),
            row("2026-11-26", "DIRECT DEPOSIT - PAYROLL - MODINE", 2900.00, TransactionType.INCOME),
            row("2026-12-10", "DIRECT DEPOSIT - PAYROLL - MODINE", 2900.00, TransactionType.INCOME),

            // Non-paycheck credits that should be ignored
            row("2026-10-20", "ONLINE TRANSFER FROM SAVINGS", 500.00, TransactionType.INCOME),
            row("2026-11-05", "INTEREST CREDIT", 1.25, TransactionType.INCOME),
            row("2026-11-19", "AMAZON REFUND", 42.10, TransactionType.INCOME),

            // Bi-weekly mortgage
            row("2026-10-02", "FIRST NATIONAL MORTGAGE", 1458.45, TransactionType.EXPENSE),
            row("2026-10-16", "FIRST NATIONAL MORTGAGE", 1458.45, TransactionType.EXPENSE),
            row("2026-10-30", "FIRST NATIONAL MORTGAGE", 1458.45, TransactionType.EXPENSE),
            row("2026-11-13", "FIRST NATIONAL MORTGAGE", 1458.45, TransactionType.EXPENSE),
            row("2026-11-27", "FIRST NATIONAL MORTGAGE", 1458.45, TransactionType.EXPENSE),
            row("2026-12-11", "FIRST NATIONAL MORTGAGE", 1458.45, TransactionType.EXPENSE),

            // Monthly fixed bills
            row("2026-10-15", "PRE-AUTH DEBIT TELUS COMMUNICATIONS", 105.00, TransactionType.EXPENSE),
            row("2026-11-15", "PRE-AUTH DEBIT TELUS COMMUNICATIONS", 105.00, TransactionType.EXPENSE),
            row("2026-12-15", "PRE-AUTH DEBIT TELUS COMMUNICATIONS", 105.00, TransactionType.EXPENSE),
            row("2026-10-08", "NETFLIX.COM", 16.99, TransactionType.EXPENSE),
            row("2026-11-08", "NETFLIX.COM", 16.99, TransactionType.EXPENSE),
            row("2026-12-08", "NETFLIX.COM", 16.99, TransactionType.EXPENSE),

            // Internal transfer / CC payment (should NOT become a variable spending category)
            row("2026-10-25", "ONLINE TRANSFER TO SAVINGS", 400.00, TransactionType.EXPENSE),
            row("2026-11-25", "VISA PAYMENT THANK YOU", 850.00, TransactionType.EXPENSE),

            // Everyday variable expenses (Groceries, Gas, Dining Out, Shopping)
            row("2026-10-04", "COSTCO WHOLESALE #1381", 260.00, TransactionType.EXPENSE),
            row("2026-10-18", "SOBEYS #442", 180.00, TransactionType.EXPENSE),
            row("2026-11-03", "COSTCO WHOLESALE #1381", 310.00, TransactionType.EXPENSE),
            row("2026-11-20", "WALMART SUPERCENTRE", 190.00, TransactionType.EXPENSE),
            row("2026-12-05", "COSTCO WHOLESALE #1381", 290.00, TransactionType.EXPENSE),
            row("2026-12-14", "NO FRILLS #221", 150.00, TransactionType.EXPENSE),

            row("2026-10-09", "SHELL #112", 75.00, TransactionType.EXPENSE),
            row("2026-11-07", "PETRO-CANADA", 82.00, TransactionType.EXPENSE),
            row("2026-12-06", "SHELL #112", 78.00, TransactionType.EXPENSE),

            row("2026-10-12", "TIM HORTONS #441", 14.50, TransactionType.EXPENSE),
            row("2026-11-11", "STARBUCKS #89", 18.25, TransactionType.EXPENSE),
            row("2026-12-09", "DOLLARAMA #331", 26.40, TransactionType.EXPENSE),
            row("2026-11-19", "DOLLARAMA #331", 19.80, TransactionType.EXPENSE)
        )

        val plan = FirstTimeBudgetAnalyzer.analyze(
            rows = rows,
            detectedEndingBalance = 1425.50,
            targetYearMonth = YearMonth.of(2026, 12)
        )

        // 1. Paycheck detected as Bi-Weekly Modine ($2,900/paycheck -> $5,800 in Dec 2026)
        assertEquals(1, plan.incomeStreams.size)
        val paycheck = plan.incomeStreams.first()
        assertEquals("BI_WEEKLY", paycheck.payScheduleType)
        assertEquals("Modine", paycheck.sourceName)
        assertEquals(2900.00, paycheck.perPaycheckAmount, 0.01)
        assertEquals(5800.00, paycheck.estimatedMonthlyTotal, 0.01)
        assertEquals("2026-12-10", paycheck.anchorDate)

        // 2. Recurring bills detected (Mortgage Bi-Weekly, Telus Monthly, Netflix Monthly; Dollarama excluded!)
        assertTrue(plan.recurringBills.any { it.displayName.contains("Mortgage", ignoreCase = true) && it.billFrequency == BillFrequency.BI_WEEKLY })
        assertTrue(plan.recurringBills.any { it.displayName.contains("Telus", ignoreCase = true) && it.billFrequency == BillFrequency.MONTHLY })
        assertTrue(plan.recurringBills.any { it.displayName.contains("Netflix", ignoreCase = true) && it.billFrequency == BillFrequency.MONTHLY })
        assertFalse(plan.recurringBills.any { it.displayName.contains("Dollarama", ignoreCase = true) })

        // 3. Variable everyday envelopes computed without double-counting recurring bills or transfers
        val groceries = plan.variableExpenses.find { it.itemName == "Groceries" }
        assertTrue("Expected Groceries envelope", groceries != null)
        assertEquals(1380.0, groceries!!.totalSpentInWindow, 0.01)
        assertTrue("Groceries monthly average should be roughly ~$550", groceries.monthlyAverage in 450.0..600.0)
        assertTrue(plan.variableExpenses.any { it.itemName == "Gas" })
        assertTrue(plan.variableExpenses.any { it.itemName == "Shopping" })
        assertFalse(plan.variableExpenses.any { it.itemName.contains("Mortgage", ignoreCase = true) })
        assertFalse(plan.variableExpenses.any { it.itemName.contains("Telus", ignoreCase = true) })
        assertEquals(1425.50, plan.detectedEndingBalance!!, 0.01)
    }

    @Test
    fun analyze_detectsTwiceMonthlyFixedPayDates() {
        val rows = listOf(
            row("2026-10-01", "PAYROLL ACME CORP", 2400.00, TransactionType.INCOME),
            row("2026-10-15", "PAYROLL ACME CORP", 2400.00, TransactionType.INCOME),
            row("2026-11-01", "PAYROLL ACME CORP", 2400.00, TransactionType.INCOME),
            row("2026-11-15", "PAYROLL ACME CORP", 2400.00, TransactionType.INCOME),
            row("2026-12-01", "PAYROLL ACME CORP", 2400.00, TransactionType.INCOME),
            row("2026-12-15", "PAYROLL ACME CORP", 2400.00, TransactionType.INCOME)
        )

        val plan = FirstTimeBudgetAnalyzer.analyze(
            rows = rows,
            targetYearMonth = YearMonth.of(2026, 12)
        )

        assertEquals(1, plan.incomeStreams.size)
        val stream = plan.incomeStreams.first()
        assertEquals("TWICE_MONTHLY", stream.payScheduleType)
        assertEquals("1,15", stream.payDays)
        assertEquals(4800.00, stream.estimatedMonthlyTotal, 0.01)
    }

    @Test
    fun buildIncomeFromSelectedDays_infersMonthlyBiWeeklyAndIrregularRules() {
        val dec2026 = YearMonth.of(2026, 12)

        // 1 day selected -> MONTHLY
        val monthly = FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
            sourceName = "Salary",
            perPaymentAmount = 4200.0,
            selectedDays = setOf(15),
            targetYearMonth = dec2026
        )
        assertEquals("MONTHLY", monthly.payScheduleType)
        assertEquals("15", monthly.payDays)
        assertEquals(4200.0, monthly.estimatedMonthlyTotal, 0.01)

        // 2 days exactly 14 days apart -> BI_WEEKLY
        val biWeekly = FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
            sourceName = "Modine",
            perPaymentAmount = 2900.0,
            selectedDays = setOf(10, 24),
            targetYearMonth = dec2026
        )
        assertEquals("BI_WEEKLY", biWeekly.payScheduleType)
        assertEquals("2026-12-10", biWeekly.anchorDate)
        assertEquals(5800.0, biWeekly.estimatedMonthlyTotal, 0.01)

        // 2 days NOT 14 days apart -> IRREGULAR
        val irregularTwo = FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
            sourceName = "Consulting",
            perPaymentAmount = 1500.0,
            selectedDays = setOf(5, 22),
            targetYearMonth = dec2026
        )
        assertEquals("IRREGULAR", irregularTwo.payScheduleType)
        assertEquals(3000.0, irregularTwo.estimatedMonthlyTotal, 0.01)

        // 3 days spaced 14 days apart -> BI_WEEKLY (3-paycheck month)
        val biWeeklyThree = FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
            sourceName = "Modine",
            perPaymentAmount = 2000.0,
            selectedDays = setOf(1, 15, 29),
            targetYearMonth = dec2026
        )
        assertEquals("BI_WEEKLY", biWeeklyThree.payScheduleType)
        assertEquals(6000.0, biWeeklyThree.estimatedMonthlyTotal, 0.01)

        // Standard semi-monthly 15th & 30th -> TWICE_MONTHLY
        val twiceMonthly = FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
            sourceName = "Salary",
            perPaymentAmount = 2500.0,
            selectedDays = setOf(15, 30),
            targetYearMonth = dec2026
        )
        assertEquals("TWICE_MONTHLY", twiceMonthly.payScheduleType)
        assertEquals("15,30", twiceMonthly.payDays)
        assertEquals(5000.0, twiceMonthly.estimatedMonthlyTotal, 0.01)

        // 3+ non-bi-weekly days selected -> IRREGULAR
        val irregularThree = FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
            sourceName = "Contract",
            perPaymentAmount = 900.0,
            selectedDays = setOf(3, 12, 27),
            targetYearMonth = dec2026
        )
        assertEquals("IRREGULAR", irregularThree.payScheduleType)
        assertEquals(2700.0, irregularThree.estimatedMonthlyTotal, 0.01)

        // Blank / $0 amount (contractor with varying days & amounts) -> IRREGULAR with $0 planned & no fixed paydays
        val contractorBlank = FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
            sourceName = "Contract",
            perPaymentAmount = 0.0,
            selectedDays = emptySet(),
            targetYearMonth = dec2026
        )
        assertEquals("IRREGULAR", contractorBlank.payScheduleType)
        assertEquals("", contractorBlank.payDays)
        assertEquals("", contractorBlank.anchorDate)
        assertEquals(0.0, contractorBlank.perPaycheckAmount, 0.01)
        assertEquals(0.0, contractorBlank.estimatedMonthlyTotal, 0.01)
        assertEquals("Contract", contractorBlank.sourceName)
    }
}
