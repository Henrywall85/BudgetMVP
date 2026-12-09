package com.henry.budgetmvp.ui.screens

import android.net.Uri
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
    pendingCaptures: List<CapturedNotification> = emptyList(),
    onToggleCleared: (BudgetTransaction) -> Unit = {},
    onOpenReconcile: () -> Unit = {},
    onImportCsvRows: (List<ParsedCsvTransaction>, Boolean) -> Unit = { _, _ -> },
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
                        incomeStreams = incomeStreams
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

    val filteredList = remember(transactions, searchQuery, filterType, selectedMonthFilter) {
        transactions.filter { tx ->
            val matchesMonth = if (selectedMonthFilter == null || filterType == 3) true else {
                try {
                    YearMonth.from(LocalDate.parse(tx.date)) == selectedMonthFilter
                } catch (e: Exception) {
                    false
                }
            }
            val matchesType = when (filterType) {
                1 -> tx.type == TransactionType.EXPENSE
                2 -> tx.type == TransactionType.INCOME
                3 -> tx.type == TransactionType.EXPENSE && (tx.itemId == null || tx.itemId.isBlank())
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

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (showSearchField) Modifier.blur(6.dp) else Modifier),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 112.dp)
        ) {
            // 1. SLEEK FLAT EMERALD GREEN BANNER
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF059669))
                        .statusBarsPadding()
                        .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "TRANSACTIONS",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = Color.White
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
                                                .background(Color(0xFFEF6C00))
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
                                                .background(Color(0xFFEF6C00))
                                                .align(Alignment.TopEnd)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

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
                            Text(
                                text = if (searchQuery.isNotBlank()) "No matching transactions found." else "No transactions logged yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Tap the + button below to record your first transaction.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            } else {
                groupedByMonth.forEach { (yearMonth, monthTransactions) ->
                    val monthSpent = monthTransactions.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amount }

                    item(key = yearMonth.toString()) {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (monthSpent > 0) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = "Spent: $${"%,.2f".format(monthSpent)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                // Transaction Rows inside Month Card
                                monthTransactions.forEachIndexed { index, transaction ->
                                    val isIncome = transaction.type == TransactionType.INCOME
                                    val envelopeName = transaction.itemId?.let { allItems[it]?.name }
                                    val streamName = transaction.incomeStreamId?.let { allStreams[it]?.sourceName }

                                    val parsedDate = try { LocalDate.parse(transaction.date) } catch (e: Exception) { LocalDate.now() }
                                    val monthStr = parsedDate.format(DateTimeFormatter.ofPattern("MMM"))
                                    val dayStr = parsedDate.format(DateTimeFormatter.ofPattern("dd"))

                                    val subLabel = when {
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
                                                .background(Color.Transparent)
                                                .border(BorderStroke(1.5.dp, Color(0xFF94A3B8)), shape = CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = monthStr,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color(0xFF94A3B8),
                                                    lineHeight = 11.sp
                                                )
                                                Text(
                                                    text = dayStr,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFF94A3B8),
                                                    lineHeight = 14.sp
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(16.dp))

                                        // 2. Center Merchant & Blue Envelope Subtitle
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (transaction.merchant.isNotBlank()) transaction.merchant else if (isIncome) "Income" else "Expense",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = subLabel,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF0284C7)
                                            )
                                        }

                                        // 3. Right Amount + Quick Reconcile Status Indicator
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "${if (isIncome) "+" else "-"}$${"%,.2f".format(transaction.amount)}",
                                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                                                fontWeight = FontWeight.Black,
                                                color = if (isIncome) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurface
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
                                                            isLocked -> BrandEmerald.copy(alpha = 0.14f)
                                                            isCleared -> MintAccent.copy(alpha = 0.22f)
                                                            else -> Color.Transparent
                                                        }
                                                    )
                                                    .border(
                                                        width = if (isLocked || isCleared) 0.dp else 1.2.dp,
                                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                                                        shape = CircleShape
                                                    )
                                                    .clickable(enabled = !isLocked) { onToggleCleared(transaction) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                when {
                                                    isLocked -> Icon(
                                                        imageVector = Lucide.Lock,
                                                        contentDescription = "Reconciled",
                                                        tint = BrandEmerald,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    isCleared -> Icon(
                                                        imageVector = Lucide.Check,
                                                        contentDescription = "Cleared",
                                                        tint = BrandEmerald,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (index < monthTransactions.lastIndex) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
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

        csvParseResult?.let { result ->
            CsvImportPreviewSheet(
                parseResult = result,
                itemById = allItems,
                categoriesWithItems = categoriesWithItems,
                onDismiss = { csvParseResult = null },
                onConfirmImport = { selectedRows, autoCreate ->
                    onImportCsvRows(selectedRows, autoCreate)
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

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                    border = BorderStroke(1.5.dp, Color(0xFF059669).copy(alpha = 0.8f))
                ) {
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.replace("\n", "").replace("\r", "") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color(0xFF1E293B)),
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
                                    tint = Color(0xFF059669),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Search transactions...",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = Color(0xFF1E293B).copy(alpha = 0.5f),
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
                                            tint = Color(0xFF059669),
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
                                            tint = Color(0xFF059669),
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
            contentWindowInsets = { WindowInsets(0) }
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .padding(bottom = 32.dp),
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
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Apply Filters")
                }
            }
        }
    }
}
