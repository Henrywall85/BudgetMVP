package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeEngineTest {

    @Test
    fun mergeAll_preservesOfflineAddedTransactionsWhenOlderCloudSnapshotArrives() {
        val cloudTx = BudgetTransaction(id = "tx_cloud_1", merchant = "Costco", amount = 120.0, date = "2026-12-10")
        val offlineTx = BudgetTransaction(id = "tx_offline_2", merchant = "Tim Hortons", amount = 6.50, date = "2026-12-12")

        val pendingOps = listOf(
            PendingSyncOp(
                opKey = SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, "tx_offline_2"),
                entityType = SyncEntityType.TRANSACTION,
                entityId = "tx_offline_2",
                action = SyncAction.UPSERT,
                householdId = "h1"
            )
        )

        val merged = SyncMergeEngine.mergeAll(
            cloudIncome = emptyList(),
            cloudCategories = emptyList(),
            cloudItems = emptyList(),
            cloudTransactions = listOf(cloudTx),
            localIncome = emptyList(),
            localCategories = emptyList(),
            localItems = emptyList(),
            localTransactions = listOf(cloudTx, offlineTx),
            pendingOps = pendingOps
        )

        assertEquals(2, merged.transactions.size)
        assertTrue(merged.transactions.any { it.id == "tx_cloud_1" })
        assertTrue(merged.transactions.any { it.id == "tx_offline_2" && it.merchant == "Tim Hortons" })
    }

    @Test
    fun mergeAll_keepsOfflineEditOverStaleCloudVersionAndAcceptsOtherDeviceChanges() {
        val cloudOld = BudgetTransaction(id = "tx_1", merchant = "Old Name", amount = 10.0, date = "2026-12-10")
        val cloudFromSpouse = BudgetTransaction(id = "tx_spouse", merchant = "Groceries", amount = 85.0, date = "2026-12-11")
        val localEdited = BudgetTransaction(id = "tx_1", merchant = "Edited Offline", amount = 15.25, date = "2026-12-10")

        val pendingOps = listOf(
            PendingSyncOp(
                opKey = SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, "tx_1"),
                entityType = SyncEntityType.TRANSACTION,
                entityId = "tx_1",
                action = SyncAction.UPSERT,
                householdId = "h1"
            )
        )

        val merged = SyncMergeEngine.mergeAll(
            cloudIncome = emptyList(),
            cloudCategories = emptyList(),
            cloudItems = emptyList(),
            cloudTransactions = listOf(cloudOld, cloudFromSpouse),
            localIncome = emptyList(),
            localCategories = emptyList(),
            localItems = emptyList(),
            localTransactions = listOf(localEdited),
            pendingOps = pendingOps
        )

        assertEquals(2, merged.transactions.size)
        val mergedTx1 = merged.transactions.first { it.id == "tx_1" }
        assertEquals("Edited Offline", mergedTx1.merchant)
        assertEquals(15.25, mergedTx1.amount, 0.001)
        assertTrue(merged.transactions.any { it.id == "tx_spouse" })
    }

    @Test
    fun mergeAll_preventsOfflineDeletedItemFromResurrectingBeforeDeleteFlushes() {
        val cloudTx1 = BudgetTransaction(id = "tx_keep", merchant = "Rent", amount = 1500.0, date = "2026-12-01")
        val cloudTx2 = BudgetTransaction(id = "tx_deleted_offline", merchant = "Mistake", amount = 99.0, date = "2026-12-12")

        val pendingOps = listOf(
            PendingSyncOp(
                opKey = SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, "tx_deleted_offline"),
                entityType = SyncEntityType.TRANSACTION,
                entityId = "tx_deleted_offline",
                action = SyncAction.DELETE,
                householdId = "h1"
            )
        )

        val merged = SyncMergeEngine.mergeAll(
            cloudIncome = emptyList(),
            cloudCategories = emptyList(),
            cloudItems = emptyList(),
            cloudTransactions = listOf(cloudTx1, cloudTx2),
            localIncome = emptyList(),
            localCategories = emptyList(),
            localItems = emptyList(),
            localTransactions = listOf(cloudTx1),
            pendingOps = pendingOps
        )

        assertEquals(1, merged.transactions.size)
        assertEquals("tx_keep", merged.transactions.first().id)
        assertFalse(merged.transactions.any { it.id == "tx_deleted_offline" })
    }

    @Test
    fun mergeAll_preservesOfflineCreatedCategoryItemAndTransactionTogether() {
        val offlineCat = BudgetCategory(id = "cat_offline", householdId = "h1", monthYear = "2026-12", name = "Pets")
        val offlineItem = EnvelopeItem(id = "item_offline", householdId = "h1", monthYear = "2026-12", categoryId = "cat_offline", name = "Vet", targetAmount = 100.0)
        val offlineTx = BudgetTransaction(id = "tx_offline", householdId = "h1", itemId = "item_offline", merchant = "Animal Clinic", amount = 75.0, date = "2026-12-13")

        val pendingOps = listOf(
            PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.CATEGORY, offlineCat.id), SyncEntityType.CATEGORY, offlineCat.id, SyncAction.UPSERT, "h1"),
            PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.ITEM, offlineItem.id), SyncEntityType.ITEM, offlineItem.id, SyncAction.UPSERT, "h1"),
            PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, offlineTx.id), SyncEntityType.TRANSACTION, offlineTx.id, SyncAction.UPSERT, "h1")
        )

        val merged = SyncMergeEngine.mergeAll(
            cloudIncome = emptyList(),
            cloudCategories = emptyList(),
            cloudItems = emptyList(),
            cloudTransactions = emptyList(),
            localIncome = emptyList(),
            localCategories = listOf(offlineCat),
            localItems = listOf(offlineItem),
            localTransactions = listOf(offlineTx),
            pendingOps = pendingOps
        )

        assertEquals(1, merged.categories.size)
        assertEquals(1, merged.items.size)
        assertEquals(1, merged.transactions.size)
        assertEquals("item_offline", merged.transactions.first().itemId)
    }
}
