package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.*

/**
 * Pure merge helper for offline-first sync.
 *
 * When a Firebase snapshot arrives (either via real-time listener or manual pull),
 * any entity that still has an unsynced local PendingSyncOp in the Room outbox
 * MUST NOT be overwritten or erased by an older cloud snapshot:
 *  - Pending UPSERT: local Room copy wins (kept or added on top of cloud list).
 *  - Pending DELETE: excluded from the merged list so offline deletions don't resurrect.
 *  - All other records: cloud snapshot is authoritative (picking up spouse/other-device edits).
 */
object SyncMergeEngine {

    data class MergedDataset(
        val income: List<IncomeStream>,
        val categories: List<BudgetCategory>,
        val items: List<EnvelopeItem>,
        val transactions: List<BudgetTransaction>
    )

    fun opKey(entityType: String, entityId: String): String = "$entityType:$entityId"

    fun <T> mergeEntityList(
        cloudList: List<T>,
        localList: List<T>,
        pendingOps: List<PendingSyncOp>,
        entityType: String,
        idOf: (T) -> String
    ): List<T> {
        val opsForType = pendingOps.filter { it.entityType == entityType }
        if (opsForType.isEmpty()) return cloudList

        val pendingUpsertIds = opsForType
            .asSequence()
            .filter { it.action == SyncAction.UPSERT }
            .map { it.entityId }
            .toSet()
        val pendingDeleteIds = opsForType
            .asSequence()
            .filter { it.action == SyncAction.DELETE }
            .map { it.entityId }
            .toSet()

        val localById = localList.associateBy(idOf)
        val mergedById = LinkedHashMap<String, T>()

        // 1. Start from cloud records, omitting locally deleted ones
        for (cloudItem in cloudList) {
            val id = idOf(cloudItem)
            if (id in pendingDeleteIds) continue
            mergedById[id] = cloudItem
        }

        // 2. Overlay locally added or edited records that have not flushed to cloud yet
        for (id in pendingUpsertIds) {
            val localItem = localById[id]
            if (localItem != null) {
                mergedById[id] = localItem
            }
        }

        return mergedById.values.toList()
    }

    fun mergeAll(
        cloudIncome: List<IncomeStream>,
        cloudCategories: List<BudgetCategory>,
        cloudItems: List<EnvelopeItem>,
        cloudTransactions: List<BudgetTransaction>,
        localIncome: List<IncomeStream>,
        localCategories: List<BudgetCategory>,
        localItems: List<EnvelopeItem>,
        localTransactions: List<BudgetTransaction>,
        pendingOps: List<PendingSyncOp>
    ): MergedDataset {
        return MergedDataset(
            income = mergeEntityList(cloudIncome, localIncome, pendingOps, SyncEntityType.INCOME) { it.id },
            categories = mergeEntityList(cloudCategories, localCategories, pendingOps, SyncEntityType.CATEGORY) { it.id },
            items = mergeEntityList(cloudItems, localItems, pendingOps, SyncEntityType.ITEM) { it.id },
            transactions = mergeEntityList(cloudTransactions, localTransactions, pendingOps, SyncEntityType.TRANSACTION) { it.id }
        )
    }
}
