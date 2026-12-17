package com.henry.budgetmvp.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Query("SELECT * FROM user_profile_table WHERE userId = :userId")
    suspend fun getUserProfile(userId: String): UserProfile?

    @Upsert
    suspend fun upsertUserProfile(profile: UserProfile)

    @Query("SELECT * FROM multi_income_table WHERE householdId = :householdId AND monthYear = :monthYear ORDER BY id ASC")
    fun getAllIncomeStreams(householdId: String, monthYear: String): Flow<List<IncomeStream>>

    @Query("SELECT * FROM multi_income_table WHERE householdId = :householdId AND monthYear = :monthYear")
    suspend fun getIncomeStreamsSync(householdId: String, monthYear: String): List<IncomeStream>

    @Upsert
    suspend fun upsertIncomeStream(stream: IncomeStream)

    @Delete
    suspend fun deleteIncomeStream(stream: IncomeStream)

    @Transaction
    @Query("SELECT * FROM budget_category_table WHERE householdId = :householdId AND monthYear = :monthYear ORDER BY displayOrder ASC, name ASC")
    fun getAllCategoriesWithItems(householdId: String, monthYear: String): Flow<List<CategoryWithItems>>

    @Query("SELECT * FROM budget_category_table WHERE householdId = :householdId AND monthYear = :monthYear")
    suspend fun getCategoriesSync(householdId: String, monthYear: String): List<BudgetCategory>

    @Query("SELECT * FROM envelope_item_table WHERE householdId = :householdId AND monthYear = :monthYear")
    suspend fun getEnvelopeItemsSync(householdId: String, monthYear: String): List<EnvelopeItem>

    @Query("SELECT * FROM envelope_item_table WHERE categoryId = :categoryId")
    suspend fun getEnvelopeItemsByCategorySync(categoryId: String): List<EnvelopeItem>

    @Query("SELECT * FROM transaction_table WHERE itemId IN (:itemIds)")
    suspend fun getTransactionsByItemIdsSync(itemIds: List<String>): List<BudgetTransaction>

    @Upsert
    suspend fun upsertCategory(category: BudgetCategory)

    @Upsert
    suspend fun upsertCategories(categories: List<BudgetCategory>)

    @Delete
    suspend fun deleteCategory(category: BudgetCategory)

    @Upsert
    suspend fun upsertEnvelopeItem(item: EnvelopeItem)

    @Delete
    suspend fun deleteEnvelopeItem(item: EnvelopeItem)

    @Query("SELECT * FROM transaction_table WHERE householdId = :householdId")
    suspend fun getTransactionsSync(householdId: String): List<BudgetTransaction>

    @Query("SELECT * FROM transaction_table WHERE householdId = :householdId ORDER BY date DESC")
    fun getAllTransactions(householdId: String): Flow<List<BudgetTransaction>>

    @Upsert
    suspend fun upsertTransaction(transaction: BudgetTransaction)

    @Upsert
    suspend fun upsertTransactions(transactions: List<BudgetTransaction>)

    @Delete
    suspend fun deleteTransaction(transaction: BudgetTransaction)

    // --- Captured Bank Notifications (Local-only inbox) ---
    @Query("SELECT * FROM captured_notification_table WHERE status = 'PENDING' ORDER BY capturedAtMillis DESC")
    fun getPendingCapturedNotifications(): Flow<List<CapturedNotification>>

    @Query("SELECT * FROM captured_notification_table WHERE status = 'PENDING' ORDER BY capturedAtMillis ASC")
    suspend fun getPendingCapturedNotificationsSync(): List<CapturedNotification>

    @Query(
        """
        SELECT * FROM captured_notification_table
        WHERE parsedType = :parsedType
          AND ABS(parsedAmount - :amount) <= 0.01
          AND ABS(capturedAtMillis - :timestampMillis) <= :windowMillis
        ORDER BY capturedAtMillis DESC
        LIMIT 1
        """
    )
    suspend fun findRecentMatchingCapture(
        parsedType: String,
        amount: Double,
        timestampMillis: Long,
        windowMillis: Long
    ): CapturedNotification?

    @Query("SELECT EXISTS(SELECT 1 FROM captured_notification_table WHERE dedupeKey = :dedupeKey LIMIT 1)")
    suspend fun hasCapturedDedupeKey(dedupeKey: String): Boolean

    @Upsert
    suspend fun upsertCapturedNotification(notification: CapturedNotification)

    @Query("UPDATE captured_notification_table SET status = :status WHERE id = :id")
    suspend fun updateCapturedNotificationStatus(id: String, status: String)

    @Query("DELETE FROM captured_notification_table WHERE status != 'PENDING'")
    suspend fun purgeHandledCapturedNotifications()

    // --- Saved Payee Renaming & Auto-Categorization Rules ---
    @Query("SELECT * FROM payee_rule_table WHERE householdId = :householdId ORDER BY cleanPayeeName ASC")
    fun getPayeeRules(householdId: String): Flow<List<PayeeRule>>

    @Query("SELECT * FROM payee_rule_table WHERE householdId = :householdId")
    suspend fun getPayeeRulesSync(householdId: String): List<PayeeRule>

    @Upsert
    suspend fun upsertPayeeRule(rule: PayeeRule)

    @Delete
    suspend fun deletePayeeRule(rule: PayeeRule)

    // --- Offline-First Pending Sync Outbox ---
    @Query("SELECT * FROM pending_sync_table ORDER BY createdAtMillis ASC")
    suspend fun getAllPendingSyncOps(): List<PendingSyncOp>

    @Query("SELECT * FROM pending_sync_table WHERE householdId = :householdId OR householdId = '' ORDER BY createdAtMillis ASC")
    suspend fun getPendingSyncOpsForHousehold(householdId: String): List<PendingSyncOp>

    @Query("SELECT COUNT(*) FROM pending_sync_table")
    fun observePendingSyncCount(): Flow<Int>

    @Upsert
    suspend fun upsertPendingSyncOp(op: PendingSyncOp)

    @Upsert
    suspend fun upsertPendingSyncOps(ops: List<PendingSyncOp>)

    @Query("DELETE FROM pending_sync_table WHERE opKey = :opKey")
    suspend fun deletePendingSyncOp(opKey: String)

    @Query("DELETE FROM pending_sync_table WHERE opKey IN (:opKeys)")
    suspend fun deletePendingSyncOps(opKeys: List<String>)

    @Transaction
    suspend fun deletePendingSyncOpsSafely(opKeys: List<String>) {
        if (opKeys.isEmpty()) return
        opKeys.chunked(500).forEach { chunk ->
            deletePendingSyncOps(chunk)
        }
    }

    @Query("DELETE FROM pending_sync_table WHERE householdId = :householdId")
    suspend fun clearPendingSyncOpsForHousehold(householdId: String)

    @Query("DELETE FROM pending_sync_table WHERE householdId = :householdId AND entityType IN ('INCOME', 'CATEGORY', 'ITEM', 'TRANSACTION')")
    suspend fun clearPendingBudgetSyncOpsForHousehold(householdId: String)

    @Query("SELECT * FROM multi_income_table")
    suspend fun getAllLocalIncomeStreamsRaw(): List<IncomeStream>

    @Query("SELECT * FROM budget_category_table")
    suspend fun getAllLocalCategoriesRaw(): List<BudgetCategory>

    @Query("SELECT * FROM envelope_item_table")
    suspend fun getAllLocalEnvelopeItemsRaw(): List<EnvelopeItem>

    @Query("SELECT * FROM transaction_table")
    suspend fun getAllLocalTransactionsRaw(): List<BudgetTransaction>

    @Query("DELETE FROM multi_income_table WHERE householdId = :householdId")
    suspend fun deleteIncomeStreamsForHousehold(householdId: String)

    @Query("DELETE FROM budget_category_table WHERE householdId = :householdId")
    suspend fun deleteCategoriesForHousehold(householdId: String)

    @Query("DELETE FROM envelope_item_table WHERE householdId = :householdId")
    suspend fun deleteItemsForHousehold(householdId: String)

    @Query("DELETE FROM transaction_table WHERE householdId = :householdId")
    suspend fun deleteTransactionsForHousehold(householdId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM multi_income_table WHERE householdId = :householdId LIMIT 1) OR EXISTS(SELECT 1 FROM budget_category_table WHERE householdId = :householdId LIMIT 1)")
    fun hasAnyBudgetData(householdId: String): Flow<Boolean>

    @Transaction
    suspend fun clearHouseholdData(householdId: String) {
        deleteTransactionsForHousehold(householdId)
        deleteItemsForHousehold(householdId)
        deleteCategoriesForHousehold(householdId)
        deleteIncomeStreamsForHousehold(householdId)
    }

    @Transaction
    suspend fun replaceLocalDataWithCloudData(
        householdId: String,
        income: List<IncomeStream>,
        categories: List<BudgetCategory>,
        items: List<EnvelopeItem>,
        transactions: List<BudgetTransaction>
    ) {
        clearHouseholdData(householdId)
        syncAllData(income, categories, items, transactions)
    }

    @Transaction
    suspend fun syncAllData(
        income: List<IncomeStream>,
        categories: List<BudgetCategory>,
        items: List<EnvelopeItem>,
        transactions: List<BudgetTransaction>
    ) {
        // 1. Deduplicate Income Streams by (householdId, monthYear, sourceName)
        val deduplicatedIncome = income
            .groupBy { Triple(it.householdId, it.monthYear, it.sourceName.trim().lowercase()) }
            .map { (_, group) ->
                group.maxByOrNull { it.monthlyAmount } ?: group.first()
            }

        val duplicateIncomeIdsToDelete = income.map { it.id }.toSet() - deduplicatedIncome.map { it.id }.toSet()

        deduplicatedIncome.forEach { upsertIncomeStream(it) }
        income.filter { duplicateIncomeIdsToDelete.contains(it.id) }.forEach { deleteIncomeStream(it) }

        // 2. Deduplicate Categories by (householdId, monthYear, name)
        val categoryIdRemap = mutableMapOf<String, String>()
        val deduplicatedCategories = mutableListOf<BudgetCategory>()

        categories
            .groupBy { Triple(it.householdId, it.monthYear, it.name.trim().lowercase()) }
            .forEach { (_, group) ->
                val primaryCat = group.first()
                deduplicatedCategories.add(primaryCat)
                group.forEach { dupCat ->
                    if (dupCat.id != primaryCat.id) {
                        categoryIdRemap[dupCat.id] = primaryCat.id
                    }
                }
            }

        val duplicateCatIdsToDelete = categories.map { it.id }.toSet() - deduplicatedCategories.map { it.id }.toSet()

        deduplicatedCategories.forEach { upsertCategory(it) }
        categories.filter { duplicateCatIdsToDelete.contains(it.id) }.forEach { deleteCategory(it) }

        val validCategoryIds = deduplicatedCategories.map { it.id }.toSet()

        // 3. Remap EnvelopeItems categoryId to primaryCat.id, then deduplicate EnvelopeItems
        val remappedItems = items.map { item ->
            val remappedCatId = categoryIdRemap[item.categoryId] ?: item.categoryId
            item.copy(categoryId = remappedCatId)
        }.filter { it.categoryId.isNotBlank() && validCategoryIds.contains(it.categoryId) }

        val itemIdRemap = mutableMapOf<String, String>()
        val deduplicatedItems = mutableListOf<EnvelopeItem>()

        remappedItems
            .groupBy { Triple(it.categoryId, it.monthYear, it.name.trim().lowercase()) }
            .forEach { (_, group) ->
                val primaryItem = group.maxByOrNull { it.targetAmount } ?: group.first()
                deduplicatedItems.add(primaryItem)
                group.forEach { dupItem ->
                    if (dupItem.id != primaryItem.id) {
                        itemIdRemap[dupItem.id] = primaryItem.id
                    }
                }
            }

        val duplicateItemIdsToDelete = remappedItems.map { it.id }.toSet() - deduplicatedItems.map { it.id }.toSet()

        deduplicatedItems.forEach { upsertEnvelopeItem(it) }
        remappedItems.filter { duplicateItemIdsToDelete.contains(it.id) }.forEach { deleteEnvelopeItem(it) }

        val validItemIds = deduplicatedItems.map { it.id }.toSet()

        // 4. Remap Transactions to valid primary itemId and incomeStreamId
        val sanitizedTransactions = transactions.map { tx ->
            val remappedItemId = tx.itemId?.let { itemIdRemap[it] ?: it }
            val finalItemId = if (remappedItemId != null && validItemIds.contains(remappedItemId)) remappedItemId else null

            val remappedStreamId = tx.incomeStreamId?.let { streamId ->
                if (duplicateIncomeIdsToDelete.contains(streamId)) {
                    val dupStream = income.find { it.id == streamId }
                    if (dupStream != null) {
                        deduplicatedIncome.find { 
                            it.householdId == dupStream.householdId && 
                            it.monthYear == dupStream.monthYear && 
                            it.sourceName.equals(dupStream.sourceName, ignoreCase = true) 
                        }?.id
                    } else null
                } else streamId
            }

            tx.copy(itemId = finalItemId, incomeStreamId = remappedStreamId)
        }

        sanitizedTransactions.forEach { upsertTransaction(it) }
    }
}

