package com.henry.budgetmvp.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.BudgetCategory
import com.henry.budgetmvp.data.CapturedNotification
import com.henry.budgetmvp.data.IncomeStream
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.ReconcileStatus
import com.henry.budgetmvp.data.TransactionSource
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.ui.screens.*
import com.henry.budgetmvp.ui.components.*
import com.henry.budgetmvp.data.StatusMessage
import com.henry.budgetmvp.data.MessageType
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.viewmodel.AuthViewModel
import com.henry.budgetmvp.viewmodel.BudgetViewModel
import com.henry.budgetmvp.util.BankReconciler
import com.henry.budgetmvp.util.getEffectiveMonthlyIncome
import com.henry.budgetmvp.util.getMonthlyGoalForMonth
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.UUID

@Composable
private fun RowScope.NavigationTabItem(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val activeColor = if (isDark) MintAccent else NavyHeader
    val contentColor = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    Box(
        modifier = Modifier
            .weight(1f)
            .height(54.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null, // Disables ripple bleeding onto adjacent tabs
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(21.dp),
                tint = contentColor
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation(
    viewModel: BudgetViewModel,
    authViewModel: AuthViewModel,
    versionName: String,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
) {
    val user by authViewModel.userState.collectAsState()
    val authLoading by authViewModel.loading.collectAsState()
    val authError by authViewModel.error.collectAsState()
    
    val streams by viewModel.incomeStreams.collectAsState()
    val categoriesWithItems by viewModel.categoriesWithItems.collectAsState()
    val transactions by viewModel.transactions.collectAsState()
    val pendingCapturedNotifications by viewModel.pendingCapturedNotifications.collectAsState()
    val payeeRules by viewModel.payeeRules.collectAsState()
    val pendingInvites by viewModel.pendingInvites.collectAsState()
    val hasAnyBudgetData by viewModel.hasAnyBudgetData.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val userProfile by viewModel.userProfile.collectAsState()

    val coroutineScope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    var currentScreen by remember { mutableStateOf(if (user != null) Screen.HOME else Screen.LOGIN) }
    var isUncategorizedBubblesOpen by remember { mutableStateOf(false) }

    LaunchedEffect(currentScreen) {
        isUncategorizedBubblesOpen = false
    }

    var currentDate by remember { mutableStateOf(LocalDate.now()) }
    val currentMonthYear = remember(currentDate) { 
        currentDate.format(DateTimeFormatter.ofPattern("yyyy-MM")) 
    }

    // Sync screen state with auth state
    LaunchedEffect(user) {
        if (user == null) {
            currentScreen = Screen.LOGIN
        } else if ((currentScreen == Screen.LOGIN) || (currentScreen == Screen.SIGNUP)) {
            currentScreen = Screen.HOME
        }
    }

    val filteredTransactions = remember(transactions, currentDate) {
        transactions.filter { tx ->
            try {
                val txDate = LocalDate.parse(tx.date)
                txDate.month == currentDate.month && txDate.year == currentDate.year
            } catch (e: Exception) {
                false
            }
        }
    }

    val totalReceivedIncome = remember(filteredTransactions) {
        filteredTransactions.asSequence()
            .filter { it.type == TransactionType.INCOME && !TransactionSource.isBalanceOnly(it) }
            .sumOf { it.amount }
    }

    val currentYearMonth = remember(currentDate) { YearMonth.from(currentDate) }

    val receivedByStreamForMonth = remember(filteredTransactions) {
        filteredTransactions.asSequence()
            .filter {
                it.type == TransactionType.INCOME &&
                    !TransactionSource.isBalanceOnly(it) &&
                    !it.incomeStreamId.isNullOrBlank()
            }
            .groupBy { it.incomeStreamId!! }
            .mapValues { (_, txs) -> txs.sumOf { it.amount } }
    }

    val totalPlannedIncomeForMonth = remember(streams, currentYearMonth, receivedByStreamForMonth) {
        streams.sumOf { stream ->
            stream.getEffectiveMonthlyIncome(
                yearMonth = currentYearMonth,
                receivedForStream = receivedByStreamForMonth[stream.id] ?: 0.0
            )
        }
    }

    val totalSpentExpenses = remember(filteredTransactions) {
        filteredTransactions.asSequence()
            .filter { it.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(it) }
            .sumOf { it.amount }
    }

    val totalPlannedExpenses = remember(categoriesWithItems) {
        categoriesWithItems.sumOf { cat ->
            cat.items.sumOf { it.targetAmount }
        }
    }

    val unassignedFunds by remember(totalReceivedIncome, totalPlannedIncomeForMonth, categoriesWithItems) {
        derivedStateOf {
            totalPlannedIncomeForMonth - totalPlannedExpenses
        }
    }

    // Bottom Sheet States
    var showIncomeSheet by remember { mutableStateOf(false) }
    var editingStream by remember { mutableStateOf<IncomeStream?>(null) }
    var showIncomeDetailSheet by remember { mutableStateOf(false) }
    var selectedStreamForDetail by remember { mutableStateOf<IncomeStream?>(null) }

    var showCategorySheet by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<BudgetCategory?>(null) }

    var showItemSheet by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<EnvelopeItem?>(null) }
    var activeCategoryId by remember { mutableStateOf<String?>(null) }
    var showItemDetailSheet by remember { mutableStateOf(false) }
    var selectedItemForDetail by remember { mutableStateOf<EnvelopeItem?>(null) }

    var showTransactionEditSheet by remember { mutableStateOf(false) }
    var editingTransaction by remember { mutableStateOf<BudgetTransaction?>(null) }
    var pendingApprovalCaptureId by remember { mutableStateOf<String?>(null) }
    var reconciledEditWarningTarget by remember { mutableStateOf<BudgetTransaction?>(null) }

    val requestEditTransaction: (BudgetTransaction) -> Unit = { tx ->
        if (tx.reconcileStatus == ReconcileStatus.RECONCILED) {
            reconciledEditWarningTarget = tx
        } else {
            editingTransaction = tx
            showTransactionEditSheet = true
        }
    }

    var showLogoutDialog by remember { mutableStateOf(false) }
    var forceShowBudgetForMonth by remember { mutableStateOf<String?>(null) }
    val collapsedCategories = remember { mutableStateListOf<String>() }

    // --- SNACKBAR / BANNER STATE ---
    val snackbarHostState = remember { SnackbarHostState() }
    val statusMessage by viewModel.statusMessage.collectAsState(initial = null)

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(
                message = msg.message,
                duration = SnackbarDuration.Short,
                withDismissAction = true
            )
        }
    }

    val isOverlayScreen = currentScreen == Screen.HOUSEHOLD || currentScreen == Screen.SETTINGS || currentScreen == Screen.INCOME || currentScreen == Screen.RECONCILE
    val showDrawer = currentScreen != Screen.LOGIN && currentScreen != Screen.SIGNUP

    BackHandler(enabled = currentScreen == Screen.INCOME) {
        currentScreen = Screen.BUDGET
    }
    BackHandler(enabled = currentScreen == Screen.RECONCILE) {
        currentScreen = Screen.TRANSACTIONS
    }
    BackHandler(enabled = currentScreen == Screen.SETTINGS || currentScreen == Screen.HOUSEHOLD) {
        currentScreen = Screen.HOME
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = showDrawer && (currentScreen == Screen.HOME || currentScreen == Screen.BUDGET) && !isOverlayScreen,
            drawerContent = {
                if (showDrawer) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        ModalDrawerSheet(
                            modifier = Modifier.width(310.dp),
                            drawerContainerColor = MaterialTheme.colorScheme.surface,
                            drawerShape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
                            windowInsets = WindowInsets(0)
                        ) {
                            val profileName = userProfile?.userName?.takeIf { it.isNotBlank() }
                                ?: if (user?.email?.contains("henrywall", ignoreCase = true) == true) "Henry Wall"
                                else user?.email?.substringBefore("@")?.replaceFirstChar { it.uppercase() } ?: "Friend"

                            val initials = profileName.split(" ").filter { it.isNotEmpty() }.take(2).map { it.first().uppercase() }.joinToString("")
                            
                            // Midnight Navy Profile Header (Matches Budget & Home Headers)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(NavyHeader)
                                    .statusBarsPadding()
                                    .padding(horizontal = 24.dp, vertical = 22.dp)
                            ) {
                                Column {
                                    Surface(
                                        modifier = Modifier.size(58.dp),
                                        shape = CircleShape,
                                        color = Color.White
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = initials,
                                                style = MaterialTheme.typography.headlineSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = NavyHeader
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(14.dp))

                                    Text(
                                        text = profileName,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = user?.email ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NavyTextMuted
                                    )

                                    Spacer(modifier = Modifier.height(12.dp))

                                    // Sync Pill
                                    Surface(
                                        color = if (isSyncing) Color(0xFFF59E0B).copy(alpha = 0.18f) else MintAccent.copy(alpha = 0.18f),
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, if (isSyncing) Color(0xFFF59E0B).copy(alpha = 0.4f) else MintAccent.copy(alpha = 0.4f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = if (isSyncing) Lucide.RefreshCw else Lucide.Cloud,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp),
                                                tint = if (isSyncing) Color(0xFFFBBF24) else MintAccent
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (isSyncing) "Syncing..." else "Synced",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isSyncing) Color(0xFFFBBF24) else MintAccent
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            
                            // Navigation Items
                            NavigationDrawerItem(
                                label = { Text("Household & Family", fontWeight = FontWeight.Medium) },
                                selected = currentScreen == Screen.HOUSEHOLD,
                                onClick = { 
                                    currentScreen = Screen.HOUSEHOLD
                                    coroutineScope.launch { drawerState.close() }
                                },
                                icon = { 
                                    BadgedBox(
                                        badge = {
                                            if (pendingInvites.isNotEmpty()) {
                                                Badge(containerColor = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    ) {
                                        Icon(Lucide.Users, contentDescription = null, modifier = Modifier.size(22.dp))
                                    }
                                },
                                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                            )
                            
                            NavigationDrawerItem(
                                label = { Text("App Settings", fontWeight = FontWeight.Medium) },
                                selected = currentScreen == Screen.SETTINGS,
                                onClick = { 
                                    currentScreen = Screen.SETTINGS
                                    coroutineScope.launch { drawerState.close() }
                                },
                                icon = { Icon(Lucide.Settings, contentDescription = null, modifier = Modifier.size(22.dp)) },
                                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                            )
                            
                            NavigationDrawerItem(
                                label = { Text("Sync with Cloud", fontWeight = FontWeight.Medium) },
                                selected = false,
                                onClick = { 
                                    viewModel.manualSync()
                                    coroutineScope.launch { drawerState.close() }
                                },
                                icon = { Icon(Lucide.RefreshCw, contentDescription = null, modifier = Modifier.size(22.dp)) },
                                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                            )
                            
                            Spacer(modifier = Modifier.weight(1f))

                            // App Version Row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 28.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "App Version",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "v$versionName",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 24.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                            Spacer(modifier = Modifier.height(4.dp))

                            NavigationDrawerItem(
                                label = { Text("Sign Out", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) },
                                selected = false,
                                onClick = { 
                                    showLogoutDialog = true
                                    coroutineScope.launch { drawerState.close() }
                                },
                                icon = { 
                                    Icon(
                                        imageVector = Lucide.LogOut, 
                                        contentDescription = "Sign Out", 
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(22.dp)
                                    ) 
                                },
                                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                            )
                            Spacer(modifier = Modifier.navigationBarsPadding().height(16.dp))
                        }
                    }
                }
            }
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Scaffold(
                    bottomBar = {
                        if (currentScreen != Screen.LOGIN && currentScreen != Screen.SIGNUP && currentScreen != Screen.RECONCILE) {
                            AnimatedVisibility(
                                visible = !isUncategorizedBubblesOpen,
                                enter = fadeIn(animationSpec = tween(400, easing = androidx.compose.animation.core.FastOutSlowInEasing)) + slideInVertically(initialOffsetY = { it }, animationSpec = tween(400, easing = androidx.compose.animation.core.FastOutSlowInEasing)),
                                exit = fadeOut(animationSpec = tween(350, easing = androidx.compose.animation.core.FastOutSlowInEasing)) + slideOutVertically(targetOffsetY = { it }, animationSpec = tween(350, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                            ) {
                                val isDarkBar = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                val fabBgColor = if (isDarkBar) MintAccent else NavyHeader
                                val fabIconColor = if (isDarkBar) MintOnAccent else Color.White
                                val fabHaloColor = MaterialTheme.colorScheme.background

                                // Outer Box encloses the protruding top 18.dp of the center FAB so touch hit-testing is never clipped
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.BottomCenter
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                                        tonalElevation = 4.dp,
                                        shadowElevation = 10.dp,
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 18.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .navigationBarsPadding()
                                                .height(66.dp)
                                                .fillMaxWidth()
                                                .padding(horizontal = 6.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceEvenly,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            NavigationTabItem(
                                                selected = currentScreen == Screen.HOME,
                                                icon = Lucide.House,
                                                label = "Home",
                                                onClick = { currentScreen = Screen.HOME }
                                            )

                                            NavigationTabItem(
                                                selected = currentScreen == Screen.BUDGET || currentScreen == Screen.INCOME,
                                                icon = Lucide.CircleDollarSign,
                                                label = "Budget",
                                                onClick = { currentScreen = Screen.BUDGET }
                                            )

                                            // Dedicated symmetrical center cradle for the elevated Quick-Add FAB
                                            Spacer(modifier = Modifier.width(74.dp))

                                            NavigationTabItem(
                                                selected = currentScreen == Screen.CALENDAR,
                                                icon = Lucide.Calendar,
                                                label = "Calendar",
                                                onClick = { currentScreen = Screen.CALENDAR }
                                            )

                                            NavigationTabItem(
                                                selected = currentScreen == Screen.TRANSACTIONS,
                                                icon = Lucide.ArrowLeftRight,
                                                label = "Transactions",
                                                onClick = { currentScreen = Screen.TRANSACTIONS }
                                            )
                                        }
                                    }

                                    // Centered Cradle FAB (56.dp touch target + 4.dp visual separation halo)
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(fabHaloColor)
                                            .padding(4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        FloatingActionButton(
                                            onClick = {
                                                editingTransaction = null
                                                showTransactionEditSheet = true
                                            },
                                            shape = CircleShape,
                                            containerColor = fabBgColor,
                                            contentColor = fabIconColor,
                                            elevation = FloatingActionButtonDefaults.elevation(
                                                defaultElevation = 6.dp,
                                                pressedElevation = 10.dp
                                            ),
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .border(
                                                    width = if (isDarkBar) 0.dp else 1.dp,
                                                    color = if (isDarkBar) Color.Transparent else MintAccent.copy(alpha = 0.35f),
                                                    shape = CircleShape
                                                )
                                        ) {
                                            Icon(
                                                imageVector = Lucide.Plus,
                                                contentDescription = "Quick Add Transaction",
                                                tint = fabIconColor,
                                                modifier = Modifier.size(26.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                    snackbarHost = {
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .padding(top = 16.dp),
                            snackbar = { data ->
                                val currentMessage = statusMessage
                                if (currentMessage != null) {
                                    BudgetNotificationBanner(
                                        statusMessage = currentMessage,
                                        onDismiss = { data.dismiss() }
                                    )
                                } else {
                                    Snackbar(snackbarData = data)
                                }
                            }
                        )
                    },
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    containerColor = MaterialTheme.colorScheme.background
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = padding.calculateTopPadding())
                    ) {
                        // --- MAIN SCREENS (Smooth Crossfade Transition) ---
                        Crossfade(
                            targetState = currentScreen,
                            animationSpec = tween(durationMillis = 180),
                            label = "screen_crossfade"
                        ) { targetScreen ->
                        when (targetScreen) {
                            Screen.LOGIN -> {
                                LoginPage(
                                    versionName = versionName,
                                    loading = authLoading,
                                    errorMessage = authError,
                                    onLoginClick = { email, password ->
                                        authViewModel.signIn(email, password) { success ->
                                            if (success) currentScreen = Screen.HOME
                                        }
                                    },
                                    onNavigateToSignup = { currentScreen = Screen.SIGNUP }
                                )
                            }
                            Screen.SIGNUP -> {
                                SignupPage(
                                    versionName = versionName,
                                    loading = authLoading,
                                    errorMessage = authError,
                                    onSignupClick = { fullName, email, password ->
                                        authViewModel.signUp(fullName, email, password) { success ->
                                            if (success) currentScreen = Screen.HOME
                                        }
                                    },
                                    onNavigateToLogin = { currentScreen = Screen.LOGIN }
                                )
                            }
                            Screen.HOUSEHOLD -> {
                                val members by viewModel.householdMembers.collectAsState()
                                HouseholdScreen(
                                    currentUserId = user?.uid ?: "",
                                    members = members,
                                    pendingInvites = pendingInvites,
                                    onNavigateBack = { currentScreen = Screen.HOME },
                                    onInviteMember = { viewModel.inviteMember(it) },
                                    onAcceptInvite = { viewModel.acceptInvite(it) },
                                    onDeclineInvite = { viewModel.declineInvite(it) },
                                    onRefresh = { viewModel.refreshInvites() },
                                    onLeaveHousehold = { viewModel.leaveHousehold() },
                                    onResetData = { viewModel.resetAllHouseholdData() }
                                )
                            }
                            Screen.SETTINGS -> {
                                SettingsScreen(
                                    themeMode = themeMode,
                                    onThemeModeChange = onThemeModeChange,
                                    pendingCaptureCount = pendingCapturedNotifications.size,
                                    payeeRules = payeeRules,
                                    onDeletePayeeRule = { rule -> viewModel.deletePayeeRule(rule) },
                                    onNavigateToReconcile = { currentScreen = Screen.RECONCILE },
                                    onInjectSampleCapture = { viewModel.injectSampleCapturedNotification() },
                                    onNavigateBack = { currentScreen = Screen.HOME },
                                    onNavigateToHousehold = { currentScreen = Screen.HOUSEHOLD },
                                    onStartFromScratch = { 
                                        viewModel.resetAllHouseholdData()
                                        currentScreen = Screen.HOME
                                    },
                                    onClearAllTransactions = { viewModel.clearAllTransactions() },
                                    onManualSync = { viewModel.manualSync() }
                                )
                            }
                            Screen.HOME -> {
                                val profileName = userProfile?.userName?.takeIf { it.isNotBlank() }
                                    ?: if (user?.email?.contains("henrywall", ignoreCase = true) == true) "Henry Wall"
                                    else user?.email?.substringBefore("@")?.replaceFirstChar { it.uppercase() } ?: "Friend"

                                val firstName = profileName.split(" ").firstOrNull()?.replaceFirstChar { it.uppercase() } ?: "Henry"

                                val onMarkPaid: (EnvelopeItem, Double) -> Unit = { item, remainingAmount ->
                                    val dueDayNum = item.dueDay ?: currentDate.dayOfMonth
                                    val txDate = try {
                                        currentDate.withDayOfMonth(dueDayNum.coerceIn(1, currentDate.lengthOfMonth())).toString()
                                    } catch (e: Exception) {
                                        LocalDate.now().toString()
                                    }

                                    editingTransaction = BudgetTransaction(
                                        id = UUID.randomUUID().toString(),
                                        userId = user?.uid ?: "",
                                        householdId = userProfile?.householdId ?: "",
                                        type = TransactionType.EXPENSE,
                                        amount = if (remainingAmount > 0) remainingAmount else item.targetAmount,
                                        date = txDate,
                                        merchant = item.name,
                                        note = "Bill Payment",
                                        itemId = item.id
                                    )
                                    showTransactionEditSheet = true
                                }

                                HomeScreen(
                                    userName = firstName,
                                    unassignedFunds = unassignedFunds,
                                    totalPlanned = totalPlannedExpenses,
                                    totalSpent = totalSpentExpenses,
                                    categoriesWithItems = categoriesWithItems,
                                    filteredTransactions = filteredTransactions,
                                    incomeStreams = streams,
                                    versionName = versionName,
                                    onNavigateToBudget = { currentScreen = Screen.BUDGET },
                                    onNavigateToCalendar = { currentScreen = Screen.CALENDAR },
                                    onOpenMenu = { coroutineScope.launch { drawerState.open() } },
                                    onMarkPaid = onMarkPaid
                                )
                            }
                            Screen.BUDGET -> {
                                val profileName = userProfile?.userName?.takeIf { it.isNotBlank() }
                                    ?: if (user?.email?.contains("henrywall", ignoreCase = true) == true) "Henry Wall"
                                    else user?.email?.substringBefore("@")?.replaceFirstChar { it.uppercase() } ?: "Friend"

                                val initials = profileName
                                    .split(" ")
                                    .filter { it.isNotEmpty() }
                                    .take(2)
                                    .map { it.first().uppercase() }
                                    .joinToString("")
                                    .ifBlank { "BQ" }

                                BudgetScreen(
                                    userName = profileName,
                                    userInitials = initials,
                                    unassignedFunds = unassignedFunds,
                                    currentDate = currentDate,
                                    streams = streams,
                                    categoriesWithItems = categoriesWithItems,
                                    filteredTransactions = filteredTransactions,
                                    hasAnyBudgetData = hasAnyBudgetData,
                                    isSyncing = isSyncing,
                                    versionName = versionName,
                                    collapsedCategories = collapsedCategories,
                                    onOpenMenu = { coroutineScope.launch { drawerState.open() } },
                                    onOpenIncome = { currentScreen = Screen.INCOME },
                                    onPreviousMonth = { 
                                        currentDate = currentDate.minusMonths(1)
                                        viewModel.setMonthYear(currentDate.format(DateTimeFormatter.ofPattern("yyyy-MM")))
                                    },
                                    onNextMonth = { 
                                        currentDate = currentDate.plusMonths(1)
                                        viewModel.setMonthYear(currentDate.format(DateTimeFormatter.ofPattern("yyyy-MM")))
                                    },
                                    onMonthClick = {
                                        currentDate = LocalDate.now()
                                        viewModel.setMonthYear(currentDate.format(DateTimeFormatter.ofPattern("yyyy-MM")))
                                    },
                                    onCreateBudget = {
                                        val prevMonth = currentDate.minusMonths(1).format(DateTimeFormatter.ofPattern("yyyy-MM"))
                                        viewModel.copyBudget(prevMonth, currentMonthYear)
                                        forceShowBudgetForMonth = currentMonthYear
                                    },
                                    onStartFromScratch = { forceShowBudgetForMonth = currentMonthYear },
                                    onAddIncome = {
                                        currentScreen = Screen.INCOME
                                        editingStream = null
                                        showIncomeSheet = true
                                    },
                                    onEditIncome = { stream ->
                                        selectedStreamForDetail = stream
                                        showIncomeDetailSheet = true
                                    },
                                    onAddCategory = {
                                        editingCategory = null
                                        showCategorySheet = true
                                    },
                                    onEditCategory = { category ->
                                        editingCategory = category
                                        showCategorySheet = true
                                    },
                                    onAddItem = { categoryId ->
                                        activeCategoryId = categoryId
                                        editingItem = null
                                        showItemSheet = true
                                    },
                                    onEditItem = { item ->
                                        selectedItemForDetail = item
                                        showItemDetailSheet = true
                                    },
                                    onToggleFavoriteItem = { item, isFav ->
                                        viewModel.saveEnvelopeItem(item.copy(favorite = isFav))
                                    },
                                    onToggleCategory = { categoryId ->
                                        if (collapsedCategories.contains(categoryId)) {
                                            collapsedCategories.remove(categoryId)
                                        } else {
                                            collapsedCategories.add(categoryId)
                                        }
                                    },
                                    onUpdateAllCategoryOrders = { categories ->
                                        viewModel.updateAllCategoryOrders(categories)
                                    },
                                    onAddTransaction = {
                                        editingTransaction = null
                                        showTransactionEditSheet = true
                                    },
                                    onEditTransaction = { transaction ->
                                        editingTransaction = transaction
                                        showTransactionEditSheet = true
                                    },
                                    onNavigateToUncategorizedTransactions = {
                                        currentScreen = Screen.TRANSACTIONS
                                    },
                                    isUncategorizedBubblesOpen = isUncategorizedBubblesOpen,
                                    onToggleUncategorizedBubbles = { isUncategorizedBubblesOpen = it },
                                    bottomPadding = padding.calculateBottomPadding()
                                )
                            }
                            Screen.INCOME -> {
                                IncomeScreen(
                                    currentDate = currentDate,
                                    streams = streams,
                                    filteredTransactions = filteredTransactions,
                                    onPreviousMonth = {
                                        currentDate = currentDate.minusMonths(1)
                                        viewModel.setMonthYear(currentDate.format(DateTimeFormatter.ofPattern("yyyy-MM")))
                                    },
                                    onNextMonth = {
                                        currentDate = currentDate.plusMonths(1)
                                        viewModel.setMonthYear(currentDate.format(DateTimeFormatter.ofPattern("yyyy-MM")))
                                    },
                                    onMonthClick = {
                                        currentDate = LocalDate.now()
                                        viewModel.setMonthYear(currentDate.format(DateTimeFormatter.ofPattern("yyyy-MM")))
                                    },
                                    onAddIncome = {
                                        editingStream = null
                                        showIncomeSheet = true
                                    },
                                    onEditIncome = { stream ->
                                        selectedStreamForDetail = stream
                                        showIncomeDetailSheet = true
                                    },
                                    onNavigateBack = { currentScreen = Screen.BUDGET }
                                )
                            }
                            Screen.CALENDAR -> {
                                val profileName = userProfile?.userName?.takeIf { it.isNotBlank() }
                                    ?: if (user?.email?.contains("henrywall", ignoreCase = true) == true) "Henry Wall"
                                    else user?.email?.substringBefore("@")?.replaceFirstChar { it.uppercase() } ?: "Friend"

                                val onMarkPaid: (EnvelopeItem, Double) -> Unit = { item, remainingAmount ->
                                    val dueDayNum = item.dueDay ?: currentDate.dayOfMonth
                                    val txDate = try {
                                        currentDate.withDayOfMonth(dueDayNum.coerceIn(1, currentDate.lengthOfMonth())).toString()
                                    } catch (e: Exception) {
                                        LocalDate.now().toString()
                                    }

                                    editingTransaction = BudgetTransaction(
                                        id = UUID.randomUUID().toString(),
                                        userId = user?.uid ?: "",
                                        householdId = userProfile?.householdId ?: "",
                                        type = TransactionType.EXPENSE,
                                        amount = if (remainingAmount > 0) remainingAmount else item.targetAmount,
                                        date = txDate,
                                        merchant = item.name,
                                        note = "Bill Payment",
                                        itemId = item.id
                                    )
                                    showTransactionEditSheet = true
                                }

                                val calendarBankSummary = remember(userProfile, transactions) {
                                    BankReconciler.computeBalanceSummary(userProfile, transactions)
                                }

                                CalendarScreen(
                                    categoriesWithItems = categoriesWithItems,
                                    filteredTransactions = filteredTransactions,
                                    streams = streams,
                                    currentDate = currentDate,
                                    checkingBuffer = userProfile?.checkingBuffer ?: 0.0,
                                    bankBalanceSummary = calendarBankSummary,
                                    onOpenReconcile = { currentScreen = Screen.RECONCILE },
                                    onUpdateCheckingBuffer = { newBuffer ->
                                        viewModel.updateCheckingBuffer(newBuffer)
                                    },
                                    onPreviousMonth = { 
                                        currentDate = currentDate.minusMonths(1)
                                        viewModel.setMonthYear(currentDate.format(DateTimeFormatter.ofPattern("yyyy-MM")))
                                    },
                                    onNextMonth = { 
                                        currentDate = currentDate.plusMonths(1)
                                        viewModel.setMonthYear(currentDate.format(DateTimeFormatter.ofPattern("yyyy-MM")))
                                    },
                                    onEditItem = { item ->
                                        selectedItemForDetail = item
                                        showItemDetailSheet = true
                                    },
                                    onMarkPaid = onMarkPaid
                                )
                            }
                            Screen.TRANSACTIONS -> {
                                val openCaptureInEditor: (CapturedNotification) -> Unit = { capture ->
                                    pendingApprovalCaptureId = capture.id
                                    editingTransaction = BudgetTransaction(
                                        id = UUID.randomUUID().toString(),
                                        userId = user?.uid ?: "",
                                        householdId = userProfile?.householdId ?: "",
                                        type = if (capture.parsedType == "INCOME") TransactionType.INCOME else TransactionType.EXPENSE,
                                        amount = capture.parsedAmount,
                                        date = capture.capturedDate.ifBlank { LocalDate.now().toString() },
                                        merchant = capture.parsedMerchant.ifBlank { capture.appLabel },
                                        note = "Captured from ${capture.appLabel}",
                                        source = TransactionSource.NOTIFICATION
                                    )
                                    showTransactionEditSheet = true
                                }
                                TransactionsScreen(
                                    transactions = transactions,
                                    categoriesWithItems = categoriesWithItems,
                                    incomeStreams = streams,
                                    currentDate = currentDate,
                                    userProfile = userProfile,
                                    payeeRules = payeeRules,
                                    pendingCaptures = pendingCapturedNotifications,
                                    onToggleCleared = { tx -> viewModel.toggleTransactionCleared(tx) },
                                    onApproveTransaction = { tx -> viewModel.approveTransaction(tx) },
                                    onApproveAllTransactions = { viewModel.approveAllTransactions() },
                                    onLearnPayeeRule = { raw, clean, itemId, itemName, catName ->
                                        viewModel.learnPayeeRule(raw, clean, itemId, itemName, catName)
                                    },
                                    onOpenReconcile = { currentScreen = Screen.RECONCILE },
                                    onImportCsvRows = { rows, autoCreate -> viewModel.importCsvTransactions(rows, autoCreate) },
                                    onApproveCaptureQuick = { capture -> viewModel.approveCapturedNotification(capture) },
                                    onReviewCaptureInEditor = openCaptureInEditor,
                                    onDismissCapture = { id -> viewModel.dismissCapturedNotification(id) },
                                    onInjectSampleCapture = { viewModel.injectSampleCapturedNotification() },
                                    onAddTransaction = {
                                        editingTransaction = null
                                        showTransactionEditSheet = true
                                    },
                                    onEditTransaction = requestEditTransaction,
                                    onClearAllTransactions = { viewModel.clearAllTransactions() }
                                )
                            }
                            Screen.RECONCILE -> {
                                val openCaptureInEditor: (CapturedNotification) -> Unit = { capture ->
                                    pendingApprovalCaptureId = capture.id
                                    editingTransaction = BudgetTransaction(
                                        id = UUID.randomUUID().toString(),
                                        userId = user?.uid ?: "",
                                        householdId = userProfile?.householdId ?: "",
                                        type = if (capture.parsedType == "INCOME") TransactionType.INCOME else TransactionType.EXPENSE,
                                        amount = capture.parsedAmount,
                                        date = capture.capturedDate.ifBlank { LocalDate.now().toString() },
                                        merchant = capture.parsedMerchant.ifBlank { capture.appLabel },
                                        note = "Captured from ${capture.appLabel}",
                                        source = TransactionSource.NOTIFICATION
                                    )
                                    showTransactionEditSheet = true
                                }
                                ReconcileScreen(
                                    userProfile = userProfile,
                                    transactions = transactions,
                                    categoriesWithItems = categoriesWithItems,
                                    incomeStreams = streams,
                                    payeeRules = payeeRules,
                                    pendingCaptures = pendingCapturedNotifications,
                                    onToggleCleared = { tx -> viewModel.toggleTransactionCleared(tx) },
                                    onSetAllCleared = { cleared -> viewModel.setAllOpenTransactionsCleared(cleared) },
                                    onApproveTransaction = { tx -> viewModel.approveTransaction(tx) },
                                    onApproveAllTransactions = { viewModel.approveAllTransactions() },
                                    onLearnPayeeRule = { raw, clean, itemId, itemName, catName ->
                                        viewModel.learnPayeeRule(raw, clean, itemId, itemName, catName)
                                    },
                                    onEditTransaction = requestEditTransaction,
                                    onReconcile = { actualBal, createAdj ->
                                        viewModel.reconcileAccount(actualBal, createAdj)
                                    },
                                    onImportCsvRows = { rows, autoCreate -> viewModel.importCsvTransactions(rows, autoCreate) },
                                    onApproveCaptureQuick = { capture -> viewModel.approveCapturedNotification(capture) },
                                    onReviewCaptureInEditor = openCaptureInEditor,
                                    onDismissCapture = { id -> viewModel.dismissCapturedNotification(id) },
                                    onInjectSampleCapture = { viewModel.injectSampleCapturedNotification() },
                                    onNavigateBack = { currentScreen = Screen.TRANSACTIONS }
                                )
                            }
                        }
                        }
                    }
                }
            }
        }
        
        // --- ALL DIALOGS AND SHEETS ---
        
        if (showIncomeSheet) {
            IncomeEntrySheet(
                targetStream = editingStream,
                onDismiss = { showIncomeSheet = false },
                onConfirm = { sourceName, amount, scheduleType, anchor, payDays ->
                    val streamToSave = editingStream?.copy(
                        sourceName = sourceName,
                        monthlyAmount = amount,
                        payScheduleType = scheduleType,
                        anchorDate = anchor,
                        payDays = payDays
                    ) ?: IncomeStream(
                        id = UUID.randomUUID().toString(),
                        userId = user?.uid ?: "",
                        householdId = "",
                        sourceName = sourceName,
                        monthlyAmount = amount,
                        payScheduleType = scheduleType,
                        anchorDate = anchor,
                        payDays = payDays
                    )
                    viewModel.saveIncomeStream(streamToSave)
                    showIncomeSheet = false
                },
                onDelete = {
                    editingStream?.let { viewModel.deleteIncomeStream(it)}
                    showIncomeSheet = false
                }
            )
        }

        if (selectedStreamForDetail != null && showIncomeDetailSheet) {
            IncomeDetailSheet(
                stream = selectedStreamForDetail!!,
                transactions = filteredTransactions.filter { it.incomeStreamId == selectedStreamForDetail!!.id },
                currentDate = currentDate,
                onDismiss = { showIncomeDetailSheet = false },
                onEditStream = {
                    editingStream = selectedStreamForDetail
                    showIncomeSheet = true
                    showIncomeDetailSheet = false
                },
                onEditTransaction = { transaction ->
                    editingTransaction = transaction
                    showTransactionEditSheet = true
                    showIncomeDetailSheet = false
                }
            )
        }

        if (showCategorySheet) {
            CategoryEntrySheet(
                targetCategory = editingCategory,
                existingCategories = categoriesWithItems.map { it.category },
                onDismiss = { showCategorySheet = false },
                onConfirm = { name ->
                    val categoryToSave = editingCategory?.copy(
                        name = name
                    ) ?: BudgetCategory(
                        id = UUID.randomUUID().toString(),
                        userId = user?.uid ?: "",
                        householdId = "",
                        name = name
                    )
                    viewModel.saveCategory(categoryToSave)
                    showCategorySheet = false
                },
                onDelete = {
                    editingCategory?.let { viewModel.deleteCategory(it) }
                    showCategorySheet = false
                }
            )
        }

        if (showItemSheet) {
            EnvelopeItemEntrySheet(
                categoryId = activeCategoryId ?: "",
                targetItem = editingItem,
                existingItems = categoriesWithItems.find { it.category.id == activeCategoryId }?.items ?: emptyList(),
                currentDate = currentDate,
                onDismiss = { showItemSheet = false },
                onConfirm = { name, target, dueDay ->
                    val itemToSave = editingItem?.copy(
                        name = name,
                        targetAmount = target,
                        dueDay = dueDay
                    ) ?: EnvelopeItem(
                        id = UUID.randomUUID().toString(),
                        userId = user?.uid ?: "",
                        householdId = "",
                        categoryId = activeCategoryId ?: "",
                        name = name,
                        targetAmount = target,
                        allocatedAmount = 0.0,
                        dueDay = dueDay
                    )
                    viewModel.saveEnvelopeItem(itemToSave)
                    showItemSheet = false
                },
                onDelete = {
                    editingItem?.let { viewModel.deleteEnvelopeItem(it) }
                    showItemSheet = false
                }
            )
        }

        if (selectedItemForDetail != null && showItemDetailSheet) {
            ItemDetailSheet(
                item = selectedItemForDetail!!,
                transactions = filteredTransactions.filter { it.itemId == selectedItemForDetail!!.id },
                unassignedFunds = unassignedFunds,
                currentDate = currentDate,
                onDismiss = { showItemDetailSheet = false },
                onEditItem = {
                    editingItem = selectedItemForDetail
                    activeCategoryId = selectedItemForDetail!!.categoryId
                    showItemSheet = true
                    showItemDetailSheet = false
                },
                onUpdateTargetAmount = { newAmount ->
                    selectedItemForDetail?.let { item ->
                        val updated = item.copy(targetAmount = newAmount)
                        viewModel.saveEnvelopeItem(updated)
                        selectedItemForDetail = updated
                    }
                },
                onUpdateDueDay = { newDay ->
                    selectedItemForDetail?.let { item ->
                        val updated = item.copy(dueDay = newDay)
                        viewModel.saveEnvelopeItem(updated)
                        selectedItemForDetail = updated
                    }
                },
                onUpdateName = { newName ->
                    selectedItemForDetail?.let { item ->
                        val updated = item.copy(name = newName)
                        viewModel.saveEnvelopeItem(updated)
                        selectedItemForDetail = updated
                    }
                },
                onUpdateNote = { newNote ->
                    selectedItemForDetail?.let { item ->
                        val updated = item.copy(note = newNote)
                        viewModel.saveEnvelopeItem(updated)
                        selectedItemForDetail = updated
                    }
                },
                onUpdateFund = { isRollover, startingBal, goal ->
                    selectedItemForDetail?.let { item ->
                        val updated = item.copy(
                            rollover = isRollover,
                            startingBalance = startingBal,
                            savingsGoal = goal
                        )
                        viewModel.saveEnvelopeItem(updated)
                        selectedItemForDetail = updated
                    }
                },
                onToggleFavorite = { isFav ->
                    selectedItemForDetail?.let { item ->
                        val updated = item.copy(favorite = isFav)
                        viewModel.saveEnvelopeItem(updated)
                        selectedItemForDetail = updated
                    }
                },
                onDeleteItem = {
                    selectedItemForDetail?.let { item ->
                        viewModel.deleteEnvelopeItem(item)
                    }
                },
                onEditTransaction = { transaction ->
                    editingTransaction = transaction
                    showTransactionEditSheet = true
                    showItemDetailSheet = false
                },
                onAddTransaction = {
                    editingTransaction = null
                    showTransactionEditSheet = true
                }
            )
        }

        if (showTransactionEditSheet) {
            TransactionEntrySheet(
                targetTransaction = editingTransaction,
                categoriesWithItems = categoriesWithItems,
                incomeStreams = streams,
                allTransactions = transactions,
                onCreateCategoryAndItem = { existingCategoryId, newCategoryName, itemName, plannedAmount, onCreated ->
                    viewModel.createCategoryAndItemForTransaction(
                        existingCategoryId = existingCategoryId,
                        newCategoryName = newCategoryName,
                        itemName = itemName,
                        plannedAmount = plannedAmount,
                        onCreated = onCreated
                    )
                },
                onDismiss = { 
                    showTransactionEditSheet = false
                    editingTransaction = null
                    pendingApprovalCaptureId = null
                },
                onConfirm = { type, amount, date, merchant, note, itemId, incomeStreamId ->
                    val transaction = editingTransaction?.copy(
                        userId = user?.uid ?: "",
                        type = type,
                        amount = amount,
                        date = date,
                        merchant = merchant,
                        note = note,
                        itemId = itemId,
                        incomeStreamId = incomeStreamId,
                        approved = true
                    ) ?: BudgetTransaction(
                        id = UUID.randomUUID().toString(),
                        userId = user?.uid ?: "",
                        householdId = userProfile?.householdId ?: "",
                        type = type,
                        amount = amount,
                        date = date,
                        merchant = merchant,
                        note = note,
                        itemId = itemId,
                        incomeStreamId = incomeStreamId,
                        approved = true
                    )
                    viewModel.saveTransaction(transaction)
                    if (type == TransactionType.EXPENSE && merchant.isNotBlank() && itemId != null) {
                        val catAndItem = categoriesWithItems.firstNotNullOfOrNull { cwi ->
                            cwi.items.firstOrNull { it.id == itemId }?.let { cwi.category.name to it.name }
                        }
                        if (catAndItem != null) {
                            viewModel.learnPayeeRule(
                                rawMerchant = merchant,
                                cleanPayeeName = merchant,
                                itemId = itemId,
                                itemName = catAndItem.second,
                                categoryName = catAndItem.first
                            )
                        }
                    }
                    pendingApprovalCaptureId?.let { captureId ->
                        viewModel.markCapturedNotificationApproved(captureId)
                    }
                    pendingApprovalCaptureId = null
                    showTransactionEditSheet = false
                    editingTransaction = null
                },
                onDelete = {
                    editingTransaction?.let { viewModel.deleteTransaction(it) }
                    showTransactionEditSheet = false
                    editingTransaction = null
                }
            )
        }

        // YNAB-style Guardrail before editing or deleting a locked (RECONCILED) transaction
        reconciledEditWarningTarget?.let { lockedTx ->
            AlertDialog(
                onDismissRequest = { reconciledEditWarningTarget = null },
                title = { Text("Edit Reconciled Transaction?", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "This transaction (${lockedTx.merchant.ifBlank { "Entry" }} • $${"%,.2f".format(lockedTx.amount)}) is already reconciled (🔒). Editing its amount or deleting it may alter your reconciled bank balance."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            editingTransaction = lockedTx
                            showTransactionEditSheet = true
                            reconciledEditWarningTarget = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Edit Anyway")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { reconciledEditWarningTarget = null }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showLogoutDialog) {
            AlertDialog(
                onDismissRequest = { showLogoutDialog = false },
                title = { Text("Logout") },
                text = { Text("Are you sure you want to log out?") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLogoutDialog = false
                            authViewModel.signOut()
                        }
                    ) {
                        Text("LOGOUT", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutDialog = false }) {
                        Text("CANCEL")
                    }
                }
            )
        }
    }
}
