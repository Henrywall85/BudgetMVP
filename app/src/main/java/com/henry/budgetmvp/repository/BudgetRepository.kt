package com.henry.budgetmvp.repository

import android.content.Context
import com.henry.budgetmvp.data.*
import com.henry.budgetmvp.util.NetworkChecker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

class BudgetRepository @Inject constructor(
    private val context: Context,
    private val dao: BudgetDao,
    private val firestore: FirestoreSyncManager,
) {
    // --- User Profile ---
    suspend fun getUserProfile(userId: String): UserProfile? {
        return dao.getUserProfile(userId) ?: firestore.getUserProfile(userId)
    }

    suspend fun upsertUserProfile(profile: UserProfile): SyncResult {
        return try {
            dao.upsertUserProfile(profile)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveUserProfile(profile)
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
    ) {
        dao.replaceLocalDataWithCloudData(householdId, income, categories, items, transactions)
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
            dao.upsertIncomeStream(stream)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveIncomeStream(stream)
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
            dao.deleteIncomeStream(stream)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.deleteIncomeStream(stream.id)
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
            dao.upsertCategory(category)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveCategory(category)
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
            dao.upsertCategories(categories)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                categories.forEach { firestore.saveCategory(it) }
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
            dao.deleteCategory(category)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.deleteCategory(category.id)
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
            dao.upsertEnvelopeItem(item)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveEnvelopeItem(item)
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
            dao.deleteEnvelopeItem(item)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.deleteEnvelopeItem(item.id)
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
            val localTxs = dao.getAllLocalTransactionsRaw()
            val isDuplicate = localTxs.any { existing ->
                existing.id != transaction.id &&
                existing.amount == transaction.amount &&
                existing.merchant.equals(transaction.merchant, ignoreCase = true) &&
                existing.date == transaction.date &&
                existing.type == transaction.type
            }
            if (isDuplicate) {
                return SyncResult.Synced
            }

            dao.upsertTransaction(transaction)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveTransaction(transaction)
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
            dao.upsertTransactions(transactions)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.saveTransactionsBatch(transactions)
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
        autoCreateMissing: Boolean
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
            var nextDisplayOrder = (existingCategories.maxOfOrNull { it.displayOrder } ?: -1) + 1

            // Pre-compute sums per auto-created (categoryName, itemName) so newly created envelopes start with sensible planned targets
            val autoCreateTargets = mutableMapOf<Pair<String, String>, Double>()
            if (autoCreateMissing) {
                monthRows
                    .filter { it.matchedTransactionId == null && it.type == TransactionType.EXPENSE && it.suggestedItemId == null }
                    .forEach { row ->
                        val catName = row.suggestedCategoryName?.takeIf { it.isNotBlank() } ?: "Other"
                        val itemName = row.suggestedItemName?.takeIf { it.isNotBlank() } ?: "Miscellaneous"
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
                fallbackStreamId = newStream.id
                createdIncome++
            }

            for (row in monthRows) {
                // YNAB-style 10-day merge: if this row matched an existing manual/uncleared transaction,
                // preserve the user's category & note and upgrade it to CLEARED + unapproved for quick review!
                val matchedExisting = row.matchedTransactionId?.let { existingTxById[it] }
                if (matchedExisting != null) {
                    val bankLabel = row.rawBankMerchant.ifBlank { row.merchant }
                    val merged = matchedExisting.copy(
                        reconcileStatus = if (matchedExisting.reconcileStatus == ReconcileStatus.RECONCILED) {
                            ReconcileStatus.RECONCILED
                        } else {
                            ReconcileStatus.CLEARED
                        },
                        itemId = matchedExisting.itemId ?: row.suggestedItemId,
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
                    val explicitId = row.suggestedItemId
                    if (explicitId != null) {
                        finalItemId = explicitId
                    } else if (autoCreateMissing) {
                        val catName = row.suggestedCategoryName?.takeIf { it.isNotBlank() } ?: "Other"
                        val itemName = row.suggestedItemName?.takeIf { it.isNotBlank() } ?: "Miscellaneous"
                        val catKey = catName.trim().lowercase()
                        val itemKey = itemName.trim().lowercase()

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
                } else {
                    finalStreamId = row.suggestedIncomeStreamId ?: fallbackStreamId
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
            dao.upsertPayeeRule(rule)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.savePayeeRule(rule)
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
            dao.deletePayeeRule(rule)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.deletePayeeRule(rule.id)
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
            cloudRules.forEach { dao.upsertPayeeRule(it) }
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

    suspend fun deleteTransaction(transaction: BudgetTransaction): SyncResult {
        return try {
            dao.deleteTransaction(transaction)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.deleteTransaction(transaction.id)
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
            dao.clearHouseholdData(householdId)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.clearHouseholdData(householdId, userId)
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
            dao.deleteTransactionsForHousehold(householdId)
            if (!NetworkChecker.isNetworkAvailable(context)) return SyncResult.LocalOnly
            try {
                firestore.clearAllTransactionsForHousehold(householdId, userId)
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
                tx.type == TransactionType.EXPENSE && tx.date.startsWith(fromMonth)
            }

            income.forEach { stream ->
                val newStream = stream.copy(id = java.util.UUID.randomUUID().toString(), monthYear = toMonth)
                saveIncomeStream(newStream)
            }

            categories.forEach { category ->
                val newCategoryId = java.util.UUID.randomUUID().toString()
                val newCategory = category.copy(id = newCategoryId, monthYear = toMonth)
                saveCategory(newCategory)

                items.filter { it.categoryId == category.id }.forEach { item ->
                    val carriedBalance = if (item.rollover) {
                        val spentInFromMonth = fromMonthExpenses
                            .filter { tx ->
                                tx.itemId == item.id ||
                                (tx.merchant.isNotBlank() && tx.merchant.trim().equals(item.name.trim(), ignoreCase = true))
                            }
                            .sumOf { it.amount }
                        (item.startingBalance + item.targetAmount - spentInFromMonth).coerceAtLeast(0.0)
                    } else {
                        0.0
                    }

                    val newItem = item.copy(
                        id = java.util.UUID.randomUUID().toString(),
                        categoryId = newCategoryId,
                        monthYear = toMonth,
                        startingBalance = carriedBalance
                    )
                    saveEnvelopeItem(newItem)
                }
            }
            SyncResult.Synced
        } catch (e: Exception) {
            SyncResult.Error(e.localizedMessage ?: "Failed to copy budget")
        }
    }
}
