package com.henry.budgetmvp.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.BudgetCategory
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.IncomeStream
import com.henry.budgetmvp.data.TransactionSource
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.ui.components.*
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.util.getEffectiveMonthlyIncome
import com.henry.budgetmvp.util.getMonthlyGoalForMonth
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@Composable
fun BudgetScreen(
    userName: String = "Henry",
    userInitials: String = "HW",
    unassignedFunds: Double,
    currentDate: LocalDate,
    streams: List<IncomeStream>,
    categoriesWithItems: List<CategoryWithItems>,
    filteredTransactions: List<BudgetTransaction>,
    hasAnyBudgetData: Boolean,
    forceShowBudget: Boolean = false,
    isSyncing: Boolean,
    versionName: String,
    collapsedCategories: List<String>,
    onOpenMenu: () -> Unit = {},
    onOpenIncome: () -> Unit = {},
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onMonthClick: () -> Unit,
    onCreateBudget: () -> Unit,
    onStartFromScratch: () -> Unit,
    onOpenGuidedSetup: () -> Unit = {},
    onAddIncome: () -> Unit,
    onEditIncome: (IncomeStream) -> Unit,
    onAddCategory: () -> Unit,
    onEditCategory: (BudgetCategory) -> Unit,
    onAddItem: (String) -> Unit,
    onEditItem: (EnvelopeItem) -> Unit,
    onToggleFavoriteItem: (EnvelopeItem, Boolean) -> Unit = { _, _ -> },
    onToggleCategory: (String) -> Unit,
    onUpdateAllCategoryOrders: (List<BudgetCategory>) -> Unit = {},
    onAddTransaction: () -> Unit = {},
    onEditTransaction: (BudgetTransaction) -> Unit = {},
    onNavigateToUncategorizedTransactions: () -> Unit = {},
    isUncategorizedBubblesOpen: Boolean = false,
    onToggleUncategorizedBubbles: (Boolean) -> Unit = {},
    bottomPadding: Dp = 0.dp,
    allTransactions: List<BudgetTransaction> = emptyList()
) {
    var viewMode by remember { mutableStateOf(0) } // 0: Planned, 1: Spent, 2: Remaining
    var isFavoritesExpanded by remember { mutableStateOf(true) }
    var showManageFavoritesSheet by remember { mutableStateOf(false) }

    val favoriteItems = remember(categoriesWithItems) {
        categoriesWithItems.flatMap { it.items }.filter { it.favorite }
    }

    val spentByItemId = remember(filteredTransactions) {
        filteredTransactions.asSequence()
            .filter { it.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(it) && it.itemId != null }
            .groupBy { it.itemId!! }
            .mapValues { (_, txs) -> txs.sumOf { it.amount } }
    }

    val today = remember { LocalDate.now() }
    val todayDay = today.dayOfMonth
    val yearMonth = remember(currentDate) { YearMonth.from(currentDate) }
    val isPastMonth = remember(yearMonth) { yearMonth.isBefore(YearMonth.now()) }

    LaunchedEffect(yearMonth, isPastMonth) {
        viewMode = if (isPastMonth) 1 else 0 // Default past months to Spent recap; current/future to Planned
    }

    val actualMonthReceivedIncome = remember(filteredTransactions) {
        filteredTransactions.asSequence()
            .filter { it.type == TransactionType.INCOME && !TransactionSource.isBalanceOnly(it) }
            .sumOf { it.amount }
    }
    val actualMonthSpent = remember(filteredTransactions) {
        filteredTransactions.asSequence()
            .filter { it.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(it) }
            .sumOf { it.amount }
    }

    val greetingText = remember(userName) {
        val hour = LocalTime.now(ZoneId.systemDefault()).hour
        val period = when (hour) {
            in 5..11 -> "Good Morning"
            in 12..16 -> "Good Afternoon"
            else -> "Good Evening"
        }
        val firstName = userName.trim().split(" ").firstOrNull().orEmpty().ifBlank { "Friend" }
        "$period, $firstName"
    }

    val localCategories = remember {
        mutableStateListOf<CategoryWithItems>().apply { addAll(categoriesWithItems) }
    }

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

    val totalIncome = remember(streams, yearMonth, receivedByStreamForMonth) {
        streams.sumOf { stream ->
            stream.getEffectiveMonthlyIncome(
                yearMonth = yearMonth,
                receivedForStream = receivedByStreamForMonth[stream.id] ?: 0.0
            )
        }
    }

    val uncategorizedTransactions = remember(allTransactions, filteredTransactions) {
        val sourceList = if (allTransactions.isNotEmpty()) allTransactions else filteredTransactions
        sourceList.filter {
            it.type == TransactionType.EXPENSE &&
                !TransactionSource.isBalanceOnly(it) &&
                (it.itemId == null || it.itemId.isBlank())
        }
    }

    LaunchedEffect(uncategorizedTransactions.size) {
        if (uncategorizedTransactions.isEmpty() && isUncategorizedBubblesOpen) {
            onToggleUncategorizedBubbles(false)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // (1) MIDNIGHT NAVY TOP HEADER BAR (Initials | Greeting | Hamburger Menu)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(NavyHeader)
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onOpenMenu,
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = Color.White
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = userInitials.ifBlank { "BQ" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = NavyHeader
                        )
                    }
                }

                Text(
                    text = greetingText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    textAlign = TextAlign.Center
                )

                IconButton(
                    onClick = onOpenMenu,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Lucide.Menu,
                        contentDescription = "Open Menu",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        if (isSyncing) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MintAccent,
                trackColor = NavyHeader
            )
        }

        // (2) SCROLLABLE CONTENT AREA
        val lazyListState = rememberLazyListState()
        val reorderableLazyListState = rememberReorderableLazyListState(lazyListState) { from, to ->
            val fromCatIndex = localCategories.indexOfFirst { it.category.id == from.key }
            val toCatIndex = localCategories.indexOfFirst { it.category.id == to.key }
            if (fromCatIndex >= 0 && toCatIndex >= 0 && fromCatIndex != toCatIndex) {
                localCategories.apply {
                    add(toCatIndex, removeAt(fromCatIndex))
                }
            }
        }

        val isAnyDragging = reorderableLazyListState.isAnyItemDragging
        LaunchedEffect(categoriesWithItems, isAnyDragging) {
            if (!isAnyDragging) {
                val currentOrderKey = localCategories.map { it.category.id to it.category.displayOrder }
                val newOrderKey = categoriesWithItems.map { it.category.id to it.category.displayOrder }
                if (currentOrderKey != newOrderKey) {
                    localCategories.clear()
                    localCategories.addAll(categoriesWithItems)
                } else {
                    val updatedMap = categoriesWithItems.associateBy { it.category.id }
                    localCategories.indices.forEach { idx ->
                        val catId = localCategories[idx].category.id
                        val updated = updatedMap[catId]
                        if (updated != null && localCategories[idx] != updated) {
                            localCategories[idx] = updated
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(top = 16.dp, bottom = maxOf(128.dp, bottomPadding + 36.dp))
            ) {
                // (A) HERO CREDIT-CARD BUDGET / INCOME CARD
                item(key = "budget_credit_card_hero") {
                    BudgetCreditCardHero(
                        currentDate = currentDate,
                        todayYear = today.year,
                        totalIncome = totalIncome,
                        unassignedFunds = unassignedFunds,
                        streamCount = streams.size,
                        onPreviousMonth = onPreviousMonth,
                        onNextMonth = onNextMonth,
                        onMonthClick = onMonthClick,
                        onCardClick = onOpenIncome,
                        onAddIncomeClick = onAddIncome,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                // (A2) CLOSED PAST-MONTH NOTICE BANNER + MONTH-IN-REVIEW RECAP
                if (isPastMonth) {
                    item(key = "closed_past_month_banner") {
                        val closedMonthLabel = currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                        val currentRealMonthShort = today.format(DateTimeFormatter.ofPattern("MMM"))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Lucide.History,
                                        contentDescription = null,
                                        tint = Color(0xFFD97706),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "Viewing Past Month",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "$closedMonthLabel is closed.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Surface(
                                    onClick = onMonthClick,
                                    shape = RoundedCornerShape(10.dp),
                                    color = NavyCardSurface
                                ) {
                                    Text(
                                        text = "Back to $currentRealMonthShort",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MintAccent
                                    )
                                }
                            }
                        }
                    }

                    if (streams.isNotEmpty() || categoriesWithItems.isNotEmpty()) {
                        item(key = "past_month_recap_card") {
                            val recapIncome = if (actualMonthReceivedIncome > 0.0) actualMonthReceivedIncome else totalIncome
                            val netResult = recapIncome - actualMonthSpent
                            val isPositive = netResult >= -0.01
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = NavyCardSurface,
                                border = BorderStroke(1.dp, NavyCardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "${currentDate.format(DateTimeFormatter.ofPattern("MMMM")).uppercase()} MONTH-IN-REVIEW",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MintAccent,
                                        letterSpacing = 0.7.sp
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text(
                                                text = if (actualMonthReceivedIncome > 0.0) "Income Received" else "Planned Income",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NavyTextMuted
                                            )
                                            Text(
                                                text = "\$${"%,.2f".format(recapIncome)}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = Color.White
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = "Total Spent",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NavyTextMuted
                                            )
                                            Text(
                                                text = "\$${"%,.2f".format(actualMonthSpent)}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = Color.White
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = if (isPositive) "Net Saved" else "Overspent",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NavyTextMuted
                                            )
                                            Text(
                                                text = "${if (isPositive) "+" else "-"}\$${"%,.2f".format(abs(netResult))}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (isPositive) MintAccent else CoralSoft
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // (B) CREATE BUDGET / EMPTY-MONTH STATE (Past vs. New vs. Future)
                if (streams.isEmpty() && categoriesWithItems.isEmpty() && isPastMonth && !forceShowBudget) {
                    item(key = "closed_empty_past_month_prompt") {
                        val closedMonthLabel = currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                        val currentRealMonthLabel = today.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
                            border = BorderStroke(1.dp, NavyCardBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    color = Color(0xFFF59E0B).copy(alpha = 0.16f),
                                    shape = CircleShape,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Lucide.Lock, null, tint = Color(0xFFFBBF24), modifier = Modifier.size(22.dp))
                                    }
                                }
                                Text(
                                    text = "No budget recorded for $closedMonthLabel",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "This month has already closed. Jump back to $currentRealMonthLabel to manage your active budget.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NavyTextMuted,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = onMonthClick,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MintAccent,
                                        contentColor = MintOnAccent
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text(
                                        text = "Back to $currentRealMonthLabel",
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                                TextButton(onClick = onStartFromScratch) {
                                    Text(
                                        text = "Create ${currentDate.format(DateTimeFormatter.ofPattern("MMMM"))} anyway",
                                        color = NavyTextMuted
                                    )
                                }
                            }
                        }
                    }
                } else if (streams.isEmpty() && categoriesWithItems.isEmpty() && !hasAnyBudgetData && !forceShowBudget) {
                    item(key = "first_time_setup_prompt") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
                            border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.45f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    color = MintAccent.copy(alpha = 0.16f),
                                    shape = CircleShape,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Lucide.WandSparkles, null, tint = MintAccent, modifier = Modifier.size(24.dp))
                                    }
                                }
                                Text(
                                    text = "Build Your First Budget Automatically",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Import a 3-month bank CSV to auto-detect your paychecks, recurring bills, and average monthly expenses.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NavyTextMuted,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = onOpenGuidedSetup,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MintAccent,
                                        contentColor = MintOnAccent
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Icon(Lucide.FileSpreadsheet, null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Start 3-Month Guided Setup",
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                                TextButton(onClick = onAddCategory) {
                                    Text(
                                        text = "Or add a category manually",
                                        color = NavyTextMuted
                                    )
                                }
                            }
                        }
                    }
                } else if (streams.isEmpty() && categoriesWithItems.isEmpty() && hasAnyBudgetData && !forceShowBudget) {
                    item(key = "create_budget_prompt") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
                            border = BorderStroke(1.dp, NavyCardBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Text(
                                    text = "Ready to set up ${currentDate.format(DateTimeFormatter.ofPattern("MMMM"))}?",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = onCreateBudget,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MintAccent,
                                        contentColor = MintOnAccent
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text(
                                        text = "Copy Previous Month",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                TextButton(onClick = onStartFromScratch) {
                                    Text(
                                        text = "Start from scratch",
                                        color = NavyTextMuted
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // (C) COMPACT VIEW MODE STRIP (Planned | Spent | Remaining) + Pin Favorites shortcut
                    item(key = "view_mode_strip") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val modes = listOf("Planned", "Spent", "Remaining")
                                modes.forEachIndexed { index, label ->
                                    val selected = viewMode == index
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (selected) NavyCardSurface else Color.Transparent)
                                            .clickable { viewMode = index }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            if (categoriesWithItems.any { it.items.isNotEmpty() }) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    onClick = { showManageFavoritesSheet = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (favoriteItems.isNotEmpty()) NavyCardSurface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Lucide.Star,
                                            contentDescription = "Manage Favorites",
                                            tint = if (favoriteItems.isNotEmpty()) StatusAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        if (favoriteItems.isNotEmpty()) {
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "${favoriteItems.size}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // (D) PINNED FAVORITES CARD (Only rendered when user has pinned favorites)
                    if (favoriteItems.isNotEmpty()) {
                        item(key = "pinned_favorites_section") {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
                                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                                border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.35f))
                            ) {
                                Column(modifier = Modifier.padding(bottom = if (isFavoritesExpanded) 8.dp else 0.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { isFavoritesExpanded = !isFavoritesExpanded }
                                            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Lucide.Star,
                                                contentDescription = null,
                                                tint = StatusAmber,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column {
                                                Text(
                                                    text = "Favorites",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                                Text(
                                                    text = "${favoriteItems.size} pinned envelopes",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = NavyTextMuted
                                                )
                                            }
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(
                                                onClick = { showManageFavoritesSheet = true },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.height(28.dp)
                                            ) {
                                                Text(
                                                    text = "Edit",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MintAccent
                                                )
                                            }
                                            Icon(
                                                imageVector = if (isFavoritesExpanded) Lucide.ChevronUp else Lucide.ChevronDown,
                                                contentDescription = null,
                                                tint = NavyTextMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    if (isFavoritesExpanded) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            color = NavyCardBorder
                                        )
                                        favoriteItems.forEachIndexed { index, item ->
                                            val spentAmount = spentByItemId[item.id] ?: 0.0
                                            EnvelopeItemRow(
                                                item = item,
                                                spentAmount = spentAmount,
                                                todayDay = todayDay,
                                                viewMode = viewMode,
                                                yearMonth = yearMonth,
                                                monthTransactions = filteredTransactions,
                                                onClick = { onEditItem(item) }
                                            )
                                            if (index < favoriteItems.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(horizontal = 16.dp),
                                                    color = NavyCardBorder.copy(alpha = 0.6f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // (E) BUDGET CATEGORIES & ENVELOPE ITEMS (Midnight Navy Cards)
                    if (categoriesWithItems.isEmpty()) {
                        item(key = "no_categories_empty") {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
                                border = BorderStroke(1.dp, NavyCardBorder)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "No categories created yet",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "Tap Add Category below to build your envelopes.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NavyTextMuted,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    } else {
                        items(localCategories, key = { it.category.id }) { categoryWithItems ->
                            ReorderableItem(
                                state = reorderableLazyListState,
                                key = categoryWithItems.category.id
                            ) { isDragging ->
                                val isExpanded = !collapsedCategories.contains(categoryWithItems.category.id)

                                val cardScale by animateFloatAsState(
                                    targetValue = if (isDragging) 1.03f else 1f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "card_drag_scale"
                                )
                                val cardElevation by animateDpAsState(
                                    targetValue = if (isDragging) 12.dp else 3.dp,
                                    label = "card_drag_elevation"
                                )

                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .animateItem()
                                        .longPressDraggableHandle(
                                            onDragStopped = {
                                                val finalCategories = localCategories.map { it.category }
                                                onUpdateAllCategoryOrders(finalCategories)
                                            }
                                        )
                                        .graphicsLayer {
                                            scaleX = cardScale
                                            scaleY = cardScale
                                        },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
                                    elevation = CardDefaults.cardElevation(defaultElevation = cardElevation),
                                    border = BorderStroke(
                                        if (isDragging) 2.dp else 1.dp,
                                        if (isDragging) MintAccent else NavyCardBorder
                                    )
                                ) {
                                    Column(modifier = Modifier.padding(bottom = if (isExpanded) 6.dp else 0.dp)) {
                                        val catPlanned = categoryWithItems.items.sumOf { it.targetAmount }
                                        val catSpent = categoryWithItems.items.sumOf { spentByItemId[it.id] ?: 0.0 }
                                        val catRolloverStart = categoryWithItems.items.sumOf { if (it.rollover) it.startingBalance else 0.0 }

                                        CategoryHeader(
                                            category = categoryWithItems.category,
                                            isExpanded = isExpanded,
                                            plannedAmount = catPlanned,
                                            spentAmount = catSpent,
                                            rolloverStartingBalance = catRolloverStart,
                                            viewMode = viewMode,
                                            onToggleExpand = { onToggleCategory(categoryWithItems.category.id) },
                                            onEditCategory = { onEditCategory(categoryWithItems.category) }
                                        )

                                        if (isExpanded) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                                color = NavyCardBorder.copy(alpha = 0.7f)
                                            )

                                            categoryWithItems.items.forEachIndexed { index, item ->
                                                val spentAmount = spentByItemId[item.id] ?: 0.0

                                                EnvelopeItemRow(
                                                    item = item,
                                                    spentAmount = spentAmount,
                                                    todayDay = todayDay,
                                                    viewMode = viewMode,
                                                    yearMonth = yearMonth,
                                                    monthTransactions = filteredTransactions,
                                                    onClick = { onEditItem(item) }
                                                )
                                                if (index < categoryWithItems.items.lastIndex) {
                                                    HorizontalDivider(
                                                        modifier = Modifier.padding(horizontal = 16.dp),
                                                        color = NavyCardBorder.copy(alpha = 0.45f)
                                                    )
                                                }
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 2.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                TextButton(
                                                    onClick = { onAddItem(categoryWithItems.category.id) },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    colors = ButtonDefaults.textButtonColors(contentColor = MintAccent)
                                                ) {
                                                    Icon(
                                                        imageVector = Lucide.Plus,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = "Add Item",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // (F) DASHED "Add Category" BUTTON (Matching Mockup)
                    item(key = "dashed_add_category_button") {
                        val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onAddCategory() },
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRoundRect(
                                    color = outlineColor,
                                    cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                                    style = Stroke(
                                        width = 1.5.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                                    )
                                )
                            }
                            Text(
                                text = "Add Category",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                            )
                        }
                    }

                    item(key = "version_footer") {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Version $versionName",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // (3) UNCATEGORIZED TRANSACTIONS BUBBLES & SONAR FAB (Bottom-Start so it doesn't collide with bottom-end Quick-Add FAB)
            val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

            val fabBottomPaddingAnimated by animateDpAsState(
                targetValue = if (isUncategorizedBubblesOpen) navBarInset + 12.dp else bottomPadding + 16.dp,
                animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
                label = "fab_bottom_padding"
            )

            val fabSizeAnimated by animateDpAsState(
                targetValue = if (isUncategorizedBubblesOpen) 44.dp else 52.dp,
                animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
                label = "fab_size"
            )

            val bubblesBottomPaddingAnimated by animateDpAsState(
                targetValue = if (isUncategorizedBubblesOpen) navBarInset + 72.dp else bottomPadding + 78.dp,
                animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
                label = "bubbles_bottom_padding"
            )

            androidx.compose.animation.AnimatedVisibility(
                visible = uncategorizedTransactions.isNotEmpty() && isUncategorizedBubblesOpen,
                enter = fadeIn(animationSpec = tween(400, easing = FastOutSlowInEasing)) +
                    slideInVertically(initialOffsetY = { it / 2 }, animationSpec = tween(400, easing = FastOutSlowInEasing)),
                exit = fadeOut(animationSpec = tween(350, easing = FastOutSlowInEasing)) +
                    slideOutVertically(targetOffsetY = { it / 2 }, animationSpec = tween(350, easing = FastOutSlowInEasing)),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = bubblesBottomPaddingAnimated)
                ) {
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(uncategorizedTransactions) { tx ->
                            Surface(
                                modifier = Modifier
                                    .size(116.dp)
                                    .clickable { onEditTransaction(tx) },
                                shape = CircleShape,
                                color = NavyCardSurface,
                                shadowElevation = 8.dp,
                                border = BorderStroke(2.dp, Color(0xFFEF6C00).copy(alpha = 0.7f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    val dateStr = try {
                                        LocalDate.parse(tx.date).format(DateTimeFormatter.ofPattern("MMM d")).uppercase()
                                    } catch (e: Exception) { tx.date.uppercase() }

                                    Text(
                                        text = dateStr,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFFFFB74D)
                                    )

                                    Text(
                                        text = "-$${"%,.2f".format(tx.amount)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White
                                    )

                                    val subText = if (tx.merchant.isNotBlank()) tx.merchant else if (tx.note.isNotBlank()) tx.note else "Quick Expense"
                                    Text(
                                        text = subText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = NavyTextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val infiniteTransition = rememberInfiniteTransition(label = "sonar_pulse")
            val pulseScale by infiniteTransition.animateFloat(
                initialValue = 1f,
                targetValue = 1.45f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1400, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "sonar_scale"
            )
            val pulseAlpha by infiniteTransition.animateFloat(
                initialValue = 0.55f,
                targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1400, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "sonar_alpha"
            )

            if (uncategorizedTransactions.isNotEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 20.dp, bottom = fabBottomPaddingAnimated)
                ) {
                    if (!isUncategorizedBubblesOpen) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .graphicsLayer {
                                    scaleX = pulseScale
                                    scaleY = pulseScale
                                    alpha = pulseAlpha
                                }
                                .background(Color(0xFFEF6C00), shape = CircleShape)
                        )
                    }

                    FloatingActionButton(
                        onClick = { onToggleUncategorizedBubbles(!isUncategorizedBubblesOpen) },
                        modifier = Modifier.size(fabSizeAnimated),
                        containerColor = if (isUncategorizedBubblesOpen) NavyCardSurface else Color(0xFFEF6C00),
                        contentColor = Color.White,
                        shape = CircleShape,
                        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp)
                    ) {
                        AnimatedContent(
                            targetState = isUncategorizedBubblesOpen,
                            transitionSpec = {
                                (fadeIn() + scaleIn()).togetherWith(fadeOut() + scaleOut())
                            },
                            label = "fab_close_transition"
                        ) { isExpanded ->
                            if (isExpanded) {
                                Icon(
                                    imageVector = Lucide.X,
                                    contentDescription = "Close Uncategorized Bubbles",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Text(
                                    text = "${uncategorizedTransactions.size}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            if (showManageFavoritesSheet) {
                SelectFavoritesSheet(
                    categoriesWithItems = categoriesWithItems,
                    onDismiss = { showManageFavoritesSheet = false },
                    onToggleFavorite = { item, isFav ->
                        onToggleFavoriteItem(item, isFav)
                    }
                )
            }
        }
    }
}

@Composable
private fun BudgetCreditCardHero(
    currentDate: LocalDate,
    todayYear: Int,
    totalIncome: Double,
    unassignedFunds: Double,
    streamCount: Int,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onMonthClick: () -> Unit,
    onCardClick: () -> Unit,
    onAddIncomeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val monthTitle = remember(currentDate, todayYear) {
        val pattern = if (currentDate.year == todayYear) "MMMM" else "MMMM yyyy"
        currentDate.format(DateTimeFormatter.ofPattern(pattern)).uppercase()
    }

    val isOverBudget = unassignedFunds < -0.001
    val isZeroBasedDone = abs(unassignedFunds) <= 0.001 && totalIncome > 0.0
    val displayUnassigned = if (abs(unassignedFunds) < 0.001) 0.0 else unassignedFunds

    val heroSubtitle = when {
        isOverBudget -> "OVER BUDGET"
        isZeroBasedDone -> "READY TO ASSIGN"
        else -> "READY TO ASSIGN"
    }

    val statusText = when {
        totalIncome <= 0.0 -> "Tap card to add your income"
        isZeroBasedDone -> "Every dollar has a job this month"
        isOverBudget -> "Over budget by $${"%,.2f".format(-unassignedFunds)}"
        else -> "Assign remaining funds to reach $0"
    }
    val statusColor = when {
        isOverBudget -> CoralSoft
        totalIncome <= 0.0 -> NavyTextMuted
        else -> MintAccent
    }

    val swipeThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }
    var cumulativeDrag by remember { mutableFloatStateOf(0f) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(currentDate, swipeThresholdPx) {
                detectHorizontalDragGestures(
                    onDragStart = { cumulativeDrag = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        cumulativeDrag += dragAmount
                    },
                    onDragEnd = {
                        if (cumulativeDrag > swipeThresholdPx) {
                            onPreviousMonth()
                        } else if (cumulativeDrag < -swipeThresholdPx) {
                            onNextMonth()
                        }
                        cumulativeDrag = 0f
                    }
                )
            }
            .clickable { onCardClick() },
        shape = RoundedCornerShape(20.dp),
        color = NavyCardSurface,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, NavyCardBorder)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(NavyCardGlow, NavyCardSurface),
                        center = Offset(520f, 240f),
                        radius = 680f
                    )
                )
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Top Row: Month (Left) + Total Income (Right)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = monthTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFD6DAE8),
                        letterSpacing = 0.6.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onMonthClick() }
                            .padding(vertical = 2.dp)
                    )

                    Column(
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onCardClick() }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "TOTAL INCOME",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = NavyTextMuted,
                                letterSpacing = 0.7.sp
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Lucide.ChevronRight,
                                contentDescription = "Manage Income",
                                tint = NavyTextMuted,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = "$${"%,.2f".format(totalIncome)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Center Row: <  Hero Amount  >
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onPreviousMonth,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Lucide.ChevronLeft,
                            contentDescription = "Previous Month",
                            tint = NavyTextMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (isOverBudget) "-$${"%,.2f".format(-displayUnassigned)}" else "$${"%,.2f".format(displayUnassigned)}",
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontSize = 36.sp,
                                lineHeight = 42.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (isOverBudget) CoralSoft else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = heroSubtitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = if (isOverBudget) CoralSoft.copy(alpha = 0.85f) else NavyTextMuted,
                            letterSpacing = 0.9.sp
                        )
                    }

                    IconButton(
                        onClick = onNextMonth,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Lucide.ChevronRight,
                            contentDescription = "Next Month",
                            tint = NavyTextMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Bottom Row: Status Text (Left) + "+ Add Income" Mint Pill (Right)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp)
                    )

                    Surface(
                        onClick = onAddIncomeClick,
                        shape = RoundedCornerShape(50),
                        color = MintAccent
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Lucide.Plus,
                                contentDescription = null,
                                tint = MintOnAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Add Income",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MintOnAccent
                            )
                        }
                    }
                }
            }
        }
    }
}
