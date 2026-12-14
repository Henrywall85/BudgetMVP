package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.ReconcileStatus
import com.henry.budgetmvp.data.TransactionSource
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * YNAB-inspired statement import matching engine:
 * 1. 10-day auto-matching against existing UNCLEARED / manual transactions of the same type & amount
 *    so importing a bank PDF merges with your manual entry (preserving your category & upgrading to CLEARED).
 * 2. Exact duplicate detection against already-CLEARED / RECONCILED transactions within ±1 day.
 * 3. 3-day reconciled date cutoff (YNAB's RECONCILED_DATE_OVERLAP_DAYS = 3) so re-importing overlapping
 *    monthly statements automatically unchecks older already-reconciled rows.
 */
object StatementMatcher {

    const val MATCH_WINDOW_DAYS = 10L
    const val DUPLICATE_WINDOW_DAYS = 1L
    const val RECONCILED_DATE_OVERLAP_DAYS = 3L

    fun annotateRows(
        rows: List<ParsedCsvTransaction>,
        existingTransactions: List<BudgetTransaction>,
        lastReconciledAt: String = ""
    ): List<ParsedCsvTransaction> {
        val cutoffDate = parseIsoSafe(lastReconciledAt)?.minusDays(RECONCILED_DATE_OVERLAP_DAYS)
        val claimedManualIds = mutableSetOf<String>()
        val claimedClearedIds = mutableSetOf<String>()

        return rows.map { row ->
            val rowDate = parseIsoSafe(row.date)

            // 1. Check 3-day reconciled date cutoff
            val beforeCutoff = cutoffDate != null && rowDate != null && rowDate.isBefore(cutoffDate)

            // 2. Try 10-day auto-match against an existing UNCLEARED or MANUAL/NOTIFICATION transaction
            var matchedTx: BudgetTransaction? = null
            if (rowDate != null) {
                matchedTx = existingTransactions
                    .asSequence()
                    .filter { tx ->
                        tx.id !in claimedManualIds &&
                            tx.type == row.type &&
                            abs(tx.amount - row.amount) <= 0.01 &&
                            tx.reconcileStatus == ReconcileStatus.UNCLEARED &&
                            tx.source != TransactionSource.STARTING_BALANCE &&
                            tx.source != TransactionSource.ADJUSTMENT
                    }
                    .mapNotNull { tx ->
                        val txDate = parseIsoSafe(tx.date) ?: return@mapNotNull null
                        val dayDiff = abs(ChronoUnit.DAYS.between(rowDate, txDate))
                        if (dayDiff <= MATCH_WINDOW_DAYS) tx to dayDiff else null
                    }
                    .minByOrNull { it.second }
                    ?.first
            }

            if (matchedTx != null) {
                claimedManualIds.add(matchedTx.id)
                val label = "${matchedTx.merchant.ifBlank { "Manual entry" }} (${matchedTx.date})"
                return@map row.copy(
                    matchedTransactionId = matchedTx.id,
                    matchedTransactionLabel = label,
                    isProbableDuplicate = false, // It's a merge-match, NOT a duplicate to skip!
                    isBeforeReconciledCutoff = beforeCutoff,
                    suggestedItemId = matchedTx.itemId ?: row.suggestedItemId
                )
            }

            // 3. 1-to-1 probable duplicate check against already-CLEARED or RECONCILED transactions:
            //    - Same exact date + same amount: consumes one matching cleared/reconciled row.
            //    - ±1 day + same amount: only treated as a duplicate when merchant names actually overlap
            //      (prevents suppressing e.g. $20 at Shell today after $20 at Tim Hortons yesterday).
            val rowMerchantKey = RecurringBillDetector.normalizeMerchantKey(row.rawBankMerchant.ifBlank { row.merchant })
            val dupCandidate = if (rowDate != null) {
                existingTransactions
                    .asSequence()
                    .filter { tx ->
                        tx.id !in claimedClearedIds &&
                            tx.type == row.type &&
                            abs(tx.amount - row.amount) <= 0.01 &&
                            tx.reconcileStatus != ReconcileStatus.UNCLEARED &&
                            !TransactionSource.isBalanceOnly(tx)
                    }
                    .mapNotNull { tx ->
                        val txDate = parseIsoSafe(tx.date) ?: return@mapNotNull null
                        val dayDiff = abs(ChronoUnit.DAYS.between(rowDate, txDate))
                        if (dayDiff > DUPLICATE_WINDOW_DAYS) return@mapNotNull null
                        val txKey = RecurringBillDetector.normalizeMerchantKey(tx.merchant)
                        val merchantsMatch = merchantsOverlap(rowMerchantKey, txKey)
                        if (dayDiff == 0L || merchantsMatch) {
                            Triple(tx, dayDiff, if (merchantsMatch) 0 else 1)
                        } else null
                    }
                    .sortedWith(compareBy<Triple<BudgetTransaction, Long, Int>> { it.third }.thenBy { it.second })
                    .firstOrNull()
                    ?.first
            } else null

            if (dupCandidate != null) {
                claimedClearedIds.add(dupCandidate.id)
            }

            row.copy(
                matchedTransactionId = null,
                matchedTransactionLabel = null,
                isProbableDuplicate = dupCandidate != null,
                isBeforeReconciledCutoff = beforeCutoff
            )
        }
    }

    private fun merchantsOverlap(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        if (a == b || a.contains(b) || b.contains(a)) return true
        val tokensA = a.split(" ").filter { it.length >= 3 }.toSet()
        val tokensB = b.split(" ").filter { it.length >= 3 }.toSet()
        return tokensA.isNotEmpty() && tokensB.isNotEmpty() && tokensA.any { it in tokensB }
    }

    private fun parseIsoSafe(raw: String): LocalDate? {
        if (raw.isBlank()) return null
        return try {
            LocalDate.parse(raw.trim().take(10))
        } catch (_: Exception) {
            null
        }
    }
}