@Database(
    entities = [
        IncomeStream::class,
        BudgetCategory::class,
        EnvelopeItem::class,
        BudgetTransaction::class,
        UserProfile::class,
        CapturedNotification::class,
        PayeeRule::class,
        PendingSyncOp::class
    ],
    version = 31,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun budgetDao(): BudgetDao

    companion object {
        val MIGRATION_25_26 = object : androidx.room.migration.Migration(25, 26) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE envelope_item_table ADD COLUMN rollover INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE envelope_item_table ADD COLUMN startingBalance REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE envelope_item_table ADD COLUMN savingsGoal REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE envelope_item_table ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_profile_table ADD COLUMN checkingBuffer REAL NOT NULL DEFAULT 0.0")
            }
        }

        val MIGRATION_26_27 = object : androidx.room.migration.Migration(26, 27) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE envelope_item_table ADD COLUMN note TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_27_28 = object : androidx.room.migration.Migration(27, 28) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transaction_table ADD COLUMN reconcileStatus TEXT NOT NULL DEFAULT 'UNCLEARED'")
                db.execSQL("ALTER TABLE transaction_table ADD COLUMN source TEXT NOT NULL DEFAULT 'MANUAL'")
                db.execSQL("ALTER TABLE user_profile_table ADD COLUMN reconciledBalance REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE user_profile_table ADD COLUMN reconciledAt TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS captured_notification_table (
                        id TEXT NOT NULL PRIMARY KEY,
                        packageName TEXT NOT NULL,
                        appLabel TEXT NOT NULL,
                        title TEXT NOT NULL,
                        text TEXT NOT NULL,
                        parsedAmount REAL NOT NULL,
                        parsedMerchant TEXT NOT NULL,
                        parsedType TEXT NOT NULL,
                        capturedDate TEXT NOT NULL,
                        capturedAtMillis INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        dedupeKey TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_28_29 = object : androidx.room.migration.Migration(28, 29) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transaction_table ADD COLUMN approved INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE transaction_table ADD COLUMN matchedNote TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS payee_rule_table (
                        id TEXT NOT NULL PRIMARY KEY,
                        userId TEXT NOT NULL,
                        householdId TEXT NOT NULL,
                        matchText TEXT NOT NULL,
                        matchOperator TEXT NOT NULL,
                        cleanPayeeName TEXT NOT NULL,
                        defaultItemId TEXT DEFAULT NULL,
                        defaultItemName TEXT NOT NULL,
                        defaultCategoryName TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_29_30 = object : androidx.room.migration.Migration(29, 30) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_sync_table (
                        opKey TEXT NOT NULL PRIMARY KEY,
                        entityType TEXT NOT NULL,
                        entityId TEXT NOT NULL,
                        action TEXT NOT NULL,
                        householdId TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_30_31 = object : androidx.room.migration.Migration(30, 31) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE envelope_item_table ADD COLUMN billFrequency TEXT NOT NULL DEFAULT 'MONTHLY'")
                db.execSQL("ALTER TABLE envelope_item_table ADD COLUMN billAnchorDate TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE envelope_item_table ADD COLUMN billDaysOfWeek TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE envelope_item_table ADD COLUMN billPaymentAmount REAL NOT NULL DEFAULT 0.0")
            }
        }
    }
}
