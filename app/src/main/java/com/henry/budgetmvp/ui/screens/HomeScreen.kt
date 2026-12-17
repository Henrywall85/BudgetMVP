package com.henry.budgetmvp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.TransactionSource
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.data.IncomeStream
import com.henry.budgetmvp.ui.theme.CoralSoft
import com.henry.budgetmvp.ui.theme.MintAccent
import com.henry.budgetmvp.ui.theme.MintOnAccent
import com.henry.budgetmvp.ui.theme.NavyCardBorder
import com.henry.budgetmvp.ui.theme.NavyCardGlow
import com.henry.budgetmvp.ui.theme.NavyCardSurface
import com.henry.budgetmvp.ui.theme.NavyHeader
import com.henry.budgetmvp.ui.theme.NavyTextMuted
import com.henry.budgetmvp.ui.theme.NavyTrack
import com.henry.budgetmvp.ui.theme.budgetModalBottomSheetProperties
import com.henry.budgetmvp.util.BillOccurrence
import com.henry.budgetmvp.util.BillScheduleUtils
import com.henry.budgetmvp.util.calculatePayDaysForMonth
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

data class DayStatus(
    val label: String,
    val isLogged: Boolean,
    val isToday: Boolean,
    val isFuture: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    userName: String,
    unassignedFunds: Double,
    totalPlanned: Double,
    totalSpent: Double,
    categoriesWithItems: List<CategoryWithItems>,
    filteredTransactions: List<BudgetTransaction>,
    allTransactions: List<BudgetTransaction> = filteredTransactions,
    currentDate: LocalDate = LocalDate.now(),
    incomeStreams: List<IncomeStream> = emptyList(),
    onNavigateToBudget: () -> Unit,
    onNavigateToCalendar: () -> Unit,
    onOpenMenu: () -> Unit,
    onMarkPaid: (com.henry.budgetmvp.data.EnvelopeItem, Double, LocalDate) -> Unit,
    versionName: String = "1.0"
) {
    val today = LocalDate.now()
    var showInsightsSheet by remember { mutableStateOf(false) }
    
    val currentHour = java.time.LocalTime.now(java.time.ZoneId.systemDefault()).hour
    val greetingPeriod = when (currentHour) {
        in 5..11 -> "Good Morning"
        in 12..16 -> "Good Afternoon"
        else -> "Good Evening"
    }
    val displayName = userName.trim().split(" ").firstOrNull().orEmpty().ifBlank { "Friend" }
    val greetingBannerText = "$greetingPeriod, $displayName"
    val userInitials = remember(userName) {
        val parts = userName.trim().split(" ").filter { it.isNotEmpty() }
        when {
            parts.size >= 2 -> "${parts[0].first().uppercase()}${parts[1].first().uppercase()}"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "BQ"
        }
    }
    val startOfWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
    
    // Set of dates where at least one real transaction was recorded (across all months so streaks never break on the 1st)
    val transactionDates = remember(allTransactions) {
        allTransactions.asSequence()
            .filter { !TransactionSource.isBalanceOnly(it) }
            .map { it.date.take(10) }
            .toSet()
    }

    // 7-day week schedule (Sunday to Saturday, matching Calendar Grid)
    val weekDays = remember(startOfWeek, transactionDates, today) {
        (0..6).map { offset ->
            val date = startOfWeek.plusDays(offset.toLong())
            val dateStr = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val isLogged = transactionDates.contains(dateStr)
            val label = when (offset) {
                0 -> "S"
                1 -> "M"
                2 -> "T"
                3 -> "W"
                4 -> "T"
                5 -> "F"
                else -> "S"
            }
            DayStatus(
                label = label,
                isLogged = isLogged,
                isToday = date == today,
                isFuture = date.isAfter(today)
            )
        }
    }

    // Calculate real consecutive streak
    val streakCount = remember(transactionDates, today) {
        var count = 0
        var checkDate = today
        // If today is not logged, the streak count starts checking from yesterday
        if (!transactionDates.contains(today.format(DateTimeFormatter.ISO_LOCAL_DATE))) {
            checkDate = today.minusDays(1)
        }
        
        while (transactionDates.contains(checkDate.format(DateTimeFormatter.ISO_LOCAL_DATE))) {
            count++
            checkDate = checkDate.minusDays(1)
        }
        count
    }
    
    // Calculate upcoming bill occurrences due within the next 14 days (Top 5),
    // checking both current and next month so cross-month bills (e.g. Jan 1 on Dec 25) are never missed.
    val upcomingBillOccurrences = remember(categoriesWithItems, allTransactions, today) {
        val currentYM = YearMonth.from(today)
        val nextYM = currentYM.plusMonths(1)
        val scheduledItems = categoriesWithItems.flatMap { it.items }.filter { BillScheduleUtils.hasSchedule(it) }
        val occs = scheduledItems.flatMap {
            BillScheduleUtils.getOccurrencesForMonth(it, currentYM) +
                BillScheduleUtils.getOccurrencesForMonth(it, nextYM)
        }
        val paidMap = BillScheduleUtils.paidAmountForOccurrences(occs, allTransactions)

        occs.mapNotNull { occ ->
            val daysUntil = java.time.temporal.ChronoUnit.DAYS.between(today, occ.date)
            if (daysUntil !in 0L..14L) return@mapNotNull null
            val paid = paidMap[occ.occurrenceKey] ?: 0.0
            if (BillScheduleUtils.isOccurrencePaid(occ, paid)) return@mapNotNull null
            val remaining = BillScheduleUtils.remainingAmountForOccurrence(occ, paid)
            Triple(occ, remaining, daysUntil.toInt())
        }
            .sortedBy { it.first.date }
            .take(5)
    }

    val nextPayPeriodInfo = remember(incomeStreams, today) {
        val primaryStream = incomeStreams.firstOrNull { it.payScheduleType != "IRREGULAR" }
        if (primaryStream == null) null else {
            val ym = YearMonth.from(today)
            val nextYm = ym.plusMonths(1)
            val thisMonthDays = calculatePayDaysForMonth(primaryStream.payScheduleType, primaryStream.anchorDate, primaryStream.payDays, ym)
            val nextMonthDays = calculatePayDaysForMonth(primaryStream.payScheduleType, primaryStream.anchorDate, primaryStream.payDays, nextYm)
            val upcomingThisMonth = thisMonthDays.firstOrNull { it >= today.dayOfMonth }
            val paydayDate: LocalDate? = when {
                upcomingThisMonth != null -> ym.atDay(upcomingThisMonth)
                nextMonthDays.isNotEmpty() -> nextYm.atDay(nextMonthDays.first())
                else -> null
            }
            if (paydayDate != null) {
                val interval = when (primaryStream.payScheduleType) {
                    "WEEKLY" -> 7L
                    "BI_WEEKLY" -> 14L
                    else -> 30L
                }
                val periodEnd = paydayDate.plusDays(interval - 1)
                val startStr = paydayDate.format(DateTimeFormatter.ofPattern("MMM d"))
                val endStr = periodEnd.format(DateTimeFormatter.ofPattern("MMM d"))
                val daysUntil = java.time.temporal.ChronoUnit.DAYS.between(today, paydayDate).coerceAtLeast(0L)

                Triple(primaryStream.sourceName, "$startStr – $endStr", daysUntil)
            } else if (primaryStream.anchorDate.isNotBlank()) {
                try {
                    var anchor = LocalDate.parse(primaryStream.anchorDate)
                    val interval = if (primaryStream.payScheduleType == "WEEKLY") 7L else 14L
                    while (anchor.isBefore(today)) {
                        anchor = anchor.plusDays(interval)
                    }
                    val periodEnd = anchor.plusDays(interval - 1)
                    val startStr = anchor.format(DateTimeFormatter.ofPattern("MMM d"))
                    val endStr = periodEnd.format(DateTimeFormatter.ofPattern("MMM d"))
                    val daysUntil = java.time.temporal.ChronoUnit.DAYS.between(today, anchor).coerceAtLeast(0L)
                    Triple(primaryStream.sourceName, "$startStr – $endStr", daysUntil)
                } catch (e: Exception) { null }
            } else null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. MIDNIGHT NAVY TOP HEADER BAR (Matches BudgetScreen)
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
                            text = userInitials,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = NavyHeader
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = greetingBannerText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (com.henry.budgetmvp.BuildConfig.DEBUG) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = MintAccent.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = "DEV",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                fontWeight = FontWeight.Black,
                                color = MintAccent,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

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

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 2. HERO MONTHLY SUMMARY CARD (Midnight Navy Radial Glow + Mint Progress)
            val progress = if (totalPlanned > 0) (totalSpent / totalPlanned).toFloat().coerceIn(0f, 1f) else 0f
            val isOverBudget = totalPlanned > 0 && totalSpent > totalPlanned
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(NavyCardGlow, NavyCardSurface),
                            center = Offset(420f, 140f),
                            radius = 620f
                        )
                    )
                    .border(1.dp, NavyCardBorder, RoundedCornerShape(20.dp))
                    .clickable { showInsightsSheet = true }
                    .padding(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy")).uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.Bold,
                                color = NavyTextMuted,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "Monthly Summary",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                        Surface(
                            onClick = { showInsightsSheet = true },
                            shape = RoundedCornerShape(50),
                            color = MintAccent
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Insights",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MintOnAccent
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Icon(
                                    imageVector = Lucide.ChevronRight,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MintOnAccent
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "TOTAL SPENT",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = NavyTextMuted,
                                letterSpacing = 0.6.sp
                            )
                            Text(
                                text = "$${"%,.2f".format(totalSpent)}",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "PLANNED",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = NavyTextMuted,
                                letterSpacing = 0.6.sp
                            )
                            Text(
                                text = "$${"%,.2f".format(totalPlanned)}",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(CircleShape),
                            color = if (isOverBudget) CoralSoft else MintAccent,
                            trackColor = NavyTrack,
                            strokeCap = StrokeCap.Round,
                            drawStopIndicator = {},
                            gapSize = 0.dp
                        )
                        Text(
                            text = "${(progress * 100).toInt()}% of budget used",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isOverBudget) CoralSoft else MintAccent
                        )
                    }
                }
            }

            // 3. QUICK ACTIONS ROW (Ready to Assign | Upcoming Bills)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    onClick = onNavigateToBudget,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(18.dp),
                    color = NavyCardSurface,
                    border = BorderStroke(1.dp, NavyCardBorder)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MintAccent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Lucide.LayoutDashboard,
                                contentDescription = null,
                                tint = MintAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "READY TO ASSIGN",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = NavyTextMuted,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = com.henry.budgetmvp.util.formatSignedCurrency(unassignedFunds),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = if (unassignedFunds < -0.005) CoralSoft else Color.White
                        )
                    }
                }

                Surface(
                    onClick = onNavigateToCalendar,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(18.dp),
                    color = NavyCardSurface,
                    border = BorderStroke(1.dp, NavyCardBorder)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF38BDF8).copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Lucide.CalendarClock,
                                contentDescription = null,
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "UPCOMING BILLS",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = NavyTextMuted,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "${upcomingBillOccurrences.size} due soon",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = Color.White
                        )
                    }
                }
            }

            // 4. NEXT PAY PERIOD CARD
            if (nextPayPeriodInfo != null) {
                val (sourceName, dateRangeText, daysUntil) = nextPayPeriodInfo
                Surface(
                    onClick = onNavigateToCalendar,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = NavyCardSurface,
                    border = BorderStroke(1.dp, NavyCardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .padding(16.dp)
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(MintAccent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Lucide.HandCoins,
                                    contentDescription = "Next Payday",
                                    tint = MintAccent,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "NEXT PAY PERIOD",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MintAccent,
                                    letterSpacing = 0.7.sp
                                )
                                Text(
                                    text = dateRangeText,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    color = Color.White
                                )
                                Text(
                                    text = "$sourceName • ${if (daysUntil == 0L) "Payday Today!" else "Payday in $daysUntil days"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NavyTextMuted
                                )
                            }
                        }
                        Icon(
                            Lucide.ChevronRight,
                            contentDescription = "Calendar",
                            tint = MintAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // 5. "GROW YOUR STREAK" CARD
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = NavyCardSurface,
                border = BorderStroke(1.dp, NavyCardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Lucide.Zap, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Grow your streak",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xFFF59E0B).copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "$streakCount Days 🔥",
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFFFBBF24),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Track your expenses daily to build your financial momentum.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyTextMuted
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        weekDays.forEach { status ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                status.isLogged -> MintAccent.copy(alpha = 0.2f)
                                                status.isToday -> Color(0xFFF59E0B).copy(alpha = 0.14f)
                                                else -> NavyTrack.copy(alpha = 0.55f)
                                            }
                                        )
                                        .then(
                                            if (status.isToday && !status.isLogged)
                                                Modifier.border(1.5.dp, Color(0xFFF59E0B).copy(alpha = 0.7f), CircleShape)
                                            else if (status.isLogged)
                                                Modifier.border(1.dp, MintAccent.copy(alpha = 0.5f), CircleShape)
                                            else Modifier
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Lucide.Zap,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = when {
                                            status.isLogged -> MintAccent
                                            status.isToday -> Color(0xFFFBBF24)
                                            status.isFuture -> NavyTextMuted.copy(alpha = 0.35f)
                                            else -> NavyTextMuted.copy(alpha = 0.55f)
                                        }
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = status.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (status.isToday) FontWeight.Black else FontWeight.Bold,
                                    color = if (status.isToday) MintAccent else NavyTextMuted
                                )
                            }
                        }
                    }
                }
            }

            // 6. UPCOMING BILLS LIST
            if (upcomingBillOccurrences.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = NavyCardSurface,
                    border = BorderStroke(1.dp, NavyCardBorder)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Next Bills Due",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "View All",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MintAccent,
                                modifier = Modifier.clickable { onNavigateToCalendar() }
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        upcomingBillOccurrences.forEachIndexed { idx, (occ, remaining, daysUntilDue) ->
                            val item = occ.item

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onNavigateToCalendar() }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(NavyTrack),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Lucide.CreditCard,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MintAccent
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = if (occ.totalOccurrencesInMonth > 1) {
                                                "${item.name} (${occ.occurrenceIndex}/${occ.totalOccurrencesInMonth})"
                                            } else item.name,
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val countdownText = when (daysUntilDue) {
                                            0 -> "Due Today"
                                            1 -> "Tomorrow"
                                            else -> "In $daysUntilDue days"
                                        }
                                        val badgeColor = when {
                                            daysUntilDue <= 0 -> CoralSoft
                                            daysUntilDue <= 3 -> Color(0xFFFBBF24)
                                            else -> MintAccent
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "Day ${occ.dayOfMonth}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NavyTextMuted
                                            )
                                            Surface(
                                                color = badgeColor.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = countdownText,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    fontWeight = FontWeight.Bold,
                                                    color = badgeColor,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "$${"%,.2f".format(remaining)}",
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "Due",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NavyTextMuted
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    IconButton(
                                        onClick = { onMarkPaid(item, remaining, occ.date) },
                                        modifier = Modifier
                                            .size(40.dp)
                                            .background(MintAccent.copy(alpha = 0.18f), CircleShape)
                                    ) {
                                        Icon(
                                            imageVector = Lucide.Check,
                                            contentDescription = "Mark as Paid",
                                            tint = MintAccent,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }

                            if (idx < upcomingBillOccurrences.lastIndex) {
                                HorizontalDivider(color = NavyCardBorder)
                            }
                        }
                    }
                }
            }

            Text(
                text = "BudgetQuest v$versionName",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
            )
        }
    }

    if (showInsightsSheet) {
        var insightsTab by remember { mutableStateOf(0) }
        
        val categorySpendings = remember(categoriesWithItems, filteredTransactions) {
            val total = filteredTransactions
                .filter { it.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(it) }
                .sumOf { it.amount }
            categoriesWithItems.map { cat ->
                val spent = filteredTransactions.asSequence()
                    .filter {
                        it.type == TransactionType.EXPENSE &&
                            !TransactionSource.isBalanceOnly(it) &&
                            cat.items.any { item -> item.id == it.itemId }
                    }
                    .sumOf { it.amount }
                val pct = if (total > 0) (spent / total).toFloat() else 0f
                Triple(cat.category.name, spent, pct)
            }.filter { it.second > 0 }.sortedByDescending { it.second }
        }

        val sliceColors = listOf(
            Color(0xFF0D9488), Color(0xFF3B82F6), Color(0xFFF59E0B), 
            Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF06B6D4), Color(0xFF64748B)
        )

        val insightsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showInsightsSheet = false },
            sheetState = insightsSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = { WindowInsets(0) },
            properties = budgetModalBottomSheetProperties()
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp)
                        .navigationBarsPadding()
                        .padding(bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Insights & Analytics",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    // --- TAB SWITCHER (Matches BudgetScreen Navy Pill Strip) ---
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        val tabs = listOf("Categories", "Essentials", "Trends")
                        tabs.forEachIndexed { index, label ->
                            val selected = insightsTab == index
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) NavyCardSurface else Color.Transparent)
                                    .clickable { insightsTab = index }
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

                    Spacer(modifier = Modifier.height(32.dp))

                    when (insightsTab) {
                        0 -> {
                            // --- CATEGORIES VIEW ---
                            Box(contentAlignment = Alignment.Center) {
                                Canvas(modifier = Modifier.size(200.dp)) {
                                    var startAngle = -90f
                                    categorySpendings.forEachIndexed { index, (_, _, pct) ->
                                        val sweepAngle = pct * 360f
                                        drawArc(
                                            color = sliceColors[index % sliceColors.size],
                                            startAngle = startAngle,
                                            sweepAngle = sweepAngle,
                                            useCenter = false,
                                            style = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Round)
                                        )
                                        startAngle += sweepAngle
                                    }
                                    if (categorySpendings.isEmpty()) {
                                        drawArc(color = Color.LightGray.copy(alpha = 0.2f), startAngle = 0f, sweepAngle = 360f, useCenter = false, style = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Round))
                                    }
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(text = "$${"%,.2f".format(totalSpent)}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                                    Text(text = "Total Spent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Spacer(modifier = Modifier.height(40.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                categorySpendings.forEachIndexed { index, (name, spent, pct) ->
                                    val color = sliceColors[index % sliceColors.size]
                                    Column {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(color))
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Text(text = name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(text = "$${"%,.2f".format(spent)}", fontWeight = FontWeight.Bold)
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Surface(color = color.copy(alpha = 0.1f), shape = RoundedCornerShape(4.dp)) {
                                                    Text(text = "${(pct * 100).toInt()}%", modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color)
                                                }
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth().height(4.dp), color = color, trackColor = color.copy(alpha = 0.1f), strokeCap = StrokeCap.Round, drawStopIndicator = {}, gapSize = 0.dp)
                                    }
                                }
                            }
                        }
                        1 -> {
                            // --- 50/30/20 RULE VIEW ---
                            val needsKeywords = listOf("housing", "rent", "mortgage", "food", "groceries", "utility", "electric", "water", "gas", "insurance", "transport", "car", "health", "bill")
                            val savingsKeywords = listOf("save", "saving", "invest", "investment", "emergency", "debt", "loan")
                            
                            val totals = remember(categorySpendings) {
                                var needs = 0.0
                                var wants = 0.0
                                var savings = 0.0
                                categorySpendings.forEach { (name, spent, _) ->
                                    val lowerName = name.lowercase()
                                    when {
                                        needsKeywords.any { lowerName.contains(it) } -> needs += spent
                                        savingsKeywords.any { lowerName.contains(it) } -> savings += spent
                                        else -> wants += spent
                                    }
                                }
                                Triple(needs, wants, savings)
                            }
                            
                            val (needsSpent, wantsSpent, savingsSpent) = totals
                            val grandTotal = needsSpent + wantsSpent + savingsSpent
                            val needsPct = if (grandTotal > 0) (needsSpent / grandTotal).toFloat() else 0f
                            val wantsPct = if (grandTotal > 0) (wantsSpent / grandTotal).toFloat() else 0f
                            val savingsPct = if (grandTotal > 0) (savingsSpent / grandTotal).toFloat() else 0f

                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                                RuleMeter(label = "Needs", actual = needsPct, target = 0.50f, color = Color(0xFF0D9488))
                                RuleMeter(label = "Wants", actual = wantsPct, target = 0.30f, color = Color(0xFF3B82F6))
                                RuleMeter(label = "Savings", actual = savingsPct, target = 0.20f, color = Color(0xFFF59E0B))
                                
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "The 50/30/20 rule suggests spending 50% on needs, 30% on wants, and 20% on savings or debt repayment.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        2 -> {
                            // --- TRENDS VIEW (Simplified for MVP) ---
                            Text(
                                text = "Historical trends coming soon. This view will compare your total expenses over the last 3 months.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 32.dp).fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Icon(Lucide.TrendingUp, contentDescription = null, modifier = Modifier.size(64.dp).align(Alignment.CenterHorizontally), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleMeter(label: String, actual: Float, target: Float, color: Color) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${(actual * 100).toInt()}% of total",
                style = MaterialTheme.typography.labelMedium,
                color = if (actual > target + 0.05f && label != "Savings") MaterialTheme.colorScheme.error else color
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Box(modifier = Modifier.fillMaxWidth().height(12.dp)) {
            Box(modifier = Modifier.fillMaxWidth(target).fillMaxHeight().background(color.copy(alpha = 0.1f), shape = RoundedCornerShape(6.dp)))
            LinearProgressIndicator(progress = { actual.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxSize(), color = color, trackColor = Color.Transparent, strokeCap = StrokeCap.Round, drawStopIndicator = {}, gapSize = 0.dp)
            Box(modifier = Modifier.fillMaxWidth(target).fillMaxHeight()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(color.copy(alpha = 0.7f))
                )
            }
        }
        Text(text = "Target: ${(target * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.padding(top = 4.dp))
    }
}
