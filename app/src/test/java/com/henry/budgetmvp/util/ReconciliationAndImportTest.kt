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
    fun reconcileSummary_pureSingleLedgerMathAndSmartUnclearedDetection() {
        val profile = UserProfile(
            userId = "u1",
            reconciledAt = "2026-12-01"
        )
        val txs = listOf(
            // Starting balance (+2500) + locked expense (-500) = 2000 reconciled
            BudgetTransaction(type = TransactionType.INCOME, amount = 2500.0, reconcileStatus = ReconcileStatus.RECONCILED, source = com.henry.budgetmvp.data.TransactionSource.STARTING_BALANCE),
            BudgetTransaction(type = TransactionType.EXPENSE, amount = 500.0, reconcileStatus = ReconcileStatus.RECONCILED),
            // Cleared since last reconcile (+1000 - 150 = +850) -> clearedBalance = 2850
            BudgetTransaction(type = TransactionType.INCOME, amount = 1000.0, reconcileStatus = ReconcileStatus.CLEARED),
            BudgetTransaction(type = TransactionType.EXPENSE, amount = 150.0, reconcileStatus = ReconcileStatus.CLEARED),
            // Uncleared pending (-45) -> workingBalance = 2805
            BudgetTransaction(type = TransactionType.EXPENSE, amount = 45.0, reconcileStatus = ReconcileStatus.UNCLEARED, approved = false)
        )

        val summary = BankReconciler.computeBalanceSummary(profile, txs)
        assertTrue(summary.hasEverReconciled)
        assertTrue(summary.hasStartingBalance)
        assertEquals(2000.0, summary.reconciledBalance, 0.001)
        assertEquals(2850.0, summary.clearedBalance, 0.001)
        assertEquals(2805.0, summary.workingBalance, 0.001)
        assertEquals(2, summary.clearedCount)
        assertEquals(1, summary.unclearedCount)
        assertEquals(2, summary.reconciledCount)
        assertEquals(1, summary.unapprovedCount)

        // Smart YNAB-style mismatch verdicts:
        assertEquals(ReconcileMatchVerdict.MATCHES_CLEARED, BankReconciler.classifyDiscrepancy(2850.0, summary))
        assertEquals(ReconcileMatchVerdict.DIFFERS_BY_UNCLEARED, BankReconciler.classifyDiscrepancy(2805.0, summary))
        assertEquals(ReconcileMatchVerdict.NEEDS_ADJUSTMENT, BankReconciler.classifyDiscrepancy(2825.0, summary))

        // Proof: locking CLEARED -> RECONCILED changes clearedBalance by EXACTLY $0.00!
        val lockedTxs = txs.map { if (it.reconcileStatus == ReconcileStatus.CLEARED) it.copy(reconcileStatus = ReconcileStatus.RECONCILED) else it }
        val lockedSummary = BankReconciler.computeBalanceSummary(profile, lockedTxs)
        assertEquals(2850.0, lockedSummary.clearedBalance, 0.001)
        assertEquals(2805.0, lockedSummary.workingBalance, 0.001)
    }

    @Test
    fun csvParser_parsesHeaderlessCanadianBankFormatAndFlagsDuplicates() {
        val csv = """
            12/05/2026,TIM HORTONS #1234,6.45,,1993.55
            12/04/2026,HYDRO ONE BILL,142.30,,2000.00
            12/01/2026,PAYROLL DEPOSIT,,2100.00,2142.30
        """.trimIndent()

        val existing = listOf(
            BudgetTransaction(
                date = "2026-12-05",
                amount = 6.45,
                type = TransactionType.EXPENSE,
                merchant = "Tim Hortons",
                reconcileStatus = ReconcileStatus.CLEARED
            )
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
            BudgetTransaction(
                date = "2026-11-05",
                amount = 6.45,
                type = TransactionType.EXPENSE,
                merchant = "Tim Hortons",
                reconcileStatus = ReconcileStatus.CLEARED
            )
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

    @Test
    fun statementMatcher_matchesManualEntryWithin10DaysAndApplies3DayCutoff() {
        val existingManual = BudgetTransaction(
            id = "tx_manual_coffee",
            date = "2026-12-02",
            amount = 8.50,
            type = TransactionType.EXPENSE,
            merchant = "Local Cafe",
            itemId = "env_coffee",
            reconcileStatus = ReconcileStatus.UNCLEARED
        )

        val csv = """
            Date,Description,Amount
            2026-12-06,"LOCAL CAFE POS #99",-8.50
            2026-11-28,"OLD STORE",-12.00
        """.trimIndent()

        // Last reconciled 2026-12-04 -> 3-day cutoff is 2026-12-01 (so Nov 28 is before cutoff!)
        val result = CsvStatementParser.parseCsv(
            csvContent = csv,
            existingTransactions = listOf(existingManual),
            lastReconciledAt = "2026-12-04"
        )

        val cafeRow = result.rows.first { it.merchant.contains("LOCAL CAFE") }
        assertEquals("tx_manual_coffee", cafeRow.matchedTransactionId)
        assertEquals("env_coffee", cafeRow.suggestedItemId)
        assertFalse(cafeRow.isProbableDuplicate)
        assertFalse(cafeRow.isBeforeReconciledCutoff)

        val oldRow = result.rows.first { it.merchant.contains("OLD STORE") }
        assertTrue(oldRow.isBeforeReconciledCutoff)
    }

    @Test
    fun payeeRule_renamesMerchantAndMatchesEnvelopeAcrossMonths() {
        val rule = com.henry.budgetmvp.data.PayeeRule(
            matchText = "corner bistro",
            matchOperator = "CONTAINS",
            cleanPayeeName = "Corner Bistro",
            defaultItemId = "old_nov_item_id",
            defaultItemName = "Dining Out",
            defaultCategoryName = "Food"
        )
        val decItems = listOf(
            EnvelopeItem(id = "new_dec_dining_id", name = "Dining Out")
        )

        val placement = MerchantCategorizer.suggestPlacement(
            merchant = "SQ *CORNER BISTRO #12 TORONTO",
            historyMap = emptyMap(),
            fallbackItems = decItems,
            payeeRules = listOf(rule)
        )
        assertEquals("Corner Bistro", placement.cleanPayeeName)
        assertEquals("new_dec_dining_id", placement.existingItemId)
    }

    @Test
    fun irregularIncome_hasNoFixedPaydaysAndUnlocksLoggedInvoicesInBudget() {
        val ym = java.time.YearMonth.of(2026, 12)
        val asBilledStream = com.henry.budgetmvp.data.IncomeStream(
            id = "inc_contract",
            sourceName = "Contract Billing",
            monthlyAmount = 0.0,
            payScheduleType = "IRREGULAR",
            anchorDate = "",
            payDays = ""
        )
        assertTrue(calculatePayDaysForMonth("IRREGULAR", "", "", ym).isEmpty())
        assertEquals(0.0, asBilledStream.getMonthlyGoalForMonth(ym), 0.001)
        assertEquals(1850.0, asBilledStream.getEffectiveMonthlyIncome(ym, receivedForStream = 1850.0), 0.001)

        val estimatedStream = asBilledStream.copy(monthlyAmount = 2000.0)
        assertEquals(2000.0, estimatedStream.getMonthlyGoalForMonth(ym), 0.001)
        assertEquals(2000.0, estimatedStream.getEffectiveMonthlyIncome(ym, receivedForStream = 1200.0), 0.001)
        assertEquals(2750.0, estimatedStream.getEffectiveMonthlyIncome(ym, receivedForStream = 2750.0), 0.001)
    }

    @Test
    fun bankNotificationParser_classifiesTelusBillReceiptAsExpenseNotIncome() {
        val telusReceipt = BankNotificationParser.parse(
            packageName = "com.google.android.gm",
            title = "TELUS",
            text = "Thank you! We received your payment of $95.40 for your Internet account."
        )
        assertNotNull(telusReceipt)
        assertEquals("EXPENSE", telusReceipt!!.type)
        assertEquals(95.40, telusReceipt.amount, 0.01)

        val telusBillDue = BankNotificationParser.parse(
            packageName = "com.google.android.gm",
            title = "TELUS",
            text = "Your amount due is $95.40 on Dec 28."
        )
        assertNotNull(telusBillDue)
        assertEquals("EXPENSE", telusBillDue!!.type)
        assertEquals(95.40, telusBillDue.amount, 0.01)

        val realIncome = BankNotificationParser.parse(
            packageName = "com.td",
            title = "Interac e-Transfer",
            text = "You received $250.00 from Alex Smith."
        )
        assertNotNull(realIncome)
        assertEquals("INCOME", realIncome!!.type)
        assertEquals(250.00, realIncome.amount, 0.01)
    }

    @Test
    fun csvAndMatcher_consumesDuplicatesOneToOneAndReadsEndingBalance() {
        val existingCoffee = BudgetTransaction(
            id = "tx_coffee_1",
            date = "2026-12-12",
            amount = 5.25,
            type = TransactionType.EXPENSE,
            merchant = "Tim Hortons",
            reconcileStatus = ReconcileStatus.RECONCILED
        )
        val existingGas = BudgetTransaction(
            id = "tx_prev_day",
            date = "2026-12-12",
            amount = 20.00,
            type = TransactionType.EXPENSE,
            merchant = "Tim Hortons",
            reconcileStatus = ReconcileStatus.RECONCILED
        )

        // Newest-first CSV with Balance column:
        // - Dec 13 Shell $20.00 (different merchant than Dec 12 Tim Hortons $20 -> MUST NOT be dup!)
        // - Two Dec 12 Tim Hortons $5.25 coffees when only 1 exists -> 1st is dup, 2nd is NOT dup!
        val csv = """
            Date,Description,Debit,Credit,Balance
            2026-12-13,SHELL OIL #104,20.00,,1480.00
            2026-12-12,TIM HORTONS #11,5.25,,1500.00
            2026-12-12,TIM HORTONS #11,5.25,,1505.25
        """.trimIndent()

        val result = CsvStatementParser.parseCsv(
            csvContent = csv,
            existingTransactions = listOf(existingCoffee, existingGas)
        )

        assertEquals(1480.00, result.detectedEndingBalance ?: -1.0, 0.001)
        val shellRow = result.rows.first { it.merchant.contains("Shell", ignoreCase = true) }
        assertFalse(shellRow.isProbableDuplicate)

        val coffeeRows = result.rows.filter { it.merchant.contains("Tim", ignoreCase = true) }
        assertEquals(2, coffeeRows.size)
        assertEquals(1, coffeeRows.count { it.isProbableDuplicate })
        assertEquals(1, coffeeRows.count { !it.isProbableDuplicate })
    }

    @Test
    fun notificationParser_parsesWholeDollarThousandsAndSingleDecimalAmounts() {
        val deposit = BankNotificationParser.parse(
            packageName = "com.td",
            title = "Direct Deposit",
            text = "Direct deposit of $1,500 received from Acme Corp."
        )
        assertNotNull(deposit)
        assertEquals(1500.0, deposit!!.amount, 0.001)
        assertEquals("INCOME", deposit.type)

        val small = BankNotificationParser.parse(
            packageName = "com.td",
            title = "Purchase Alert",
            text = "You spent $14.5 at Tim Hortons."
        )
        assertNotNull(small)
        assertEquals(14.5, small!!.amount, 0.001)
    }

    @Test
    fun csvParser_preservesDdMmYyyyConsistentlyAcrossWholeFile() {
        val csv = """
            Date,Description,Debit,Credit
            04/05/2026,TIM HORTONS,6.25,
            15/05/2026,COSTCO WHOLESALE,120.00,
        """.trimIndent()

        val result = CsvStatementParser.parseCsv(csv)
        assertEquals(2, result.rows.size)
        val tim = result.rows.first { it.merchant.contains("TIM HORTONS") }
        val costco = result.rows.first { it.merchant.contains("COSTCO") }
        assertEquals("2026-05-04", tim.date)
        assertEquals("2026-05-15", costco.date)
    }

    @Test
    fun pdfParser_handlesDecJanRolloverCanadianMerchantsAndEndingBalance() {
        val statementText = """
            Statement Period: Dec 15, 2025 - Jan 14, 2026
            Date Description Amount
            DEC 20 PETRO-CANADA #441 68.50
            DEC 28 AIR CANADA TICKET 420.00
            JAN 02 CANADA POST 14.95
            JAN 05 CANADA REVENUE AGENCY 310.00
            Closing Balance 1,245.60
        """.trimIndent()

        val result = PdfStatementParser.parseStatementText(statementText)
        assertEquals(4, result.rows.size)
        assertEquals(1245.60, result.detectedEndingBalance ?: -1.0, 0.001)

        val petro = result.rows.first { it.merchant.contains("PETRO", ignoreCase = true) }
        assertEquals("2025-12-20", petro.date)
        assertEquals(TransactionType.EXPENSE, petro.type)

        val airCan = result.rows.first { it.merchant.contains("AIR CANADA", ignoreCase = true) }
        assertEquals("2025-12-28", airCan.date)
        assertEquals(TransactionType.EXPENSE, airCan.type)

        val post = result.rows.first { it.merchant.contains("CANADA POST", ignoreCase = true) }
        assertEquals("2026-01-02", post.date)
        assertEquals(TransactionType.EXPENSE, post.type)

        val cra = result.rows.first { it.merchant.contains("CANADA REVENUE", ignoreCase = true) }
        assertEquals("2026-01-05", cra.date)
        assertEquals(TransactionType.INCOME, cra.type)
    }

    @Test
    fun notificationParser_ignoresSecondaryEmailReceiptsAndFixesStopwordMerchants() {
        // Secondary store/processor receipt emails from Gmail should be ignored
        val storeReceipt = BankNotificationParser.parse(
            packageName = "com.google.android.gm",
            title = "WinSport Order Receipt",
            text = "Elevate Order Receipt Email — Total paid $425.00 for your order."
        )
        assertNull(storeReceipt)

        val processorReceipt = BankNotificationParser.parse(
            packageName = "com.google.android.gm",
            title = "Receipt - Do Not Reply",
            text = "INTOUCH ESTORE WINSPORT purchase of $425.00"
        )
        assertNull(processorReceipt)

        // Primary bank/card email purchase notice should be KEPT with proper merchant (never "your")
        val cardNoticeWithMerchant = BankNotificationParser.parse(
            packageName = "com.google.android.gm",
            title = "PC® Mastercard® purchase notice",
            text = "A purchase of $425.00 was made from your card at INTOUCH ESTORE WINSPORT."
        )
        assertNotNull(cardNoticeWithMerchant)
        assertEquals(425.0, cardNoticeWithMerchant!!.amount, 0.001)
        assertEquals("EXPENSE", cardNoticeWithMerchant.type)
        assertEquals("INTOUCH ESTORE WINSPORT", cardNoticeWithMerchant.merchant)

        // Even without an "at <Merchant>" clause, never extract "your" as merchant
        val cardNoticeNoMerchant = BankNotificationParser.parse(
            packageName = "com.google.android.gm",
            title = "PC® Mastercard® purchase notice",
            text = "A purchase of $425.00 was authorized from your card ending 1234."
        )
        assertNotNull(cardNoticeNoMerchant)
        assertFalse(cardNoticeNoMerchant!!.merchant.equals("your", ignoreCase = true))
        assertEquals("PC Mastercard", cardNoticeNoMerchant.merchant)

        // Merchant quality scoring prefers real merchant over bank name or stopword
        assertTrue(
            BankNotificationParser.merchantQualityScore("INTOUCH ESTORE WINSPORT") >
                BankNotificationParser.merchantQualityScore("PC Mastercard")
        )
        assertTrue(
            BankNotificationParser.merchantQualityScore("PC Mastercard") >
                BankNotificationParser.merchantQualityScore("your")
        )
        assertEquals(0, BankNotificationParser.merchantQualityScore("view this email"))

        // Order confirmation containing "we sent you this email" + "no refunds" must NEVER become INCOME
        val orderConfWithBoilerplate = BankNotificationParser.parse(
            packageName = "com.google.android.gm",
            title = "WinSport Order Confirmation",
            text = "Click here to view this email in your browser. We sent you this confirmation for $425.00. No refunds."
        )
        assertNull(orderConfWithBoilerplate)

        // Purchase alert mentioning "non-refundable" must stay EXPENSE (not INCOME)
        val nonRefundablePurchase = BankNotificationParser.parse(
            packageName = "com.td",
            title = "TD Purchase Alert",
            text = "Purchase of $425.00 at WinSport (non-refundable). We sent you this alert."
        )
        assertNotNull(nonRefundablePurchase)
        assertEquals("EXPENSE", nonRefundablePurchase!!.type)
        assertEquals("WinSport", nonRefundablePurchase.merchant)

        // Genuine income deposits MUST still classify as INCOME
        val eTransferIn = BankNotificationParser.parse(
            packageName = "com.google.android.gm",
            title = "Interac e-Transfer",
            text = "Alex Smith sent you $150.00 via Interac e-Transfer."
        )
        assertNotNull(eTransferIn)
        assertEquals("INCOME", eTransferIn!!.type)
        assertEquals(150.0, eTransferIn.amount, 0.001)

        val refundIssued = BankNotificationParser.parse(
            packageName = "com.td",
            title = "TD Credit Alert",
            text = "A refund of $45.00 from Amazon has been refunded to your card."
        )
        assertNotNull(refundIssued)
        assertEquals("INCOME", refundIssued!!.type)
    }
}
