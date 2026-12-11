package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.ReconcileStatus
import com.henry.budgetmvp.data.TransactionSource
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.data.UserProfile
import kotlin.math.abs

enum class ReconcileMatchVerdict {
    MATCHES_CLEARED,
    DIFFERS_BY_UNCLEARED,
    NEEDS_ADJUSTMENT
}

data class BankBalanceSummary(
    val hasEverReconciled: Boolean,
    val hasStartingBalance: Boolean,
    val reconciledBalance: Double, // Sum of all LOCKED (RECONCILED) transactions
    val reconciledAt: String,
    val clearedNetDelta: Double, // Sum of CLEARED (not yet locked) transactions
    val unclearedNetDelta: Double, // Sum of UNCLEARED (pending) transactions
    val clearedBalance: Double, // Pure ledger sum: RECONCILED + CLEARED (matches YNAB)
    val workingBalance: Double, // Pure ledger sum: clearedBalance + unclearedNetDelta
    val clearedCount: Int,
    val unclearedCount: Int,
    val reconciledCount: Int,
    val unapprovedCount: Int
)

object BankReconciler {

    fun signedAmount(tx: BudgetTransaction): Double {
        return if (tx.type == TransactionType.INCOME) tx.amount else -tx.amount
    }

    /**
     * Pure single-ledger balance calculation matching YNAB's accountCalculation model:
     * - clearedBalance = sum of ALL RECONCILED + CLEARED transactions (including Starting Balance & Adjustments).
     * - unclearedNetDelta = sum of ALL UNCLEARED (pending) transactions.
     * - workingBalance = clearedBalance + unclearedNetDelta.
     *
     * Because there is no separate checkpoint number outside the ledger, flipping a transaction
     * from CLEARED -> RECONCILED never alters clearedBalance by even $0.01.
     */
    fun computeBalanceSummary(
        profile: UserProfile?,
        transactions: List<BudgetTransaction>
    ): BankBalanceSummary {
        val reconciledAt = profile?.reconciledAt.orEmpty()
        val hasReconciled = reconciledAt.isNotBlank() || transactions.any { it.reconcileStatus == ReconcileStatus.RECONCILED }
        val hasStartingBalance = transactions.any { it.source == TransactionSource.STARTING_BALANCE }

        var reconciledTotal = 0.0
        var clearedOnlyTotal = 0.0
        var unclearedTotal = 0.0
        var clearedCount = 0
        var unclearedCount = 0
        var reconciledCount = 0
        var unapprovedCount = 0

        for (tx in transactions) {
            if (!tx.approved) unapprovedCount++
            when (tx.reconcileStatus) {
                ReconcileStatus.RECONCILED -> {
                    reconciledTotal += signedAmount(tx)
                    reconciledCount++
                }
                ReconcileStatus.CLEARED -> {
                    clearedOnlyTotal += signedAmount(tx)
                    clearedCount++
                }
                else -> {
                    unclearedTotal += signedAmount(tx)
                    unclearedCount++
                }
            }
        }

        val clearedBalance = reconciledTotal + clearedOnlyTotal
        val workingBalance = clearedBalance + unclearedTotal

        return BankBalanceSummary(
            hasEverReconciled = hasReconciled,
            hasStartingBalance = hasStartingBalance,
            reconciledBalance = reconciledTotal,
            reconciledAt = reconciledAt,
            clearedNetDelta = clearedOnlyTotal,
            unclearedNetDelta = unclearedTotal,
            clearedBalance = clearedBalance,
            workingBalance = workingBalance,
            clearedCount = clearedCount,
            unclearedCount = unclearedCount,
            reconciledCount = reconciledCount,
            unapprovedCount = unapprovedCount
        )
    }

    /**
     * Difference between the user's real bank balance and BudgetQuest's Cleared Balance.
     * Positive = real bank has MORE money than app (missing income or overstated expense).
     * Negative = real bank has LESS money than app (missing expense or overstated income).
     */
    fun computeDifference(actualBankBalance: Double, clearedBalance: Double): Double {
        val diff = actualBankBalance - clearedBalance
        return if (abs(diff) < 0.005) 0.0 else diff
    }

    fun isBalanced(difference: Double): Boolean = abs(difference) < 0.005

    /**
     * YNAB-style smart discrepancy detector:
     * Distinguishes exact cleared match vs. difference explained completely by uncleared/pending items
     * vs. a genuine discrepancy requiring either checking items or an adjustment transaction.
     */
    fun classifyDiscrepancy(
        actualBankBalance: Double,
        summary: BankBalanceSummary
    ): ReconcileMatchVerdict {
        val diffFromCleared = computeDifference(actualBankBalance, summary.clearedBalance)
        if (isBalanced(diffFromCleared)) return ReconcileMatchVerdict.MATCHES_CLEARED

        if (summary.unclearedCount > 0) {
            val diffFromWorking = computeDifference(actualBankBalance, summary.workingBalance)
            if (isBalanced(diffFromWorking)) {
                return ReconcileMatchVerdict.DIFFERS_BY_UNCLEARED
            }
        }
        return ReconcileMatchVerdict.NEEDS_ADJUSTMENT
    }
}
