package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.ReconcileStatus
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.data.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconciliationAndImportTest {

    @Test
    fun reconcileSummary_ignoresReconciledTxAndSeparatesClearedVsUncleared() {
        val profile = UserProfile(
            userId = "u1",
            reconciledBalance = 2000.0,
            reconciledAt = "2026-12-01"
        )
        val txs = listOf(
            // Already baked into reconciledBalance — must NOT be counted again
            BudgetTransaction(type = TransactionType.EXPENSE, amount = 500.0, reconcileStatus = ReconcileStatus.RECONCILED),
            // Cleared since last checkpoint (+1000 - 150 = +850)
            BudgetTransaction(type = TransactionType.INCOME, amount = 1000.0, reconcileStatus = ReconcileStatus.CLEARED),
            BudgetTransaction(type = TransactionType.EXPENSE, amount = 150.0, reconcileStatus = ReconcileStatus.CLEARED),
            // Uncleared pending (-45)
            BudgetTransaction(type = TransactionType.EXPENSE, amount = 45.0, reconcileStatus = ReconcileStatus.UNCLEARED)
        )

        val summary = BankReconciler.computeBalanceSummary(profile, txs)
        assertTrue(summary.hasEverReconciled)
        assertEquals(2850.0, summary.clearedBalance, 0.001)
        assertEquals(2805.0, summary.workingBalance, 0.001)
        assertEquals(2, summary.clearedCount)
        assertEquals(1, summary.unclearedCount)
        assertEquals(1, summary.reconciledCount)
        assertTrue(BankReconciler.isBalanced(BankReconciler.computeDifference(2850.0, summary.clearedBalance)))
        assertEquals(-25.0, BankReconciler.computeDifference(2825.0, summary.clearedBalance), 0.001)
    }

    @Test
    fun csvParser_parsesHeaderlessCanadianBankFormatAndFlagsDuplicates() {
        val csv = """
            12/05/2026,TIM HORTONS #1234,6.45,,1993.55
            12/04/2026,HYDRO ONE BILL,142.30,,2000.00
            12/01/2026,PAYROLL DEPOSIT,,2100.00,2142.30
        """.trimIndent()

        val existing = listOf(
            BudgetTransaction(date = "2026-12-05", amount = 6.45, type = TransactionType.EXPENSE, merchant = "Tim Hortons")
        )
        val items = listOf(
            EnvelopeItem(id = "env_hydro", name = "Hydro")
        )

        val result = CsvStatementParser.parseCsv(csv, existing, items)
        assertEquals(3, result.rows.size)
        assertEquals(0, result.skippedRows)

        val tim = result.rows.first { it.merchant.contains("TIM HORTONS") }
        assertEquals("2026-12-05", tim.date)
        assertEquals(6.45, tim.amount, 0.001)
        assertEquals(TransactionType.EXPENSE, tim.type)
        assertTrue(tim.isProbableDuplicate)

        val hydro = result.rows.first { it.merchant.contains("HYDRO") }
        assertFalse(hydro.isProbableDuplicate)
        assertEquals("env_hydro", hydro.suggestedItemId)

        val payroll = result.rows.first { it.merchant.contains("PAYROLL") }
        assertEquals(TransactionType.INCOME, payroll.type)
        assertEquals(2100.0, payroll.amount, 0.001)
    }

    @Test
    fun csvParser_parsesQuotedStandardAmountCsv() {
        val csv = """
            Date,Description,Amount
            2026-12-08,"Costco Wholesale, Store #12",-189.42
            2026-12-07,"Client Refund",45.00
        """.trimIndent()

        val result = CsvStatementParser.parseCsv(csv)
        assertEquals(2, result.rows.size)
        assertEquals("Costco Wholesale, Store #12", result.rows[0].merchant)
        assertEquals(189.42, result.rows[0].amount, 0.001)
        assertEquals(TransactionType.EXPENSE, result.rows[0].type)
        assertEquals(TransactionType.INCOME, result.rows[1].type)
    }

    @Test
    fun notificationParser_parsesPurchaseAndDepositAndIgnoresOtp() {
        val purchase = BankNotificationParser.parse(
            packageName = "com.td",
            title = "TD Purchase Alert",
            text = "You spent $24.75 at Starbucks on your card ending 4421."
        )
        assertNotNull(purchase)
        assertEquals(24.75, purchase!!.amount, 0.001)
        assertEquals("EXPENSE", purchase.type)
        assertEquals("Starbucks", purchase.merchant)

        val deposit = BankNotificationParser.parse(
            packageName = "com.rbc.mobile.android",
            title = "Interac e-Transfer",
            text = "You received $150.00 from Alex Smith."
        )
        assertNotNull(deposit)
        assertEquals(150.0, deposit!!.amount, 0.001)
        assertEquals("INCOME", deposit.type)
        assertEquals("Alex Smith", deposit.merchant)

        val otp = BankNotificationParser.parse(
            packageName = "com.td",
            title = "Security Code",
            text = "Your one-time verification code is 482910. Never share it."
        )
        assertNull(otp)
    }

    @Test
    fun pdfParser_usesRunningBalanceToProveDebitVsCreditAndHandlesSameDayRows() {
        val statementText = """
            TD Canada Trust - Every Day Chequing Account
            Statement Period: Nov 01, 2026 - Nov 30, 2026
            Date Description Withdrawals Deposits Balance
            Opening Balance 2,000.00
            NOV 02 HYDRO ONE NETWORKS 142.30 1,857.70
            NOV 05 ACME CORP PAY 2,100.00 3,957.70
            TIM HORTONS #4421 6.45 3,951.25
            NOV 12 COSTCO WHOLESALE 189.42 3,761.83
            Closing Balance 3,761.83
        """.trimIndent()

        val existing = listOf(
            BudgetTransaction(date = "2026-11-05", amount = 6.45, type = TransactionType.EXPENSE, merchant = "Tim Hortons")
        )
        val items = listOf(
            EnvelopeItem(id = "env_hydro", name = "Hydro")
        )

        val result = PdfStatementParser.parseStatementText(
            rawText = statementText,
            existingTransactions = existing,
            envelopeItems = items
        )

        assertEquals(4, result.rows.size)

        val hydro = result.rows.first { it.merchant.contains("HYDRO") }
        assertEquals("2026-11-02", hydro.date)
        assertEquals(142.30, hydro.amount, 0.001)
        assertEquals(TransactionType.EXPENSE, hydro.type)
        assertEquals("env_hydro", hydro.suggestedItemId)

        // ACME CORP PAY has no "deposit" keyword, yet running balance jumped +2100 -> proven INCOME!
        val pay = result.rows.first { it.merchant.contains("ACME") }
        assertEquals("2026-11-05", pay.date)
        assertEquals(2100.00, pay.amount, 0.001)
        assertEquals(TransactionType.INCOME, pay.type)

        // Same-day continuation row inherited NOV 05 and flagged duplicate!
        val tim = result.rows.first { it.merchant.contains("TIM HORTONS") }
        assertEquals("2026-11-05", tim.date)
        assertEquals(6.45, tim.amount, 0.001)
        assertEquals(TransactionType.EXPENSE, tim.type)
        assertTrue(tim.isProbableDuplicate)

        val costco = result.rows.first { it.merchant.contains("COSTCO") }
        assertEquals("2026-11-12", costco.date)
        assertEquals(189.42, costco.amount, 0.001)
        assertEquals(TransactionType.EXPENSE, costco.type)
    }

    @Test
    fun pdfParser_handlesCreditCardSingleAmountStatement() {
        val ccText = """
            Visa Statement Date: Dec 01, 2026
            15 Nov 16 Nov NETFLIX.COM 20.99
            18 Nov 19 Nov AMAZON REFUND 35.50 CR
        """.trimIndent()

        val result = PdfStatementParser.parseStatementText(ccText)
        assertEquals(2, result.rows.size)

        val netflix = result.rows.first { it.merchant.contains("NETFLIX") }
        assertEquals("2026-11-15", netflix.date)
        assertEquals(20.99, netflix.amount, 0.001)
        assertEquals(TransactionType.EXPENSE, netflix.type)

        val refund = result.rows.first { it.merchant.contains("AMAZON") }
        assertEquals("2026-11-18", refund.date)
        assertEquals(35.50, refund.amount, 0.001)
        assertEquals(TransactionType.INCOME, refund.type)
    }

    @Test
    fun merchantCategorizer_matchesRealBankMerchantsToUserEnvelopes() {
        val categories = listOf(
            com.henry.budgetmvp.data.CategoryWithItems(
                category = com.henry.budgetmvp.data.BudgetCategory(id = "c_food", name = "Food"),
                items = listOf(
                    EnvelopeItem(id = "e_groc", categoryId = "c_food", name = "Groceries", targetAmount = 600.0),
                    EnvelopeItem(id = "e_dine", categoryId = "c_food", name = "Dining Out", targetAmount = 150.0)
                )
            ),
            com.henry.budgetmvp.data.CategoryWithItems(
                category = com.henry.budgetmvp.data.BudgetCategory(id = "c_auto", name = "Auto"),
                items = listOf(
                    EnvelopeItem(id = "e_gas", categoryId = "c_auto", name = "Gas", targetAmount = 200.0)
                )
            ),
            com.henry.budgetmvp.data.CategoryWithItems(
                category = com.henry.budgetmvp.data.BudgetCategory(id = "c_util", name = "Utilities"),
                items = listOf(
                    EnvelopeItem(id = "e_net", categoryId = "c_util", name = "Internet", targetAmount = 90.0),
                    EnvelopeItem(id = "e_hydro", categoryId = "c_util", name = "Hydro", targetAmount = 120.0)
                )
            )
        )

        assertEquals("e_groc", MerchantCategorizer.suggestEnvelopeItemId("LOBLAWS #1042 TORONTO", emptyMap(), categories))
        assertEquals("e_groc", MerchantCategorizer.suggestEnvelopeItemId("COSTCO WHOLESALE W123", emptyMap(), categories))
        assertEquals("e_dine", MerchantCategorizer.suggestEnvelopeItemId("TIM HORTONS #4421", emptyMap(), categories))
        assertEquals("e_gas", MerchantCategorizer.suggestEnvelopeItemId("PETRO-CANADA 44912", emptyMap(), categories))
        assertEquals("e_net", MerchantCategorizer.suggestEnvelopeItemId("ROGERS WIRELESS BILL", emptyMap(), categories))
        assertEquals("e_hydro", MerchantCategorizer.suggestEnvelopeItemId("HYDRO ONE NETWORKS", emptyMap(), categories))
    }

    @Test
    fun merchantCategorizer_suggestsAutoCreateCategoryAndItemWhenBudgetIsEmpty() {
        val grocery = MerchantCategorizer.suggestPlacement("LOBLAWS #1042", emptyMap(), emptyList())
        assertNull(grocery.existingItemId)
        assertEquals("Food", grocery.suggestedCategoryName)
        assertEquals("Groceries", grocery.suggestedItemName)

        val gas = MerchantCategorizer.suggestPlacement("PETRO-CANADA 4412", emptyMap(), emptyList())
        assertEquals("Auto", gas.suggestedCategoryName)
        assertEquals("Gas", gas.suggestedItemName)

        val unknown = MerchantCategorizer.suggestPlacement("JANE DOE E-TRANSFER", emptyMap(), emptyList())
        assertEquals("Other", unknown.suggestedCategoryName)
        assertEquals("Miscellaneous", unknown.suggestedItemName)
    }
}
