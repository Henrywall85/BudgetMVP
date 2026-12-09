package com.henry.budgetmvp.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.util.calculatePayDaysForMonth
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

sealed class CalendarEventEntry(open val dayOfMonth: Int) {
    data class BillEntry(val item: EnvelopeItem) : CalendarEventEntry(item.dueDay ?: 1)
    data class PaydayEntry(
        val sourceName: String,
        val paydayNum: Int,
        val paycheckAmount: Double,
        val isReceived: Boolean,
        val periodStart: LocalDate,
        val periodEnd: LocalDate
    ) : CalendarEventEntry(paydayNum)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    categoriesWithItems: List<CategoryWithItems>,
    filteredTransactions: List<BudgetTransaction>,
    streams: List<com.henry.budgetmvp.data.IncomeStream> = emptyList(),
    currentDate: LocalDate,
    checkingBuffer: Double = 0.0,
    onUpdateCheckingBuffer: (Double) -> Unit = {},
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onEditItem: (EnvelopeItem) -> Unit,
    onMarkPaid: (EnvelopeItem, Double) -> Unit,
) {
    var calendarViewMode by remember { mutableIntStateOf(0) } // 0: Calendar Grid, 1: Paycheck Planner
    var itemToMarkPaid by remember { mutableStateOf<EnvelopeItem?>(null) }
    var showEditBufferSheet by remember { mutableStateOf(false) }

    val allItemsWithDueDates = remember(categoriesWithItems) {
        categoriesWithItems.flatMap { it.items }.filter { it.dueDay != null }
    }

    // Match spent by itemId OR matching Merchant name
    val spentByItemId = remember(filteredTransactions, allItemsWithDueDates) {
        val map = mutableMapOf<String, Double>()
        allItemsWithDueDates.forEach { item ->
            val totalSpent = filteredTransactions.asSequence()
                .filter { tx ->
                    tx.type == TransactionType.EXPENSE && (
                        tx.itemId == item.id ||
                        (tx.merchant.isNotBlank() && tx.merchant.trim().equals(item.name.trim(), ignoreCase = true))
                    )
                }
                .sumOf { it.amount }
            map[item.id] = totalSpent
        }
        map
    }

    val today = LocalDate.now()

    Column(modifier = Modifier.fillMaxSize()) {
        // 1. SQUARED EMERALD BANNER (Matching Home & Budget Pages)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF059669))
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPreviousMonth, modifier = Modifier.size(32.dp)) {
                    Icon(Lucide.ChevronLeft, contentDescription = "Previous Month", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy")).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
                IconButton(onClick = onNextMonth, modifier = Modifier.size(32.dp)) {
                    Icon(Lucide.ChevronRight, contentDescription = "Next Month", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // --- MODE SWITCHER ---
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
            ) {
            SegmentedButton(
                selected = calendarViewMode == 0,
                onClick = { calendarViewMode = 0 },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                label = { Text("Calendar Grid", style = MaterialTheme.typography.labelSmall) }
            )
            SegmentedButton(
                selected = calendarViewMode == 1,
                onClick = { calendarViewMode = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                label = { Text("Paycheck Planner", style = MaterialTheme.typography.labelSmall) }
            )
        }

        if (calendarViewMode == 0) {
            // --- CALENDAR GRID VIEW ---
            val yearMonth = remember(currentDate) { YearMonth.from(currentDate) }
            val daysInMonth = yearMonth.lengthOfMonth()
            val firstDayOfWeek = yearMonth.atDay(1).dayOfWeek.value % 7
            var selectedDay by remember { mutableStateOf<Int?>(null) }
            val itemsByDueDay = remember(allItemsWithDueDates) {
                allItemsWithDueDates.groupBy { it.dueDay }
            }
            val isCurrentMonth = today.year == currentDate.year && today.month == currentDate.month

            val totalBillsAmount = allItemsWithDueDates.sumOf { it.targetAmount }
            val totalPaidAmount = allItemsWithDueDates.sumOf { item ->
                val spent = spentByItemId[item.id] ?: 0.0
                spent.coerceAtMost(item.targetAmount)
            }

            // Calculate monthly paydays & actual/planned income entries
            val monthlyPaydayEntries = remember(streams, filteredTransactions, currentDate) {
                val list = mutableListOf<CalendarEventEntry.PaydayEntry>()
                val incomeTransactions = filteredTransactions.filter { it.type == TransactionType.INCOME }
                val matchedTxIds = mutableSetOf<String>()

                streams.forEach { stream ->
                    val days = calculatePayDaysForMonth(stream.payScheduleType, stream.anchorDate, stream.payDays, yearMonth)
                    days.forEach { dayNum ->
                        val paydayDate = yearMonth.atDay(dayNum)
                        val info = calculatePayPeriodDetails(stream, paydayDate)
                        val start = info?.nextPayday ?: paydayDate
                        val end = info?.nextPeriodEnd ?: paydayDate

                        val matchingTx = incomeTransactions.find { tx ->
                            try {
                                val txDate = LocalDate.parse(tx.date)
                                txDate.dayOfMonth == dayNum && (tx.incomeStreamId == stream.id || tx.incomeStreamId.isNullOrBlank()) && !matchedTxIds.contains(tx.id)
                            } catch (e: Exception) {
                                false
                            }
                        }

                        if (matchingTx != null) {
                            matchedTxIds.add(matchingTx.id)
                        }

                        val isReceived = matchingTx != null
                        val actualOrPlannedAmount = matchingTx?.amount ?: stream.monthlyAmount

                        list.add(
                            CalendarEventEntry.PaydayEntry(
                                sourceName = if (matchingTx != null && matchingTx.merchant.isNotBlank()) matchingTx.merchant else stream.sourceName,
                                paydayNum = dayNum,
                                paycheckAmount = actualOrPlannedAmount,
                                isReceived = isReceived,
                                periodStart = start,
                                periodEnd = end
                            )
                        )
                    }
                }

                incomeTransactions.filter { !matchedTxIds.contains(it.id) }.forEach { tx ->
                    try {
                        val txDate = LocalDate.parse(tx.date)
                        val dayNum = txDate.dayOfMonth
                        list.add(
                            CalendarEventEntry.PaydayEntry(
                                sourceName = if (tx.merchant.isNotBlank()) tx.merchant else "Income",
                                paydayNum = dayNum,
                                paycheckAmount = tx.amount,
                                isReceived = true,
                                periodStart = txDate,
                                periodEnd = txDate
                            )
                        )
                    } catch (ignored: Exception) {}
                }

                list
            }

            val paydaysByDay = remember(monthlyPaydayEntries) {
                monthlyPaydayEntries.groupBy { it.paydayNum }
            }

            // 2. Summary Card
            val remainingToFund = (totalBillsAmount - totalPaidAmount).coerceAtLeast(0.0)
            val fundingRatio = if (totalBillsAmount > 0) (totalPaidAmount / totalBillsAmount).coerceIn(0.0, 1.0).toFloat() else 0f

            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Monthly Bills", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("$${"%,.2f".format(totalBillsAmount)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                color = Color(0xFF059669).copy(alpha = 0.12f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "${(fundingRatio * 100).toInt()}% Funded",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF059669),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Remaining to Fund", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("$${"%,.2f".format(remainingToFund)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = if (remainingToFund > 0) Color(0xFFEF6C00) else Color(0xFF059669))
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    LinearProgressIndicator(
                        progress = { fundingRatio },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        color = Color(0xFF059669),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }

            // 3. Calendar Grid (Collapsible Week / Month)
            var isCalendarExpanded by remember { mutableStateOf(false) }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .padding(8.dp)
                        .animateContentSize(animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing))
                ) {
                    // Header Row (Clickable to Expand / Collapse)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isCalendarExpanded = !isCalendarExpanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val daysOfWeek = listOf("S", "M", "T", "W", "T", "F", "S")
                        daysOfWeek.forEach { day ->
                            Text(
                                text = day,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val totalSlots = (daysInMonth + firstDayOfWeek + 6) / 7 * 7
                    val totalRows = (totalSlots / 7).coerceAtLeast(1)

                    val activeTargetDay = selectedDay ?: if (isCurrentMonth) today.dayOfMonth else 1
                    val activeSlotIndex = (activeTargetDay + firstDayOfWeek - 1).coerceAtLeast(0)
                    val activeRowIndex = (activeSlotIndex / 7).coerceIn(0, totalRows - 1)

                    val rowsToDisplay = if (isCalendarExpanded) (0 until totalRows).toList() else listOf(activeRowIndex)

                    for (row in rowsToDisplay) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            for (col in 0 until 7) {
                                val slotIndex = row * 7 + col
                                val day = slotIndex - firstDayOfWeek + 1
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .padding(2.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (selectedDay == day) MaterialTheme.colorScheme.primaryContainer 
                                            else if (isCurrentMonth && day == today.dayOfMonth) Color(0xFF059669).copy(alpha = 0.1f)
                                            else Color.Transparent
                                        )
                                        .then(
                                            if (isCurrentMonth && day == today.dayOfMonth && selectedDay != day) {
                                                Modifier.border(1.5.dp, Color(0xFF059669), RoundedCornerShape(8.dp))
                                            } else Modifier
                                        )
                                        .clickable(enabled = day in 1..daysInMonth) { 
                                            selectedDay = if (selectedDay == day) null else day 
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (day in 1..daysInMonth) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = day.toString(),
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (isCurrentMonth && day == today.dayOfMonth) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isCurrentMonth && day == today.dayOfMonth) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                            val itemsOnDay = itemsByDueDay[day] ?: emptyList()
                                            val paydaysOnDay = paydaysByDay[day] ?: emptyList()

                                            if (paydaysOnDay.isNotEmpty() || itemsOnDay.isNotEmpty()) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (paydaysOnDay.isNotEmpty()) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(4.dp)
                                                                .clip(CircleShape)
                                                                .background(Color(0xFF059669))
                                                        )
                                                    }
                                                    if (itemsOnDay.isNotEmpty()) {
                                                        val statusColor = getCombinedStatusColor(itemsOnDay, spentByItemId, today, currentDate)
                                                        Box(
                                                            modifier = Modifier
                                                                .size(4.dp)
                                                                .clip(CircleShape)
                                                                .background(statusColor)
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
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val filteredTimelineEntries = remember(allItemsWithDueDates, monthlyPaydayEntries, selectedDay) {
                val allEntries = mutableListOf<CalendarEventEntry>()
                allItemsWithDueDates.forEach { allEntries.add(CalendarEventEntry.BillEntry(it)) }
                allEntries.addAll(monthlyPaydayEntries)

                val list = if (selectedDay == null) allEntries
                else allEntries.filter { it.dayOfMonth == selectedDay }
                
                list.sortedBy { it.dayOfMonth }
            }

            // --- FILTER HEADER & SHOW ALL CHIP ---
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selectedDay == null) {
                        "ALL EVENTS THIS MONTH (${filteredTimelineEntries.size})"
                    } else {
                        "EVENTS ON ${currentDate.format(DateTimeFormatter.ofPattern("MMM"))} $selectedDay (${filteredTimelineEntries.size})"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                )

                if (selectedDay != null) {
                    AssistChip(
                        onClick = { selectedDay = null },
                        label = { Text("Show All", style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(Lucide.X, contentDescription = "Clear Filter", modifier = Modifier.size(14.dp))
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            labelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 170.dp)
            ) {
                if (filteredTimelineEntries.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp).fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (selectedDay == null) "No scheduled events this month." else "No events scheduled for Day $selectedDay.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (selectedDay != null) {
                                    TextButton(onClick = { selectedDay = null }) {
                                        Text("View all events for ${currentDate.format(DateTimeFormatter.ofPattern("MMMM"))}")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(
                        items = filteredTimelineEntries,
                        key = { entry ->
                            when (entry) {
                                is CalendarEventEntry.BillEntry -> "bill_${entry.item.id}"
                                is CalendarEventEntry.PaydayEntry -> "payday_${entry.sourceName}_${entry.paydayNum}"
                            }
                        }
                    ) { entry ->
                        when (entry) {
                            is CalendarEventEntry.BillEntry -> {
                                val item = entry.item
                                val spent = spentByItemId[item.id] ?: 0.0
                                val isFunded = spent > 0.001
                                val urgencyColor = getItemStatusColor(item, spent, today, currentDate)
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable { onEditItem(item) },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(urgencyColor))
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column {
                                                Text(item.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Surface(
                                                    color = when {
                                                        isFunded -> Color(0xFF059669).copy(alpha = 0.15f)
                                                        urgencyColor == Color(0xFFDC2626) -> Color(0xFFDC2626).copy(alpha = 0.15f)
                                                        else -> Color(0xFFEF6C00).copy(alpha = 0.15f)
                                                    },
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = when {
                                                            isFunded -> "PAID"
                                                            urgencyColor == Color(0xFFDC2626) -> "OVERDUE"
                                                            else -> "DUE DAY ${item.dueDay}${getOrdinalSuffix(item.dueDay ?: 0)}"
                                                        },
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = when {
                                                            isFunded -> Color(0xFF059669)
                                                            urgencyColor == Color(0xFFDC2626) -> Color(0xFFDC2626)
                                                            else -> Color(0xFFEF6C00)
                                                        },
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "$${"%,.2f".format(item.targetAmount)}",
                                                fontWeight = FontWeight.Black,
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            IconButton(
                                                onClick = { onMarkPaid(item, item.targetAmount) },
                                                colors = IconButtonDefaults.filledIconButtonColors(
                                                    containerColor = if (isFunded) Color(0xFF059669).copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant
                                                )
                                            ) {
                                                Icon(
                                                    Lucide.Check,
                                                    contentDescription = "Mark Paid",
                                                    tint = if (isFunded) Color(0xFF059669) else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            is CalendarEventEntry.PaydayEntry -> {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (entry.isReceived) Color(0xFF059669).copy(alpha = 0.12f) else Color(0xFF059669).copy(alpha = 0.06f)
                                    ),
                                    border = BorderStroke(1.dp, if (entry.isReceived) Color(0xFF059669).copy(alpha = 0.4f) else Color(0xFF059669).copy(alpha = 0.2f))
                                ) {
                                    Row(
                                        modifier = Modifier.height(IntrinsicSize.Min).fillMaxWidth()
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(4.dp)
                                                .fillMaxHeight()
                                                .background(Color(0xFF059669))
                                        )
                                        Row(
                                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFF059669).copy(alpha = 0.15f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Lucide.HandCoins,
                                                    contentDescription = "Payday",
                                                    tint = Color(0xFF059669),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column {
                                                Text(
                                                    text = "${if (entry.isReceived) "Income" else "Payday"}: ${entry.sourceName.ifBlank { "Income Stream" }}",
                                                    fontWeight = FontWeight.Bold,
                                                    style = MaterialTheme.typography.bodyLarge
                                                )
                                                val periodStr = if (entry.periodStart == entry.periodEnd) "Received" else "Pay Period: ${entry.periodStart.format(DateTimeFormatter.ofPattern("MMM d"))} – ${entry.periodEnd.format(DateTimeFormatter.ofPattern("MMM d"))}"
                                                Text(
                                                    text = periodStr,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (entry.isReceived) Color(0xFF059669) else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = "+$${"%,.2f".format(entry.paycheckAmount)}",
                                                fontWeight = FontWeight.Black,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = Color(0xFF059669)
                                            )
                                            Surface(
                                                color = if (entry.isReceived) Color(0xFF059669).copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = if (entry.isReceived) "✓ Received" else "Planned",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (entry.isReceived) Color(0xFF059669) else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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
        }
    } else {
            // --- EVERYDOLLAR PAYCHECK PLANNER VIEW ---
            val currentYearMonth = remember(currentDate) { YearMonth.from(currentDate) }

            data class PaycheckBucket(
                val index: Int,
                val sourceName: String,
                val payday: Int,
                val incomeAmount: Double,
                val periodStartDay: Int,
                val periodEndDay: Int
            )

            val paycheckBuckets = remember(streams, currentDate) {
                val events = mutableListOf<Triple<String, Int, Double>>()
                streams.forEach { stream ->
                    val days = calculatePayDaysForMonth(stream.payScheduleType, stream.anchorDate, stream.payDays, currentYearMonth)
                    if (days.isEmpty()) {
                        events.add(Triple(stream.sourceName, 1, stream.monthlyAmount))
                    } else {
                        val perDay = stream.monthlyAmount
                        days.forEach { d -> events.add(Triple(stream.sourceName, d, perDay)) }
                    }
                }
                val sortedEvents = events.sortedBy { it.second }
                val totalDays = currentYearMonth.lengthOfMonth()

                sortedEvents.mapIndexed { idx, (source, day, amount) ->
                    val start = day
                    val end = if (idx == sortedEvents.lastIndex) totalDays else sortedEvents[idx + 1].second - 1
                    PaycheckBucket(
                        index = idx + 1,
                        sourceName = source,
                        payday = day,
                        incomeAmount = amount,
                        periodStartDay = start,
                        periodEndDay = end.coerceAtLeast(start)
                    )
                }
            }

            var selectedBucketIndex by remember { mutableStateOf(0) }
            val activeBucket = paycheckBuckets.getOrNull(selectedBucketIndex) ?: paycheckBuckets.firstOrNull()

            if (paycheckBuckets.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "No income sources configured for ${currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy"))}.\nAdd an income source in Budget to plan by paycheck.",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (activeBucket != null) {
                val assignedBills = remember(allItemsWithDueDates, activeBucket) {
                    allItemsWithDueDates.filter { item ->
                        val due = item.dueDay ?: 1
                        due in activeBucket.periodStartDay..activeBucket.periodEndDay
                    }.sortedBy { it.dueDay }
                }
                val totalAssignedBills = assignedBills.sumOf { it.targetAmount }
                val periodNetCashFlow = activeBucket.incomeAmount - totalAssignedBills
                val projectedEndingBalance = checkingBuffer + periodNetCashFlow
                val dipsIntoBuffer = checkingBuffer > 0.0 && projectedEndingBalance < checkingBuffer - 0.001
                val overdraftRisk = projectedEndingBalance < -0.001
                val isAtRisk = overdraftRisk || dipsIntoBuffer

                // Compute running balance after each bill in chronological order
                val runningBalances = remember(assignedBills, checkingBuffer, activeBucket.incomeAmount) {
                    var running = checkingBuffer + activeBucket.incomeAmount
                    assignedBills.map { item ->
                        running -= item.targetAmount
                        item.id to running
                    }.toMap()
                }

                val isViewingCurrentMonth = today.year == currentDate.year && today.month == currentDate.month
                val showTodayDivider = isViewingCurrentMonth && today.dayOfMonth in activeBucket.periodStartDay..activeBucket.periodEndDay
                val billsBeforeToday = remember(assignedBills, showTodayDivider, today) {
                    if (!showTodayDivider) emptyList() else assignedBills.filter { (it.dueDay ?: 1) < today.dayOfMonth }
                }
                val billsTodayAndAfter = remember(assignedBills, showTodayDivider, today) {
                    if (!showTodayDivider) assignedBills else assignedBills.filter { (it.dueDay ?: 1) >= today.dayOfMonth }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 112.dp)
                ) {
                    // Checking Buffer Quick-Edit Pill
                    item {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showEditBufferSheet = true },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Lucide.ShieldCheck,
                                        contentDescription = null,
                                        tint = Color(0xFF059669),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = "Checking Account Buffer",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Minimum cushion to protect against overspending",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "$${"%,.2f".format(checkingBuffer)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFF059669)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Lucide.Pencil,
                                        contentDescription = "Edit Buffer",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Risk of Overspending Banner
                    if (isAtRisk) {
                        item {
                            val bannerColor = if (overdraftRisk) Color(0xFFDC2626) else Color(0xFFEF6C00)
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = bannerColor.copy(alpha = 0.12f),
                                border = BorderStroke(1.5.dp, bannerColor.copy(alpha = 0.45f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Lucide.TriangleAlert,
                                        contentDescription = "Risk Warning",
                                        tint = bannerColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (overdraftRisk) "OVERDRAFT RISK IN THIS PAY PERIOD" else "RISK OF OVERSPENDING",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Black,
                                            color = bannerColor
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = if (overdraftRisk) {
                                                "Bills exceed your paycheck + buffer by $${"%,.2f".format(-projectedEndingBalance)}. Consider moving a bill or lowering planned amounts."
                                            } else {
                                                "Bills exceed this paycheck by $${"%,.2f".format(-periodNetCashFlow)}, dipping into your $${"%,.2f".format(checkingBuffer)} cushion."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        androidx.compose.foundation.lazy.LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        ) {
                            items(paycheckBuckets.size) { idx ->
                                val bucket = paycheckBuckets[idx]
                                val isSelected = idx == selectedBucketIndex
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedBucketIndex = idx },
                                    leadingIcon = { Icon(Lucide.HandCoins, null, modifier = Modifier.size(16.dp), tint = if (isSelected) Color(0xFF059669) else MaterialTheme.colorScheme.onSurfaceVariant) },
                                    label = { Text("Paycheck ${bucket.index} • Day ${bucket.payday} ($${"%,.0f".format(bucket.incomeAmount)})", fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF059669).copy(alpha = 0.15f), selectedLabelColor = Color(0xFF059669))
                                )
                            }
                        }
                    }
                    item {
                        val cardAccent = when {
                            overdraftRisk -> Color(0xFFDC2626)
                            dipsIntoBuffer -> Color(0xFFEF6C00)
                            else -> Color(0xFF059669)
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = cardAccent.copy(alpha = 0.09f)),
                            border = BorderStroke(1.5.dp, cardAccent.copy(alpha = 0.35f))
                        ) {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column {
                                        Text("${activeBucket.sourceName} (Paycheck ${activeBucket.index})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        val startLocalDate = currentYearMonth.atDay(activeBucket.periodStartDay.coerceIn(1, currentYearMonth.lengthOfMonth()))
                                        val endLocalDate = currentYearMonth.atDay(activeBucket.periodEndDay.coerceIn(1, currentYearMonth.lengthOfMonth()))
                                        val dateRangeText = "${startLocalDate.format(DateTimeFormatter.ofPattern("MMM d"))} – ${endLocalDate.format(DateTimeFormatter.ofPattern("MMM d"))}"
                                        Text("Funding Period: $dateRangeText", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text("+$${"%,.2f".format(activeBucket.incomeAmount)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = Color(0xFF059669))
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column {
                                        Text("Assigned Bills", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("-$${"%,.2f".format(totalAssignedBills)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = when {
                                                overdraftRisk -> "Overdraft Deficit"
                                                dipsIntoBuffer -> "Dips Into Buffer"
                                                else -> "Projected Balance"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = cardAccent
                                        )
                                        Text("$${"%,.2f".format(projectedEndingBalance)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = cardAccent)
                                    }
                                }
                            }
                        }
                    }
                    item { Text("BILLS DUE IN THIS PERIOD (${assignedBills.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), modifier = Modifier.padding(top = 4.dp)) }
                    if (assignedBills.isEmpty()) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))) {
                                Text("No bills due between Day ${activeBucket.periodStartDay} and Day ${activeBucket.periodEndDay}.\nAll $${"%,.2f".format(activeBucket.incomeAmount)} is available for everyday spending!", modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        if (billsBeforeToday.isNotEmpty()) {
                            items(billsBeforeToday, key = { "past_${it.id}" }) { item ->
                                PaycheckBillRow(
                                    item = item,
                                    spent = spentByItemId[item.id] ?: 0.0,
                                    runningBalance = runningBalances[item.id] ?: 0.0,
                                    checkingBuffer = checkingBuffer,
                                    onEditItem = { onEditItem(item) },
                                    onMarkPaid = { onMarkPaid(item, item.targetAmount) }
                                )
                            }
                        }

                        if (showTodayDivider) {
                            item(key = "today_divider") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HorizontalDivider(
                                        modifier = Modifier.weight(1f),
                                        thickness = 1.5.dp,
                                        color = Color(0xFF059669).copy(alpha = 0.5f)
                                    )
                                    Surface(
                                        color = Color(0xFF059669),
                                        shape = RoundedCornerShape(20.dp),
                                        modifier = Modifier.padding(horizontal = 10.dp)
                                    ) {
                                        Text(
                                            text = "TODAY • ${today.format(DateTimeFormatter.ofPattern("MMM d")).uppercase()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                        )
                                    }
                                    HorizontalDivider(
                                        modifier = Modifier.weight(1f),
                                        thickness = 1.5.dp,
                                        color = Color(0xFF059669).copy(alpha = 0.5f)
                                    )
                                }
                            }
                        }

                        items(billsTodayAndAfter, key = { "upcoming_${it.id}" }) { item ->
                            PaycheckBillRow(
                                item = item,
                                spent = spentByItemId[item.id] ?: 0.0,
                                runningBalance = runningBalances[item.id] ?: 0.0,
                                checkingBuffer = checkingBuffer,
                                onEditItem = { onEditItem(item) },
                                onMarkPaid = { onMarkPaid(item, item.targetAmount) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditBufferSheet) {
        EditBufferSheet(
            initialBuffer = checkingBuffer,
            onDismiss = { showEditBufferSheet = false },
            onSave = { newBuffer ->
                onUpdateCheckingBuffer(newBuffer)
                showEditBufferSheet = false
            }
        )
    }

    if (itemToMarkPaid != null) {
        val markItem = itemToMarkPaid!!
        val spentSoFar = spentByItemId[markItem.id] ?: 0.0
        val remainingDue = (markItem.targetAmount - spentSoFar).coerceAtLeast(0.0)

        var amountInput by remember(markItem) {
            mutableStateOf(if (remainingDue > 0) "%.2f".format(remainingDue) else "%.2f".format(markItem.targetAmount))
        }

        AlertDialog(
            onDismissRequest = { itemToMarkPaid = null },
            icon = { Icon(Lucide.Check, contentDescription = null, tint = Color(0xFF059669), modifier = Modifier.size(28.dp)) },
            title = { Text("Log Bill Payment", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Enter the actual amount paid for '${markItem.name}':", style = MaterialTheme.typography.bodyMedium)

                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text("Amount Paid ($)") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        singleLine = true
                    )

                    if (spentSoFar > 0) {
                        Text(
                            text = "Previously paid: $${"%,.2f".format(spentSoFar)} of $${"%,.2f".format(markItem.targetAmount)} planned",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                val parsedAmount = amountInput.toDoubleOrNull() ?: 0.0
                Button(
                    onClick = {
                        if (parsedAmount > 0) {
                            onMarkPaid(markItem, parsedAmount)
                            itemToMarkPaid = null
                        }
                    },
                    enabled = parsedAmount > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
                ) {
                    Text("Log Payment")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToMarkPaid = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
}

private fun getCombinedStatusColor(items: List<EnvelopeItem>, spentMap: Map<String, Double>, today: LocalDate, currentDate: LocalDate): Color {
    val statuses = items.map { getItemStatusColor(it, spentMap[it.id] ?: 0.0, today, currentDate) }
    return when {
        statuses.contains(Color(0xFFDC2626)) -> Color(0xFFDC2626)
        statuses.contains(Color(0xFFEF6C00)) -> Color(0xFFEF6C00)
        else -> Color(0xFF059669)
    }
}

private fun getItemStatusColor(item: EnvelopeItem, spent: Double, today: LocalDate, currentDate: LocalDate): Color {
    val dueDay = item.dueDay ?: return Color.Gray
    val isFunded = spent > 0.001
    if (isFunded) return Color(0xFF059669)
    val isCurrentMonth = today.year == currentDate.year && today.month == currentDate.month
    if (!isCurrentMonth) {
        return if (currentDate.isBefore(today.withDayOfMonth(1))) Color(0xFFDC2626) else Color.Gray
    }
    val daysUntil = dueDay - today.dayOfMonth
    return when {
        daysUntil < 0 -> Color(0xFFDC2626)
        daysUntil == 0 -> Color(0xFFDC2626)
        daysUntil in 1..5 -> Color(0xFFEF6C00)
        else -> Color.Gray
    }
}

private fun getOrdinalSuffix(day: Int): String {
    return if (day in 11..13) "th"
    else when (day % 10) {
        1 -> "st"
        2 -> "nd"
        3 -> "rd"
        else -> "th"
    }
}



data class PayPeriodDetails(
    val streamName: String,
    val scheduleType: String,
    val paycheckAmount: Double,
    val currentPeriodStart: LocalDate?,
    val currentPeriodEnd: LocalDate?,
    val nextPayday: LocalDate,
    val nextPeriodEnd: LocalDate,
    val daysUntilNextPayday: Long
)

private fun calculatePayPeriodDetails(
    stream: com.henry.budgetmvp.data.IncomeStream,
    referenceDate: LocalDate
): PayPeriodDetails? {
    val type = stream.payScheduleType
    val anchorStr = stream.anchorDate
    val fixedDaysStr = stream.payDays

    return when (type) {
        "WEEKLY", "BI_WEEKLY" -> {
            val interval = if (type == "WEEKLY") 7L else 14L
            val anchor = try {
                if (anchorStr.isNotBlank()) LocalDate.parse(anchorStr) else referenceDate
            } catch (e: Exception) {
                referenceDate
            }

            var p = anchor
            if (p.isBefore(referenceDate)) {
                val daysBetween = ChronoUnit.DAYS.between(p, referenceDate)
                val cycles = daysBetween / interval
                p = p.plusDays(cycles * interval)
            } else {
                while (p.minusDays(interval) >= referenceDate) {
                    p = p.minusDays(interval)
                }
            }

            val currentStart: LocalDate?
            val currentEnd: LocalDate?
            val nextPayday: LocalDate
            val nextEnd: LocalDate

            if (p <= referenceDate) {
                if (p == referenceDate) {
                    currentStart = p
                    currentEnd = p.plusDays(interval - 1)
                    nextPayday = p
                    nextEnd = p.plusDays(interval - 1)
                } else {
                    currentStart = p
                    currentEnd = p.plusDays(interval - 1)
                    nextPayday = p.plusDays(interval)
                    nextEnd = nextPayday.plusDays(interval - 1)
                }
            } else {
                currentStart = p.minusDays(interval)
                currentEnd = p.minusDays(1)
                nextPayday = p
                nextEnd = p.plusDays(interval - 1)
            }

            val daysUntil = if (nextPayday >= referenceDate) {
                ChronoUnit.DAYS.between(referenceDate, nextPayday)
            } else 0L

            val yearMonth = YearMonth.from(nextPayday)
            val payDaysInMonth = calculatePayDaysForMonth(type, anchorStr, fixedDaysStr, yearMonth).size
            val paycheckAmount = stream.monthlyAmount

            PayPeriodDetails(
                streamName = stream.sourceName,
                scheduleType = type,
                paycheckAmount = paycheckAmount,
                currentPeriodStart = currentStart,
                currentPeriodEnd = currentEnd,
                nextPayday = nextPayday,
                nextPeriodEnd = nextEnd,
                daysUntilNextPayday = daysUntil
            )
        }
        else -> {
            val fixedDays = fixedDaysStr.split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .sorted()
                .ifEmpty { listOf(1) }

            val paydays = mutableListOf<LocalDate>()
            var ym = YearMonth.from(referenceDate).minusMonths(1)
            for (i in 0..4) {
                fixedDays.forEach { d ->
                    val dayClamped = d.coerceAtMost(ym.lengthOfMonth())
                    paydays.add(ym.atDay(dayClamped))
                }
                ym = ym.plusMonths(1)
            }
            paydays.sort()

            val lastPayday = paydays.lastOrNull { it <= referenceDate }
            val nextPayday = paydays.firstOrNull { if (lastPayday == referenceDate) it >= referenceDate else it > referenceDate }
                ?: referenceDate
            val followingPayday = paydays.firstOrNull { it > nextPayday }
                ?: nextPayday.plusMonths(1)

            val currentStart: LocalDate?
            val currentEnd: LocalDate?
            val nextEnd: LocalDate

            if (lastPayday != null) {
                currentStart = lastPayday
                currentEnd = nextPayday.minusDays(1)
            } else {
                currentStart = null
                currentEnd = null
            }

            nextEnd = followingPayday.minusDays(1)

            val daysUntil = if (nextPayday >= referenceDate) {
                ChronoUnit.DAYS.between(referenceDate, nextPayday)
            } else 0L

            val yearMonth = YearMonth.from(nextPayday)
            val payDaysInMonth = calculatePayDaysForMonth(type, anchorStr, fixedDaysStr, yearMonth).size
            val paycheckAmount = stream.monthlyAmount

            PayPeriodDetails(
                streamName = stream.sourceName,
                scheduleType = type,
                paycheckAmount = paycheckAmount,
                currentPeriodStart = currentStart,
                currentPeriodEnd = currentEnd,
                nextPayday = nextPayday,
                nextPeriodEnd = nextEnd,
                daysUntilNextPayday = daysUntil
            )
        }
    }
}

@Composable
private fun PaycheckBillRow(
    item: EnvelopeItem,
    spent: Double,
    runningBalance: Double,
    checkingBuffer: Double,
    onEditItem: () -> Unit,
    onMarkPaid: () -> Unit
) {
    val isFunded = spent > 0.001
    val dipsBelowBuffer = checkingBuffer > 0.0 && runningBalance < checkingBuffer - 0.001
    val isNegative = runningBalance < -0.001
    val balanceColor = when {
        isNegative -> Color(0xFFDC2626)
        dipsBelowBuffer -> Color(0xFFEF6C00)
        else -> Color(0xFF059669)
    }

    Card(
        modifier = Modifier.fillMaxWidth().clickable { onEditItem() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (isNegative) Color(0xFFDC2626).copy(alpha = 0.4f)
            else if (dipsBelowBuffer) Color(0xFFEF6C00).copy(alpha = 0.4f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)) {
                    Text(
                        "Day ${item.dueDay}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(item.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = if (isFunded) "✓ Paid ($${"%,.2f".format(spent)})" else "$${"%,.2f".format(spent)} of $${"%,.2f".format(item.targetAmount)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isFunded) Color(0xFF059669) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Bal after bill: $${"%,.2f".format(runningBalance)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = balanceColor
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$${"%,.2f".format(item.targetAmount)}", fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onMarkPaid,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (isFunded) Color(0xFF059669).copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Icon(
                        Lucide.Check,
                        null,
                        tint = if (isFunded) Color(0xFF059669) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditBufferSheet(
    initialBuffer: Double,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var bufferText by remember { mutableStateOf(if (initialBuffer > 0) "%.2f".format(initialBuffer) else "") }
    val presets = listOf(0.0, 100.0, 250.0, 500.0, 1000.0)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = { WindowInsets(0) }
    ) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f))
                        .align(Alignment.CenterHorizontally)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lucide.ShieldCheck, contentDescription = null, tint = Color(0xFF059669), modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Checking Buffer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Lucide.X, contentDescription = "Close")
                    }
                }

                Text(
                    text = "Set the minimum cash cushion you want to keep in checking. Paycheck Planner will warn you if upcoming bills dip below this buffer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = bufferText,
                    onValueChange = { input ->
                        if (input.count { it == '.' } <= 1 && input.all { it.isDigit() || it == '.' }) {
                            bufferText = input
                        }
                    },
                    label = { Text("Buffer Amount ($)") },
                    placeholder = { Text("0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(presets.size) { idx ->
                        val preset = presets[idx]
                        FilterChip(
                            selected = (bufferText.toDoubleOrNull() ?: 0.0) == preset,
                            onClick = { bufferText = if (preset == 0.0) "" else "%.0f".format(preset) },
                            label = { Text("$${"%,.0f".format(preset)}") }
                        )
                    }
                }

                Button(
                    onClick = { onSave(bufferText.toDoubleOrNull() ?: 0.0) },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
                ) {
                    Text("Save Buffer", fontWeight = FontWeight.Bold, color = Color.White)
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

