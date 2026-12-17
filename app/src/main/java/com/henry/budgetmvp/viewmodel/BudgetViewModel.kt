package com.henry.budgetmvp.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henry.budgetmvp.data.*
import com.henry.budgetmvp.repository.BudgetRepository
import com.henry.budgetmvp.util.BankReconciler
import com.henry.budgetmvp.util.ConnectivityObserver
import com.henry.budgetmvp.util.DetectedIncomeStream
import com.henry.budgetmvp.util.DetectedRecurringBill
import com.henry.budgetmvp.util.MerchantCategorizer
import com.henry.budgetmvp.util.ParsedCsvTransaction
import com.henry.budgetmvp.util.SuggestedVariableEnvelope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

import java.time.LocalDate
import java.time.format.DateTimeFormatter

@HiltViewModel
class BudgetViewModel @Inject constructor(
    private val repository: BudgetRepository,
    private val connectivityObserver: ConnectivityObserver,
) : ViewModel() {
    private val _userId = MutableStateFlow<String?>(null)
    private val _householdId = MutableStateFlow<String?>(null)
    private val _isSyncing = MutableStateFlow(value = false)
    private val _isInitialSyncComplete = MutableStateFlow(value = false)
    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    private val _householdMembers = MutableStateFlow<List<UserProfile>>(emptyList())
    private val _pendingInvites = MutableStateFlow<List<HouseholdInvite>>(emptyList())
    private val _statusMessage = MutableSharedFlow<StatusMessage>()
    
    private val _selectedMonthYear = MutableStateFlow(LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM")))
    // Expose as public val if needed for external observation, currently unused
    // val selectedMonthYear: StateFlow<String> = _selectedMonthYear

    // Expose as public val if needed for external observation, currently unused
    // val householdId: StateFlow<String?> = _householdId
    val isSyncing: StateFlow<Boolean> = _isSyncing
    val isInitialSyncComplete: StateFlow<Boolean> = _isInitialSyncComplete
    val userProfile: StateFlow<UserProfile?> = _userProfile
    val householdMembers: StateFlow<List<UserProfile>> = _householdMembers
    val pendingInvites: StateFlow<List<HouseholdInvite>> = _pendingInvites
    val statusMessage: SharedFlow<StatusMessage> = _statusMessage

    init {
        observeNetworkChanges()
    }

    private fun observeNetworkChanges() {
        connectivityObserver.isOnline
            .drop(1) // Skip initial state to avoid redundant messages on boot
            .onEach { isOnline ->
                if (isOnline) {
                    val uid = _userId.value
                    val hid = _householdId.value ?: uid
                    if (uid != null && hid != null) {
                        _isSyncing.value = true
                        try {
                            val currentMonth = _selectedMonthYear.value
                                ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))
                            val pushed = repository.flushPendingSyncOps(hid, uid, currentMonth)
                            repository.syncPayeeRulesFromCloud(hid)
                            if (pushed > 0) {
                                _statusMessage.emit(
                                    StatusMessage(
                                        "Back online — uploaded $pushed offline change${if (pushed == 1) "" else "s"} to cloud!",
                                        MessageType.SUCCESS
                                    )
                                )
                            } else {
                                _statusMessage.emit(
                                    StatusMessage("Back online — synced with cloud.", MessageType.SUCCESS)
                                )
                            }
                        } catch (e: Exception) {
                            Log.e("BudgetSync", "Reconnect flush failed", e)
                            _statusMessage.emit(
                                StatusMessage("Back online — will retry pending cloud sync.", MessageType.INFO)
                            )
                        } finally {
                            _isSyncing.value = false
                        }
                    } else {
                        _statusMessage.emit(StatusMessage("Back online — syncing data with cloud...", MessageType.SUCCESS))
                    }
                } else {
                    _statusMessage.emit(StatusMessage("You are offline. Changes will be saved locally.", MessageType.OFFLINE))
                }
            }
            .launchIn(viewModelScope)
    }

    fun setUserId(id: String?, email: String? = null) {
        _userId.value = id
        if (id != null) {
            _isInitialSyncComplete.value = false
            loadUserProfile(id, email)
        } else {
            realtimeSyncJob?.cancel()
            realtimeSyncJob = null
            _isInitialSyncComplete.value = false
            _householdId.value = null
            _userProfile.value = null
            _householdMembers.value = emptyList()
            _pendingInvites.value = emptyList()
        }
    }

    private fun loadUserProfile(userId: String, email: String?) {
        viewModelScope.launch {
            try {
                var profile = repository.getUserProfile(userId)
                val firebaseUser = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser

                if (profile == null) {
                    profile = UserProfile(
                        userId = userId, 
                        email = email ?: "", 
                        householdId = userId,
                        userName = if (email?.contains("henrywall", ignoreCase = true) == true) "Henry Wall" else firebaseUser?.displayName ?: ""
                    )
                    handleSyncResult(repository.upsertUserProfile(profile))
                } else if (profile.userName.isBlank() && profile.email.contains("henrywall", ignoreCase = true)) {
                    // Permanently map legacy or empty profiles for Henry Wall
                    profile = profile.copy(userName = "Henry Wall")
                    handleSyncResult(repository.upsertUserProfile(profile))
                } else if ((email != null) && (profile.email != email)) {
                    profile = profile.copy(email = email)
                    handleSyncResult(repository.upsertUserProfile(profile))
                }

                _userProfile.value = profile
                _householdId.value = profile.householdId

                // Push any queued offline changes from prior sessions BEFORE pulling cloud snapshots
                val currentMonth = _selectedMonthYear.value
                    ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))
                val pushedOnBoot = repository.flushPendingSyncOps(profile.householdId, userId, currentMonth)
                if (pushedOnBoot > 0) {
                    _statusMessage.emit(
                        StatusMessage(
                            "Uploaded $pushedOnBoot pending offline change${if (pushedOnBoot == 1) "" else "s"} to cloud!",
                            MessageType.SUCCESS
                        )
                    )
                }

                refreshHouseholdData(profile.householdId)
                refreshPendingInvites(profile.email)
                repository.syncPayeeRulesFromCloud(profile.householdId)
                repository.deduplicatePendingCapturedNotifications()
                repository.purgeHandledCapturedNotifications()
                startRealtimeCloudSync(profile.householdId)
                // Safety fallback: if offline, settle immediately after a short delay;
                // if online on a slow connection, wait longer so existing users don't see
                // a premature First-Time Setup popup before Firestore emits its initial snapshot.
                viewModelScope.launch {
                    val waitMs = if (repository.isNetworkAvailable()) 8000L else 1500L
                    kotlinx.coroutines.delay(waitMs)
                    if (!_isInitialSyncComplete.value) {
                        _isInitialSyncComplete.value = true
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _householdId.value = userId
                _isInitialSyncComplete.value = true
                _statusMessage.emit(StatusMessage("Profile load error. Working offline.", MessageType.ERROR))
                startRealtimeCloudSync(userId)
            }
        }
    }

    private fun refreshHouseholdData(householdId: String) {
        viewModelScope.launch {
            try {
                val members = repository.getHouseholdMembers(householdId)
                _householdMembers.value = members
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun refreshPendingInvites(email: String, showStatus: Boolean = false) {
        if (email.isBlank()) return
        val cleanEmail = email.lowercase().trim()
        viewModelScope.launch {
            try {
                val invites = repository.getPendingInvitesForEmail(cleanEmail)
                _pendingInvites.value = invites
                if (showStatus) {
                    if (invites.isEmpty()) {
                        _statusMessage.emit(StatusMessage("No new invites for $cleanEmail", MessageType.INFO))
                    } else {
                        _statusMessage.emit(StatusMessage("Found ${invites.size} invite(s)", MessageType.INFO))
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                if (showStatus) {
                    _statusMessage.emit(StatusMessage("Error checking invites: ${e.localizedMessage}", MessageType.ERROR))
                }
            }
        }
    }

    fun inviteMember(toEmail: String) {
        val fromProfile = _userProfile.value ?: return
        val hid = _householdId.value ?: return
        
        viewModelScope.launch {
            try {
                val invite = HouseholdInvite(
                    fromEmail = fromProfile.email.lowercase().trim(),
                    fromUserId = fromProfile.userId,
                    toEmail = toEmail.lowercase().trim(),
                    householdId = hid
                )
                repository.sendInvite(invite)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun refreshInvites() {
        val email = _userProfile.value?.email ?: return
        refreshPendingInvites(email, showStatus = true)
    }

    fun manualSync() {
        val uid = _userId.value ?: return
        val hId = _householdId.value ?: uid
        viewModelScope.launch {
            _statusMessage.emit(StatusMessage("Checking for cloud updates...", MessageType.INFO))
            syncFromCloud(hId, isManual = true)
            refreshHouseholdData(hId)
            _userProfile.value?.email?.let { refreshPendingInvites(it) }
        }
    }

    fun acceptInvite(invite: HouseholdInvite) {
        val uid = _userId.value ?: return
        viewModelScope.launch {
            try {
                val currentProfile = _userProfile.value ?: return@launch
                val updatedProfile = currentProfile.copy(householdId = invite.householdId)
                
                repository.upsertUserProfile(updatedProfile)
                repository.updateInviteStatus(invite.id, "ACCEPTED")
                
                _householdId.value = invite.householdId
                _userProfile.value = updatedProfile
                
                refreshHouseholdData(invite.householdId)
                refreshPendingInvites(updatedProfile.email)
                startRealtimeCloudSync(invite.householdId)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun declineInvite(invite: HouseholdInvite) {
        viewModelScope.launch {
            try {
                repository.updateInviteStatus(invite.id, "DECLINED")
                val email = _userProfile.value?.email ?: ""
                refreshPendingInvites(email)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private suspend fun syncFromCloud(householdId: String, isManual: Boolean = false) {
        val uid = _userId.value ?: return
        if (!repository.isNetworkAvailable()) {
            if (isManual) {
                _statusMessage.emit(StatusMessage("You are offline. Changes are safely saved locally.", MessageType.OFFLINE))
            }
            return
        }
        _isSyncing.value = true
        try {
            val currentMonth = _selectedMonthYear.value ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))

            // Always push local offline changes to Firebase FIRST before pulling cloud data
            val pushedCount = repository.flushPendingSyncOps(householdId, uid, currentMonth)

            val data = repository.fetchAllDataFromCloud(householdId, uid)
            
            @Suppress("UNCHECKED_CAST")
            val incomeList = (data["income"] as? List<IncomeStream>)?.map { stream ->
                stream.copy(
                    householdId = householdId,
                    monthYear = if (stream.monthYear.isNullOrBlank()) currentMonth else stream.monthYear
                )
            } ?: emptyList()
            
            @Suppress("UNCHECKED_CAST")
            val categoriesList = (data["categories"] as? List<BudgetCategory>)?.map { cat ->
                cat.copy(
                    householdId = householdId,
                    monthYear = if (cat.monthYear.isNullOrBlank()) currentMonth else cat.monthYear
                )
            } ?: emptyList()
            
            @Suppress("UNCHECKED_CAST")
            val itemsList = (data["items"] as? List<EnvelopeItem>)?.map { item ->
                item.copy(
                    householdId = householdId,
                    monthYear = if (item.monthYear.isNullOrBlank()) currentMonth else item.monthYear
                )
            } ?: emptyList()
            
            @Suppress("UNCHECKED_CAST")
            val transactionsList = (data["transactions"] as? List<BudgetTransaction>)?.map { tx ->
                tx.copy(householdId = householdId)
            } ?: emptyList()

            // Merge cloud dataset with any still-pending local ops (never wipes unsynced offline work)
            repository.replaceLocalDataWithCloudData(householdId, incomeList, categoriesList, itemsList, transactionsList)
            repository.syncPayeeRulesFromCloud(householdId)
            
            if (isManual) {
                val msg = if (pushedCount > 0) {
                    "Cloud sync complete — uploaded $pushedCount offline change${if (pushedCount == 1) "" else "s"} and merged with Firebase!"
                } else {
                    "Cloud sync complete — phone and Firebase are in sync!"
                }
                _statusMessage.emit(StatusMessage(msg, MessageType.SUCCESS))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e("BudgetSync", "Cloud sync timed out", e)
            if (isManual) {
                _statusMessage.emit(StatusMessage("Cloud sync timed out. Working in offline mode.", MessageType.OFFLINE))
            }
        } catch (e: Exception) {
            Log.e("BudgetSync", "Cloud sync failed", e)
            if (isManual) {
                _statusMessage.emit(StatusMessage("Cloud sync failed: ${e.localizedMessage}", MessageType.ERROR))
            }
        } finally {
            _isSyncing.value = false
        }
    }

    private var realtimeSyncJob: kotlinx.coroutines.Job? = null

    private fun startRealtimeCloudSync(householdId: String) {
        realtimeSyncJob?.cancel()
        val uid = _userId.value ?: return

        realtimeSyncJob = viewModelScope.launch {
            repository.listenToRealtimeData(householdId, uid)
                .collect { data ->
                    val currentMonth = _selectedMonthYear.value ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))

                    @Suppress("UNCHECKED_CAST")
                    val incomeList = (data["income"] as? List<IncomeStream>)?.map { stream ->
                        stream.copy(
                            householdId = householdId,
                            monthYear = if (stream.monthYear.isNullOrBlank()) currentMonth else stream.monthYear
                        )
                    } ?: emptyList()

                    @Suppress("UNCHECKED_CAST")
                    val categoriesList = (data["categories"] as? List<BudgetCategory>)?.map { cat ->
                        cat.copy(
                            householdId = householdId,
                            monthYear = if (cat.monthYear.isNullOrBlank()) currentMonth else cat.monthYear
                        )
                    } ?: emptyList()

                    @Suppress("UNCHECKED_CAST")
                    val itemsList = (data["items"] as? List<EnvelopeItem>)?.map { item ->
                        item.copy(
                            householdId = householdId,
                            monthYear = if (item.monthYear.isNullOrBlank()) currentMonth else item.monthYear
                        )
                    } ?: emptyList()

                    @Suppress("UNCHECKED_CAST")
                    val transactionsList = (data["transactions"] as? List<BudgetTransaction>)?.map { tx ->
                        tx.copy(householdId = householdId)
                    } ?: emptyList()

                    repository.replaceLocalDataWithCloudData(householdId, incomeList, categoriesList, itemsList, transactionsList)
                    _isInitialSyncComplete.value = true
                }
        }
    }

    fun setMonthYear(monthYear: String) {
        _selectedMonthYear.value = monthYear
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val incomeStreams: StateFlow<List<IncomeStream>> = _householdId.combine(_selectedMonthYear) { hid, monthYear ->
        hid to monthYear
    }.flatMapLatest { (hid, monthYear) ->
        if (hid == null || monthYear == null) flowOf(emptyList()) 
        else repository.getAllIncomeStreams(hid, monthYear)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val categoriesWithItems: StateFlow<List<CategoryWithItems>> = _householdId.combine(_selectedMonthYear) { hid, monthYear ->
        hid to monthYear
    }.flatMapLatest { (hid, monthYear) ->
        if (hid == null || monthYear == null) flowOf(emptyList()) 
        else repository.getAllCategoriesWithItems(hid, monthYear)
    }.map { categories ->
        val today = LocalDate.now().dayOfMonth
        categories.map { categoryWithItems ->
            categoryWithItems.copy(
                items = categoryWithItems.items.sortedWith(
                    compareBy<EnvelopeItem> { item ->
                        val due = item.dueDay ?: return@compareBy 999
                        when {
                            due < today -> 0 // Past
                            due == today -> 1 // Today
                            due in today + 1..today + 5 -> 2 // Soon
                            else -> 3 // Future
                        }
                    }.thenBy { it.dueDay ?: 999 }
                )
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val transactions: StateFlow<List<BudgetTransaction>> = _householdId.flatMapLatest { hid ->
        if (hid == null) flowOf(emptyList()) else repository.getAllTransactions(hid)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val hasAnyBudgetData: StateFlow<Boolean> = _householdId.flatMapLatest { hid ->
        if (hid == null) flowOf(false) else repository.hasAnyBudgetData(hid)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val pendingCapturedNotifications: StateFlow<List<CapturedNotification>> =
        repository.getPendingCapturedNotifications()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val payeeRules: StateFlow<List<PayeeRule>> = _householdId.flatMapLatest { hid ->
        if (hid == null) flowOf(emptyList()) else repository.getPayeeRules(hid)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun leaveHousehold() {
        val uid = _userId.value ?: return
        viewModelScope.launch {
            try {
                val existing = _userProfile.value
                val profile = (existing ?: UserProfile(userId = uid)).copy(householdId = uid)
                handleSyncResult(repository.upsertUserProfile(profile))
                _userProfile.value = profile
                _householdId.value = uid
                startRealtimeCloudSync(uid)
                refreshHouseholdData(uid)
                repository.syncPayeeRulesFromCloud(uid)
                syncFromCloud(uid, isManual = false)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun saveIncomeStream(stream: IncomeStream) {
        val hid = _householdId.value ?: _userId.value ?: return
        val currentMonth = _selectedMonthYear.value ?: ""
        val streamWithHid = stream.copy(
            householdId = stream.householdId.ifEmpty { hid },
            monthYear = stream.monthYear.ifEmpty { currentMonth }
        )
        viewModelScope.launch { 
            _isSyncing.value = true
            try {
                handleSyncResult(repository.saveIncomeStream(streamWithHid))
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun deleteIncomeStream(stream: IncomeStream) {
        viewModelScope.launch { 
            _isSyncing.value = true
            try {
                handleSyncResult(repository.deleteIncomeStream(stream))
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun saveCategory(category: BudgetCategory) {
        val hid = _householdId.value ?: _userId.value ?: return
        val currentMonth = _selectedMonthYear.value ?: ""
        val catWithHid = category.copy(
            householdId = category.householdId.ifEmpty { hid },
            monthYear = category.monthYear.ifEmpty { currentMonth }
        )
        viewModelScope.launch { 
            _isSyncing.value = true
            try {
                handleSyncResult(repository.saveCategory(catWithHid))
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun deleteCategory(category: BudgetCategory) {
        viewModelScope.launch { 
            _isSyncing.value = true
            try {
                handleSyncResult(repository.deleteCategory(category))
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun reorderCategories(category: BudgetCategory, moveUp: Boolean) {
        val currentList = categoriesWithItems.value
        val index = currentList.indexOfFirst { it.category.id == category.id }
        if (index < 0) return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in currentList.indices) return

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                currentList.forEachIndexed { i, catWithItems ->
                    val newOrder = when (i) {
                        index -> targetIndex
                        targetIndex -> index
                        else -> i
                    }
                    val updatedCat = catWithItems.category.copy(displayOrder = newOrder)
                    handleSyncResult(repository.saveCategory(updatedCat))
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun updateAllCategoryOrders(categories: List<BudgetCategory>) {
        viewModelScope.launch {
            try {
                val updatedList = categories.mapIndexed { index, cat ->
                    cat.copy(displayOrder = index)
                }
                repository.saveCategories(updatedList)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun saveEnvelopeItem(item: EnvelopeItem) {
        val hid = _householdId.value ?: _userId.value ?: return
        val currentMonth = _selectedMonthYear.value ?: ""
        val itemWithHid = item.copy(
            householdId = item.householdId.ifEmpty { hid },
            monthYear = item.monthYear.ifEmpty { currentMonth }
        )
        viewModelScope.launch { 
            _isSyncing.value = true
            try {
                handleSyncResult(repository.saveEnvelopeItem(itemWithHid))
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /**
     * Creates a new BudgetCategory (if [existingCategoryId] is null) and a new EnvelopeItem
     * sequentially so Room's foreign-key constraint is always satisfied, then invokes [onCreated]
     * on the Main dispatcher so the Transaction form can immediately select the new envelope.
     */
    fun createCategoryAndItemForTransaction(
        existingCategoryId: String?,
        newCategoryName: String,
        itemName: String,
        plannedAmount: Double,
        onCreated: (category: BudgetCategory, item: EnvelopeItem) -> Unit
    ) {
        val uid = _userId.value ?: ""
        val hid = _householdId.value ?: uid
        val currentMonth = _selectedMonthYear.value
            ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))
        val trimmedItemName = itemName.trim()
        if (trimmedItemName.isEmpty()) return

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val targetCategory = if (!existingCategoryId.isNullOrBlank()) {
                    categoriesWithItems.value.find { it.category.id == existingCategoryId }?.category
                } else {
                    val trimmedCatName = newCategoryName.trim().ifBlank { "General" }
                    // Reuse an existing category if the user typed a name that already exists (case-insensitive)
                    val matchingExisting = categoriesWithItems.value
                        .find { it.category.name.equals(trimmedCatName, ignoreCase = true) }
                        ?.category
                    if (matchingExisting != null) {
                        matchingExisting
                    } else {
                        val createdCat = BudgetCategory(
                            id = UUID.randomUUID().toString(),
                            userId = uid,
                            householdId = hid,
                            monthYear = currentMonth,
                            name = trimmedCatName,
                            displayOrder = categoriesWithItems.value.size
                        )
                        handleSyncResult(repository.saveCategory(createdCat))
                        createdCat
                    }
                } ?: return@launch

                val existingSameItem = categoriesWithItems.value
                    .find { it.category.id == targetCategory.id }
                    ?.items
                    ?.find { it.name.equals(trimmedItemName, ignoreCase = true) }

                val finalItem = if (existingSameItem != null) {
                    existingSameItem
                } else {
                    val sanitizedPlanned = plannedAmount.coerceAtLeast(0.0)
                    val createdItem = EnvelopeItem(
                        id = UUID.randomUUID().toString(),
                        userId = uid,
                        householdId = hid,
                        monthYear = currentMonth,
                        categoryId = targetCategory.id,
                        name = trimmedItemName,
                        targetAmount = sanitizedPlanned,
                        allocatedAmount = sanitizedPlanned
                    )
                    handleSyncResult(repository.saveEnvelopeItem(createdItem))
                    createdItem
                }

                onCreated(targetCategory, finalItem)
                _statusMessage.emit(
                    StatusMessage(
                        "Added \"${finalItem.name}\" under ${targetCategory.name}",
                        MessageType.SUCCESS
                    )
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.emit(
                    StatusMessage(
                        "Could not create envelope: ${e.localizedMessage ?: "error"}",
                        MessageType.ERROR
                    )
                )
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /**
     * Applies user-confirmed recurring bills from the read-only statement scanner onto the
     * Calendar / Budget envelopes (sets dueDay and creates missing BudgetCategory/EnvelopeItem).
     * NEVER inserts any BudgetTransaction into the ledger.
     */
    fun applyRecurringBillsToCalendar(bills: List<DetectedRecurringBill>) {
        if (bills.isEmpty()) return
        val uid = _userId.value ?: ""
        val hid = _householdId.value ?: uid
        val currentMonth = _selectedMonthYear.value
            ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val currentCats = categoriesWithItems.value.toMutableList()
                val catByName = currentCats.associateBy { it.category.name.trim().lowercase() }.toMutableMap()
                val itemById = currentCats.flatMap { it.items }.associateBy { it.id }.toMutableMap()
                var nextOrder = (currentCats.maxOfOrNull { it.category.displayOrder } ?: -1) + 1
                var updatedCount = 0
                var createdCount = 0

                for (bill in bills) {
                    val occurrencesPerMonth = when (bill.billFrequency) {
                        BillFrequency.MULTI_WEEKLY -> {
                            val dows = bill.daysOfWeek.split(",").count { it.trim().toIntOrNull() in 1..7 }.coerceAtLeast(2)
                            dows * 4
                        }
                        BillFrequency.WEEKLY -> 4
                        BillFrequency.BI_WEEKLY -> 2
                        else -> 1
                    }
                    val estimatedMonthlyTotal = kotlin.math.round(bill.typicalAmount * occurrencesPerMonth * 100.0) / 100.0
                    val perPayment = if (bill.billFrequency != BillFrequency.MONTHLY) bill.typicalAmount else 0.0

                    val existing = bill.matchedItemId?.let { itemById[it] }
                    if (existing != null) {
                        val newTarget = if (existing.targetAmount <= 0.001) estimatedMonthlyTotal else existing.targetAmount
                        val updatedItem = existing.copy(
                            dueDay = bill.typicalDayOfMonth,
                            billFrequency = bill.billFrequency,
                            billAnchorDate = bill.anchorDate,
                            billDaysOfWeek = bill.daysOfWeek,
                            billPaymentAmount = perPayment,
                            targetAmount = newTarget,
                            allocatedAmount = if (existing.allocatedAmount <= 0.001) newTarget else existing.allocatedAmount
                        )
                        handleSyncResult(repository.saveEnvelopeItem(updatedItem))
                        itemById[updatedItem.id] = updatedItem
                        updatedCount++
                    } else {
                        val catName = bill.suggestedCategoryName.ifBlank { "Bills" }
                        val catKey = catName.trim().lowercase()
                        val targetCategory = catByName[catKey]?.category ?: run {
                            val newCat = BudgetCategory(
                                id = UUID.randomUUID().toString(),
                                userId = uid,
                                householdId = hid,
                                monthYear = currentMonth,
                                name = catName,
                                displayOrder = nextOrder++
                            )
                            handleSyncResult(repository.saveCategory(newCat))
                            catByName[catKey] = CategoryWithItems(newCat, emptyList())
                            newCat
                        }

                        val newItem = EnvelopeItem(
                            id = UUID.randomUUID().toString(),
                            userId = uid,
                            householdId = hid,
                            monthYear = currentMonth,
                            categoryId = targetCategory.id,
                            name = bill.suggestedItemName.ifBlank { bill.displayName },
                            targetAmount = estimatedMonthlyTotal,
                            allocatedAmount = estimatedMonthlyTotal,
                            dueDay = bill.typicalDayOfMonth,
                            billFrequency = bill.billFrequency,
                            billAnchorDate = bill.anchorDate,
                            billDaysOfWeek = bill.daysOfWeek,
                            billPaymentAmount = perPayment
                        )
                        handleSyncResult(repository.saveEnvelopeItem(newItem))
                        itemById[newItem.id] = newItem
                        createdCount++
                    }
                }

                val totalTracked = updatedCount + createdCount
                _statusMessage.emit(
                    StatusMessage(
                        "Tracked $totalTracked recurring bill${if (totalTracked == 1) "" else "s"} on Calendar (no transactions added).",
                        MessageType.SUCCESS
                    )
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.emit(
                    StatusMessage("Failed to save recurring bills: ${e.localizedMessage ?: "error"}", MessageType.ERROR)
                )
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /**
     * Builds the user's monthly budget from the First-Time Guided Setup Wizard:
     *  - Creates/updates confirmed IncomeStreams (including weekly/bi-weekly/twice-monthly/monthly pay periods)
     *  - Creates/updates confirmed Recurring Bills with full multi-occurrence schedules
     *  - Creates/updates confirmed Everyday Variable Expense envelopes using 3-month averages
     *  - Optionally sets the initial starting bank balance for Paycheck Planner anchoring
     * NEVER inserts historical bank CSV transactions into the ledger.
     */
    fun applyFirstTimeBudgetSetup(
        detectedIncomes: List<DetectedIncomeStream>,
        recurringBills: List<DetectedRecurringBill>,
        variableExpenses: List<SuggestedVariableEnvelope>,
        startingBankBalance: Double? = null
    ) {
        val uid = _userId.value ?: ""
        val hid = _householdId.value ?: uid
        val currentMonth = _selectedMonthYear.value
            ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                // 1. Save Income Streams (deduped by sourceName in current month)
                val existingStreamNames = incomeStreams.value
                    .map { it.sourceName.trim().lowercase() }
                    .toMutableSet()
                var addedIncomes = 0

                for (inc in detectedIncomes) {
                    val cleanName = inc.sourceName.trim().ifBlank { "Paycheck" }
                    val key = cleanName.lowercase()
                    if (key in existingStreamNames) continue
                    val stream = IncomeStream(
                        id = UUID.randomUUID().toString(),
                        userId = uid,
                        householdId = hid,
                        monthYear = currentMonth,
                        sourceName = cleanName,
                        monthlyAmount = inc.perPaycheckAmount.coerceAtLeast(0.0),
                        payScheduleType = inc.payScheduleType,
                        anchorDate = inc.anchorDate,
                        payDays = inc.payDays
                    )
                    handleSyncResult(repository.saveIncomeStream(stream))
                    existingStreamNames.add(key)
                    addedIncomes++
                }

                // 2. Prepare category & item lookup maps
                val currentCats = categoriesWithItems.value.toMutableList()
                val catByName = currentCats.associateBy { it.category.name.trim().lowercase() }.toMutableMap()
                val itemByCatAndName = currentCats
                    .flatMap { cat ->
                        cat.items.map { item ->
                            "${cat.category.name.trim().lowercase()}|${item.name.trim().lowercase()}" to item
                        }
                    }
                    .toMap()
                    .toMutableMap()
                var nextOrder = (currentCats.maxOfOrNull { it.category.displayOrder } ?: -1) + 1

                suspend fun getOrCreateCategory(rawCatName: String): BudgetCategory {
                    val cleanCat = rawCatName.trim().ifBlank { "Personal" }
                    val catKey = cleanCat.lowercase()
                    return catByName[catKey]?.category ?: run {
                        val newCat = BudgetCategory(
                            id = UUID.randomUUID().toString(),
                            userId = uid,
                            householdId = hid,
                            monthYear = currentMonth,
                            name = cleanCat,
                            displayOrder = nextOrder++
                        )
                        handleSyncResult(repository.saveCategory(newCat))
                        catByName[catKey] = CategoryWithItems(newCat, emptyList())
                        newCat
                    }
                }

                // 3. Save Recurring Bills with exact schedules & per-payment amounts
                var savedBills = 0
                for (bill in recurringBills) {
                    val cat = getOrCreateCategory(bill.suggestedCategoryName.ifBlank { "Bills" })
                    val itemName = bill.suggestedItemName.ifBlank { bill.displayName }.trim()
                    val itemKey = "${cat.name.trim().lowercase()}|${itemName.lowercase()}"
                    val occurrencesPerMonth = when (bill.billFrequency) {
                        BillFrequency.MULTI_WEEKLY -> {
                            val dows = bill.daysOfWeek.split(",").count { it.trim().toIntOrNull() in 1..7 }.coerceAtLeast(2)
                            dows * 4
                        }
                        BillFrequency.WEEKLY -> 4
                        BillFrequency.BI_WEEKLY -> 2
                        else -> 1
                    }
                    val monthlyTarget = kotlin.math.round(bill.typicalAmount * occurrencesPerMonth * 100.0) / 100.0
                    val perPayment = if (bill.billFrequency != BillFrequency.MONTHLY) bill.typicalAmount else 0.0

                    val existing = itemByCatAndName[itemKey]
                    val toSave = existing?.copy(
                        targetAmount = if (existing.targetAmount <= 0.001) monthlyTarget else existing.targetAmount,
                        allocatedAmount = if (existing.allocatedAmount <= 0.001) monthlyTarget else existing.allocatedAmount,
                        dueDay = bill.typicalDayOfMonth,
                        billFrequency = bill.billFrequency,
                        billAnchorDate = bill.anchorDate,
                        billDaysOfWeek = bill.daysOfWeek,
                        billPaymentAmount = perPayment
                    ) ?: EnvelopeItem(
                        id = UUID.randomUUID().toString(),
                        userId = uid,
                        householdId = hid,
                        monthYear = currentMonth,
                        categoryId = cat.id,
                        name = itemName,
                        targetAmount = monthlyTarget,
                        allocatedAmount = monthlyTarget,
                        dueDay = bill.typicalDayOfMonth,
                        billFrequency = bill.billFrequency,
                        billAnchorDate = bill.anchorDate,
                        billDaysOfWeek = bill.daysOfWeek,
                        billPaymentAmount = perPayment
                    )
                    handleSyncResult(repository.saveEnvelopeItem(toSave))
                    itemByCatAndName[itemKey] = toSave
                    savedBills++
                }

                // 4. Save Everyday Variable Spending Envelopes
                var savedEnvelopes = 0
                for (env in variableExpenses) {
                    val cat = getOrCreateCategory(env.categoryName.ifBlank { "Personal" })
                    val itemName = env.itemName.trim().ifBlank { "Everyday & Misc" }
                    val itemKey = "${cat.name.trim().lowercase()}|${itemName.lowercase()}"
                    val budgetTarget = env.suggestedBudget.coerceAtLeast(0.0)

                    val existing = itemByCatAndName[itemKey]
                    val toSave = existing?.copy(
                        targetAmount = if (existing.targetAmount <= 0.001) budgetTarget else existing.targetAmount,
                        allocatedAmount = if (existing.allocatedAmount <= 0.001) budgetTarget else existing.allocatedAmount
                    ) ?: EnvelopeItem(
                        id = UUID.randomUUID().toString(),
                        userId = uid,
                        householdId = hid,
                        monthYear = currentMonth,
                        categoryId = cat.id,
                        name = itemName,
                        targetAmount = budgetTarget,
                        allocatedAmount = budgetTarget
                    )
                    handleSyncResult(repository.saveEnvelopeItem(toSave))
                    itemByCatAndName[itemKey] = toSave
                    savedEnvelopes++
                }

                // 5. Optional Starting Bank Balance anchor (only if user has no starting balance yet)
                val profile = _userProfile.value
                if (startingBankBalance != null && profile != null) {
                    val summary = BankReconciler.computeBalanceSummary(profile, transactions.value)
                    if (!summary.hasStartingBalance && !summary.hasEverReconciled) {
                        val todayStr = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
                        val startingTx = BudgetTransaction(
                            id = UUID.randomUUID().toString(),
                            userId = uid,
                            householdId = hid,
                            type = if (startingBankBalance >= 0.0) TransactionType.INCOME else TransactionType.EXPENSE,
                            amount = abs(startingBankBalance),
                            date = todayStr,
                            merchant = "Starting Balance",
                            note = "Detected during Guided Budget Setup",
                            reconcileStatus = ReconcileStatus.RECONCILED,
                            source = TransactionSource.STARTING_BALANCE,
                            approved = true
                        )
                        val updatedProfile = profile.copy(
                            reconciledBalance = startingBankBalance,
                            reconciledAt = todayStr
                        )
                        _userProfile.value = updatedProfile
                        repository.saveTransaction(startingTx)
                        repository.upsertUserProfile(updatedProfile)
                    }
                }

                val totalItems = savedBills + savedEnvelopes
                _statusMessage.emit(
                    StatusMessage(
                        "Your budget is ready! Added $addedIncomes paycheck${if (addedIncomes == 1) "" else "s"} & $totalItems budget envelope${if (totalItems == 1) "" else "s"}.",
                        MessageType.SUCCESS
                    )
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.emit(
                    StatusMessage("Setup failed: ${e.localizedMessage ?: "error"}", MessageType.ERROR)
                )
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun updateCheckingBuffer(newBuffer: Double) {
        val profile = _userProfile.value ?: return
        val sanitized = newBuffer.coerceAtLeast(0.0)
        val updated = profile.copy(checkingBuffer = sanitized)
        _userProfile.value = updated
        viewModelScope.launch {
            try {
                handleSyncResult(repository.upsertUserProfile(updated))
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun deleteEnvelopeItem(item: EnvelopeItem) {
        viewModelScope.launch { 
            _isSyncing.value = true
            try {
                handleSyncResult(repository.deleteEnvelopeItem(item))
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun saveTransaction(transaction: BudgetTransaction) {
        val hid = _householdId.value ?: _userId.value ?: return
        val transWithHid = if (transaction.householdId.isEmpty()) transaction.copy(householdId = hid) else transaction
        viewModelScope.launch { 
            _isSyncing.value = true
            try {
                handleSyncResult(repository.saveTransaction(transWithHid))
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun deleteTransaction(transaction: BudgetTransaction) {
        viewModelScope.launch { 
            _isSyncing.value = true
            try {
                handleSyncResult(repository.deleteTransaction(transaction))
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun toggleTransactionCleared(transaction: BudgetTransaction) {
        if (transaction.reconcileStatus == ReconcileStatus.RECONCILED) return
        val nextStatus = if (transaction.reconcileStatus == ReconcileStatus.CLEARED) {
            ReconcileStatus.UNCLEARED
        } else {
            ReconcileStatus.CLEARED
        }
        saveTransaction(transaction.copy(reconcileStatus = nextStatus))
    }

    fun setAllOpenTransactionsCleared(cleared: Boolean) {
        val targetStatus = if (cleared) ReconcileStatus.CLEARED else ReconcileStatus.UNCLEARED
        val toUpdate = transactions.value
            .filter { it.reconcileStatus != ReconcileStatus.RECONCILED && it.reconcileStatus != targetStatus }
            .map { it.copy(reconcileStatus = targetStatus) }
        if (toUpdate.isEmpty()) return

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                handleSyncResult(repository.saveTransactionsBatch(toUpdate))
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun approveTransaction(transaction: BudgetTransaction) {
        if (transaction.approved) return
        saveTransaction(transaction.copy(approved = true))
    }

    fun approveAllTransactions() {
        val toApprove = transactions.value
            .filter { !it.approved }
            .map { it.copy(approved = true) }
        if (toApprove.isEmpty()) return

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                handleSyncResult(
                    repository.saveTransactionsBatch(toApprove),
                    successMessage = "Approved ${toApprove.size} transaction${if (toApprove.size == 1) "" else "s"}"
                )
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun learnPayeeRule(
        rawMerchant: String,
        cleanPayeeName: String = "",
        itemId: String?,
        itemName: String = "",
        categoryName: String = ""
    ) {
        val hid = _householdId.value ?: _userId.value ?: return
        val uid = _userId.value ?: ""
        val keyword = MerchantCategorizer.deriveMatchKeyword(rawMerchant)
        if (keyword.length < 3) return

        val resolvedClean = cleanPayeeName.ifBlank {
            keyword.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }

        viewModelScope.launch {
            try {
                val existingRules = repository.getPayeeRulesSync(hid)
                val existing = existingRules.firstOrNull {
                    MerchantCategorizer.normalize(it.matchText) == MerchantCategorizer.normalize(keyword)
                }
                val rule = existing?.copy(
                    cleanPayeeName = resolvedClean,
                    defaultItemId = itemId ?: existing.defaultItemId,
                    defaultItemName = itemName.ifBlank { existing.defaultItemName },
                    defaultCategoryName = categoryName.ifBlank { existing.defaultCategoryName }
                ) ?: PayeeRule(
                    id = UUID.randomUUID().toString(),
                    userId = uid,
                    householdId = hid,
                    matchText = keyword,
                    matchOperator = "CONTAINS",
                    cleanPayeeName = resolvedClean,
                    defaultItemId = itemId,
                    defaultItemName = itemName,
                    defaultCategoryName = categoryName
                )
                repository.savePayeeRule(rule)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun deletePayeeRule(rule: PayeeRule) {
        viewModelScope.launch {
            try {
                handleSyncResult(repository.deletePayeeRule(rule), successMessage = "Deleted rule for ${rule.cleanPayeeName}")
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /**
     * YNAB pure single-ledger reconciliation:
     * 1. Computes difference = actualBankBalance - summary.clearedBalance.
     * 2. If createAdjustment && diff != 0, creates ONE real Starting Balance (first time)
     *    or Reconciliation Adjustment transaction marked RECONCILED + approved.
     * 3. Locks all currently CLEARED transactions as RECONCILED + approved in ONE atomic Firestore WriteBatch.
     * 4. Records reconciledAt = todayStr on UserProfile.
     * Locking CLEARED -> RECONCILED never alters clearedBalance by even $0.01!
     */
    fun reconcileAccount(
        actualBankBalance: Double,
        createAdjustment: Boolean
    ) {
        val profile = _userProfile.value ?: return
        val hid = _householdId.value ?: _userId.value ?: return
        val uid = _userId.value ?: ""
        val allTxs = transactions.value
        val summary = BankReconciler.computeBalanceSummary(profile, allTxs)
        val diff = BankReconciler.computeDifference(actualBankBalance, summary.clearedBalance)

        val todayStr = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)

        val toLock = allTxs
            .filter { it.reconcileStatus == ReconcileStatus.CLEARED }
            .map { it.copy(reconcileStatus = ReconcileStatus.RECONCILED, approved = true) }
            .toMutableList()

        val isFirstStartingBalance = !summary.hasStartingBalance && !summary.hasEverReconciled

        if (createAdjustment && !BankReconciler.isBalanced(diff)) {
            toLock.add(
                BudgetTransaction(
                    id = UUID.randomUUID().toString(),
                    userId = uid,
                    householdId = hid,
                    type = if (diff > 0) TransactionType.INCOME else TransactionType.EXPENSE,
                    amount = abs(diff),
                    date = todayStr,
                    merchant = if (isFirstStartingBalance) "Starting Balance" else "Reconciliation Adjustment",
                    note = if (isFirstStartingBalance) "Initial checking balance" else "Bank reconciliation adjustment",
                    reconcileStatus = ReconcileStatus.RECONCILED,
                    source = if (isFirstStartingBalance) TransactionSource.STARTING_BALANCE else TransactionSource.ADJUSTMENT,
                    approved = true
                )
            )
        }

        val updatedProfile = profile.copy(
            reconciledBalance = actualBankBalance,
            reconciledAt = todayStr
        )

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                if (toLock.isNotEmpty()) {
                    val batchResult = repository.saveTransactionsBatch(toLock)
                    if (batchResult is SyncResult.Error) {
                        handleSyncResult(batchResult)
                        return@launch
                    }
                }
                _userProfile.value = updatedProfile
                val result = repository.upsertUserProfile(updatedProfile)
                val msg = when {
                    createAdjustment && !BankReconciler.isBalanced(diff) && isFirstStartingBalance ->
                        "Starting balance set — account reconciled at $${"%,.2f".format(actualBankBalance)}!"
                    createAdjustment && !BankReconciler.isBalanced(diff) ->
                        "Account reconciled with $${"%,.2f".format(abs(diff))} adjustment"
                    else ->
                        "Account reconciled at $${"%,.2f".format(summary.clearedBalance)}!"
                }
                handleSyncResult(result, successMessage = msg)
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.emit(StatusMessage("Reconciliation failed: ${e.localizedMessage}", MessageType.ERROR))
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun importCsvTransactions(
        rows: List<ParsedCsvTransaction>,
        autoCreateMissing: Boolean = true,
        deferCategorization: Boolean = false
    ) {
        if (rows.isEmpty()) return
        val hid = _householdId.value ?: _userId.value ?: return
        val uid = _userId.value ?: ""

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val outcome = repository.importStatementWithAutoCreate(
                    householdId = hid,
                    userId = uid,
                    rows = rows,
                    autoCreateMissing = autoCreateMissing,
                    deferCategorization = deferCategorization
                )
                val summaryParts = buildList {
                    if (outcome.importedCount > 0) add("${outcome.importedCount} new")
                    if (outcome.matchedCount > 0) add("${outcome.matchedCount} matched")
                }
                val createdParts = buildList {
                    if (outcome.createdCategoriesCount > 0) add("${outcome.createdCategoriesCount} cat")
                    if (outcome.createdItemsCount > 0) add("${outcome.createdItemsCount} items")
                    if (outcome.createdIncomeCount > 0) add("${outcome.createdIncomeCount} income")
                }
                val baseMsg = if (summaryParts.isNotEmpty()) "Imported ${summaryParts.joinToString(", ")}" else "Statement processed"
                val suffix = if (createdParts.isNotEmpty()) " (created ${createdParts.joinToString(", ")})" else ""
                val tail = if (deferCategorization) " — expenses moved to Uncategorized (Assign Later)" else " — ready to approve"
                handleSyncResult(
                    outcome.syncResult,
                    successMessage = "$baseMsg$suffix$tail"
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.emit(StatusMessage("Statement import failed: ${e.localizedMessage}", MessageType.ERROR))
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun approveCapturedNotification(
        capture: CapturedNotification,
        itemId: String? = null,
        markCleared: Boolean = false
    ) {
        val hid = _householdId.value ?: _userId.value ?: return
        val uid = _userId.value ?: ""
        val txType = if (capture.parsedType == "INCOME") TransactionType.INCOME else TransactionType.EXPENSE
        val merchantName = capture.parsedMerchant.ifBlank { capture.appLabel }
        val resolvedItemId = if (txType == TransactionType.EXPENSE) {
            itemId ?: MerchantCategorizer.suggestEnvelopeItemId(
                merchant = merchantName,
                historyMap = MerchantCategorizer.buildHistoryMap(transactions.value),
                categoriesWithItems = categoriesWithItems.value
            )
        } else null
        val resolvedStreamId = if (txType == TransactionType.INCOME) {
            MerchantCategorizer.suggestIncomeStreamId(merchantName, incomeStreams.value)
        } else null

        val tx = BudgetTransaction(
            id = UUID.randomUUID().toString(),
            userId = uid,
            householdId = hid,
            type = txType,
            amount = capture.parsedAmount,
            date = capture.capturedDate.ifBlank { LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE) },
            merchant = merchantName,
            note = "Captured from ${capture.appLabel}",
            itemId = resolvedItemId,
            incomeStreamId = resolvedStreamId,
            reconcileStatus = if (markCleared) ReconcileStatus.CLEARED else ReconcileStatus.UNCLEARED,
            source = TransactionSource.NOTIFICATION
        )

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val result = repository.saveTransaction(tx)
                if (result !is SyncResult.Error) {
                    repository.updateCapturedNotificationStatus(capture.id, CaptureStatus.APPROVED)
                }
                handleSyncResult(result, successMessage = "Approved ${tx.merchant} ($${"%,.2f".format(tx.amount)})")
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun dismissCapturedNotification(captureId: String) {
        viewModelScope.launch {
            try {
                repository.updateCapturedNotificationStatus(captureId, CaptureStatus.DISMISSED)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun markCapturedNotificationApproved(captureId: String) {
        viewModelScope.launch {
            try {
                repository.updateCapturedNotificationStatus(captureId, CaptureStatus.APPROVED)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun injectSampleCapturedNotification() {
        val todayStr = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
        val now = System.currentTimeMillis()
        val sample = CapturedNotification(
            id = UUID.randomUUID().toString(),
            packageName = "com.td",
            appLabel = "Bank Alert (Sample)",
            title = "Purchase Alert",
            text = "You spent $14.85 at Tim Hortons on card ending 4421.",
            parsedAmount = 14.85,
            parsedMerchant = "Tim Hortons",
            parsedType = "EXPENSE",
            capturedDate = todayStr,
            capturedAtMillis = now,
            status = CaptureStatus.PENDING,
            dedupeKey = "sample|$now"
        )
        viewModelScope.launch {
            try {
                repository.upsertCapturedNotification(sample)
                _statusMessage.emit(StatusMessage("Sample bank alert added to Capture Inbox", MessageType.INFO))
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun resetAllHouseholdData() {
        val hid = _householdId.value ?: return
        val uid = _userId.value ?: ""
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val result = repository.clearHouseholdData(hid, uid)
                // Also reset reconciled bank anchor & checking buffer so "Start from scratch" is a true clean slate
                _userProfile.value?.let { profile ->
                    val resetProfile = profile.copy(
                        reconciledBalance = 0.0,
                        reconciledAt = "",
                        checkingBuffer = 0.0
                    )
                    _userProfile.value = resetProfile
                    repository.upsertUserProfile(resetProfile)
                }
                _isInitialSyncComplete.value = true
                handleSyncResult(result, successMessage = "Budget data reset — starting fresh!")
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.emit(StatusMessage("Failed to reset data: ${e.message}", MessageType.ERROR))
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun clearAllTransactions() {
        val hid = _householdId.value ?: return
        val uid = _userId.value ?: ""
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val result = repository.clearAllTransactionsForHousehold(hid, uid)
                handleSyncResult(result, successMessage = "All transactions cleared for every month")
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.emit(StatusMessage("Failed to clear transactions: ${e.message}", MessageType.ERROR))
            } finally {
                _isSyncing.value = false
            }
        }
    }

    private suspend fun handleSyncResult(result: SyncResult, successMessage: String? = null) {
        when (result) {
            is SyncResult.Synced -> {
                successMessage?.let { _statusMessage.emit(StatusMessage(it, MessageType.SUCCESS)) }
            }
            is SyncResult.LocalOnly -> {
                _statusMessage.emit(StatusMessage("Saved locally (Cloud sync unavailable)", MessageType.OFFLINE))
            }
            is SyncResult.Error -> {
                _statusMessage.emit(StatusMessage("Error: ${result.message}", MessageType.ERROR))
            }
        }
    }

    fun copyBudget(fromMonth: String, toMonth: String) {
        val hid = _householdId.value ?: return
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val result = repository.copyBudget(hid, fromMonth, toMonth)
                handleSyncResult(result, successMessage = "Budget created for $toMonth")
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.emit(StatusMessage("Failed to create budget", MessageType.ERROR))
            } finally {
                _isSyncing.value = false
            }
        }
    }
}
