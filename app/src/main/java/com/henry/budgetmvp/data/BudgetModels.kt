package com.henry.budgetmvp.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import androidx.room.Embedded
import androidx.room.Relation
import java.util.UUID

@Entity(tableName = "multi_income_table")
data class IncomeStream(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val householdId: String = "",
    val monthYear: String = "", // e.g. "2026-08"
    val sourceName: String = "",
    val monthlyAmount: Double = 0.0,
    val payScheduleType: String = "BI_WEEKLY", // "BI_WEEKLY", "WEEKLY", "TWICE_MONTHLY", "MONTHLY", "CUSTOM", "IRREGULAR"
    val anchorDate: String = "",                   // Reference date in "yyyy-MM-dd"
    val payDays: String = ""                       // Comma-separated days for non-anchor types
)

@Entity(tableName = "budget_category_table")
data class BudgetCategory(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val householdId: String = "",
    val monthYear: String = "", // e.g. "2026-08"
    val name: String = "",
    val displayOrder: Int = 0
)

object BillFrequency {
    const val MONTHLY = "MONTHLY"
    const val BI_WEEKLY = "BI_WEEKLY"
    const val WEEKLY = "WEEKLY"
    const val MULTI_WEEKLY = "MULTI_WEEKLY" // Comma-separated DayOfWeek values (1=Mon..7=Sun)
    const val CUSTOM_DAYS = "CUSTOM_DAYS"   // Comma-separated days of month (e.g. "1,15")
}

@Entity(
    tableName = "envelope_item_table",
    foreignKeys = [
        ForeignKey(
            entity = BudgetCategory::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class EnvelopeItem(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val householdId: String = "",
    val monthYear: String = "", // e.g. "2026-08"
    val categoryId: String = "",
    val name: String = "",
    val targetAmount: Double = 0.0,
    val allocatedAmount: Double = 0.0,
    val dueDay: Int? = null, // Day of month (1-31) for MONTHLY bills (also serves as fallback)
    val billFrequency: String = BillFrequency.MONTHLY, // MONTHLY, BI_WEEKLY, WEEKLY, MULTI_WEEKLY, CUSTOM_DAYS
    val billAnchorDate: String = "", // ISO yyyy-MM-dd anchor for WEEKLY / BI_WEEKLY
    val billDaysOfWeek: String = "", // Comma-separated 1..7 (Mon..Sun) for MULTI_WEEKLY or 1..31 for CUSTOM_DAYS
    val billPaymentAmount: Double = 0.0, // Optional per-installment amount (if 0, auto-divides targetAmount by occurrences)
    val rollover: Boolean = false, // Sinking Fund / Rollover envelope
    val startingBalance: Double = 0.0, // Carried-over fund balance at start of month
    val savingsGoal: Double? = null, // Optional cumulative target for sinking funds
    val favorite: Boolean = false, // Pinned to top Favorites section on Budget screen
    val note: String = "" // Optional user note on this envelope
)

object ReconcileStatus {
    const val UNCLEARED = "UNCLEARED"
    const val CLEARED = "CLEARED"
    const val RECONCILED = "RECONCILED"
}

object TransactionSource {
    const val MANUAL = "MANUAL"
    const val CSV_IMPORT = "CSV_IMPORT"
    const val PDF_IMPORT = "PDF_IMPORT"
    const val NOTIFICATION = "NOTIFICATION"
    const val ADJUSTMENT = "ADJUSTMENT"
    const val STARTING_BALANCE = "STARTING_BALANCE"

    fun isBalanceOnly(tx: BudgetTransaction): Boolean {
        return tx.source == STARTING_BALANCE || tx.source == ADJUSTMENT
    }
}

object CaptureStatus {
    const val PENDING = "PENDING"
    const val APPROVED = "APPROVED"
    const val DISMISSED = "DISMISSED"
}

object SyncEntityType {
    const val PROFILE = "PROFILE"
    const val INCOME = "INCOME"
    const val CATEGORY = "CATEGORY"
    const val ITEM = "ITEM"
    const val TRANSACTION = "TRANSACTION"
    const val PAYEE_RULE = "PAYEE_RULE"
}

object SyncAction {
    const val UPSERT = "UPSERT"
    const val DELETE = "DELETE"
}

@Entity(tableName = "pending_sync_table")
data class PendingSyncOp(
    @PrimaryKey val opKey: String = "", // "$entityType:$entityId"
    val entityType: String = "",
    val entityId: String = "",
    val action: String = SyncAction.UPSERT,
    val householdId: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "transaction_table",
    foreignKeys = [
        ForeignKey(
            entity = EnvelopeItem::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.SET_NULL
        )
    ]
)
data class BudgetTransaction(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val householdId: String = "",
    val type: TransactionType = TransactionType.EXPENSE,
    val amount: Double = 0.0,
    val date: String = "",
    val merchant: String = "",
    val note: String = "",
    val itemId: String? = null, // For Expenses
    val incomeStreamId: String? = null, // For Income
    val reconcileStatus: String = ReconcileStatus.UNCLEARED,
    val source: String = TransactionSource.MANUAL,
    val approved: Boolean = true, // Imported/matched transactions arrive unapproved for quick review
    val matchedNote: String = "" // Stores bank import text when merged with a manual transaction
)

@Entity(tableName = "user_profile_table")
data class UserProfile(
    @PrimaryKey val userId: String = "",
    val email: String = "",
    val householdId: String = "",
    val userName: String = "",
    val checkingBuffer: Double = 0.0, // Minimum cushion for Paycheck Planner warnings
    val reconciledBalance: Double = 0.0, // Last confirmed real bank checking balance
    val reconciledAt: String = "" // ISO date ("yyyy-MM-dd") of last reconciliation
)

@Entity(tableName = "captured_notification_table")
data class CapturedNotification(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val packageName: String = "",
    val appLabel: String = "",
    val title: String = "",
    val text: String = "",
    val parsedAmount: Double = 0.0,
    val parsedMerchant: String = "",
    val parsedType: String = "EXPENSE", // "EXPENSE" or "INCOME"
    val capturedDate: String = "", // "yyyy-MM-dd"
    val capturedAtMillis: Long = System.currentTimeMillis(),
    val status: String = CaptureStatus.PENDING,
    val dedupeKey: String = ""
)

@Entity(tableName = "payee_rule_table")
data class PayeeRule(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val householdId: String = "",
    val matchText: String = "", // Normalized text to match against raw bank descriptions
    val matchOperator: String = "CONTAINS", // "IS" or "CONTAINS"
    val cleanPayeeName: String = "", // Clean merchant name to apply on import
    val defaultItemId: String? = null, // Last matched EnvelopeItem ID
    val defaultItemName: String = "", // Envelope name (carries rules seamlessly across months!)
    val defaultCategoryName: String = "" // Category name fallback for auto-create
)

data class HouseholdInvite(
    val id: String = UUID.randomUUID().toString(),
    val fromEmail: String = "",
    val fromUserId: String = "",
    val toEmail: String = "",
    val householdId: String = "",
    val status: String = "PENDING" // PENDING, ACCEPTED, DECLINED
)

enum class TransactionType {
    INCOME, EXPENSE
}

data class CategoryWithItems(
    @Embedded val category: BudgetCategory = BudgetCategory(),
    @Relation(
        parentColumn = "id",
        entityColumn = "categoryId"
    )
    val items: List<EnvelopeItem> = emptyList()
)
