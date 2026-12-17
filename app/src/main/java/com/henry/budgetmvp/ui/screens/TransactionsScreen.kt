package com.henry.budgetmvp.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.*
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.util.BankReconciler
import com.henry.budgetmvp.util.CsvParseResult
import com.henry.budgetmvp.util.ParsedCsvTransaction
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(
    transactions: List<BudgetTransaction>,
    categoriesWithItems: List<CategoryWithItems>,
    incomeStreams: List<IncomeStream>,
    currentDate: LocalDate = LocalDate.now(),
    userProfile: UserProfile? = null,
    payeeRules: List<PayeeRule> = emptyList(),
    pendingCaptures: List<CapturedNotification> = emptyList(),
    onToggleCleared: (BudgetTransaction) -> Unit = {},
    onApproveTransaction: (BudgetTransaction) -> Unit = {},
    onApproveAllTransactions: () -> Unit = {},
    onLearnPayeeRule: (rawMerchant: String, cleanName: String, itemId: String?, itemName: String, catName: String) -> Unit = { _, _, _, _, _ -> },
    onOpenReconcile: () -> Unit = {},
    onImportCsvRows: (List<ParsedCsvTransaction>, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onApproveCaptureQuick: (CapturedNotification) -> Unit = {},
    onReviewCaptureInEditor: (CapturedNotification) -> Unit = {},
    onDismissCapture: (String) -> Unit = {},
    onInjectSampleCapture: () -> Unit = {},
    onAddTransaction: () -> Unit,
    onEditTransaction: (BudgetTransaction) -> Unit,
    onClearAllTransactions: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var showSearchField by remember { mutableStateOf(false) }
    var filterType by remember { mutableIntStateOf(0) } // 0: All, 1: Expenses, 2: Income
    var selectedMonthFilter by remember(currentDate) { mutableStateOf<YearMonth?>(YearMonth.from(currentDate)) }
    var hideReconciled by remember { mutableStateOf(false) }
    var onlyNeedsApproval by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var monthDropdownExpanded by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var tempFilterType by remember(filterType) { mutableIntStateOf(filterType) }
    var tempMonthFilter by remember(selectedMonthFilter) { mutableStateOf(selectedMonthFilter) }
    var csvParseResult by remember { mutableStateOf<CsvParseResult?>(null) }
    var statementImportError by remember { mutableStateOf<String?>(null) }
    var isParsingStatement by remember { mutableStateOf(false) }
    var showCaptureInboxSheet by remember { mutableStateOf(false) }

    val allItemsList = remember(categoriesWithItems) { categoriesWithItems.flatMap { it.items } }
    val allItems = remember(allItemsList) { allItemsList.associateBy { it.id } }
    val allStreams = remember(incomeStreams) { incomeStreams.associateBy { it.id } }

    val bankSummary = remember(userProfile, transactions) {
        BankReconciler.computeBalanceSummary(userProfile, transactions)
    }

    val csvFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            isParsingStatement = true
            statementImportError = null
            coroutineScope.launch {
                try {
                    val result = parseStatementUri(
                        context = context,
                        uri = uri,
                        existingTransactions = transactions,
                        envelopeItems = allItemsList,
                        categoriesWithItems = categoriesWithItems,
                        incomeStreams = incomeStreams,
                        payeeRules = payeeRules,
                        lastReconciledAt = bankSummary.reconciledAt
                    )
                    if (result.rows.isNotEmpty()) {
                        csvParseResult = result
                    } else {
                        statementImportError = "No transaction rows found in that file."
                    }
                } catch (e: Exception) {
                    statementImportError = e.localizedMessage ?: "Could not read statement file."
                } finally {
                    isParsingStatement = false
                }
            }
        }
    }

    val availableMonths = remember(transactions, currentDate) {
        val currentYM = YearMonth.from(currentDate)
        val set = mutableSetOf(currentYM)
        transactions.forEach { tx ->
            try {
                set.add(YearMonth.from(LocalDate.parse(tx.date)))
            } catch (ignored: Exception) {}
        }
        set.sortedDescending()
    }

    val filteredList = remember(transactions, searchQuery, filterType, selectedMonthFilter, hideReconciled, onlyNeedsApproval) {
        transactions.filter { tx ->
            if (onlyNeedsApproval && tx.approved) return@filter false
            if (hideReconciled && tx.reconcileStatus == ReconcileStatus.RECONCILED) return@filter false
            val matchesMonth = if (selectedMonthFilter == null || filterType == 3 || onlyNeedsApproval) true else {
                try {
                    YearMonth.from(LocalDate.parse(tx.date)) == selectedMonthFilter
                } catch (e: Exception) {
                    false
                }
            }
            val matchesType = when (filterType) {
                1 -> tx.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(tx)
                2 -> tx.type == TransactionType.INCOME && !TransactionSource.isBalanceOnly(tx)
                3 -> tx.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(tx) && (tx.itemId == null || tx.itemId.isBlank())
                else -> true
            }
            val matchesSearch = if (searchQuery.isBlank()) true else {
                val itemName = tx.itemId?.let { allItems[it]?.name } ?: ""
                val streamName = tx.incomeStreamId?.let { allStreams[it]?.sourceName } ?: ""
                tx.merchant.contains(searchQuery, ignoreCase = true) ||
                tx.note.contains(searchQuery, ignoreCase = true) ||
                itemName.contains(searchQuery, ignoreCase = true) ||
                streamName.contains(searchQuery, ignoreCase = true)
            }
            matchesMonth && matchesType && matchesSearch
        }.sortedByDescending { it.date }
    }

    // Group transactions by Month (YearMonth)
    val groupedByMonth = remember(filteredList) {
        filteredList.groupBy { tx ->
            try {
                YearMonth.from(LocalDate.parse(tx.date))
            } catch (e: Exception) {
                YearMonth.now()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (showSearchField) Modifier.blur(6.dp) else Modifier)
        ) {
            // 1. PINNED MIDNIGHT NAVY TOP HEADER BANNER (keeps status bar icons legible & Search/Filter always reachable)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NavyHeader)
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "TRANSACTIONS",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        letterSpacing = 0.8.sp
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Search Icon Button
                        IconButton(onClick = { showSearchField = !showSearchField }) {
                            Box {
                                Icon(
                                    imageVector = Lucide.Search,
                                    contentDescription = "Search",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                                if (searchQuery.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MintAccent)
                                            .align(Alignment.TopEnd)
                                    )
                                }
                            }
                        }

                        // Filter Icon Button
                        IconButton(onClick = {
                            tempFilterType = filterType
                            tempMonthFilter = selectedMonthFilter
                            showFilterSheet = true
                        }) {
                            Box {
                                Icon(
                                    imageVector = Lucide.SlidersHorizontal,
                                    contentDescription = "Filter Settings",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                                if (filterType != 0 || selectedMonthFilter != YearMonth.from(currentDate)) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MintAccent)
                                            .align(Alignment.TopEnd)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(top = 16.dp, bottom = 120.dp)
            ) {

            // 1b. MIDNIGHT NAVY BANK RECONCILIATION & CSV IMPORT CARD
            item(key = "bank_reconcile_card") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(NavyCardGlow, NavyCardSurface),
                                center = Offset(420f, 120f),
                                radius = 560f
                            )
                        )
                        .border(1.dp, NavyCardBorder, RoundedCornerShape(18.dp))
                        .clickable { onOpenReconcile() }
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (bankSummary.hasEverReconciled) "APP BANK BALANCE" else "BANK RECONCILIATION",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = NavyTextMuted,
                                letterSpacing = 0.7.sp
                            )
                            Text(
                                text = if (bankSummary.hasEverReconciled) {
                                    val bal = bankSummary.clearedBalance
                                    if (bal < 0) "-$${"%,.2f".format(-bal)}" else "$${"%,.2f".format(bal)}"
                                } else {
                                    "Match Your Bank"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = buildString {
                                    if (bankSummary.unclearedCount > 0) {
                                        append("${bankSummary.unclearedCount} pending")
                                    } else {
                                        append("All cleared")
                                    }
                                    if (bankSummary.hasEverReconciled) {
                                        append(" • Last ${bankSummary.reconciledAt}")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MintAccent
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                onClick = {
                                    if (!isParsingStatement) {
                                        csvFileLauncher.launch(arrayOf("application/pdf", "text/*", "application/csv", "*/*"))
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                color = Color.White.copy(alpha = 0.1f),
                                border = BorderStroke(1.dp, NavyCardBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isParsingStatement) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(13.dp),
                                            strokeWidth = 2.dp,
                                            color = MintAccent
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Lucide.Upload,
                                            contentDescription = "Import PDF or CSV",
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isParsingStatement) "..." else "PDF",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }

                            Surface(
                                onClick = onOpenReconcile,
                                shape = RoundedCornerShape(50),
                                color = MintAccent
                            ) {
                                Text(
                                    text = "Reconcile",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MintOnAccent,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 1b2. NEEDS APPROVAL BANNER (YNAB separate review/approval workflow)
            if (bankSummary.unapprovedCount > 0) {
                item(key = "needs_approval_banner") {
                    Surface(
                        onClick = { onlyNeedsApproval = !onlyNeedsApproval },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = if (onlyNeedsApproval) Color(0xFF0284C7).copy(alpha = 0.2f) else Color(0xFF0284C7).copy(alpha = 0.1f),
                        border = BorderStroke(1.dp, Color(0xFF0284C7).copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Lucide.CheckCheck,
                                    contentDescription = null,
                                    tint = Color(0xFF0284C7),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "${bankSummary.unapprovedCount} to approve or categorize",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (onlyNeedsApproval) "Showing unapproved only (tap to show all)" else "Tap to filter or approve all",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    onlyNeedsApproval = false
                                    onApproveAllTransactions()
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF0284C7),
                                    contentColor = Color.White
                                )
                            ) {
                                Text("Approve All", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // 1b3. HIDE / SHOW RECONCILED QUICK TOGGLE
            if (bankSummary.reconciledCount > 0) {
                item(key = "hide_reconciled_toggle") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        FilterChip(
                            selected = hideReconciled,
                            onClick = { hideReconciled = !hideReconciled },
                            label = {
                                Text(
                                    text = if (hideReconciled) "Reconciled hidden (${bankSummary.reconciledCount})" else "Hide Reconciled (${bankSummary.reconciledCount})",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (hideReconciled) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (hideReconciled) Lucide.Eye else Lucide.EyeOff,
                                    contentDescription = null,
                                    tint = if (hideReconciled) MintAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NavyCardSurface,
                                selectedLabelColor = Color.White
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = hideReconciled,
                                selectedBorderColor = MintAccent.copy(alpha = 0.5f),
                                selectedBorderWidth = 1.dp
                            )
                        )
                    }
                }
            }

            if (statementImportError != null) {
                item(key = "statement_import_error_banner") {
                    Surface(
                        color = StatusDanger.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, StatusDanger.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = statementImportError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusDanger,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { statementImportError = null }, modifier = Modifier.size(24.dp)) {
                                Icon(Lucide.X, contentDescription = "Dismiss", tint = StatusDanger, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            // 1c. CAPTURED BANK ALERTS BANNER (when pending alerts exist)
            if (pendingCaptures.isNotEmpty()) {
                item(key = "pending_bank_alerts_banner") {
                    Surface(
                        onClick = { showCaptureInboxSheet = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MintAccent.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Lucide.BellRing,
                                    contentDescription = null,
                                    tint = BrandEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "${pendingCaptures.size} bank alert${if (pendingCaptures.size == 1) "" else "s"} captured",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Tap to approve & categorize into your budget",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = Lucide.ChevronRight,
                                contentDescription = null,
                                tint = BrandEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Active Filter Pills (1-tap clear when filtering or searching)
            if (filterType != 0 || searchQuery.isNotBlank() || selectedMonthFilter != YearMonth.from(currentDate)) {
                item(key = "active_filters_bar") {
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (searchQuery.isNotBlank()) {
                            item {
                                InputChip(
                                    selected = true,
                                    onClick = { searchQuery = "" },
                                    label = { Text("Search: \"$searchQuery\"", style = MaterialTheme.typography.labelSmall) },
                                    trailingIcon = { Icon(Lucide.X, contentDescription = "Clear search", modifier = Modifier.size(14.dp)) }
                                )
                            }
                        }
                        if (filterType != 0) {
                            val typeLabel = when (filterType) {
                                1 -> "Expenses"
                                2 -> "Income"
                                3 -> "Uncategorized"
                                else -> "All"
                            }
                            item {
                                InputChip(
                                    selected = true,
                                    onClick = { filterType = 0 },
                                    label = { Text(typeLabel, style = MaterialTheme.typography.labelSmall) },
                                    trailingIcon = { Icon(Lucide.X, contentDescription = "Clear type", modifier = Modifier.size(14.dp)) }
                                )
                            }
                        }
                        if (selectedMonthFilter != YearMonth.from(currentDate)) {
                            val periodLabel = selectedMonthFilter?.format(DateTimeFormatter.ofPattern("MMM yyyy")) ?: "All History"
                            item {
                                InputChip(
                                    selected = true,
                                    onClick = { selectedMonthFilter = YearMonth.from(currentDate) },
                                    label = { Text(periodLabel, style = MaterialTheme.typography.labelSmall) },
                                    trailingIcon = { Icon(Lucide.X, contentDescription = "Reset month", modifier = Modifier.size(14.dp)) }
                                )
                            }
                        }
                    }
                }
            }

            if (groupedByMonth.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Lucide.ReceiptText, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                            val hasActiveFilters = searchQuery.isNotBlank() ||
                                filterType != 0 ||
                                hideReconciled ||
                                onlyNeedsApproval ||
                                selectedMonthFilter != null
                            Text(
                                text = if (hasActiveFilters && transactions.isNotEmpty()) {
                                    "No transactions match your current filters."
                                } else {
                                    "No transactions logged yet."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (hasActiveFilters && transactions.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        searchQuery = ""
                                        filterType = 0
                                        hideReconciled = false
                                        onlyNeedsApproval = false
                                        selectedMonthFilter = null
                                    }
                                ) {
                                    Text("Reset Filters", fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Text(
                                    text = "Tap the + button below to record your first transaction.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            } else {
                groupedByMonth.forEach { (yearMonth, monthTransactions) ->
                    val monthSpent = monthTransactions
                        .filter { it.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(it) }
                        .sumOf { it.amount }

                    item(key = yearMonth.toString()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = NavyCardSurface,
                            border = BorderStroke(1.dp, NavyCardBorder)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                // Month Card Header
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = yearMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")).uppercase(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White,
                                        letterSpacing = 0.5.sp
                                    )
                                    if (monthSpent > 0) {
                                        Surface(
                                            color = MintAccent.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.3f))
                                        ) {
                                            Text(
                                                text = "Spent: $${"%,.2f".format(monthSpent)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MintAccent,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(color = NavyCardBorder)

                                // Transaction Rows inside Month Card
                                monthTransactions.forEachIndexed { index, transaction ->
                                    val isIncome = transaction.type == TransactionType.INCOME
                                    val envelopeName = transaction.itemId?.let { allItems[it]?.name }
                                    val streamName = transaction.incomeStreamId?.let { allStreams[it]?.sourceName }

                                    val parsedDate = try { LocalDate.parse(transaction.date) } catch (e: Exception) { LocalDate.now() }
                                    val monthStr = parsedDate.format(DateTimeFormatter.ofPattern("MMM"))
                                    val dayStr = parsedDate.format(DateTimeFormatter.ofPattern("dd"))

                                    val isBalanceOnly = TransactionSource.isBalanceOnly(transaction)
                                    val subLabel = when {
                                        transaction.source == TransactionSource.STARTING_BALANCE -> "Opening Balance"
                                        transaction.source == TransactionSource.ADJUSTMENT -> "Bank Balance Adjustment"
                                        isIncome -> streamName ?: "Income"
                                        envelopeName != null -> envelopeName
                                        else -> "Uncategorized"
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onEditTransaction(transaction) }
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        // 1. Left Circular Date Ring
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(NavyTrack.copy(alpha = 0.45f))
                                                .border(BorderStroke(1.2.dp, NavyCardBorder), shape = CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = monthStr,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = NavyTextMuted,
                                                    lineHeight = 11.sp
                                                )
                                                Text(
                                                    text = dayStr,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    lineHeight = 14.sp
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(14.dp))

                                        // 2. Center Merchant & Envelope Subtitle
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = if (transaction.merchant.isNotBlank()) transaction.merchant else if (isIncome) "Income" else "Expense",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = subLabel,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                    color = when {
                                                        isBalanceOnly -> NavyTextMuted
                                                        isIncome -> MintAccent
                                                        envelopeName != null -> Color(0xFF7DD3FC)
                                                        else -> Color(0xFFFBBF24)
                                                    }
                                                )
                                                if (!transaction.approved) {
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Surface(
                                                        onClick = { onApproveTransaction(transaction) },
                                                        shape = RoundedCornerShape(50),
                                                        color = Color(0xFF38BDF8)
                                                    ) {
                                                        Text(
                                                            text = "Approve",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = MintOnAccent,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            if (transaction.matchedNote.isNotBlank()) {
                                                Text(
                                                    text = "🔗 ${transaction.matchedNote}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MintAccent.copy(alpha = 0.85f),
                                                    maxLines = 1
                                                )
                                            }
                                        }

                                        // 3. Right Amount + Quick Reconcile Status Indicator
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "${if (isIncome) "+" else "-"}$${"%,.2f".format(transaction.amount)}",
                                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                                                fontWeight = FontWeight.Black,
                                                color = if (isIncome) MintAccent else Color.White
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            val isLocked = transaction.reconcileStatus == ReconcileStatus.RECONCILED
                                            val isCleared = transaction.reconcileStatus == ReconcileStatus.CLEARED
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        when {
                                                            isLocked -> MintAccent.copy(alpha = 0.2f)
                                                            isCleared -> MintAccent.copy(alpha = 0.14f)
                                                            else -> Color.Transparent
                                                        }
                                                    )
                                                    .border(
                                                        width = if (isLocked || isCleared) 1.dp else 1.2.dp,
                                                        color = if (isLocked || isCleared) MintAccent.copy(alpha = 0.5f) else NavyTrack,
                                                        shape = CircleShape
                                                    )
                                                    .clickable(enabled = !isLocked) { onToggleCleared(transaction) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                when {
                                                    isLocked -> Icon(
                                                        imageVector = Lucide.Lock,
                                                        contentDescription = "Reconciled",
                                                        tint = MintAccent,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    isCleared -> Icon(
                                                        imageVector = Lucide.Check,
                                                        contentDescription = "Cleared",
                                                        tint = MintAccent,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (index < monthTransactions.lastIndex) {
                                        HorizontalDivider(
                                            color = NavyCardBorder.copy(alpha = 0.7f),
                                            thickness = 1.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }

        csvParseResult?.let { result ->
            CsvImportPreviewSheet(
                parseResult = result,
                itemById = allItems,
                categoriesWithItems = categoriesWithItems,
                currentClearedBalance = bankSummary.clearedBalance,
                onLearnPayeeRule = onLearnPayeeRule,
                onDismiss = { csvParseResult = null },
                onConfirmImport = { selectedRows, autoCreate, deferCategorization ->
                    onImportCsvRows(selectedRows, autoCreate, deferCategorization)
                    csvParseResult = null
                }
            )
        }

        if (showCaptureInboxSheet) {
            CapturedNotificationsSheet(
                pendingCaptures = pendingCaptures,
                onDismiss = { showCaptureInboxSheet = false },
                onApproveQuick = onApproveCaptureQuick,
                onReviewInEditor = { capture ->
                    showCaptureInboxSheet = false
                    onReviewCaptureInEditor(capture)
                },
                onDismissCapture = onDismissCapture,
                onInjectSample = onInjectSampleCapture
            )
        }

        if (showSearchField) {
            val searchFocusRequester = remember { FocusRequester() }
            val keyboardController = LocalSoftwareKeyboardController.current

            BackHandler(enabled = true) {
                keyboardController?.hide()
                showSearchField = false
            }

            LaunchedEffect(Unit) {
                searchFocusRequester.requestFocus()
                keyboardController?.show()
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.4f))
                        .clickable {
                            keyboardController?.hide()
                            showSearchField = false
                        }
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = NavyCardSurface,
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.5.dp, MintAccent.copy(alpha = 0.8f))
                ) {
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.replace("\n", "").replace("\r", "") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester),
                        singleLine = true,
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MintAccent),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                showSearchField = false
                            }
                        ),
                        decorationBox = { innerTextField ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Lucide.Search,
                                    contentDescription = null,
                                    tint = MintAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Search transactions...",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = NavyTextMuted,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                    innerTextField()
                                }
                                if (searchQuery.isNotEmpty()) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Lucide.X,
                                            contentDescription = "Clear",
                                            tint = MintAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    IconButton(
                                        onClick = {
                                            keyboardController?.hide()
                                            showSearchField = false
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Lucide.X,
                                            contentDescription = "Close Search",
                                            tint = MintAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear All Transactions?") },
            text = { Text("Are you sure you want to delete all transactions across every month? Your budget envelopes and income setup will remain intact.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllTransactions()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("YES, CLEAR TRANSACTIONS")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("CANCEL")
                }
            }
        )
    }

    if (showFilterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = sheetState,
            contentWindowInsets = { WindowInsets(0) },
            properties = budgetModalBottomSheetProperties()
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Filter Transactions",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = {
                        tempFilterType = 0
                        tempMonthFilter = YearMonth.from(currentDate)
                    }) {
                        Text("Reset", fontWeight = FontWeight.Bold)
                    }
                }

                // 1. Transaction Type Filter (Scrollable FilterChips so labels never clip)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("TRANSACTION TYPE", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                    val typeOptions = listOf(
                        0 to "All",
                        1 to "Expenses",
                        2 to "Income",
                        3 to "Uncategorized"
                    )
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(typeOptions.size) { idx ->
                            val (value, label) = typeOptions[idx]
                            FilterChip(
                                selected = tempFilterType == value,
                                onClick = { tempFilterType = value },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (tempFilterType == value) FontWeight.Bold else FontWeight.Normal) }
                            )
                        }
                    }
                }

                // 2. Month Selector
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("TIME PERIOD", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                    
                    Box {
                        Surface(
                            onClick = { monthDropdownExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Lucide.Calendar, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = tempMonthFilter?.format(DateTimeFormatter.ofPattern("MMMM yyyy")) ?: "All History",
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                                Icon(Lucide.ChevronDown, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }

                        DropdownMenu(
                            expanded = monthDropdownExpanded,
                            onDismissRequest = { monthDropdownExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("All History", fontWeight = if (tempMonthFilter == null) FontWeight.Bold else FontWeight.Normal) },
                                onClick = {
                                    tempMonthFilter = null
                                    monthDropdownExpanded = false
                                }
                            )
                            availableMonths.forEach { ym ->
                                val monthLabel = ym.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                                DropdownMenuItem(
                                    text = { Text(monthLabel, fontWeight = if (tempMonthFilter == ym) FontWeight.Bold else FontWeight.Normal) },
                                    onClick = {
                                        tempMonthFilter = ym
                                        monthDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        filterType = tempFilterType
                        selectedMonthFilter = tempMonthFilter
                        showFilterSheet = false
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintAccent,
                        contentColor = MintOnAccent
                    )
                ) {
                    Text("Apply Filters", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
