package com.henry.budgetmvp.repository

import android.content.Context
import com.henry.budgetmvp.data.*
import com.henry.budgetmvp.util.NetworkChecker
import com.henry.budgetmvp.util.SyncMergeEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

class BudgetRepository @Inject constructor(
    private val context: Context,
    private val dao: BudgetDao,
    private val firestore: FirestoreSyncManager,
) {
    private val syncMutex = Mutex()

    fun isNetworkAvailable(): Boolean = NetworkChecker.isNetworkAvailable(context)

    fun observePendingSyncCount(): Flow<Int> = dao.observePendingSyncCount()

    private suspend fun queuePendingOp(
        entityType: String,
        entityId: String,
        action: String,
        householdId: String
    ) {
        if (entityId.isBlank()) return
        dao.upsertPendingSyncOp(
            PendingSyncOp(
                opKey = SyncMergeEngine.opKey(entityType, entityId),
                entityType = entityType,
                entityId = entityId,
                action = action,
                householdId = householdId,
                createdAtMillis = System.currentTimeMillis()
            )
        )
    }

    private suspend fun clearPendingOp(entityType: String, entityId: String) {
        if (entityId.isBlank()) return
        dao.deletePendingSyncOp(SyncMergeEngine.opKey(entityType, entityId))
    }

    // --- User Profile ---
    suspend fun getUserProfile(userId: String): UserProfile? {
        return dao.getUserProfile(userId) ?: firestore.getUserProfile(userId)
    }

    suspend fun upsertUserProfile(profile: UserProfile): SyncResult {
        return try {
            syncMutex.withLock {
                dao.upsertUserProfile(profile)
                queuePendingOp(SyncEntityType.PROFILE, profile.userId, SyncAction.UPSERT, profile.householdId)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveUserProfile(profile)
                syncMutex.withLock { clearPendingOp(SyncEntityType.PROFILE, profile.userId) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    // --- Household & Invites ---
    suspend fun getHouseholdMembers(householdId: String): List<UserProfile> {
        return firestore.getHouseholdMembers(householdId)
    }

    suspend fun sendInvite(invite: HouseholdInvite) {
        firestore.sendInvite(invite)
    }

    suspend fun getPendingInvitesForEmail(email: String): List<HouseholdInvite> {
        return firestore.getPendingInvitesForEmail(email)
    }

    suspend fun updateInviteStatus(inviteId: String, status: String) {
        firestore.updateInviteStatus(inviteId, status)
    }

    // --- Sync Operations ---
    fun listenToRealtimeData(householdId: String, userId: String): Flow<Map<String, List<Any>>> {
        return firestore.listenToRealtimeData(householdId, userId)
    }

    suspend fun fetchAllDataFromCloud(householdId: String, userId: String): Map<String, List<Any>> {
        return withTimeout(15.seconds) {
            firestore.fetchAllData(householdId, userId)
        }
    }

    suspend fun syncAllLocalData(
        income: List<IncomeStream>,
        categories: List<BudgetCategory>,
        items: List<EnvelopeItem>,
        transactions: List<BudgetTransaction>
    ) {
        dao.syncAllData(income, categories, items, transactions)
    }

    suspend fun replaceLocalDataWithCloudData(
        householdId: String,
        income: List<IncomeStream>,
        categories: List<BudgetCategory>,
        items: List<EnvelopeItem>,
        transactions: List<BudgetTransaction>
    ) = syncMutex.withLock {
        val pendingOps = dao.getPendingSyncOpsForHousehold(householdId)
        if (pendingOps.isEmpty()) {
            dao.replaceLocalDataWithCloudData(householdId, income, categories, items, transactions)
            return@withLock
        }

        // Preserve any unsynced local additions/edits and honor any unsynced local deletions
        // so incoming Firebase snapshots can NEVER overwrite offline changes before they flush.
        val localIncome = dao.getAllLocalIncomeStreamsRaw().filter { it.householdId == householdId || it.householdId.isBlank() }
        val localCategories = dao.getAllLocalCategoriesRaw().filter { it.householdId == householdId || it.householdId.isBlank() }
        val localItems = dao.getAllLocalEnvelopeItemsRaw().filter { it.householdId == householdId || it.householdId.isBlank() }
        val localTransactions = dao.getAllLocalTransactionsRaw().filter { it.householdId == householdId || it.householdId.isBlank() }

        val merged = SyncMergeEngine.mergeAll(
            cloudIncome = income,
            cloudCategories = categories,
            cloudItems = items,
            cloudTransactions = transactions,
            localIncome = localIncome,
            localCategories = localCategories,
            localItems = localItems,
            localTransactions = localTransactions,
            pendingOps = pendingOps
        )
        dao.replaceLocalDataWithCloudData(
            householdId = householdId,
            income = merged.income,
            categories = merged.categories,
            items = merged.items,
            transactions = merged.transactions
        )
    }

    /**
     * Flushes all queued offline additions, edits, and deletions to Firebase in dependency-safe order.
     * Returns the number of queued operations successfully pushed to Firebase.
     */
    suspend fun flushPendingSyncOps(
        householdId: String,
        userId: String,
        currentMonth: String
    ): Int = syncMutex.withLock {
        if (!NetworkChecker.isNetworkAvailable(context)) return@withLock 0

        val ops = dao.getPendingSyncOpsForHousehold(householdId)
        if (ops.isEmpty()) return@withLock 0

        var syncedCount = 0
        val upserts = ops.filter { it.action == SyncAction.UPSERT }
        val deletes = ops.filter { it.action == SyncAction.DELETE }

        val localIncomeById = dao.getAllLocalIncomeStreamsRaw().associateBy { it.id }
        val localCatsById = dao.getAllLocalCategoriesRaw().associateBy { it.id }
        val localItemsById = dao.getAllLocalEnvelopeItemsRaw().associateBy { it.id }
        val localTxsById = dao.getAllLocalTransactionsRaw().associateBy { it.id }
        val localRulesById = dao.getPayeeRulesSync(householdId).associateBy { it.id }

        // 1. PROFILE upserts
        for (op in upserts.filter { it.entityType == SyncEntityType.PROFILE }) {
            val profile = dao.getUserProfile(op.entityId)
            if (profile == null) {
                dao.deletePendingSyncOp(op.opKey)
                continue
            }
            try {
                firestore.saveUserProfile(profile)
                dao.deletePendingSyncOp(op.opKey)
                syncedCount++
            } catch (_: Exception) {}
        }

        // 2. INCOME upserts
        for (op in upserts.filter { it.entityType == SyncEntityType.INCOME }) {
            val stream = localIncomeById[op.entityId]
            if (stream == null) {
                dao.deletePendingSyncOp(op.opKey)
                continue
            }
            val normalized = stream.copy(
                householdId = stream.householdId.ifEmpty { householdId },
                userId = stream.userId.ifEmpty { userId },
                monthYear = stream.monthYear.ifEmpty { currentMonth }
            )
            try {
                firestore.saveIncomeStream(normalized)
                dao.deletePendingSyncOp(op.opKey)
                syncedCount++
            } catch (_: Exception) {}
        }

        // 3. CATEGORY upserts (must precede ITEM upserts)
        for (op in upserts.filter { it.entityType == SyncEntityType.CATEGORY }) {
            val cat = localCatsById[op.entityId]
            if (cat == null) {
                dao.deletePendingSyncOp(op.opKey)
                continue
            }
            val normalized = cat.copy(
                householdId = cat.householdId.ifEmpty { householdId },
                userId = cat.userId.ifEmpty { userId },
                monthYear = cat.monthYear.ifEmpty { currentMonth }
            )
            try {
                firestore.saveCategory(normalized)
                dao.deletePendingSyncOp(op.opKey)
                syncedCount++
            } catch (_: Exception) {}
        }

        // 4. ITEM upserts (must precede TRANSACTION upserts)
        for (op in upserts.filter { it.entityType == SyncEntityType.ITEM }) {
            val item = localItemsById[op.entityId]
            if (item == null) {
                dao.deletePendingSyncOp(op.opKey)
                continue
            }
            val normalized = item.copy(
                householdId = item.householdId.ifEmpty { householdId },
                userId = item.userId.ifEmpty { userId },
                monthYear = item.monthYear.ifEmpty { currentMonth }
            )
            try {
                firestore.saveEnvelopeItem(normalized)
                dao.deletePendingSyncOp(op.opKey)
                syncedCount++
            } catch (_: Exception) {}
        }

        // 5. TRANSACTION upserts (atomic batch push)
        val txUpsertOps = upserts.filter { it.entityType == SyncEntityType.TRANSACTION }
        if (txUpsertOps.isNotEmpty()) {
            val missingOpKeys = mutableListOf<String>()
            val txsToPush = mutableListOf<Pair<PendingSyncOp, BudgetTransaction>>()
            for (op in txUpsertOps) {
                val tx = localTxsById[op.entityId]
                if (tx == null) {
                    missingOpKeys.add(op.opKey)
                } else {
                    txsToPush.add(
                        op to tx.copy(
                            householdId = tx.householdId.ifEmpty { householdId },
                            userId = tx.userId.ifEmpty { userId }
                        )
                    )
                }
            }
            if (missingOpKeys.isNotEmpty()) {
                dao.deletePendingSyncOpsSafely(missingOpKeys)
            }
            if (txsToPush.isNotEmpty()) {
                try {
                    firestore.saveTransactionsBatch(txsToPush.map { it.second })
                    dao.deletePendingSyncOpsSafely(txsToPush.map { it.first.opKey })
                    syncedCount += txsToPush.size
                } catch (_: Exception) {
                    // Fallback to individual pushes so one bad item doesn't block the rest
                    for ((op, tx) in txsToPush) {
                        try {
                            firestore.saveTransaction(tx)
                            dao.deletePendingSyncOp(op.opKey)
                            syncedCount++
                        } catch (_: Exception) {}
                    }
                }
            }
        }

        // 6. PAYEE_RULE upserts
        for (op in upserts.filter { it.entityType == SyncEntityType.PAYEE_RULE }) {
            val rule = localRulesById[op.entityId]
            if (rule == null) {
                dao.deletePendingSyncOp(op.opKey)
                continue
            }
            try {
                firestore.savePayeeRule(rule)
                dao.deletePendingSyncOp(op.opKey)
                syncedCount++
            } catch (_: Exception) {}
        }

        // 7. DELETES (reverse dependency order: rules -> transactions -> items -> categories -> income)
        val deleteOrder = listOf(
            SyncEntityType.PAYEE_RULE,
            SyncEntityType.TRANSACTION,
            SyncEntityType.ITEM,
            SyncEntityType.CATEGORY,
            SyncEntityType.INCOME
        )
        for (type in deleteOrder) {
            for (op in deletes.filter { it.entityType == type }) {
                try {
                    when (type) {
                        SyncEntityType.PAYEE_RULE -> firestore.deletePayeeRule(op.entityId)
                        SyncEntityType.TRANSACTION -> firestore.deleteTransaction(op.entityId)
                        SyncEntityType.ITEM -> firestore.deleteEnvelopeItem(op.entityId)
                        SyncEntityType.CATEGORY -> firestore.deleteCategory(op.entityId)
                        SyncEntityType.INCOME -> firestore.deleteIncomeStream(op.entityId)
                    }
                    dao.deletePendingSyncOp(op.opKey)
                    syncedCount++
                } catch (_: Exception) {}
            }
        }

        syncedCount
    }

    suspend fun pushLocalDataToCloud(householdId: String, userId: String, currentMonth: String) {
        if (!NetworkChecker.isNetworkAvailable(context)) return

        try {
            val localIncome = dao.getAllLocalIncomeStreamsRaw()
            val localCategories = dao.getAllLocalCategoriesRaw()
            val localItems = dao.getAllLocalEnvelopeItemsRaw()
            val localTransactions = dao.getAllLocalTransactionsRaw()

            localIncome.forEach { stream ->
                val updated = stream.copy(
                    householdId = stream.householdId.ifEmpty { householdId },
                    userId = stream.userId.ifEmpty { userId },
                    monthYear = stream.monthYear.ifEmpty { currentMonth }
                )
                dao.upsertIncomeStream(updated)
                try { firestore.saveIncomeStream(updated) } catch (ignored: Exception) {}
            }

            localCategories.forEach { cat ->
                val updated = cat.copy(
                    householdId = cat.householdId.ifEmpty { householdId },
                    userId = cat.userId.ifEmpty { userId },
                    monthYear = cat.monthYear.ifEmpty { currentMonth }
                )
                dao.upsertCategory(updated)
                try { firestore.saveCategory(updated) } catch (ignored: Exception) {}
            }

            localItems.forEach { item ->
                val updated = item.copy(
                    householdId = item.householdId.ifEmpty { householdId },
                    userId = item.userId.ifEmpty { userId },
                    monthYear = item.monthYear.ifEmpty { currentMonth }
                )
                dao.upsertEnvelopeItem(updated)
                try { firestore.saveEnvelopeItem(updated) } catch (ignored: Exception) {}
            }

            localTransactions.forEach { tx ->
                val updated = tx.copy(
                    householdId = tx.householdId.ifEmpty { householdId },
                    userId = tx.userId.ifEmpty { userId }
                )
                dao.upsertTransaction(updated)
                try { firestore.saveTransaction(updated) } catch (ignored: Exception) {}
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // --- CRUD: Income Streams ---
    fun getAllIncomeStreams(householdId: String, monthYear: String): Flow<List<IncomeStream>> {
        return dao.getAllIncomeStreams(householdId, monthYear)
    }

    suspend fun saveIncomeStream(stream: IncomeStream): SyncResult {
        return try {
            syncMutex.withLock {
                dao.upsertIncomeStream(stream)
                queuePendingOp(SyncEntityType.INCOME, stream.id, SyncAction.UPSERT, stream.householdId)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveIncomeStream(stream)
                syncMutex.withLock { clearPendingOp(SyncEntityType.INCOME, stream.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun deleteIncomeStream(stream: IncomeStream): SyncResult {
        return try {
            syncMutex.withLock {
                dao.deleteIncomeStream(stream)
                queuePendingOp(SyncEntityType.INCOME, stream.id, SyncAction.DELETE, stream.householdId)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.deleteIncomeStream(stream.id)
                syncMutex.withLock { clearPendingOp(SyncEntityType.INCOME, stream.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    // --- CRUD: Categories & Items ---
    fun getAllCategoriesWithItems(householdId: String, monthYear: String): Flow<List<CategoryWithItems>> {
        return dao.getAllCategoriesWithItems(householdId, monthYear)
    }

    suspend fun saveCategory(category: BudgetCategory): SyncResult {
        return try {
            syncMutex.withLock {
                dao.upsertCategory(category)
                queuePendingOp(SyncEntityType.CATEGORY, category.id, SyncAction.UPSERT, category.householdId)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveCategory(category)
                syncMutex.withLock { clearPendingOp(SyncEntityType.CATEGORY, category.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun saveCategories(categories: List<BudgetCategory>): SyncResult {
        return try {
            syncMutex.withLock {
                dao.upsertCategories(categories)
                dao.upsertPendingSyncOps(
                    categories.map { cat ->
                        PendingSyncOp(
                            opKey = SyncMergeEngine.opKey(SyncEntityType.CATEGORY, cat.id),
                            entityType = SyncEntityType.CATEGORY,
                            entityId = cat.id,
                            action = SyncAction.UPSERT,
                            householdId = cat.householdId
                        )
                    }
                )
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                categories.forEach { cat ->
                    firestore.saveCategory(cat)
                    syncMutex.withLock { clearPendingOp(SyncEntityType.CATEGORY, cat.id) }
                }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun deleteCategory(category: BudgetCategory): SyncResult {
        return try {
            var childItems: List<EnvelopeItem> = emptyList()
            var affectedTxs: List<BudgetTransaction> = emptyList()
            syncMutex.withLock {
                childItems = dao.getEnvelopeItemsByCategorySync(category.id)
                affectedTxs = if (childItems.isNotEmpty()) {
                    dao.getTransactionsByItemIdsSync(childItems.map { it.id })
                        .map { it.copy(itemId = null) }
                } else {
                    emptyList()
                }
                dao.deleteCategory(category)
                val ops = buildList {
                    add(PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.CATEGORY, category.id), SyncEntityType.CATEGORY, category.id, SyncAction.DELETE, category.householdId))
                    childItems.forEach { child ->
                        add(PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.ITEM, child.id), SyncEntityType.ITEM, child.id, SyncAction.DELETE, category.householdId))
                    }
                    affectedTxs.forEach { tx ->
                        add(PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, tx.id), SyncEntityType.TRANSACTION, tx.id, SyncAction.UPSERT, tx.householdId))
                    }
                }
                dao.upsertPendingSyncOps(ops)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                if (affectedTxs.isNotEmpty()) {
                    firestore.saveTransactionsBatch(affectedTxs)
                    syncMutex.withLock {
                        dao.deletePendingSyncOpsSafely(affectedTxs.map { SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, it.id) })
                    }
                }
                childItems.forEach { child ->
                    firestore.deleteEnvelopeItem(child.id)
                    syncMutex.withLock { clearPendingOp(SyncEntityType.ITEM, child.id) }
                }
                firestore.deleteCategory(category.id)
                syncMutex.withLock { clearPendingOp(SyncEntityType.CATEGORY, category.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun saveEnvelopeItem(item: EnvelopeItem): SyncResult {
        return try {
            syncMutex.withLock {
                dao.upsertEnvelopeItem(item)
                queuePendingOp(SyncEntityType.ITEM, item.id, SyncAction.UPSERT, item.householdId)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveEnvelopeItem(item)
                syncMutex.withLock { clearPendingOp(SyncEntityType.ITEM, item.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun deleteEnvelopeItem(item: EnvelopeItem): SyncResult {
        return try {
            var affectedTxs: List<BudgetTransaction> = emptyList()
            syncMutex.withLock {
                affectedTxs = dao.getTransactionsByItemIdsSync(listOf(item.id))
                    .map { it.copy(itemId = null) }
                dao.deleteEnvelopeItem(item)
                val ops = buildList {
                    add(PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.ITEM, item.id), SyncEntityType.ITEM, item.id, SyncAction.DELETE, item.householdId))
                    affectedTxs.forEach { tx ->
                        add(PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, tx.id), SyncEntityType.TRANSACTION, tx.id, SyncAction.UPSERT, tx.householdId))
                    }
                }
                dao.upsertPendingSyncOps(ops)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                if (affectedTxs.isNotEmpty()) {
                    firestore.saveTransactionsBatch(affectedTxs)
                    syncMutex.withLock {
                        dao.deletePendingSyncOpsSafely(affectedTxs.map { SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, it.id) })
                    }
                }
                firestore.deleteEnvelopeItem(item.id)
                syncMutex.withLock { clearPendingOp(SyncEntityType.ITEM, item.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    // --- CRUD: Transactions ---
    fun getAllTransactions(householdId: String): Flow<List<BudgetTransaction>> {
        return dao.getAllTransactions(householdId)
    }

    suspend fun saveTransaction(transaction: BudgetTransaction): SyncResult {
        return try {
            syncMutex.withLock {
                dao.upsertTransaction(transaction)
                queuePendingOp(SyncEntityType.TRANSACTION, transaction.id, SyncAction.UPSERT, transaction.householdId)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveTransaction(transaction)
                syncMutex.withLock { clearPendingOp(SyncEntityType.TRANSACTION, transaction.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun saveTransactionsBatch(transactions: List<BudgetTransaction>): SyncResult {
        if (transactions.isEmpty()) return SyncResult.Synced
        return try {
            val ops = transactions.map { tx ->
                PendingSyncOp(
                    opKey = SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, tx.id),
                    entityType = SyncEntityType.TRANSACTION,
                    entityId = tx.id,
                    action = SyncAction.UPSERT,
                    householdId = tx.householdId
                )
            }
            syncMutex.withLock {
                dao.upsertTransactions(transactions)
                dao.upsertPendingSyncOps(ops)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveTransactionsBatch(transactions)
                syncMutex.withLock { dao.deletePendingSyncOpsSafely(ops.map { it.opKey }) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    data class StatementImportOutcome(
        val syncResult: SyncResult,
        val importedCount: Int,
        val matchedCount: Int,
        val createdCategoriesCount: Int,
        val createdItemsCount: Int,
        val createdIncomeCount: Int
    )

    suspend fun importStatementWithAutoCreate(
        householdId: String,
        userId: String,
        rows: List<com.henry.budgetmvp.util.ParsedCsvTransaction>,
        autoCreateMissing: Boolean,
        deferCategorization: Boolean = false
    ): StatementImportOutcome {
        if (rows.isEmpty()) {
            return StatementImportOutcome(SyncResult.Synced, 0, 0, 0, 0, 0)
        }

        var createdCategories = 0
        var createdItems = 0
        var createdIncome = 0
        var matchedCount = 0
        var newImportedCount = 0
        val transactionsToSave = mutableListOf<BudgetTransaction>()

        val existingTxById = dao.getTransactionsSync(householdId).associateBy { it.id }
        val allLocalItemsById = dao.getAllLocalEnvelopeItemsRaw()
            .filter { it.householdId == householdId }
            .associateBy { it.id }
        val allLocalCategoriesById = dao.getAllLocalCategoriesRaw()
            .filter { it.householdId == householdId }
            .associateBy { it.id }
        val allLocalStreamsById = dao.getAllLocalIncomeStreamsRaw()
            .filter { it.householdId == householdId }
            .associateBy { it.id }

        val rowsByMonth = rows.groupBy { row ->
            if (row.date.length >= 7) row.date.substring(0, 7)
            else java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"))
        }

        for ((monthYear, monthRows) in rowsByMonth) {
            val existingCategories = dao.getCategoriesSync(householdId, monthYear).toMutableList()
            val existingItems = dao.getEnvelopeItemsSync(householdId, monthYear).toMutableList()
            val existingStreams = dao.getIncomeStreamsSync(householdId, monthYear).toMutableList()

            val catByName = existingCategories.associateBy { it.name.trim().lowercase() }.toMutableMap()
            val itemByCatAndName = existingItems
                .associateBy { Pair(it.categoryId, it.name.trim().lowercase()) }
                .toMutableMap()
            val itemById = existingItems.associateBy { it.id }.toMutableMap()
            val streamById = existingStreams.associateBy { it.id }.toMutableMap()
            var nextDisplayOrder = (existingCategories.maxOfOrNull { it.displayOrder } ?: -1) + 1

            fun resolveRowTargetNames(row: com.henry.budgetmvp.util.ParsedCsvTransaction): Pair<String, String> {
                val crossMonthItem = row.suggestedItemId?.let { allLocalItemsById[it] }
                val crossMonthCat = crossMonthItem?.let { allLocalCategoriesById[it.categoryId] }
                val catName = row.suggestedCategoryName?.takeIf { it.isNotBlank() }
                    ?: crossMonthCat?.name?.takeIf { it.isNotBlank() }
                    ?: "Other"
                val itemName = row.suggestedItemName?.takeIf { it.isNotBlank() }
                    ?: crossMonthItem?.name?.takeIf { it.isNotBlank() }
                    ?: "Miscellaneous"
                return catName to itemName
            }

            // Pre-compute sums per auto-created (categoryName, itemName) so newly created envelopes start with sensible planned targets
            val autoCreateTargets = mutableMapOf<Pair<String, String>, Double>()
            if (autoCreateMissing && !deferCategorization) {
                monthRows
                    .filter { row ->
                        row.matchedTransactionId == null &&
                            row.type == TransactionType.EXPENSE &&
                            (row.suggestedItemId == null || !itemById.containsKey(row.suggestedItemId))
                    }
                    .forEach { row ->
                        val (catName, itemName) = resolveRowTargetNames(row)
                        val key = catName.trim().lowercase() to itemName.trim().lowercase()
                        autoCreateTargets[key] = (autoCreateTargets[key] ?: 0.0) + row.amount
                    }
            }

            // Auto-create an IncomeStream if this month has imported deposits and zero income streams
            val incomeRows = monthRows.filter { it.type == TransactionType.INCOME }
            var fallbackStreamId: String? = existingStreams.firstOrNull()?.id
            if (autoCreateMissing && incomeRows.isNotEmpty() && existingStreams.isEmpty()) {
                val totalDeposits = incomeRows.sumOf { it.amount }
                val newStream = IncomeStream(
                    id = java.util.UUID.randomUUID().toString(),
                    userId = userId,
                    householdId = householdId,
                    monthYear = monthYear,
                    sourceName = "Bank Deposits",
                    monthlyAmount = kotlin.math.round(totalDeposits * 100.0) / 100.0,
                    payScheduleType = "MONTHLY"
                )
                saveIncomeStream(newStream)
                existingStreams.add(newStream)
                streamById[newStream.id] = newStream
                fallbackStreamId = newStream.id
                createdIncome++
            }

            for (row in monthRows) {
                // YNAB-style 10-day merge: if this row matched an existing manual/uncleared transaction,
                // preserve the user's category & note and upgrade it to CLEARED + unapproved for quick review!
                val matchedExisting = row.matchedTransactionId?.let { existingTxById[it] }
                if (matchedExisting != null) {
                    val bankLabel = row.rawBankMerchant.ifBlank { row.merchant }
                    val validSuggestedId = if (deferCategorization && row.type == TransactionType.EXPENSE) {
                        null
                    } else {
                        row.suggestedItemId?.takeIf { itemById.containsKey(it) }
                    }
                    val merged = matchedExisting.copy(
                        reconcileStatus = if (matchedExisting.reconcileStatus == ReconcileStatus.RECONCILED) {
                            ReconcileStatus.RECONCILED
                        } else {
                            ReconcileStatus.CLEARED
                        },
                        itemId = matchedExisting.itemId ?: validSuggestedId,
                        approved = false,
                        matchedNote = "Matched bank import: $bankLabel"
                    )
                    transactionsToSave.add(merged)
                    matchedCount++
                    continue
                }

                val isPdf = row.note.contains("PDF", ignoreCase = true)
                var finalItemId: String? = null
                var finalStreamId: String? = null

                if (row.type == TransactionType.EXPENSE) {
                    if (deferCategorization) {
                        // Send all imported expenses straight to Uncategorized (Assign Later)
                        finalItemId = null
                    } else {
                        val explicitId = row.suggestedItemId
                        if (explicitId != null && itemById.containsKey(explicitId)) {
                            finalItemId = explicitId
                        } else {
                            val (catName, itemName) = resolveRowTargetNames(row)
                            val catKey = catName.trim().lowercase()
                            val itemKey = itemName.trim().lowercase()

                            // First check if a matching envelope already exists in THIS monthYear
                            val matchedInMonth = existingItems.firstOrNull {
                                it.name.trim().equals(itemName.trim(), ignoreCase = true)
                            }
                            if (matchedInMonth != null) {
                                finalItemId = matchedInMonth.id
                            } else if (autoCreateMissing) {
                                // 1. Find or create BudgetCategory for this month
                                val category = catByName[catKey] ?: BudgetCategory(
                                    id = java.util.UUID.randomUUID().toString(),
                                    userId = userId,
                                    householdId = householdId,
                                    monthYear = monthYear,
                                    name = catName,
                                    displayOrder = nextDisplayOrder++
                                ).also { newCat ->
                                    saveCategory(newCat)
                                    catByName[catKey] = newCat
                                    existingCategories.add(newCat)
                                    createdCategories++
                                }

                                // 2. Find or create EnvelopeItem inside that category
                                val existingEnv = itemByCatAndName[Pair(category.id, itemKey)]
                                    ?: existingItems.firstOrNull { it.name.trim().equals(itemName.trim(), ignoreCase = true) }

                                val envelope = existingEnv ?: run {
                                    val rawTarget = autoCreateTargets[catKey to itemKey] ?: row.amount
                                    val cleanTarget = kotlin.math.round(rawTarget * 100.0) / 100.0
                                    EnvelopeItem(
                                        id = java.util.UUID.randomUUID().toString(),
                                        userId = userId,
                                        householdId = householdId,
                                        monthYear = monthYear,
                                        categoryId = category.id,
                                        name = itemName,
                                        targetAmount = cleanTarget,
                                        allocatedAmount = cleanTarget
                                    ).also { newItem ->
                                        saveEnvelopeItem(newItem)
                                        itemByCatAndName[Pair(category.id, itemKey)] = newItem
                                        itemById[newItem.id] = newItem
                                        existingItems.add(newItem)
                                        createdItems++
                                    }
                                }
                                finalItemId = envelope.id
                            }
                        }
                    }
                } else {
                    val suggestedStream = row.suggestedIncomeStreamId
                    finalStreamId = when {
                        suggestedStream != null && streamById.containsKey(suggestedStream) -> suggestedStream
                        suggestedStream != null -> {
                            val sourceName = allLocalStreamsById[suggestedStream]?.sourceName
                            existingStreams.firstOrNull {
                                sourceName != null && it.sourceName.trim().equals(sourceName.trim(), ignoreCase = true)
                            }?.id ?: fallbackStreamId
                        }
                        else -> fallbackStreamId
                    }
                }

                transactionsToSave.add(
                    BudgetTransaction(
                        id = java.util.UUID.randomUUID().toString(),
                        userId = userId,
                        householdId = householdId,
                        type = row.type,
                        amount = row.amount,
                        date = row.date,
                        merchant = row.merchant,
                        note = row.note.ifBlank { "Imported statement" },
                        itemId = finalItemId,
                        incomeStreamId = finalStreamId,
                        reconcileStatus = ReconcileStatus.CLEARED,
                        source = if (isPdf) TransactionSource.PDF_IMPORT else TransactionSource.CSV_IMPORT,
                        approved = false
                    )
                )
                newImportedCount++
            }
        }

        val syncResult = saveTransactionsBatch(transactionsToSave)
        return StatementImportOutcome(
            syncResult = syncResult,
            importedCount = newImportedCount,
            matchedCount = matchedCount,
            createdCategoriesCount = createdCategories,
            createdItemsCount = createdItems,
            createdIncomeCount = createdIncome
        )
    }

    // --- Saved Payee Renaming & Auto-Categorization Rules ---
    fun getPayeeRules(householdId: String): Flow<List<PayeeRule>> {
        return dao.getPayeeRules(householdId)
    }

    suspend fun getPayeeRulesSync(householdId: String): List<PayeeRule> {
        return dao.getPayeeRulesSync(householdId)
    }

    suspend fun savePayeeRule(rule: PayeeRule): SyncResult {
        return try {
            syncMutex.withLock {
                dao.upsertPayeeRule(rule)
                queuePendingOp(SyncEntityType.PAYEE_RULE, rule.id, SyncAction.UPSERT, rule.householdId)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.savePayeeRule(rule)
                syncMutex.withLock { clearPendingOp(SyncEntityType.PAYEE_RULE, rule.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun deletePayeeRule(rule: PayeeRule): SyncResult {
        return try {
            syncMutex.withLock {
                dao.deletePayeeRule(rule)
                queuePendingOp(SyncEntityType.PAYEE_RULE, rule.id, SyncAction.DELETE, rule.householdId)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.deletePayeeRule(rule.id)
                syncMutex.withLock { clearPendingOp(SyncEntityType.PAYEE_RULE, rule.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun syncPayeeRulesFromCloud(householdId: String) {
        if (!NetworkChecker.isNetworkAvailable(context)) return
        try {
            val cloudRules = firestore.fetchPayeeRules(householdId)
            syncMutex.withLock {
                val pendingRuleIds = dao.getPendingSyncOpsForHousehold(householdId)
                    .filter { it.entityType == SyncEntityType.PAYEE_RULE }
                    .map { it.entityId }
                    .toSet()
                cloudRules
                    .filter { it.id !in pendingRuleIds }
                    .forEach { dao.upsertPayeeRule(it) }
            }
        } catch (_: Exception) {}
    }

    // --- Captured Bank Notifications (Local Inbox) ---
    fun getPendingCapturedNotifications(): Flow<List<CapturedNotification>> {
        return dao.getPendingCapturedNotifications()
    }

    suspend fun upsertCapturedNotification(notification: CapturedNotification) {
        dao.upsertCapturedNotification(notification)
    }

    suspend fun updateCapturedNotificationStatus(id: String, status: String) {
        dao.updateCapturedNotificationStatus(id, status)
    }

    suspend fun purgeHandledCapturedNotifications() {
        dao.purgeHandledCapturedNotifications()
    }

    /**
     * Re-validates existing pending alerts (dismissing stale secondary email receipts and fixing
     * misclassified types/merchants from older builds) and collapses duplicate alerts within 30 minutes.
     */
    suspend fun deduplicatePendingCapturedNotifications() {
        val pending = dao.getPendingCapturedNotificationsSync()
        if (pending.isEmpty()) return
        val kept = mutableListOf<CapturedNotification>()
        for (rawItem in pending) {
            var item = rawItem
            if (!item.dedupeKey.startsWith("sample|")) {
                val reparsed = com.henry.budgetmvp.util.BankNotificationParser.parse(
                    packageName = item.packageName,
                    title = item.title,
                    text = item.text,
                    timestampMillis = item.capturedAtMillis
                )
                if (reparsed == null) {
                    dao.updateCapturedNotificationStatus(item.id, CaptureStatus.DISMISSED)
                    continue
                }
                val existingScore = com.henry.budgetmvp.util.BankNotificationParser.merchantQualityScore(item.parsedMerchant)
                val reparsedScore = com.henry.budgetmvp.util.BankNotificationParser.merchantQualityScore(reparsed.merchant)
                val bestMerchant = if (reparsedScore > existingScore) reparsed.merchant else item.parsedMerchant
                if (reparsed.type != item.parsedType || bestMerchant != item.parsedMerchant) {
                    item = item.copy(parsedType = reparsed.type, parsedMerchant = bestMerchant)
                    dao.upsertCapturedNotification(item)
                }
            }

            val matchIdx = kept.indexOfFirst { existing ->
                existing.parsedType == item.parsedType &&
                    kotlin.math.abs(existing.parsedAmount - item.parsedAmount) <= 0.01 &&
                    kotlin.math.abs(existing.capturedAtMillis - item.capturedAtMillis) <= com.henry.budgetmvp.util.BankNotificationParser.DEDUPE_WINDOW_MILLIS
            }
            if (matchIdx >= 0) {
                val existing = kept[matchIdx]
                val existingScore = com.henry.budgetmvp.util.BankNotificationParser.merchantQualityScore(existing.parsedMerchant)
                val newScore = com.henry.budgetmvp.util.BankNotificationParser.merchantQualityScore(item.parsedMerchant)
                if (newScore > existingScore) {
                    val upgraded = existing.copy(parsedMerchant = item.parsedMerchant)
                    kept[matchIdx] = upgraded
                    dao.upsertCapturedNotification(upgraded)
                }
                dao.updateCapturedNotificationStatus(item.id, CaptureStatus.DISMISSED)
            } else {
                kept.add(item)
            }
        }
        dao.purgeHandledCapturedNotifications()
    }

    suspend fun deleteTransaction(transaction: BudgetTransaction): SyncResult {
        return try {
            syncMutex.withLock {
                dao.deleteTransaction(transaction)
                queuePendingOp(SyncEntityType.TRANSACTION, transaction.id, SyncAction.DELETE, transaction.householdId)
            }
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.deleteTransaction(transaction.id)
                syncMutex.withLock { clearPendingOp(SyncEntityType.TRANSACTION, transaction.id) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    // --- Global Operations ---
    fun hasAnyBudgetData(householdId: String): Flow<Boolean> {
        return dao.hasAnyBudgetData(householdId)
    }

    suspend fun clearHouseholdData(householdId: String, userId: String = ""): SyncResult {
        return try {
            syncMutex.withLock {
                val txIds = dao.getTransactionsSync(householdId).map { it.id }
                val itemIds = dao.getAllLocalEnvelopeItemsRaw().filter { it.householdId == householdId }.map { it.id }
                val catIds = dao.getAllLocalCategoriesRaw().filter { it.householdId == householdId }.map { it.id }
                val incomeIds = dao.getAllLocalIncomeStreamsRaw().filter { it.householdId == householdId }.map { it.id }

                dao.clearHouseholdData(householdId)
                val deleteOps = buildList {
                    txIds.forEach { add(PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, it), SyncEntityType.TRANSACTION, it, SyncAction.DELETE, householdId)) }
                    itemIds.forEach { add(PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.ITEM, it), SyncEntityType.ITEM, it, SyncAction.DELETE, householdId)) }
                    catIds.forEach { add(PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.CATEGORY, it), SyncEntityType.CATEGORY, it, SyncAction.DELETE, householdId)) }
                    incomeIds.forEach { add(PendingSyncOp(SyncMergeEngine.opKey(SyncEntityType.INCOME, it), SyncEntityType.INCOME, it, SyncAction.DELETE, householdId)) }
                }
                if (deleteOps.isNotEmpty()) dao.upsertPendingSyncOps(deleteOps)
            }

            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.clearHouseholdData(householdId, userId)
                syncMutex.withLock { dao.clearPendingBudgetSyncOpsForHousehold(householdId) }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun clearAllTransactionsForHousehold(householdId: String, userId: String = ""): SyncResult {
        return try {
            val deleteOps = syncMutex.withLock {
                val txIds = dao.getTransactionsSync(householdId).map { it.id }
                dao.deleteTransactionsForHousehold(householdId)
                val ops = txIds.map {
                    PendingSyncOp(
                        opKey = SyncMergeEngine.opKey(SyncEntityType.TRANSACTION, it),
                        entityType = SyncEntityType.TRANSACTION,
                        entityId = it,
                        action = SyncAction.DELETE,
                        householdId = householdId
                    )
                }
                if (ops.isNotEmpty()) dao.upsertPendingSyncOps(ops)
                ops
            }

            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.clearAllTransactionsForHousehold(householdId, userId)
                if (deleteOps.isNotEmpty()) {
                    syncMutex.withLock { dao.deletePendingSyncOpsSafely(deleteOps.map { it.opKey }) }
                }
                SyncResult.Synced
            } catch (ignored: Exception) {
                SyncResult.LocalOnly
            }
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Local database error")
        }
    }

    suspend fun copyBudget(householdId: String, fromMonth: String, toMonth: String): SyncResult {
        return try {
            val income = dao.getIncomeStreamsSync(householdId, fromMonth)
            val categories = dao.getCategoriesSync(householdId, fromMonth)
            val items = dao.getEnvelopeItemsSync(householdId, fromMonth)
            val allTransactions = dao.getTransactionsSync(householdId)
            val fromMonthExpenses = allTransactions.filter { tx ->
                tx.type == TransactionType.EXPENSE &&
                    !TransactionSource.isBalanceOnly(tx) &&
                    tx.date.startsWith(fromMonth)
            }
            val targetYearMonth = runCatching { java.time.YearMonth.parse(toMonth) }.getOrNull()
            var anyLocalOnly = false
            var firstError: SyncResult.Error? = null

            fun track(res: SyncResult) {
                when (res) {
                    is SyncResult.LocalOnly -> anyLocalOnly = true
                    is SyncResult.Error -> if (firstError == null) firstError = res
                    is SyncResult.Synced -> {}
                }
            }

            income.forEach { stream ->
                val newStream = stream.copy(id = java.util.UUID.randomUUID().toString(), monthYear = toMonth)
                track(saveIncomeStream(newStream))
            }

            categories.forEach { category ->
                val newCategoryId = java.util.UUID.randomUUID().toString()
                val newCategory = category.copy(id = newCategoryId, monthYear = toMonth)
                track(saveCategory(newCategory))

                items.filter { it.categoryId == category.id }.forEach { item ->
                    val carriedBalance = if (item.rollover) {
                        val spentInFromMonth = fromMonthExpenses
                            .filter { tx ->
                                tx.itemId == item.id ||
                                    (tx.itemId.isNullOrBlank() && tx.merchant.isNotBlank() && tx.merchant.trim().equals(item.name.trim(), ignoreCase = true))
                            }
                            .sumOf { it.amount }
                        (item.startingBalance + item.targetAmount - spentInFromMonth).coerceAtLeast(0.0)
                    } else {
                        0.0
                    }

                    val baseNewItem = item.copy(
                        id = java.util.UUID.randomUUID().toString(),
                        categoryId = newCategoryId,
                        monthYear = toMonth,
                        startingBalance = carriedBalance
                    )
                    val adjustedTarget = if (
                        targetYearMonth != null &&
                        baseNewItem.billPaymentAmount > 0.0 &&
                        baseNewItem.billFrequency != BillFrequency.MONTHLY
                    ) {
                        val occCount = com.henry.budgetmvp.util.BillScheduleUtils
                            .getOccurrencesForMonth(baseNewItem, targetYearMonth).size
                        if (occCount > 0) kotlin.math.round(baseNewItem.billPaymentAmount * occCount * 100.0) / 100.0
                        else baseNewItem.targetAmount
                    } else {
                        baseNewItem.targetAmount
                    }

                    track(saveEnvelopeItem(baseNewItem.copy(targetAmount = adjustedTarget)))
                }
            }
            firstError ?: if (anyLocalOnly) SyncResult.LocalOnly else SyncResult.Synced
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Failed to copy budget")
        }
    }
}
