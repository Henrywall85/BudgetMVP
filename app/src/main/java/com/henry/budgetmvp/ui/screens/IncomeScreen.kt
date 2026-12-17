package com.henry.budgetmvp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.IncomeStream
import com.henry.budgetmvp.data.TransactionSource
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.util.calculatePayDaysForMonth
import com.henry.budgetmvp.util.getEffectiveMonthlyIncome
import com.henry.budgetmvp.util.getMonthlyGoalForMonth
import com.henry.budgetmvp.util.getPayDaysCountForMonth
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun IncomeScreen(
    currentDate: LocalDate,
    streams: List<IncomeStream>,
    filteredTransactions: List<BudgetTransaction>,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onMonthClick: () -> Unit,
    onAddIncome: () -> Unit,
    onEditIncome: (IncomeStream) -> Unit,
    onNavigateBack: () -> Unit
) {
    val yearMonth = remember(currentDate) { YearMonth.from(currentDate) }
    val monthLabel = remember(currentDate) {
        currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy")).uppercase()
    }
    val receivedByStream = remember(filteredTransactions) {
        filteredTransactions.asSequence()
            .filter {
                it.type == TransactionType.INCOME &&
                    !TransactionSource.isBalanceOnly(it) &&
                    it.incomeStreamId != null
            }
            .groupBy { it.incomeStreamId!! }
            .mapValues { (_, txs) -> txs.sumOf { it.amount } }
    }
    val totalPlannedIncome = remember(streams, yearMonth, receivedByStream) {
        streams.sumOf { stream ->
            stream.getEffectiveMonthlyIncome(
                yearMonth = yearMonth,
                receivedForStream = receivedByStream[stream.id] ?: 0.0
            )
        }
    }
    val totalReceivedIncome = remember(filteredTransactions) {
        filteredTransactions.asSequence()
            .filter { it.type == TransactionType.INCOME && !TransactionSource.isBalanceOnly(it) }
            .sumOf { it.amount }
    }
    val receivedRatio = if (totalPlannedIncome > 0) {
        (totalReceivedIncome / totalPlannedIncome).toFloat().coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Midnight Navy Top App Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(NavyHeader)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Lucide.ArrowLeft,
                            contentDescription = "Back to Budget",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Column {
                        Text(
                            text = "Income Sources",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = monthLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = NavyTextMuted
                        )
                    }
                }

                Surface(
                    onClick = onAddIncome,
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
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Add",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MintOnAccent
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Summary Credit-Card Header
            item(key = "income_summary_card") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(NavyCardGlow, NavyCardSurface),
                                center = Offset(450f, 180f),
                                radius = 620f
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = onPreviousMonth,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Lucide.ChevronLeft,
                                        contentDescription = "Previous Month",
                                        tint = NavyTextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = currentDate.format(DateTimeFormatter.ofPattern("MMMM")).uppercase(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier
                                        .clickable { onMonthClick() }
                                        .padding(horizontal = 6.dp)
                                )
                                IconButton(
                                    onClick = onNextMonth,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Lucide.ChevronRight,
                                        contentDescription = "Next Month",
                                        tint = NavyTextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Surface(
                                color = MintAccent.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = "${streams.size} ${if (streams.size == 1) "source" else "sources"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MintAccent,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    text = "PLANNED INCOME",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NavyTextMuted,
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    text = "$${"%,.2f".format(totalPlannedIncome)}",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "RECEIVED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NavyTextMuted,
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    text = "$${"%,.2f".format(totalReceivedIncome)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MintAccent
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        LinearProgressIndicator(
                            progress = { receivedRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = MintAccent,
                            trackColor = NavyTrack,
                            strokeCap = StrokeCap.Round,
                            drawStopIndicator = {},
                            gapSize = 0.dp
                        )
                    }
                }
            }

            if (streams.isEmpty()) {
                item(key = "income_empty_state") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
                        border = BorderStroke(1.dp, NavyCardBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(MintAccent.copy(alpha = 0.14f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Lucide.Wallet,
                                    contentDescription = null,
                                    tint = MintAccent,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(
                                text = "No income sources yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "Add your paycheck, side hustle, or recurring income to start assigning every dollar.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NavyTextMuted
                            )
                        }
                    }
                }
            } else {
                items(streams, key = { it.id }) { stream ->
                    val received = receivedByStream[stream.id] ?: 0.0
                    NavyIncomeStreamCard(
                        stream = stream,
                        receivedAmount = received,
                        currentDate = currentDate,
                        onClick = { onEditIncome(stream) }
                    )
                }
            }

            // Dashed Add Income Source Button (matching Add Category on Budget screen)
            item(key = "add_income_dashed_button") {
                val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onAddIncome() },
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Lucide.Plus,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Add Income Source",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NavyIncomeStreamCard(
    stream: IncomeStream,
    receivedAmount: Double,
    currentDate: LocalDate,
    onClick: () -> Unit
) {
    val yearMonth = remember(currentDate) { YearMonth.from(currentDate) }
    val isIrregular = stream.payScheduleType == "IRREGULAR"
    val monthlyGoal = remember(stream, yearMonth) { stream.getMonthlyGoalForMonth(yearMonth) }
    val payDaysCount = remember(stream, yearMonth) { stream.getPayDaysCountForMonth(yearMonth) }
    val hasFixedGoal = monthlyGoal > 0.0
    val progress = when {
        hasFixedGoal -> (receivedAmount / monthlyGoal).toFloat().coerceIn(0f, 1f)
        isIrregular && receivedAmount > 0.0 -> 1f
        else -> 0f
    }
    val percentReceived = if (hasFixedGoal) ((receivedAmount / monthlyGoal) * 100).toInt() else 0

    val scheduleSubtitle = remember(stream, currentDate, payDaysCount) {
        val scheduleLabel = when (stream.payScheduleType) {
            "WEEKLY" -> "Weekly ($payDaysCount paydays)"
            "BI_WEEKLY" -> "Bi-weekly ($payDaysCount paydays)"
            "TWICE_MONTHLY", "SEMI_MONTHLY" -> "Twice monthly"
            "MONTHLY" -> "Monthly"
            "IRREGULAR" -> "Irregular • As billed"
            else -> "Custom schedule"
        }
        if (stream.payScheduleType == "IRREGULAR") {
            scheduleLabel
        } else {
            val today = LocalDate.now()
            val isPastMonth = yearMonth.isBefore(YearMonth.from(today))
            val days = try {
                calculatePayDaysForMonth(stream.payScheduleType, stream.anchorDate, stream.payDays, yearMonth)
            } catch (e: Exception) {
                emptyList()
            }
            if (isPastMonth) {
                "$scheduleLabel • ${days.size} payday${if (days.size != 1) "s" else ""}"
            } else if (days.isNotEmpty()) {
                val refDay = if (yearMonth == YearMonth.from(today)) today.dayOfMonth else 1
                val nextDay = days.firstOrNull { it >= refDay }
                if (nextDay != null) {
                    val nextDate = yearMonth.atDay(nextDay).format(DateTimeFormatter.ofPattern("MMM d"))
                    "$scheduleLabel • Next $nextDate"
                } else {
                    val nextYm = yearMonth.plusMonths(1)
                    val nextMonthFirst = calculatePayDaysForMonth(stream.payScheduleType, stream.anchorDate, stream.payDays, nextYm).firstOrNull()
                    if (nextMonthFirst != null) {
                        val nextDate = nextYm.atDay(nextMonthFirst).format(DateTimeFormatter.ofPattern("MMM d"))
                        "$scheduleLabel • Next $nextDate"
                    } else scheduleLabel
                }
            } else {
                scheduleLabel
            }
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = BorderStroke(1.dp, NavyCardBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(MintAccent.copy(alpha = 0.14f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Lucide.Banknote,
                            contentDescription = null,
                            tint = MintAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stream.sourceName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = if (isIrregular && !hasFixedGoal) MintAccent.copy(alpha = 0.18f) else MintAccent,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = if (isIrregular && !hasFixedGoal) "Variable" else "$percentReceived%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (isIrregular && !hasFixedGoal) MintAccent else MintOnAccent,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = scheduleSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = NavyTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (isIrregular && !hasFixedGoal) {
                            "$${"%,.2f".format(receivedAmount)}"
                        } else {
                            "$${"%,.2f".format(monthlyGoal)}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = when {
                            isIrregular && !hasFixedGoal -> "received"
                            isIrregular -> "est. monthly"
                            else -> "planned"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = NavyTextMuted
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp),
                color = MintAccent,
                trackColor = NavyTrack,
                strokeCap = StrokeCap.Round,
                drawStopIndicator = {},
                gapSize = 0.dp
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$${"%,.2f".format(receivedAmount)} received",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MintAccent
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Manage",
                        style = MaterialTheme.typography.labelSmall,
                        color = NavyTextMuted
                    )
                    Icon(
                        imageVector = Lucide.ChevronRight,
                        contentDescription = null,
                        tint = NavyTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}
