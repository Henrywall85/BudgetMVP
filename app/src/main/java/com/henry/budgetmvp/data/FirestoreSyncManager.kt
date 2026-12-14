package com.henry.budgetmvp.data

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.toObjects
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

class FirestoreSyncManager(private val db: FirebaseFirestore) {

    suspend fun fetchAllData(householdId: String, userId: String): Map<String, List<Any>> = coroutineScope {
        android.util.Log.d("BudgetSync", "Starting universal cloud fetch for uid='$userId', householdId='$householdId'")
        
        val incomeDeferred = async { 
            try {
                val hDocs = db.collection("incomeStreams").whereEqualTo("householdId", householdId).get().await().toObjects<IncomeStream>()
                val uDocs = db.collection("incomeStreams").whereEqualTo("userId", userId).get().await().toObjects<IncomeStream>()
                val allDocs = (hDocs + uDocs).distinctBy { it.id }

                val deduplicated = allDocs
                    .groupBy { Triple(it.householdId, it.monthYear, it.sourceName.trim().lowercase()) }
                    .map { (_, group) -> group.maxByOrNull { it.monthlyAmount } ?: group.first() }

                val duplicates = allDocs.toSet() - deduplicated.toSet()
                duplicates.forEach { dup ->
                    try { db.collection("incomeStreams").document(dup.id).delete() } catch (ignored: Exception) {}
                }

                deduplicated
            } catch (e: Exception) {
                android.util.Log.e("BudgetSync", "Error fetching income: ${e.message}")
                emptyList<IncomeStream>()
            }
        }
        
        val categoriesDeferred = async { 
            try {
                val hDocs = db.collection("categories").whereEqualTo("householdId", householdId).get().await().toObjects<BudgetCategory>()
                val uDocs = db.collection("categories").whereEqualTo("userId", userId).get().await().toObjects<BudgetCategory>()
                val allDocs = (hDocs + uDocs).distinctBy { it.id }

                val deduplicated = allDocs
                    .groupBy { Triple(it.householdId, it.monthYear, it.name.trim().lowercase()) }
                    .map { (_, group) -> group.first() }

                val duplicates = allDocs.toSet() - deduplicated.toSet()
                duplicates.forEach { dup ->
                    try { db.collection("categories").document(dup.id).delete() } catch (ignored: Exception) {}
                }

                deduplicated
            } catch (e: Exception) {
                android.util.Log.e("BudgetSync", "Error fetching categories: ${e.message}")
                emptyList<BudgetCategory>()
            }
        }
        
        val itemsDeferred = async { 
            try {
                val hDocs = db.collection("envelopeItems").whereEqualTo("householdId", householdId).get().await().toObjects<EnvelopeItem>()
                val uDocs = db.collection("envelopeItems").whereEqualTo("userId", userId).get().await().toObjects<EnvelopeItem>()
                val allDocs = (hDocs + uDocs).distinctBy { it.id }

                val deduplicated = allDocs
                    .groupBy { Triple(it.householdId, it.monthYear, Pair(it.categoryId, it.name.trim().lowercase())) }
                    .map { (_, group) -> group.maxByOrNull { it.targetAmount } ?: group.first() }

                val duplicates = allDocs.toSet() - deduplicated.toSet()
                duplicates.forEach { dup ->
                    try { db.collection("envelopeItems").document(dup.id).delete() } catch (ignored: Exception) {}
                }

                deduplicated
            } catch (e: Exception) {
                android.util.Log.e("BudgetSync", "Error fetching items: ${e.message}")
                emptyList<EnvelopeItem>()
            }
        }
        
        val transactionsDeferred = async { 
            try {
                val hDocs = db.collection("transactions").whereEqualTo("householdId", householdId).get().await().toObjects<BudgetTransaction>()
                val uDocs = db.collection("transactions").whereEqualTo("userId", userId).get().await().toObjects<BudgetTransaction>()
                (hDocs + uDocs).distinctBy { it.id }
            } catch (e: Exception) {
                android.util.Log.e("BudgetSync", "Error fetching transactions: ${e.message}")
                emptyList<BudgetTransaction>()
            }
        }

        mapOf(
            "income" to incomeDeferred.await(),
            "categories" to categoriesDeferred.await(),
            "items" to itemsDeferred.await(),
            "transactions" to transactionsDeferred.await()
        )
    }

