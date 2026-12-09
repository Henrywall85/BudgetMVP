package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.ReconcileStatus
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.data.UserProfile
import kotlin.math.abs

data class BankBalanceSummary(
    val hasEverReconciled: Boolean,
    val reconciledBalance: Double,
    val reconciledAt: String,
    val clearedNetDelta: Double,
    val unclearedNetDelta: Double,
    val clearedBalance: Double,
    val workingBalance: Double,
    val clearedCount: Int,
    val unclearedCount: Int,
    val reconciledCount: Int
)

object BankReconciler {

    fun signedAmount(tx: BudgetTransaction): Double {
        return if (tx.type == TransactionType.INCOME) tx.amount else -tx.amount
    }

    /**
     * Computes live checking account balances using YNAB-style checkpoint accounting:
     * - RECONCILED transactions are already baked into [UserProfile.reconciledBalance].
     * - CLEARED transactions represent posted bank items since the last reconciliation checkpoint.
     * - UNCLEARED transactions represent pending items not yet posted at the bank.
     */
    fun computeBalanceSummary(
        profile: UserProfile?,
        transactions: List<BudgetTransaction>
    ): BankBalanceSummary {
        val reconciledBal = profile?.reconciledBalance ?: 0.0
        val reconciledAt = profile?.reconciledAt.orEmpty()
        val hasReconciled = reconciledAt.isNotBlank()

        var clearedDelta = 0.0
        var unclearedDelta = 0.0
        var clearedCount = 0
        var unclearedCount = 0
        var reconciledCount = 0

        for (tx in transactions) {
            when (tx.reconcileStatus) {
                ReconcileStatus.RECONCILED -> reconciledCount++
                ReconcileStatus.CLEARED -> {
                    clearedDelta += signedAmount(tx)
                    clearedCount++
                }
                else -> {
                    unclearedDelta += signedAmount(tx)
                    unclearedCount++
                }
            }
        }

        val clearedBalance = reconciledBal + clearedDelta
        val workingBalance = clearedBalance + unclearedDelta

        return BankBalanceSummary(
            hasEverReconciled = hasReconciled,
            reconciledBalance = reconciledBal,
            reconciledAt = reconciledAt,
            clearedNetDelta = clearedDelta,
            unclearedNetDelta = unclearedDelta,
            clearedBalance = clearedBalance,
            workingBalance = workingBalance,
            clearedCount = clearedCount,
            unclearedCount = unclearedCount,
            reconciledCount = reconciledCount
        )
    }

    /**
     * Difference between the user's real bank balance and what BudgetQuest expects for cleared items.
     * Positive = real bank has MORE money than app (missing income or overstated expense).
     * Negative = real bank has LESS money than app (missing expense or overstated income).
     */
    fun computeDifference(actualBankBalance: Double, clearedBalance: Double): Double {
        val diff = actualBankBalance - clearedBalance
        return if (abs(diff) < 0.005) 0.0 else diff
    }

    fun isBalanced(difference: Double): Boolean = abs(difference) < 0.005
}
