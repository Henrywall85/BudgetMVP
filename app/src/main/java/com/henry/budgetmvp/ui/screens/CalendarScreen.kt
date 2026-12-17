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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.PayeeRule
import com.henry.budgetmvp.data.TransactionSource
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.ui.components.RecurringBillScannerSheet
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.util.BankBalanceSummary
import com.henry.budgetmvp.util.BillOccurrence
import com.henry.budgetmvp.util.BillScheduleUtils
import com.henry.budgetmvp.util.DetectedRecurringBill
import com.henry.budgetmvp.util.calculatePayDaysForMonth
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

sealed class CalendarEventEntry(open val dayOfMonth: Int) {
    data class BillEntry(val occurrence: BillOccurrence) : CalendarEventEntry(occurrence.dayOfMonth)
    data class PaydayEntry(
        val id: String,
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
    allTransactions: List<BudgetTransaction> = filteredTransactions,
    payeeRules: List<PayeeRule> = emptyList(),
    streams: List<com.henry.budgetmvp.data.IncomeStream> = emptyList(),
    currentDate: LocalDate,
    checkingBuffer: Double = 0.0,
    bankBalanceSummary: BankBalanceSummary? = null,
    onOpenReconcile: () -> Unit = {},
    onApplyRecurringBills: (List<DetectedRecurringBill>) -> Unit = {},
    onUpdateCheckingBuffer: (Double) -> Unit = {},
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onJumpToCurrentMonth: () -> Unit = {},
    onEditItem: (EnvelopeItem) -> Unit,
    onMarkPaid: (EnvelopeItem, Double, LocalDate) -> Unit,
) {
    var calendarViewMode by remember { mutableIntStateOf(0) } // 0: Calendar Grid, 1: Paycheck Planner
    var itemToMarkPaid by remember { mutableStateOf<EnvelopeItem?>(null) }
    var showEditBufferSheet by remember { mutableStateOf(false) }
    var showRecurringScannerSheet by remember { mutableStateOf(false) }

    val currentYearMonthGlobal = remember(currentDate) { YearMonth.from(currentDate) }

    val allItemsWithDueDates = remember(categoriesWithItems) {
        categoriesWithItems.flatMap { it.items }.filter { BillScheduleUtils.hasSchedule(it) }
    }

    val monthBillOccurrences = remember(allItemsWithDueDates, currentYearMonthGlobal) {
        allItemsWithDueDates
            .flatMap { item -> BillScheduleUtils.getOccurrencesForMonth(item, currentYearMonthGlobal) }
            .sortedWith(compareBy<BillOccurrence> { it.dayOfMonth }.thenBy { it.item.name })
    }

    // Per-occurrence paid tracking so paying Dec 11 mortgage doesn't mark Dec 25 paid (and vice versa)
    val paidByOccurrenceKey = remember(monthBillOccurrences, filteredTransactions) {
        BillScheduleUtils.paidAmountForOccurrences(monthBillOccurrences, filteredTransactions)
    }

    // Total monthly spent per item (still used for the "Log Bill Payment" fallback dialog)
    val spentByItemId = remember(filteredTransactions, allItemsWithDueDates) {
        val map = mutableMapOf<String, Double>()
        allItemsWithDueDates.forEach { item ->
            val totalSpent = filteredTransactions.asSequence()
                .filter { tx ->
                    tx.type == TransactionType.EXPENSE &&
                        !TransactionSource.isBalanceOnly(tx) && (
                        tx.itemId == item.id ||
                        (tx.itemId.isNullOrBlank() && tx.merchant.isNotBlank() && tx.merchant.trim().equals(item.name.trim(), ignoreCase = true))
                    )
                }
                .sumOf { it.amount }
            map[item.id] = totalSpent
        }
        map
    }

    val today = LocalDate.now()
    val isPastMonth = remember(currentYearMonthGlobal) { currentYearMonthGlobal.isBefore(YearMonth.now()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. MIDNIGHT NAVY MONTH BANNER (Matches Budget & Home Pages)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(NavyHeader)
                .statusBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPreviousMonth, modifier = Modifier.size(36.dp)) {
                    Icon(Lucide.ChevronLeft, contentDescription = "Previous Month", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy")).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onJumpToCurrentMonth() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                IconButton(onClick = onNextMonth, modifier = Modifier.size(36.dp)) {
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

            if (isPastMonth) {
                val closedMonthLabel = currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                val currentRealMonthShort = today.format(DateTimeFormatter.ofPattern("MMM"))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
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
                                modifier = Modifier.size(15.dp)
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
                            onClick = onJumpToCurrentMonth,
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

            // --- MODE SWITCHER + READ-ONLY BILL SCANNER PILL ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val modes = listOf("Calendar Grid", "Paycheck Planner")
                    modes.forEachIndexed { index, label ->
                        val selected = calendarViewMode == index
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) NavyCardSurface else Color.Transparent)
                                .clickable { calendarViewMode = index }
                                .padding(vertical = 8.dp),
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

                Surface(
                    onClick = { showRecurringScannerSheet = true },
                    shape = RoundedCornerShape(12.dp),
                    color = NavyCardSurface,
                    border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Lucide.FileSearch,
                            contentDescription = "Scan Statements for Recurring Bills",
                            tint = MintAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Scan Bills",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }

        if (calendarViewMode == 0) {
            // --- CALENDAR GRID VIEW ---
            val yearMonth = remember(currentDate) { YearMonth.from(currentDate) }
            val daysInMonth = yearMonth.lengthOfMonth()
            val firstDayOfWeek = yearMonth.atDay(1).dayOfWeek.value % 7
            var selectedDay by remember(currentDate) { mutableStateOf<Int?>(null) }
            val occurrencesByDay = remember(monthBillOccurrences) {
                monthBillOccurrences.groupBy { it.dayOfMonth }
            }
            val isCurrentMonth = today.year == currentDate.year && today.month == currentDate.month

            val totalBillsAmount = monthBillOccurrences.sumOf { it.expectedAmount }
            val totalPaidAmount = monthBillOccurrences.sumOf { occ ->
                val paid = paidByOccurrenceKey[occ.occurrenceKey] ?: 0.0
                paid.coerceAtMost(occ.expectedAmount)
            }

            // Calculate monthly paydays & actual/planned income entries
            val monthlyPaydayEntries = remember(streams, filteredTransactions, currentDate) {
                val list = mutableListOf<CalendarEventEntry.PaydayEntry>()
                val incomeTransactions = filteredTransactions.filter {
                    it.type == TransactionType.INCOME && !TransactionSource.isBalanceOnly(it)
                }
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
                                id = "stream_${stream.id}_$dayNum",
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
                                id = "tx_${tx.id}",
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

            // 2. Summary Card (Midnight Navy Radial Glow)
            val remainingToFund = (totalBillsAmount - totalPaidAmount).coerceAtLeast(0.0)
            val fundingRatio = if (totalBillsAmount > 0) (totalPaidAmount / totalBillsAmount).coerceIn(0.0, 1.0).toFloat() else 0f

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(NavyCardGlow, NavyCardSurface),
                            center = Offset(420f, 110f),
                            radius = 560f
                        )
                    )
                    .border(1.dp, NavyCardBorder, RoundedCornerShape(18.dp))
                    .padding(16.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "MONTHLY BILLS",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = NavyTextMuted,
                                letterSpacing = 0.6.sp
                            )
                            Text(
                                text = "$${"%,.2f".format(totalBillsAmount)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                        }
                        Surface(
                            color = MintAccent.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = "${(fundingRatio * 100).toInt()}% Funded",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MintAccent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "REMAINING",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = NavyTextMuted,
                                letterSpacing = 0.6.sp
                            )
                            Text(
                                text = "$${"%,.2f".format(remainingToFund)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = if (remainingToFund > 0) Color(0xFFFBBF24) else MintAccent
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    LinearProgressIndicator(
                        progress = { fundingRatio },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        color = MintAccent,
                        trackColor = NavyTrack,
                        strokeCap = StrokeCap.Round,
                        drawStopIndicator = {},
                        gapSize = 0.dp
                    )
                }
            }

            // 3. Calendar Grid (Midnight Navy Collapsible Week / Month)
            var isCalendarExpanded by remember { mutableStateOf(false) }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = NavyCardSurface,
                border = BorderStroke(1.dp, NavyCardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .padding(10.dp)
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
                                color = NavyTextMuted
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
                                val isSelectedDay = selectedDay == day && day in 1..daysInMonth
                                val isTodayCell = isCurrentMonth && day == today.dayOfMonth
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .padding(2.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            when {
                                                isSelectedDay -> MintAccent
                                                isTodayCell -> MintAccent.copy(alpha = 0.16f)
                                                else -> Color.Transparent
                                            }
                                        )
                                        .then(
                                            if (isTodayCell && !isSelectedDay) {
                                                Modifier.border(1.5.dp, MintAccent, RoundedCornerShape(10.dp))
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
                                                fontWeight = if (isSelectedDay || isTodayCell) FontWeight.ExtraBold else FontWeight.Medium,
                                                color = when {
                                                    isSelectedDay -> MintOnAccent
                                                    isTodayCell -> MintAccent
                                                    else -> Color.White
                                                }
                                            )
                                            val occsOnDay = occurrencesByDay[day] ?: emptyList()
                                            val paydaysOnDay = paydaysByDay[day] ?: emptyList()

                                            if (paydaysOnDay.isNotEmpty() || occsOnDay.isNotEmpty()) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (paydaysOnDay.isNotEmpty()) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(4.dp)
                                                                .clip(CircleShape)
                                                                .background(if (isSelectedDay) MintOnAccent else MintAccent)
                                                        )
                                                    }
                                                    if (occsOnDay.isNotEmpty()) {
                                                        val statusColor = getCombinedOccurrenceStatusColor(occsOnDay, paidByOccurrenceKey, today, currentDate)
                                                        Box(
                                                            modifier = Modifier
                                                                .size(4.dp)
                                                                .clip(CircleShape)
                                                                .background(if (isSelectedDay) MintOnAccent else statusColor)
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

            val filteredTimelineEntries = remember(monthBillOccurrences, monthlyPaydayEntries, selectedDay) {
                val allEntries = mutableListOf<CalendarEventEntry>()
                monthBillOccurrences.forEach { allEntries.add(CalendarEventEntry.BillEntry(it)) }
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
                                is CalendarEventEntry.BillEntry -> "bill_${entry.occurrence.occurrenceKey}"
                                is CalendarEventEntry.PaydayEntry -> "payday_${entry.id}"
                            }
                        }
                    ) { entry ->
                        when (entry) {
                            is CalendarEventEntry.BillEntry -> {
                                val occ = entry.occurrence
                                val item = occ.item
                                val paid = paidByOccurrenceKey[occ.occurrenceKey] ?: 0.0
                                val isFunded = BillScheduleUtils.isOccurrencePaid(occ, paid)
                                val isPartial = !isFunded && paid > 0.01
                                val remainingDue = BillScheduleUtils.remainingAmountForOccurrence(occ, paid)
                                val urgencyColor = getOccurrenceStatusColor(occ, paid, today, currentDate)
                                Surface(
                                    onClick = { onEditItem(item) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = NavyCardSurface,
                                    border = BorderStroke(1.dp, NavyCardBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp).fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(urgencyColor))
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column {
                                                Text(
                                                    text = if (occ.totalOccurrencesInMonth > 1) {
                                                        "${item.name} (${occ.occurrenceIndex}/${occ.totalOccurrencesInMonth})"
                                                    } else item.name,
                                                    fontWeight = FontWeight.Bold,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = Color.White
                                                )
                                                Spacer(modifier = Modifier.height(3.dp))
                                                Surface(
                                                    color = when {
                                                        isFunded -> MintAccent.copy(alpha = 0.16f)
                                                        isPartial -> Color(0xFFF59E0B).copy(alpha = 0.18f)
                                                        else -> Color(0xFFF59E0B).copy(alpha = 0.16f)
                                                    },
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = when {
                                                            isFunded -> "PAID"
                                                            isPartial -> "PARTIAL ($${"%,.2f".format(paid)})"
                                                            urgencyColor == CoralSoft -> "PENDING"
                                                            else -> "DUE DAY ${occ.dayOfMonth}${getOrdinalSuffix(occ.dayOfMonth)}"
                                                        },
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = when {
                                                            isFunded -> MintAccent
                                                            else -> Color(0xFFFBBF24)
                                                        },
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "$${"%,.2f".format(occ.expectedAmount)}",
                                                fontWeight = FontWeight.Black,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = Color.White
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            IconButton(
                                                onClick = {
                                                    val suggestedAmt = if (remainingDue > 0.01) remainingDue else occ.expectedAmount
                                                    onMarkPaid(item, suggestedAmt, occ.date)
                                                },
                                                colors = IconButtonDefaults.filledIconButtonColors(
                                                    containerColor = if (isFunded) MintAccent.copy(alpha = 0.2f) else NavyTrack
                                                )
                                            ) {
                                                Icon(
                                                    Lucide.Check,
                                                    contentDescription = "Mark Paid",
                                                    tint = if (isFunded) MintAccent else NavyTextMuted,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            is CalendarEventEntry.PaydayEntry -> {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = NavyCardSurface,
                                    border = BorderStroke(1.dp, if (entry.isReceived) MintAccent.copy(alpha = 0.5f) else NavyCardBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.height(IntrinsicSize.Min).fillMaxWidth()
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(4.dp)
                                                .fillMaxHeight()
                                                .background(MintAccent)
                                        )
                                        Row(
                                            modifier = Modifier.padding(14.dp).fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(36.dp)
                                                        .clip(CircleShape)
                                                        .background(MintAccent.copy(alpha = 0.16f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        Lucide.HandCoins,
                                                        contentDescription = "Payday",
                                                        tint = MintAccent,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Column {
                                                    Text(
                                                        text = "${if (entry.isReceived) "Income" else "Payday"}: ${entry.sourceName.ifBlank { "Income Stream" }}",
                                                        fontWeight = FontWeight.Bold,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        color = Color.White
                                                    )
                                                    val periodStr = if (entry.periodStart == entry.periodEnd) "Received" else "Pay Period: ${entry.periodStart.format(DateTimeFormatter.ofPattern("MMM d"))} – ${entry.periodEnd.format(DateTimeFormatter.ofPattern("MMM d"))}"
                                                    Text(
                                                        text = periodStr,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (entry.isReceived) MintAccent else NavyTextMuted
                                                    )
                                                }
                                            }

                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    text = "+$${"%,.2f".format(entry.paycheckAmount)}",
                                                    fontWeight = FontWeight.Black,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = MintAccent
                                                )
                                                Surface(
                                                    color = if (entry.isReceived) MintAccent.copy(alpha = 0.16f) else NavyTrack,
                                                    shape = RoundedCornerShape(4.dp)
                                                ) {
                                                    Text(
                                                        text = if (entry.isReceived) "✓ Received" else "Planned",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (entry.isReceived) MintAccent else NavyTextMuted,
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
                val periodEndDay: Int,
                val streamIds: Set<String> = emptySet(),
                val isPrePaycheck: Boolean = false
            )

            data class RawPaydayEvent(
                val streamId: String,
                val sourceName: String,
                val day: Int,
                val amount: Double
            )

            val paycheckBuckets = remember(streams, currentDate, monthBillOccurrences) {
                val events = mutableListOf<RawPaydayEvent>()
                streams.forEach { stream ->
                    // Irregular / contractor streams have no fixed paydays, so skip fabricating a fake Day 1 paycheck
                    if (stream.payScheduleType == "IRREGULAR") return@forEach
                    val days = calculatePayDaysForMonth(stream.payScheduleType, stream.anchorDate, stream.payDays, currentYearMonth)
                    if (days.isEmpty()) {
                        events.add(RawPaydayEvent(stream.id, stream.sourceName, 1, stream.monthlyAmount))
                    } else {
                        val perDay = stream.monthlyAmount
                        days.forEach { d -> events.add(RawPaydayEvent(stream.id, stream.sourceName, d, perDay)) }
                    }
                }
                // Group same-day paychecks into a single combined bucket so dual paydays never double-assign bills
                val groupedByDay = events
                    .groupBy { it.day }
                    .toSortedMap()
                    .entries
                    .toList()
                val totalDays = currentYearMonth.lengthOfMonth()
                val result = mutableListOf<PaycheckBucket>()

                val firstPayday = groupedByDay.firstOrNull()?.key
                if (firstPayday != null && firstPayday > 1) {
                    val hasEarlyBills = monthBillOccurrences.any { it.dayOfMonth in 1 until firstPayday }
                    if (hasEarlyBills) {
                        result.add(
                            PaycheckBucket(
                                index = 0,
                                sourceName = "Early Month (Before Day $firstPayday)",
                                payday = 1,
                                incomeAmount = 0.0,
                                periodStartDay = 1,
                                periodEndDay = firstPayday - 1,
                                streamIds = emptySet(),
                                isPrePaycheck = true
                            )
                        )
                    }
                }

                groupedByDay.forEachIndexed { idx, (day, dayEvents) ->
                    val start = day
                    val end = if (idx == groupedByDay.lastIndex) totalDays else groupedByDay[idx + 1].key - 1
                    val combinedName = dayEvents.map { it.sourceName }.distinct().joinToString(" + ")
                    result.add(
                        PaycheckBucket(
                            index = idx + 1,
                            sourceName = combinedName,
                            payday = day,
                            incomeAmount = dayEvents.sumOf { it.amount },
                            periodStartDay = start,
                            periodEndDay = end.coerceAtLeast(start),
                            streamIds = dayEvents.map { it.streamId }.toSet(),
                            isPrePaycheck = false
                        )
                    )
                }
                result
            }

            var selectedBucketIndex by remember(currentDate) { mutableIntStateOf(0) }
            val clampedBucketIndex = selectedBucketIndex.coerceIn(0, (paycheckBuckets.size - 1).coerceAtLeast(0))
            val activeBucket = paycheckBuckets.getOrNull(clampedBucketIndex) ?: paycheckBuckets.firstOrNull()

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
                val hasSyncedBank = bankBalanceSummary != null &&
                    (bankBalanceSummary.hasEverReconciled || bankBalanceSummary.hasStartingBalance)
                val syncedWorkingBalance = bankBalanceSummary?.workingBalance ?: 0.0

                fun isBucketPaycheckReceived(bucket: PaycheckBucket): Boolean {
                    if (bucket.isPrePaycheck || bucket.incomeAmount <= 0.0) return true
                    return filteredTransactions.any { tx ->
                        tx.type == TransactionType.INCOME &&
                            !TransactionSource.isBalanceOnly(tx) &&
                            (tx.incomeStreamId in bucket.streamIds ||
                                (tx.incomeStreamId.isNullOrBlank() && tx.amount >= bucket.incomeAmount * 0.5)) &&
                            try {
                                val txDay = LocalDate.parse(tx.date.take(10)).dayOfMonth
                                kotlin.math.abs(txDay - bucket.payday) <= 3
                            } catch (_: Exception) {
                                false
                            }
                    }
                }

                fun remainingCostForOccurrence(occ: BillOccurrence): Double {
                    val paid = paidByOccurrenceKey[occ.occurrenceKey] ?: 0.0
                    return BillScheduleUtils.remainingAmountForOccurrence(occ, paid)
                }

                // Chain projected starting cash sequentially across buckets so Paycheck #2+ carries forward
                // earlier buckets' unpaid bills and upcoming paychecks instead of resetting to raw balance.
                val bucketStartingCashMap = remember(paycheckBuckets, monthBillOccurrences, paidByOccurrenceKey, hasSyncedBank, syncedWorkingBalance, checkingBuffer, filteredTransactions) {
                    val starts = mutableMapOf<Int, Double>()
                    var carry = if (hasSyncedBank) syncedWorkingBalance else checkingBuffer
                    paycheckBuckets.forEachIndexed { idx, bucket ->
                        val inflow = if (bucket.isPrePaycheck) {
                            0.0
                        } else if (hasSyncedBank && isBucketPaycheckReceived(bucket)) {
                            0.0
                        } else {
                            bucket.incomeAmount
                        }
                        val bucketStart = carry + inflow
                        starts[idx] = bucketStart
                        val bucketBills = monthBillOccurrences.filter { it.dayOfMonth in bucket.periodStartDay..bucket.periodEndDay }
                        val bucketDeduct = if (hasSyncedBank) {
                            bucketBills.sumOf { remainingCostForOccurrence(it) }
                        } else {
                            bucketBills.sumOf { it.expectedAmount }
                        }
                        carry = bucketStart - bucketDeduct
                    }
                    starts
                }

                val assignedBills = remember(monthBillOccurrences, activeBucket) {
                    monthBillOccurrences.filter { occ ->
                        occ.dayOfMonth in activeBucket.periodStartDay..activeBucket.periodEndDay
                    }.sortedBy { it.dayOfMonth }
                }

                val totalAssignedBills = assignedBills.sumOf { it.expectedAmount }
                val totalRemainingUnpaidBills = assignedBills.sumOf { occ ->
                    remainingCostForOccurrence(occ)
                }

                val startingCash = bucketStartingCashMap[clampedBucketIndex]
                    ?: if (hasSyncedBank) syncedWorkingBalance else checkingBuffer

                val periodBillsToDeduct = if (hasSyncedBank) totalRemainingUnpaidBills else totalAssignedBills
                val periodNetCashFlow = activeBucket.incomeAmount - totalAssignedBills
                val projectedEndingBalance = startingCash - periodBillsToDeduct
                val dipsIntoBuffer = checkingBuffer > 0.0 && projectedEndingBalance < checkingBuffer - 0.001
                val overdraftRisk = projectedEndingBalance < -0.001
                val isAtRisk = overdraftRisk || dipsIntoBuffer

                // Compute running balance after each occurrence in chronological order
                val runningBalances = remember(assignedBills, startingCash, hasSyncedBank, paidByOccurrenceKey) {
                    var running = startingCash
                    assignedBills.map { occ ->
                        val billCost = if (hasSyncedBank) {
                            remainingCostForOccurrence(occ)
                        } else {
                            occ.expectedAmount
                        }
                        running -= billCost
                        occ.occurrenceKey to running
                    }.toMap()
                }

                val isViewingCurrentMonth = today.year == currentDate.year && today.month == currentDate.month
                val showTodayDivider = isViewingCurrentMonth && today.dayOfMonth in activeBucket.periodStartDay..activeBucket.periodEndDay
                val billsBeforeToday = remember(assignedBills, showTodayDivider, today) {
                    if (!showTodayDivider) emptyList() else assignedBills.filter { it.dayOfMonth < today.dayOfMonth }
                }
                val billsTodayAndAfter = remember(assignedBills, showTodayDivider, today) {
                    if (!showTodayDivider) assignedBills else assignedBills.filter { it.dayOfMonth >= today.dayOfMonth }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp)
                ) {
                    // Synced Bank Balance + Checking Buffer Side-by-Side Pills
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Real Synced Bank Balance Card (Tap to Reconcile)
                            Surface(
                                onClick = onOpenReconcile,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                                color = NavyCardSurface,
                                border = BorderStroke(1.dp, if (hasSyncedBank) MintAccent.copy(alpha = 0.5f) else NavyCardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (hasSyncedBank) "SYNCED BANK" else "REAL BANK",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = NavyTextMuted
                                        )
                                        Icon(
                                            imageVector = Lucide.Scale,
                                            contentDescription = "Reconcile",
                                            tint = MintAccent,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    Text(
                                        text = if (hasSyncedBank) {
                                            if (syncedWorkingBalance < 0) "-$${"%,.2f".format(-syncedWorkingBalance)}"
                                            else "$${"%,.2f".format(syncedWorkingBalance)}"
                                        } else {
                                            "Tap to Sync"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Black,
                                        color = if (hasSyncedBank) MintAccent else Color.White
                                    )
                                    Text(
                                        text = if (hasSyncedBank) "Anchored to checking" else "Anchor cash flow",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyTextMuted
                                    )
                                }
                            }

                            // Checking Buffer Cushion Pill (Midnight Navy — matches SYNCED BANK card)
                            Surface(
                                onClick = { showEditBufferSheet = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                                color = NavyCardSurface,
                                border = BorderStroke(1.dp, NavyCardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "BUFFER CUSHION",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = NavyTextMuted
                                        )
                                        Icon(
                                            imageVector = Lucide.Pencil,
                                            contentDescription = "Edit Buffer",
                                            tint = MintAccent,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    Text(
                                        text = "$${"%,.2f".format(checkingBuffer)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Black,
                                        color = MintAccent
                                    )
                                    Text(
                                        text = "Minimum safety floor",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyTextMuted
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
                                            text = if (overdraftRisk) "OVERDRAFT RISK IN THIS PAY PERIOD" else "DIPS BELOW CHECKING BUFFER",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Black,
                                            color = bannerColor
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = if (overdraftRisk) {
                                                "Projected checking drops to -$${"%,.2f".format(-projectedEndingBalance)} after remaining bills. Consider moving a bill or lowering planned amounts."
                                            } else {
                                                "Projected checking drops to $${"%,.2f".format(projectedEndingBalance)}, below your $${"%,.2f".format(checkingBuffer)} safety cushion."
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
                                val isSelected = idx == clampedBucketIndex
                                val chipLabel = if (bucket.isPrePaycheck) {
                                    "Days 1–${bucket.periodEndDay} (Early Bills)"
                                } else {
                                    "Paycheck ${bucket.index} • Day ${bucket.payday} ($${"%,.0f".format(bucket.incomeAmount)})"
                                }
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedBucketIndex = idx },
                                    leadingIcon = { Icon(Lucide.HandCoins, null, modifier = Modifier.size(16.dp), tint = if (isSelected) MintAccent else MaterialTheme.colorScheme.onSurfaceVariant) },
                                    label = { Text(chipLabel, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = NavyCardSurface,
                                        selectedLabelColor = Color.White
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = isSelected,
                                        selectedBorderColor = MintAccent.copy(alpha = 0.55f),
                                        selectedBorderWidth = 1.dp
                                    )
                                )
                            }
                        }
                    }
                    item {
                        val cardAccent = when {
                            overdraftRisk -> CoralSoft
                            dipsIntoBuffer -> Color(0xFFFBBF24)
                            else -> MintAccent
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    brush = Brush.radialGradient(
                                        colors = listOf(NavyCardGlow, NavyCardSurface),
                                        center = Offset(420f, 120f),
                                        radius = 580f
                                    )
                                )
                                .border(1.5.dp, cardAccent.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                                .padding(18.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        val bucketHeading = if (activeBucket.isPrePaycheck) {
                                            activeBucket.sourceName
                                        } else {
                                            "${activeBucket.sourceName} (Paycheck ${activeBucket.index})"
                                        }
                                        Text(bucketHeading, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                                        val startLocalDate = currentYearMonth.atDay(activeBucket.periodStartDay.coerceIn(1, currentYearMonth.lengthOfMonth()))
                                        val endLocalDate = currentYearMonth.atDay(activeBucket.periodEndDay.coerceIn(1, currentYearMonth.lengthOfMonth()))
                                        val dateRangeText = "${startLocalDate.format(DateTimeFormatter.ofPattern("MMM d"))} – ${endLocalDate.format(DateTimeFormatter.ofPattern("MMM d"))}"
                                        Text("Funding Period: $dateRangeText", style = MaterialTheme.typography.bodySmall, color = NavyTextMuted)
                                    }
                                    Text("+$${"%,.2f".format(activeBucket.incomeAmount)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = MintAccent)
                                }
                                HorizontalDivider(color = NavyCardBorder)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column {
                                        Text(
                                            text = if (hasSyncedBank) "Remaining Unpaid Bills" else "Assigned Bills",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NavyTextMuted
                                        )
                                        Text("-$${"%,.2f".format(periodBillsToDeduct)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = when {
                                                overdraftRisk -> "Overdraft Deficit"
                                                dipsIntoBuffer -> "Dips Into Buffer"
                                                hasSyncedBank -> "Projected Checking"
                                                else -> "Projected Balance"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = cardAccent
                                        )
                                        Text(
                                            text = if (projectedEndingBalance < 0) "-$${"%,.2f".format(-projectedEndingBalance)}" else "$${"%,.2f".format(projectedEndingBalance)}",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Black,
                                            color = cardAccent
                                        )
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
                            items(billsBeforeToday, key = { "past_${it.occurrenceKey}" }) { occ ->
                                val occPaid = paidByOccurrenceKey[occ.occurrenceKey] ?: 0.0
                                val occRemaining = BillScheduleUtils.remainingAmountForOccurrence(occ, occPaid)
                                PaycheckBillRow(
                                    occurrence = occ,
                                    paid = occPaid,
                                    runningBalance = runningBalances[occ.occurrenceKey] ?: 0.0,
                                    checkingBuffer = checkingBuffer,
                                    onEditItem = { onEditItem(occ.item) },
                                    onMarkPaid = {
                                        val amt = if (occRemaining > 0.01) occRemaining else occ.expectedAmount
                                        onMarkPaid(occ.item, amt, occ.date)
                                    }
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
                                        color = MintAccent.copy(alpha = 0.45f)
                                    )
                                    Surface(
                                        color = NavyCardSurface,
                                        shape = RoundedCornerShape(20.dp),
                                        border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.55f)),
                                        modifier = Modifier.padding(horizontal = 10.dp)
                                    ) {
                                        Text(
                                            text = "TODAY • ${today.format(DateTimeFormatter.ofPattern("MMM d")).uppercase()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MintAccent,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                        )
                                    }
                                    HorizontalDivider(
                                        modifier = Modifier.weight(1f),
                                        thickness = 1.5.dp,
                                        color = MintAccent.copy(alpha = 0.45f)
                                    )
                                }
                            }
                        }

                        items(billsTodayAndAfter, key = { "upcoming_${it.occurrenceKey}" }) { occ ->
                            val occPaid = paidByOccurrenceKey[occ.occurrenceKey] ?: 0.0
                            val occRemaining = BillScheduleUtils.remainingAmountForOccurrence(occ, occPaid)
                            PaycheckBillRow(
                                occurrence = occ,
                                paid = occPaid,
                                runningBalance = runningBalances[occ.occurrenceKey] ?: 0.0,
                                checkingBuffer = checkingBuffer,
                                onEditItem = { onEditItem(occ.item) },
                                onMarkPaid = {
                                    val amt = if (occRemaining > 0.01) occRemaining else occ.expectedAmount
                                    onMarkPaid(occ.item, amt, occ.date)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRecurringScannerSheet) {
        RecurringBillScannerSheet(
            allTransactions = allTransactions,
            categoriesWithItems = categoriesWithItems,
            payeeRules = payeeRules,
            onDismiss = { showRecurringScannerSheet = false },
            onApplySelectedBills = { selectedBills ->
                onApplyRecurringBills(selectedBills)
                showRecurringScannerSheet = false
            }
        )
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
            icon = { Icon(Lucide.Check, contentDescription = null, tint = MintAccent, modifier = Modifier.size(28.dp)) },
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
                            val fallbackDay = (markItem.dueDay ?: currentDate.dayOfMonth).coerceIn(1, currentDate.lengthOfMonth())
                            onMarkPaid(markItem, parsedAmount, currentDate.withDayOfMonth(fallbackDay))
                            itemToMarkPaid = null
                        }
                    },
                    enabled = parsedAmount > 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintAccent,
                        contentColor = MintOnAccent
                    )
                ) {
                    Text("Log Payment", fontWeight = FontWeight.Bold)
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

private fun getCombinedOccurrenceStatusColor(
    occurrences: List<BillOccurrence>,
    paidMap: Map<String, Double>,
    today: LocalDate,
    currentDate: LocalDate
): Color {
    val statuses = occurrences.map { getOccurrenceStatusColor(it, paidMap[it.occurrenceKey] ?: 0.0, today, currentDate) }
    return when {
        statuses.contains(CoralSoft) -> CoralSoft
        statuses.contains(Color(0xFFFBBF24)) -> Color(0xFFFBBF24)
        else -> MintAccent
    }
}

private fun getOccurrenceStatusColor(
    occurrence: BillOccurrence,
    paid: Double,
    today: LocalDate,
    currentDate: LocalDate
): Color {
    if (BillScheduleUtils.isOccurrencePaid(occurrence, paid)) return MintAccent
    if (paid > 0.01) return Color(0xFFFBBF24)
    val isCurrentMonth = today.year == currentDate.year && today.month == currentDate.month
    if (!isCurrentMonth) {
        return if (currentDate.isBefore(today.withDayOfMonth(1))) CoralSoft else NavyTextMuted
    }
    val daysUntil = occurrence.dayOfMonth - today.dayOfMonth
    return when {
        daysUntil < 0 -> CoralSoft
        daysUntil == 0 -> CoralSoft
        daysUntil in 1..5 -> Color(0xFFFBBF24)
        else -> NavyTextMuted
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
    occurrence: BillOccurrence,
    paid: Double,
    runningBalance: Double,
    checkingBuffer: Double,
    onEditItem: () -> Unit,
    onMarkPaid: () -> Unit
) {
    val item = occurrence.item
    val isFunded = BillScheduleUtils.isOccurrencePaid(occurrence, paid)
    val isPartial = !isFunded && paid > 0.01
    val dipsBelowBuffer = checkingBuffer > 0.0 && runningBalance < checkingBuffer - 0.001
    val isNegative = runningBalance < -0.001
    val balanceColor = when {
        isNegative -> CoralSoft
        dipsBelowBuffer -> Color(0xFFFBBF24)
        else -> MintAccent
    }

    Surface(
        onClick = onEditItem,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = NavyCardSurface,
        border = BorderStroke(
            1.dp,
            when {
                isNegative -> CoralSoft.copy(alpha = 0.55f)
                dipsBelowBuffer -> Color(0xFFFBBF24).copy(alpha = 0.5f)
                else -> NavyCardBorder
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Surface(shape = RoundedCornerShape(8.dp), color = MintAccent.copy(alpha = 0.16f)) {
                    Text(
                        "Day ${occurrence.dayOfMonth}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MintAccent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = if (occurrence.totalOccurrencesInMonth > 1) {
                            "${item.name} (${occurrence.occurrenceIndex}/${occurrence.totalOccurrencesInMonth})"
                        } else item.name,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                    Text(
                        text = when {
                            isFunded -> "✓ Paid ($${"%,.2f".format(paid)})"
                            isPartial -> "Partial: $${"%,.2f".format(paid)} of $${"%,.2f".format(occurrence.expectedAmount)}"
                            else -> "$${"%,.2f".format(paid)} of $${"%,.2f".format(occurrence.expectedAmount)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isFunded -> MintAccent
                            isPartial -> Color(0xFFFBBF24)
                            else -> NavyTextMuted
                        }
                    )
                    Text(
                        text = "Bal after bill: ${com.henry.budgetmvp.util.formatSignedCurrency(runningBalance)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = balanceColor
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$${"%,.2f".format(occurrence.expectedAmount)}", fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onMarkPaid,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (isFunded) MintAccent.copy(alpha = 0.2f) else NavyTrack
                    )
                ) {
                    Icon(
                        Lucide.Check,
                        null,
                        tint = if (isFunded) MintAccent else NavyTextMuted,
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
        contentWindowInsets = { WindowInsets(0) },
        properties = budgetModalBottomSheetProperties()
    ) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .navigationBarsPadding()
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
                        Icon(Lucide.ShieldCheck, contentDescription = null, tint = MintAccent, modifier = Modifier.size(22.dp))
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintAccent,
                        contentColor = MintOnAccent
                    )
                ) {
                    Text("Save Buffer", fontWeight = FontWeight.ExtraBold)
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