    // --- User Profile ---
    suspend fun saveUserProfile(profile: UserProfile) {
        db.collection("users").document(profile.userId).set(profile).await()
    }

    suspend fun getUserProfile(userId: String): UserProfile? {
        return db.collection("users").document(userId).get().await().toObject(UserProfile::class.java)
    }

    // --- Household Access & Invites ---
    suspend fun getHouseholdMembers(householdId: String): List<UserProfile> {
        return db.collection("users").whereEqualTo("householdId", householdId).get().await().toObjects<UserProfile>()
    }

    suspend fun sendInvite(invite: HouseholdInvite) {
        db.collection("invites").document(invite.id).set(invite).await()
    }

    suspend fun getPendingInvitesForEmail(email: String): List<HouseholdInvite> {
        return db.collection("invites")
            .whereEqualTo("toEmail", email)
            .whereEqualTo("status", "PENDING")
            .get().await().toObjects<HouseholdInvite>()
    }

    suspend fun updateInviteStatus(inviteId: String, status: String) {
        db.collection("invites").document(inviteId).update("status", status).await()
    }

    suspend fun deleteInvite(inviteId: String) {
        db.collection("invites").document(inviteId).delete().await()
    }

    // --- Income Streams ---
    suspend fun saveIncomeStream(stream: IncomeStream) {
        db.collection("incomeStreams").document(stream.id).set(stream).await()
    }

    suspend fun deleteIncomeStream(id: String) {
        db.collection("incomeStreams").document(id).delete().await()
    }

    // --- Categories ---
    suspend fun saveCategory(category: BudgetCategory) {
        db.collection("categories").document(category.id).set(category).await()
    }

    suspend fun deleteCategory(id: String) {
        db.collection("categories").document(id).delete().await()
    }

    // --- Envelope Items ---
    suspend fun saveEnvelopeItem(item: EnvelopeItem) {
        db.collection("envelopeItems").document(item.id).set(item).await()
    }

    suspend fun deleteEnvelopeItem(id: String) {
        db.collection("envelopeItems").document(id).delete().await()
    }

    // --- Transactions ---
    suspend fun saveTransaction(transaction: BudgetTransaction) {
        db.collection("transactions").document(transaction.id).set(transaction).await()
    }

    suspend fun saveTransactionsBatch(transactions: List<BudgetTransaction>) {
        if (transactions.isEmpty()) return
        // Firestore WriteBatch supports up to 500 writes atomically per commit
        transactions.chunked(450).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { tx ->
                val ref = db.collection("transactions").document(tx.id)
                batch.set(ref, tx)
            }
            batch.commit().await()
        }
    }

    suspend fun deleteTransaction(id: String) {
        db.collection("transactions").document(id).delete().await()
    }

    // --- Payee Rules ---
    suspend fun savePayeeRule(rule: PayeeRule) {
        db.collection("payeeRules").document(rule.id).set(rule).await()
    }

    suspend fun deletePayeeRule(id: String) {
        db.collection("payeeRules").document(id).delete().await()
    }

    suspend fun fetchPayeeRules(householdId: String): List<PayeeRule> {
        return try {
            db.collection("payeeRules")
                .whereEqualTo("householdId", householdId)
                .get()
                .await()
                .toObjects(PayeeRule::class.java)
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun clearHouseholdData(householdId: String, userId: String = "") {
        val collections = listOf("incomeStreams", "categories", "envelopeItems", "transactions")
        
        collections.forEach { collectionName ->
            val hSnapshot = db.collection(collectionName)
                .whereEqualTo("householdId", householdId)
                .get()
                .await()

            val uSnapshot = if (userId.isNotBlank() && userId != householdId) {
                db.collection(collectionName)
                    .whereEqualTo("userId", userId)
                    .get()
                    .await()
            } else null

            val allDocs = (hSnapshot.documents + (uSnapshot?.documents ?: emptyList())).distinctBy { it.id }

            if (allDocs.isNotEmpty()) {
                val batch = db.batch()
                allDocs.forEach { doc ->
                    batch.delete(doc.reference)
                }
                batch.commit().await()
            }
        }
    }

    suspend fun clearAllTransactionsForHousehold(householdId: String, userId: String = "") {
        val hSnapshot = db.collection("transactions")
            .whereEqualTo("householdId", householdId)
            .get()
            .await()

        val uSnapshot = if (userId.isNotBlank() && userId != householdId) {
            db.collection("transactions")
                .whereEqualTo("userId", userId)
                .get()
                .await()
        } else null

        val allDocs = (hSnapshot.documents + (uSnapshot?.documents ?: emptyList())).distinctBy { it.id }

        if (allDocs.isNotEmpty()) {
            val batch = db.batch()
            allDocs.forEach { doc ->
                batch.delete(doc.reference)
            }
            batch.commit().await()
        }
    }

    fun listenToRealtimeData(householdId: String, userId: String): Flow<Map<String, List<Any>>> = callbackFlow {
        if (householdId.isBlank()) {
            trySend(emptyMap())
            close()
            return@callbackFlow
        }

        val registrations = mutableListOf<com.google.firebase.firestore.ListenerRegistration>()

        var latestIncome = emptyList<IncomeStream>()
        var latestCategories = emptyList<BudgetCategory>()
        var latestItems = emptyList<EnvelopeItem>()
        var latestTransactions = emptyList<BudgetTransaction>()

        var gotIncome = false
        var gotCategories = false
        var gotItems = false
        var gotTransactions = false

        fun emitCombined() {
            // Wait until all 4 collections have reported their initial snapshot so we never
            // emit a partial snapshot with empty categories/items/transactions on startup.
            if (!gotIncome || !gotCategories || !gotItems || !gotTransactions) return
            trySend(
                mapOf(
                    "income" to latestIncome,
                    "categories" to latestCategories,
                    "items" to latestItems,
                    "transactions" to latestTransactions
                )
            )
        }

        val regIncome = db.collection("incomeStreams")
            .whereEqualTo("householdId", householdId)
            .addSnapshotListener { snapshot, error ->
                if (error == null && snapshot != null) {
                    latestIncome = snapshot.toObjects(IncomeStream::class.java)
                        .groupBy { Triple(it.householdId, it.monthYear, it.sourceName.trim().lowercase()) }
                        .map { (_, group) -> group.maxByOrNull { it.monthlyAmount } ?: group.first() }
                    gotIncome = true
                    emitCombined()
                }
            }
        registrations.add(regIncome)

        val regCategories = db.collection("categories")
            .whereEqualTo("householdId", householdId)
            .addSnapshotListener { snapshot, error ->
                if (error == null && snapshot != null) {
                    latestCategories = snapshot.toObjects(BudgetCategory::class.java)
                        .groupBy { Triple(it.householdId, it.monthYear, it.name.trim().lowercase()) }
                        .map { (_, group) -> group.first() }
                    gotCategories = true
                    emitCombined()
                }
            }
        registrations.add(regCategories)

        val regItems = db.collection("envelopeItems")
            .whereEqualTo("householdId", householdId)
            .addSnapshotListener { snapshot, error ->
                if (error == null && snapshot != null) {
                    latestItems = snapshot.toObjects(EnvelopeItem::class.java)
                        .groupBy { Triple(it.householdId, it.monthYear, Pair(it.categoryId, it.name.trim().lowercase())) }
                        .map { (_, group) -> group.maxByOrNull { it.targetAmount } ?: group.first() }
                    gotItems = true
                    emitCombined()
                }
            }
        registrations.add(regItems)

        val regTx = db.collection("transactions")
            .whereEqualTo("householdId", householdId)
            .addSnapshotListener { snapshot, error ->
                if (error == null && snapshot != null) {
                    latestTransactions = snapshot.toObjects(BudgetTransaction::class.java).distinctBy { it.id }
                    gotTransactions = true
                    emitCombined()
                }
            }
        registrations.add(regTx)

        awaitClose {
            registrations.forEach { it.remove() }
        }
    }
}
