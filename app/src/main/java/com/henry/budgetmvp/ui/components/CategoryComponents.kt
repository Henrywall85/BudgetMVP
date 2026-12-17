package com.henry.budgetmvp.ui.components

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import android.app.Activity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.BillFrequency
import com.henry.budgetmvp.data.BudgetCategory
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.util.BillScheduleUtils
import com.henry.budgetmvp.util.ThousandsSeparatorTransformation
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

@Composable
fun CategoryHeader(
    category: BudgetCategory,
    isExpanded: Boolean,
    plannedAmount: Double = 0.0,
    spentAmount: Double = 0.0,
    rolloverStartingBalance: Double = 0.0,
    viewMode: Int = 0,
    onToggleExpand: () -> Unit,
    onEditCategory: () -> Unit
) {
    val (categoryIcon, iconTint) = remember(category.name) {
        getCategoryIconAndTint(category.name)
    }

    val (headerValue, headerLabel, headerColor) = when (viewMode) {
        1 -> Triple("$${"%,.0f".format(spentAmount)}", "spent", NavyTextMuted)
        2 -> {
            val rem = rolloverStartingBalance + plannedAmount - spentAmount
            val color = if (rem < -0.001) CoralSoft else MintAccent
            val formatted = if (rem < -0.5) "-$${"%,.0f".format(kotlin.math.abs(rem))}" else "$${"%,.0f".format(kotlin.math.abs(rem))}"
            Triple(formatted, "remaining", color)
        }
        else -> Triple("$${"%,.0f".format(plannedAmount)}", "planned", NavyTextMuted)
    }

    Surface(
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpand() }
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                // Vibrant Category Icon Badge (Matching Mockup)
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(iconTint.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = iconTint
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Text(
                        text = category.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "$headerValue $headerLabel",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = headerColor
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onEditCategory,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Lucide.EllipsisVertical,
                        contentDescription = "Edit Category",
                        modifier = Modifier.size(18.dp),
                        tint = Color.White.copy(alpha = 0.75f)
                    )
                }
            }
        }
    }
}

private fun getCategoryIconAndTint(name: String): Pair<androidx.compose.ui.graphics.vector.ImageVector, Color> {
    val lower = name.lowercase()
    return when {
        lower.contains("housing") || lower.contains("rent") || lower.contains("mortgage") || lower.contains("home") -> Lucide.House to Color(0xFF60A5FA)
        lower.contains("food") || lower.contains("grocer") || lower.contains("dining") || lower.contains("eat") -> Lucide.Utensils to Color(0xFFFB923C)
        lower.contains("transport") || lower.contains("car") || lower.contains("gas") || lower.contains("fuel") || lower.contains("auto") -> Lucide.Car to Color(0xFF38BDF8)
        lower.contains("utilit") || lower.contains("electric") || lower.contains("water") || lower.contains("hydro") || lower.contains("trash") -> Lucide.Lightbulb to Color(0xFFFACC15)
        lower.contains("personal") || lower.contains("fun") || lower.contains("entertainment") || lower.contains("hobby") || lower.contains("gift") -> Lucide.Smile to Color(0xFFC084FC)
        lower.contains("health") || lower.contains("insuranc") || lower.contains("medical") -> Lucide.HeartPulse to Color(0xFFFB7185)
        lower.contains("save") || lower.contains("invest") || lower.contains("debt") || lower.contains("loan") || lower.contains("fund") -> Lucide.TrendingUp to MintAccent
        else -> Lucide.Tag to MintAccent
    }
}

private fun formatCompactAmount(amount: Double): String {
    val clean = if (kotlin.math.abs(amount) < 0.001) 0.0 else amount
    val isWhole = kotlin.math.abs(clean - kotlin.math.round(clean)) < 0.005
    return if (isWhole) "$${"%,.0f".format(clean)}" else "$${"%,.2f".format(clean)}"
}

@Composable
fun EnvelopeItemRow(
    item: EnvelopeItem, 
    spentAmount: Double, 
    todayDay: Int,
    viewMode: Int = 0,
    yearMonth: java.time.YearMonth = java.time.YearMonth.now(),
    monthTransactions: List<BudgetTransaction> = emptyList(),
    onClick: () -> Unit
) {
    val goalAmount = item.targetAmount
    val totalAvailable = if (item.rollover) item.startingBalance + goalAmount else goalAmount
    val fundBalance = totalAvailable - spentAmount
    val spentRatio = if (totalAvailable > 0) (spentAmount / totalAvailable).toFloat() else 0f
    val hasSavingsGoal = item.rollover && (item.savingsGoal ?: 0.0) > 0.0
    val savingsGoalRatio = if (hasSavingsGoal) (fundBalance / item.savingsGoal!!).toFloat().coerceIn(0f, 1f) else 0f

    val isOverBudget = spentAmount > totalAvailable + 0.001
    val percentSpent = if (hasSavingsGoal) (savingsGoalRatio * 100).toInt() else (spentRatio * 100).toInt()

    val (primaryValue, primaryColor) = when (viewMode) {
        1 -> formatCompactAmount(spentAmount) to if (isOverBudget) CoralSoft else Color.White
        2 -> {
            val clampedRem = if (kotlin.math.abs(fundBalance) < 0.001) 0.0 else fundBalance
            val color = when {
                clampedRem < -0.001 -> CoralSoft
                item.rollover -> Color(0xFF2DD4BF)
                else -> MintAccent
            }
            (if (clampedRem < -0.001) "-${formatCompactAmount(-clampedRem)}" else formatCompactAmount(clampedRem)) to color
        }
        else -> formatCompactAmount(goalAmount) to Color.White
    }

    val progressColor = when {
        isOverBudget -> CoralSoft
        item.rollover -> Color(0xFF2DD4BF)
        spentRatio > 0.85f -> Color(0xFFFBBF24)
        else -> MintAccent
    }

    val barProgress = if (hasSavingsGoal) savingsGoalRatio else spentRatio.coerceIn(0f, 1f)

    // Per-occurrence recurring bill status (accurate for bi-weekly/weekly/monthly, never screams "Overdue" for auto-pay bills)
    val billBadge = remember(item, yearMonth, monthTransactions, todayDay) {
        BillScheduleUtils.computeBudgetRowStatus(
            item = item,
            yearMonth = yearMonth,
            monthTransactions = monthTransactions
        )
    }
    val dueStatus = billBadge?.label
    val dueBadgeColor = when (billBadge?.tone) {
        com.henry.budgetmvp.util.BillStatusTone.PAID -> MintAccent
        com.henry.budgetmvp.util.BillStatusTone.UPCOMING_SOON -> Color(0xFFFBBF24)
        com.henry.budgetmvp.util.BillStatusTone.PENDING -> Color(0xFFFBBF24)
        else -> NavyTextMuted
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column {
            // Top Row: Name + Solid Mint % Pill (+ optional Fund/Star) | Right-aligned crisp Amount
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    if (item.favorite) {
                        Icon(
                            imageVector = Lucide.Star,
                            contentDescription = "Favorite",
                            tint = StatusAmber,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                    }

                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    // Solid Mint/Semantic Percentage Pill (Matching Mockup: [50%], [25%])
                    Surface(
                        color = progressColor,
                        contentColor = MintOnAccent,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = "$percentSpent%",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                        )
                    }

                    if (item.rollover) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = Color(0xFF2DD4BF).copy(alpha = 0.16f),
                            contentColor = Color(0xFF2DD4BF),
                            shape = RoundedCornerShape(50)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Lucide.PiggyBank,
                                    contentDescription = "Rollover Fund",
                                    modifier = Modifier.size(10.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "FUND",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    val fixedBadge = BillScheduleUtils.shortFrequencyBadge(item)
                    if (fixedBadge != null) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Surface(
                            color = MintAccent.copy(alpha = 0.16f),
                            contentColor = MintAccent,
                            shape = RoundedCornerShape(50)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Lucide.Repeat,
                                    contentDescription = "Recurring Fixed Expense",
                                    modifier = Modifier.size(9.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = fixedBadge,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }

                Text(
                    text = primaryValue,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = primaryColor
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Slim Sleek Progress Bar (Matching Mockup)
            LinearProgressIndicator(
                progress = { barProgress },
                modifier = Modifier.fillMaxWidth().height(5.dp),
                color = progressColor,
                trackColor = NavyTrack,
                strokeCap = StrokeCap.Round,
                drawStopIndicator = {},
                gapSize = 0.dp
            )

            // Compact Contextual Sub-Row (only when there is spent activity, rollover, or due date)
            if (spentAmount > 0.001 || item.rollover || dueStatus != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val leftSubtext = when {
                        item.rollover && item.startingBalance > 0 ->
                            "Rollover ${formatCompactAmount(item.startingBalance)} + ${formatCompactAmount(goalAmount)}"
                        dueStatus != null && spentAmount <= 0.001 -> dueStatus
                        else -> "${formatCompactAmount(spentAmount)} spent"
                    }
                    Text(
                        text = leftSubtext,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = if (dueStatus != null && spentAmount <= 0.001) dueBadgeColor else NavyTextMuted,
                        fontWeight = FontWeight.Normal
                    )

                    val rightTextAndColor: Pair<String, Color> = when {
                        isOverBudget -> "Over by ${formatCompactAmount(spentAmount - totalAvailable)}" to CoralSoft
                        hasSavingsGoal -> "${formatCompactAmount(fundBalance)} / ${formatCompactAmount(item.savingsGoal!!)} goal" to Color(0xFF2DD4BF)
                        item.rollover -> "${formatCompactAmount(fundBalance)} balance" to Color(0xFF2DD4BF)
                        dueStatus != null && spentAmount > 0.001 -> dueStatus to dueBadgeColor
                        else -> "${formatCompactAmount(goalAmount - spentAmount)} left" to NavyTextMuted
                    }
                    Text(
                        text = rightTextAndColor.first,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = rightTextAndColor.second,
                        fontWeight = if (isOverBudget) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DueDateSheet(
    initialDueDay: Int?,
    initialFrequency: String = BillFrequency.MONTHLY,
    initialAnchorDate: String = "",
    initialDaysOfWeek: String = "",
    initialPaymentAmount: Double = 0.0,
    monthlyTargetAmount: Double = 0.0,
    itemTransactions: List<BudgetTransaction> = emptyList(),
    currentDate: LocalDate = LocalDate.now(),
    onDismiss: () -> Unit,
    onSaveSchedule: (
        dueDay: Int?,
        frequency: String,
        anchorDate: String,
        daysOfWeek: String,
        paymentAmount: Double,
        syncedMonthlyTarget: Double?
    ) -> Unit,
    onDeleteDueDate: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hadExistingSchedule = initialDueDay != null || initialAnchorDate.isNotBlank() || initialDaysOfWeek.isNotBlank()
    val latestTracked = remember(itemTransactions) {
        BillScheduleUtils.findLatestTrackedPayment(itemTransactions)
    }

    var frequency by remember { mutableStateOf(initialFrequency.ifBlank { BillFrequency.MONTHLY }) }
    var selectedAnchorDate by remember {
        mutableStateOf(
            try {
                when {
                    initialAnchorDate.isNotBlank() -> LocalDate.parse(initialAnchorDate.take(10))
                    initialDueDay != null -> currentDate.withDayOfMonth(initialDueDay.coerceIn(1, currentDate.lengthOfMonth()))
                    latestTracked != null -> latestTracked.first
                    else -> currentDate
                }
            } catch (_: Exception) {
                currentDate
            }
        )
    }
    var selectedWeekdays by remember {
        mutableStateOf(
            initialDaysOfWeek.split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .filter { it in 1..7 }
                .toSet()
                .ifEmpty { setOf(selectedAnchorDate.dayOfWeek.value) }
        )
    }

    val initialTrackedForAnchor = remember(selectedAnchorDate, itemTransactions) {
        BillScheduleUtils.findTrackedPaymentForDate(selectedAnchorDate, itemTransactions)
    }

    var perPaymentText by remember {
        val prefillAmt = when {
            initialPaymentAmount > 0.0 -> initialPaymentAmount
            initialTrackedForAnchor != null -> initialTrackedForAnchor.second
            latestTracked != null -> latestTracked.second
            monthlyTargetAmount > 0.0 -> monthlyTargetAmount
            else -> 0.0
        }
        mutableStateOf(if (prefillAmt > 0.0) "%.2f".format(prefillAmt) else "")
    }
    var autoFilledFromLabel by remember {
        mutableStateOf(
            when {
                initialPaymentAmount > 0.0 -> null
                initialTrackedForAnchor != null ->
                    "Auto-filled from ${initialTrackedForAnchor.first.format(DateTimeFormatter.ofPattern("MMM d"))} tracked payment (\$${"%,.2f".format(initialTrackedForAnchor.second)})"
                latestTracked != null ->
                    "Auto-filled from ${latestTracked.first.format(DateTimeFormatter.ofPattern("MMM d"))} tracked payment (\$${"%,.2f".format(latestTracked.second)})"
                else -> null
            }
        )
    }
    var syncPlannedBudget by remember { mutableStateOf(true) }
    var showCalendarPicker by remember { mutableStateOf(false) }

    val selectedDueDay = selectedAnchorDate.dayOfMonth
    val initialMillis = remember(selectedAnchorDate) {
        selectedAnchorDate
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        initialDisplayedMonthMillis = initialMillis
    )

    val parsedPerPayment = perPaymentText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val previewYM = remember(currentDate) { java.time.YearMonth.from(currentDate) }
    val previewOccurrences = remember(frequency, selectedAnchorDate, selectedWeekdays, parsedPerPayment, monthlyTargetAmount, previewYM) {
        val previewItem = EnvelopeItem(
            targetAmount = monthlyTargetAmount,
            dueDay = selectedDueDay,
            billFrequency = frequency,
            billAnchorDate = selectedAnchorDate.toString(),
            billDaysOfWeek = selectedWeekdays.sorted().joinToString(","),
            billPaymentAmount = parsedPerPayment
        )
        BillScheduleUtils.getOccurrencesForMonth(previewItem, previewYM)
    }
    val calculatedMonthlyTotal = remember(previewOccurrences, parsedPerPayment) {
        if (parsedPerPayment > 0.0 && previewOccurrences.isNotEmpty()) {
            kotlin.math.round(parsedPerPayment * previewOccurrences.size * 100.0) / 100.0
        } else {
            monthlyTargetAmount
        }
    }

    val suffix = when {
        selectedDueDay in 11..13 -> "th"
        selectedDueDay % 10 == 1 -> "st"
        selectedDueDay % 10 == 2 -> "nd"
        selectedDueDay % 10 == 3 -> "rd"
        else -> "th"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = { WindowInsets(0) },
        properties = budgetModalBottomSheetProperties()
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Drag Handle
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f))
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Title & Close Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.size(24.dp))
                    Text(
                        text = "Recurring / Fixed Expense",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Lucide.X, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Frequency Pill Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val freqOptions = listOf(
                        BillFrequency.MONTHLY to "Monthly",
                        BillFrequency.BI_WEEKLY to "Every 2 Wks",
                        BillFrequency.WEEKLY to "Weekly",
                        BillFrequency.MULTI_WEEKLY to "Days/Wk"
                    )
                    freqOptions.forEach { (value, label) ->
                        val selected = frequency == value
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) NavyCardSurface else Color.Transparent)
                                .clickable { frequency = value }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Grouped Settings Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = NavyCardSurface,
                    border = BorderStroke(1.dp, NavyCardBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (frequency == BillFrequency.MULTI_WEEKLY) {
                            Text(
                                text = "SELECT DAYS OF THE WEEK",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MintAccent
                            )
                            val weekdays = listOf(7 to "S", 1 to "M", 2 to "T", 3 to "W", 4 to "T", 5 to "F", 6 to "S")
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                weekdays.forEach { (dowVal, label) ->
                                    val isChosen = dowVal in selectedWeekdays
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(if (isChosen) MintAccent else NavyTrack)
                                            .clickable {
                                                selectedWeekdays = if (isChosen && selectedWeekdays.size > 1) {
                                                    selectedWeekdays - dowVal
                                                } else {
                                                    selectedWeekdays + dowVal
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isChosen) MintOnAccent else NavyTextMuted
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showCalendarPicker = true }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = if (frequency == BillFrequency.MONTHLY) "Due Date" else "Tracked / Next Payment Date",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = if (frequency == BillFrequency.MONTHLY) "Repeats on this day every month"
                                        else if (frequency == BillFrequency.BI_WEEKLY) "Repeats every 14 days from this date"
                                        else "Repeats every 7 days from this date",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyTextMuted
                                    )
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (frequency == BillFrequency.MONTHLY) {
                                            "$selectedDueDay$suffix"
                                        } else {
                                            selectedAnchorDate.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MintAccent
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Lucide.ChevronDown,
                                        contentDescription = "Select Date",
                                        tint = MintAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = NavyCardBorder)

                        // Per-Payment Amount (always shown — auto-filled from tracked transaction on that date and reused on every next due date!)
                        OutlinedTextField(
                            value = perPaymentText,
                            onValueChange = { input ->
                                if (input.count { it == '.' } <= 1 && input.all { it.isDigit() || it == '.' }) {
                                    perPaymentText = input
                                    autoFilledFromLabel = null
                                }
                            },
                            label = { Text("Per-Payment Amount (used for each due date)") },
                            prefix = { Text("$ ", color = MintAccent, fontWeight = FontWeight.Bold) },
                            placeholder = {
                                val autoSplit = if (previewOccurrences.isNotEmpty() && monthlyTargetAmount > 0) {
                                    "${"%.2f".format(monthlyTargetAmount / previewOccurrences.size)}"
                                } else "e.g., 1458.45"
                                Text(autoSplit, color = NavyTextMuted)
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = MintAccent,
                                unfocusedBorderColor = NavyCardBorder,
                                focusedLabelColor = MintAccent,
                                unfocusedLabelColor = NavyTextMuted,
                                cursorColor = MintAccent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (autoFilledFromLabel != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Lucide.Sparkles, null, tint = MintAccent, modifier = Modifier.size(13.dp))
                                Text(
                                    text = autoFilledFromLabel!!,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MintAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (previewOccurrences.isNotEmpty()) {
                            HorizontalDivider(color = NavyCardBorder)
                            val datePreview = previewOccurrences
                                .take(6)
                                .joinToString(", ") { it.date.format(DateTimeFormatter.ofPattern("MMM d")) } +
                                if (previewOccurrences.size > 6) " (+${previewOccurrences.size - 6} more)" else ""
                            Text(
                                text = "${previewYM.format(DateTimeFormatter.ofPattern("MMMM"))}: ${previewOccurrences.size} payment${if (previewOccurrences.size == 1) "" else "s"} ($datePreview) • $${"%,.2f".format(previewOccurrences.first().expectedAmount)} each",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MintAccent
                            )

                            if (parsedPerPayment > 0.0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = "Sync Planned Budget to $${"%,.2f".format(calculatedMonthlyTotal)}/mo",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "Uses this same amount for every upcoming due date",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NavyTextMuted
                                        )
                                    }
                                    Switch(
                                        checked = syncPlannedBudget,
                                        onCheckedChange = { syncPlannedBudget = it },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = MintOnAccent,
                                            checkedTrackColor = MintAccent
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Save Button
                Button(
                    onClick = {
                        val syncedTarget = if (syncPlannedBudget && parsedPerPayment > 0.0 && previewOccurrences.isNotEmpty()) {
                            calculatedMonthlyTotal
                        } else null
                        onSaveSchedule(
                            selectedDueDay,
                            frequency,
                            if (frequency == BillFrequency.WEEKLY || frequency == BillFrequency.BI_WEEKLY) selectedAnchorDate.toString() else "",
                            if (frequency == BillFrequency.MULTI_WEEKLY) selectedWeekdays.sorted().joinToString(",") else "",
                            parsedPerPayment,
                            syncedTarget
                        )
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintAccent,
                        contentColor = MintOnAccent
                    )
                ) {
                    Text(
                        text = "Save Recurring Schedule",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                if (hadExistingSchedule) {
                    Spacer(modifier = Modifier.height(10.dp))
                    TextButton(
                        onClick = {
                            onDeleteDueDate()
                            onDismiss()
                        }
                    ) {
                        Text(
                            text = "Turn Off Recurring Expense",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFDC2626)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showCalendarPicker) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            DatePickerDialog(
                onDismissRequest = { showCalendarPicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        val selectedMillis = datePickerState.selectedDateMillis
                        if (selectedMillis != null) {
                            val picked = Instant.ofEpochMilli(selectedMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            selectedAnchorDate = picked
                            // Auto-fill the amount that was tracked on that date so it carries forward to every next due date!
                            val tracked = BillScheduleUtils.findTrackedPaymentForDate(picked, itemTransactions)
                            if (tracked != null) {
                                perPaymentText = "%.2f".format(tracked.second)
                                autoFilledFromLabel = "Auto-filled from ${tracked.first.format(DateTimeFormatter.ofPattern("MMM d"))} tracked payment (\$${"%,.2f".format(tracked.second)})"
                            }
                        }
                        showCalendarPicker = false
                    }) { Text("OK") }
                },
                dismissButton = {
                    TextButton(onClick = { showCalendarPicker = false }) { Text("Cancel") }
                }
            ) {
                KeepWhiteStatusBarIcons()
                DatePicker(state = datePickerState)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FundSettingsSheet(
    itemName: String,
    initialRollover: Boolean,
    initialStartingBalance: Double,
    initialSavingsGoal: Double?,
    plannedThisMonth: Double,
    spentThisMonth: Double,
    onDismiss: () -> Unit,
    onSave: (Boolean, Double, Double?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isRollover by remember { mutableStateOf(initialRollover) }
    var startingBalanceText by remember {
        mutableStateOf(if (initialStartingBalance > 0) "%.2f".format(initialStartingBalance) else "")
    }
    var savingsGoalText by remember {
        mutableStateOf(initialSavingsGoal?.takeIf { it > 0 }?.let { "%.2f".format(it) } ?: "")
    }
    val commaTransformation = remember { ThousandsSeparatorTransformation() }

    val parsedStarting = startingBalanceText.toDoubleOrNull() ?: 0.0
    val parsedGoal = savingsGoalText.toDoubleOrNull()?.takeIf { it > 0.0 }
    val previewBalance = (if (isRollover) parsedStarting else 0.0) + plannedThisMonth - spentThisMonth

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = { WindowInsets(0) },
        properties = budgetModalBottomSheetProperties()
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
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
                        Icon(Lucide.PiggyBank, contentDescription = null, tint = Color(0xFF0D9488), modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("Rollover Fund", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(itemName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Lucide.X, contentDescription = "Close")
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Make this a Rollover Fund", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Leftover balance automatically carries into next month when you create a new budget.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = isRollover,
                            onCheckedChange = { isRollover = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF0D9488)
                            )
                        )
                    }
                }

                if (isRollover) {
                    OutlinedTextField(
                        value = startingBalanceText,
                        onValueChange = { input ->
                            if (input.count { it == '.' } <= 1 && input.all { it.isDigit() || it == '.' }) {
                                startingBalanceText = input
                            }
                        },
                        label = { Text("Starting Balance (Carried Over)") },
                        placeholder = { Text("$0.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        visualTransformation = commaTransformation,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = savingsGoalText,
                        onValueChange = { input ->
                            if (input.count { it == '.' } <= 1 && input.all { it.isDigit() || it == '.' }) {
                                savingsGoalText = input
                            }
                        },
                        label = { Text("Savings Goal Target (Optional)") },
                        placeholder = { Text("e.g., 1,000.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        visualTransformation = commaTransformation,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0D9488).copy(alpha = 0.08f)),
                        border = BorderStroke(1.dp, Color(0xFF0D9488).copy(alpha = 0.3f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Projected Fund Balance", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color(0xFF0D9488))
                                Text(
                                    com.henry.budgetmvp.util.formatSignedCurrency(previewBalance),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    color = if (previewBalance < -0.005) Color(0xFFDC2626) else Color(0xFF0D9488)
                                )
                            }
                            Text(
                                text = "Starting $${"%,.2f".format(parsedStarting)} + Planned $${"%,.2f".format(plannedThisMonth)} − Spent $${"%,.2f".format(spentThisMonth)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (parsedGoal != null) {
                                val pct = (previewBalance / parsedGoal).toFloat().coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { pct },
                                    modifier = Modifier.fillMaxWidth().height(8.dp),
                                    color = Color(0xFF0D9488),
                                    trackColor = Color(0xFF0D9488).copy(alpha = 0.16f),
                                    strokeCap = StrokeCap.Round,
                                    drawStopIndicator = {},
                                    gapSize = 0.dp
                                )
                                Text(
                                    text = "${(pct * 100).toInt()}% of $${"%,.2f".format(parsedGoal)} goal",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF0D9488)
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        if (isRollover) {
                            onSave(true, parsedStarting, parsedGoal)
                        } else {
                            onSave(false, 0.0, null)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488))
                ) {
                    Text("Save Fund Settings", fontWeight = FontWeight.Bold, color = Color.White)
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectFavoritesSheet(
    categoriesWithItems: List<com.henry.budgetmvp.data.CategoryWithItems>,
    onDismiss: () -> Unit,
    onToggleFavorite: (EnvelopeItem, Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = { WindowInsets(0) },
        properties = budgetModalBottomSheetProperties()
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.8f)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .navigationBarsPadding()
            ) {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f))
                        .align(Alignment.CenterHorizontally)
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lucide.Star, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text("Pinned Favorites", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Pin everyday envelopes to the top of Budget", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Lucide.X, contentDescription = "Close")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    categoriesWithItems.forEach { catWithItems ->
                        if (catWithItems.items.isNotEmpty()) {
                            item(key = "header_${catWithItems.category.id}") {
                                Text(
                                    text = catWithItems.category.name.uppercase(),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            items(catWithItems.items, key = { it.id }) { item ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onToggleFavorite(item, !item.favorite) },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (item.favorite) Color(0xFFF59E0B).copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface
                                    ),
                                    border = BorderStroke(
                                        1.dp,
                                        if (item.favorite) Color(0xFFF59E0B).copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(item.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                text = "Planned: $${"%,.2f".format(item.targetAmount)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { onToggleFavorite(item, !item.favorite) }) {
                                            Icon(
                                                imageVector = Lucide.Star,
                                                contentDescription = if (item.favorite) "Unpin Favorite" else "Pin Favorite",
                                                tint = if (item.favorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
                ) {
                    Text("Done", fontWeight = FontWeight.Bold, color = Color.White)
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailSheet(
    item: EnvelopeItem,
    transactions: List<BudgetTransaction>,
    allItemTransactions: List<BudgetTransaction> = transactions,
    unassignedFunds: Double = 0.0,
    currentDate: LocalDate = LocalDate.now(),
    onDismiss: () -> Unit,
    onEditItem: () -> Unit,
    onUpdateTargetAmount: (Double) -> Unit = {},
    onUpdateDueDay: (Int?) -> Unit = {},
    onUpdateBillSchedule: ((dueDay: Int?, frequency: String, anchorDate: String, daysOfWeek: String, paymentAmount: Double, syncedMonthlyTarget: Double?) -> Unit)? = null,
    onUpdateName: (String) -> Unit = {},
    onUpdateNote: (String) -> Unit = {},
    onUpdateFund: (Boolean, Double, Double?) -> Unit = { _, _, _ -> },
    onToggleFavorite: (Boolean) -> Unit = {},
    onDeleteItem: () -> Unit = {},
    onEditTransaction: (BudgetTransaction) -> Unit,
    onAddTransaction: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var targetAmountState by remember(item.targetAmount) { mutableDoubleStateOf(item.targetAmount) }
    var itemNameState by remember(item.name) { mutableStateOf(item.name) }
    var isRenamingItem by remember { mutableStateOf(false) }
    var nameTextFieldValue by remember(itemNameState) {
        mutableStateOf(TextFieldValue(text = itemNameState, selection = TextRange(itemNameState.length)))
    }
    val nameFocusRequester = remember { FocusRequester() }
    
    LaunchedEffect(isRenamingItem) {
        if (isRenamingItem) {
            nameFocusRequester.requestFocus()
        }
    }
    
    val spentAmount = transactions.sumOf { it.amount }
    
    // Inline Edit Mode & Sheet States
    var editMode by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    var showDueDateSheet by remember { mutableStateOf(false) }
    var showFundSheet by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    var textFieldValue by remember(targetAmountState) {
        mutableStateOf(
            TextFieldValue(
                text = "%.2f".format(targetAmountState),
                selection = TextRange(0, "%.2f".format(targetAmountState).length)
            )
        )
    }

    val totalAvailable = if (item.rollover) item.startingBalance + targetAmountState else targetAmountState
    val remaining = totalAvailable - spentAmount
    val isOverspent = remaining < -0.001

    var isFavorite by remember(item.favorite) { mutableStateOf(item.favorite) }
    var noteState by remember(item.note) { mutableStateOf(item.note) }
    var isEditingNote by remember { mutableStateOf(false) }

    val isRecurringFixed = remember(item.dueDay, item.billFrequency, item.billAnchorDate, item.billDaysOfWeek) {
        BillScheduleUtils.hasSchedule(item)
    }
    val dueDayText = remember(item.dueDay, item.billFrequency, item.billAnchorDate, item.billDaysOfWeek, item.billPaymentAmount) {
        BillScheduleUtils.formatScheduleSummary(item)
    }
    val itemMonthOccurrences = remember(item, currentDate) {
        BillScheduleUtils.getOccurrencesForMonth(item, java.time.YearMonth.from(currentDate))
    }
    val itemPaidByOccurrence = remember(itemMonthOccurrences, transactions) {
        BillScheduleUtils.paidAmountForOccurrences(itemMonthOccurrences, transactions)
    }

    // Real-time projected balance for the keyboard bar
    val newAmountTyped = textFieldValue.text.toDoubleOrNull() ?: 0.0
    val projectedUnassigned = unassignedFunds + (item.targetAmount - newAmountTyped)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = { WindowInsets(0) },
        properties = budgetModalBottomSheetProperties()
    ) {
        KeepWhiteStatusBarIcons()

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(modifier = Modifier.fillMaxSize().imePadding()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 1. Fixed Midnight Navy Top Bar (stays pinned above scroll so content never collides with status bar)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(NavyHeader)
                            .statusBarsPadding()
                            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Lucide.ChevronLeft,
                                    contentDescription = "Back",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "BUDGET ITEM",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Black,
                                color = Color.White,
                                letterSpacing = 0.8.sp
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(top = 16.dp, bottom = 120.dp)
                    ) {
                        // 2. Hero Item Summary Card (Midnight Navy + Mint)
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 16.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(
                                        brush = Brush.radialGradient(
                                            colors = listOf(NavyCardGlow, NavyCardSurface),
                                            center = Offset(420f, 120f),
                                            radius = 580f
                                        )
                                    )
                                    .border(1.dp, NavyCardBorder, RoundedCornerShape(20.dp))
                                    .padding(18.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(46.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isOverspent) CoralSoft.copy(alpha = 0.16f)
                                                    else MintAccent.copy(alpha = 0.16f)
                                                )
                                                .border(
                                                    BorderStroke(
                                                        1.5.dp,
                                                        if (isOverspent) CoralSoft else MintAccent
                                                    ),
                                                    shape = CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (item.rollover) Lucide.PiggyBank else Lucide.DollarSign,
                                                contentDescription = null,
                                                tint = if (isOverspent) CoralSoft else MintAccent,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            if (!isRenamingItem) {
                                                Text(
                                                    text = itemNameState,
                                                    style = MaterialTheme.typography.titleLarge,
                                                    fontWeight = FontWeight.Black,
                                                    color = Color.White,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.clickable { isRenamingItem = true }
                                                )
                                            } else {
                                                BasicTextField(
                                                    value = nameTextFieldValue,
                                                    onValueChange = { nameTextFieldValue = it },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .focusRequester(nameFocusRequester),
                                                    textStyle = MaterialTheme.typography.titleLarge.copy(
                                                        fontWeight = FontWeight.Black,
                                                        color = Color.White
                                                    ),
                                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                                                    keyboardActions = KeyboardActions(onDone = {
                                                        val newName = nameTextFieldValue.text.trim()
                                                        if (newName.isNotBlank()) {
                                                            itemNameState = newName
                                                            onUpdateName(newName)
                                                        }
                                                        isRenamingItem = false
                                                    }),
                                                    cursorBrush = SolidColor(MintAccent),
                                                    singleLine = true
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = "$${"%,.2f".format(spentAmount)} spent of $${"%,.2f".format(targetAmountState)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = NavyTextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = if (item.rollover) "FUND BALANCE" else "REMAINING",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = NavyTextMuted,
                                            letterSpacing = 0.5.sp
                                        )
                                        Text(
                                            text = if (remaining < 0) "-$${"%,.2f".format(-remaining)}" else "$${"%,.2f".format(remaining)}",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Black,
                                            color = if (isOverspent) CoralSoft else MintAccent,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                    // 2a. Recurring / Fixed Schedule Summary Card (when recurring is enabled)
                    if (isRecurringFixed && itemMonthOccurrences.isNotEmpty()) {
                        item {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                                    .clickable { showDueDateSheet = true },
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
                                border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.4f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Lucide.Repeat, contentDescription = null, tint = MintAccent, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "RECURRING / FIXED SCHEDULE",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MintAccent,
                                                letterSpacing = 0.6.sp
                                            )
                                        }
                                        Text(
                                            text = "Edit",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MintAccent
                                        )
                                    }
                                    Text(
                                        text = dueDayText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        itemMonthOccurrences.take(4).forEach { occ ->
                                            val paidAmt = itemPaidByOccurrence[occ.occurrenceKey] ?: 0.0
                                            val isOccPaid = occ.expectedAmount > 0.0 && paidAmt >= occ.expectedAmount - 0.01
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (isOccPaid) MintAccent.copy(alpha = 0.2f) else NavyTrack,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isOccPaid) MintAccent.copy(alpha = 0.55f) else NavyCardBorder
                                                )
                                            ) {
                                                Text(
                                                    text = "${occ.date.format(DateTimeFormatter.ofPattern("MMM d"))} • \$${"%,.0f".format(occ.expectedAmount)}${if (isOccPaid) " ✓" else ""}",
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isOccPaid) MintAccent else Color.White
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2b. Savings Fund Progress Card (when Rollover Fund is enabled)
                    if (item.rollover) {
                        item {
                            val goalTarget = item.savingsGoal
                            val goalRatio = if (goalTarget != null && goalTarget > 0) (remaining / goalTarget).toFloat().coerceIn(0f, 1f) else null
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                                    .clickable { showFundSheet = true },
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF0D9488).copy(alpha = 0.08f)),
                                border = BorderStroke(1.dp, Color(0xFF0D9488).copy(alpha = 0.35f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Lucide.PiggyBank, contentDescription = null, tint = Color(0xFF0D9488), modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "ROLLOVER SINKING FUND",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = Color(0xFF0D9488)
                                            )
                                        }
                                        Text(
                                            text = "Edit",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF0D9488)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text("Starting", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("$${"%,.2f".format(item.startingBalance)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("+ Planned", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("$${"%,.2f".format(targetAmountState)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF059669))
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text("− Spent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("$${"%,.2f".format(spentAmount)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }

                                    if (goalTarget != null && goalTarget > 0 && goalRatio != null) {
                                        LinearProgressIndicator(
                                            progress = { goalRatio },
                                            modifier = Modifier.fillMaxWidth().height(8.dp),
                                            color = Color(0xFF0D9488),
                                            trackColor = Color(0xFF0D9488).copy(alpha = 0.16f),
                                            strokeCap = StrokeCap.Round,
                                            drawStopIndicator = {},
                                            gapSize = 0.dp
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "${(goalRatio * 100).toInt()}% of savings goal",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF0D9488)
                                            )
                                            Text(
                                                text = "Goal: $${"%,.2f".format(goalTarget)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. Settings Grouped Card
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                // Row 1: Planned Budget Amount
                                if (!editMode) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { editMode = true }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Icon(Lucide.DollarSign, contentDescription = null, tint = Color(0xFF059669), modifier = Modifier.size(22.dp))
                                            Spacer(modifier = Modifier.width(16.dp))
                                            Column {
                                                Text("Planned Budget", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                                                Text("$${"%,.2f".format(targetAmountState)}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF0284C7), fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        Icon(Lucide.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(Color(0xFF0284C7).copy(alpha = 0.08f))
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Icon(Lucide.DollarSign, contentDescription = null, tint = Color(0xFF0284C7), modifier = Modifier.size(22.dp))
                                            Spacer(modifier = Modifier.width(16.dp))
                                            Column {
                                                Text("Planned Budget", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text("$", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Black, color = Color(0xFF0284C7))
                                                    Spacer(modifier = Modifier.width(2.dp))
                                                    BasicTextField(
                                                        value = textFieldValue,
                                                        onValueChange = { textFieldValue = it },
                                                        modifier = Modifier
                                                            .fillMaxWidth(0.7f)
                                                            .focusRequester(focusRequester),
                                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                            fontWeight = FontWeight.Black,
                                                            color = Color(0xFF0284C7)
                                                        ),
                                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                                        keyboardActions = KeyboardActions(onDone = {
                                                            val newAmount = textFieldValue.text.toDoubleOrNull() ?: targetAmountState
                                                            targetAmountState = newAmount
                                                            onUpdateTargetAmount(newAmount)
                                                            editMode = false
                                                        }),
                                                        cursorBrush = SolidColor(Color(0xFF0284C7)),
                                                        singleLine = true
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                val newAmount = textFieldValue.text.toDoubleOrNull() ?: targetAmountState
                                                targetAmountState = newAmount
                                                onUpdateTargetAmount(newAmount)
                                                editMode = false
                                            }
                                        ) {
                                            Icon(Lucide.Check, contentDescription = "Confirm", tint = Color(0xFF0284C7), modifier = Modifier.size(22.dp))
                                        }
                                    }
                                    LaunchedEffect(Unit) { focusRequester.requestFocus() }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                // Row 2: Recurring / Fixed Expense Switch + Schedule
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showDueDateSheet = true }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Icon(
                                            imageVector = Lucide.Repeat,
                                            contentDescription = null,
                                            tint = if (isRecurringFixed) MintAccent else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Column {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text("Recurring / Fixed", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                                                val badge = BillScheduleUtils.shortFrequencyBadge(item)
                                                if (badge != null) {
                                                    Surface(
                                                        color = MintAccent.copy(alpha = 0.16f),
                                                        shape = RoundedCornerShape(6.dp)
                                                    ) {
                                                        Text(
                                                            text = badge,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = MintAccent
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = if (isRecurringFixed) dueDayText else "Off • Set Monthly, Bi-Weekly, or Weekly",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (isRecurringFixed) Color(0xFF059669) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = isRecurringFixed,
                                        onCheckedChange = { enabled ->
                                            if (enabled) {
                                                showDueDateSheet = true
                                            } else {
                                                if (onUpdateBillSchedule != null) {
                                                    onUpdateBillSchedule(null, BillFrequency.MONTHLY, "", "", 0.0, null)
                                                } else {
                                                    onUpdateDueDay(null)
                                                }
                                            }
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = MintOnAccent,
                                            checkedTrackColor = MintAccent
                                        )
                                    )
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                // Row 4: Fund / Rollover
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showFundSheet = true }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(
                                            Lucide.PiggyBank,
                                            contentDescription = null,
                                            tint = if (item.rollover) Color(0xFF0D9488) else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Column {
                                            Text("Rollover Fund", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                                            Text(
                                                text = if (item.rollover) {
                                                    val goalSuffix = item.savingsGoal?.takeIf { it > 0 }?.let { " • Goal $${"%,.0f".format(it)}" } ?: ""
                                                    "Active • Balance $${"%,.2f".format(remaining)}$goalSuffix"
                                                } else {
                                                    "Carry unspent balance into next month"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (item.rollover) Color(0xFF0D9488) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Icon(Lucide.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                // Row 5: Favorite Switch
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(
                                            Lucide.Star,
                                            contentDescription = null,
                                            tint = if (isFavorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Column {
                                            Text("Favorite", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                                            Text(
                                                text = if (isFavorite) "Pinned to top of Budget" else "Pin for quick daily access",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = isFavorite,
                                        onCheckedChange = { checked ->
                                            isFavorite = checked
                                            onToggleFavorite(checked)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 4. Inline Editable Note Card
                    item {
                        Spacer(modifier = Modifier.height(16.dp))
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clickable { if (!isEditingNote) isEditingNote = true },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            if (isEditingNote) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = noteState,
                                        onValueChange = { noteState = it },
                                        label = { Text("Envelope Note") },
                                        placeholder = { Text("Account #, reminder, or details...") },
                                        modifier = Modifier.fillMaxWidth(),
                                        minLines = 2,
                                        maxLines = 4
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(onClick = {
                                            noteState = item.note
                                            isEditingNote = false
                                        }) {
                                            Text("Cancel")
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Button(
                                            onClick = {
                                                onUpdateNote(noteState.trim())
                                                isEditingNote = false
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
                                        ) {
                                            Text("Save Note", color = Color.White, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "NOTE",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (noteState.isNotBlank()) noteState else "Tap to add a note...",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (noteState.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                        )
                                    }
                                    Icon(
                                        imageVector = Lucide.Pencil,
                                        contentDescription = "Edit Note",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 5. Activity This Month
                    item {
                        Spacer(modifier = Modifier.height(24.dp))
                        Text(
                            text = "Activity This Month",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                    }

                    if (transactions.isEmpty()) {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                            ) {
                                Text(
                                    text = "No activity for this item this month.",
                                    modifier = Modifier.padding(20.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(transactions) { tx ->
                            val parsedDate = try { LocalDate.parse(tx.date) } catch (_: Exception) { LocalDate.now() }
                            val monthStr = parsedDate.format(DateTimeFormatter.ofPattern("MMM"))
                            val dayStr = parsedDate.format(DateTimeFormatter.ofPattern("d"))

                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onEditTransaction(tx) }
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .border(BorderStroke(1.2.dp, Color(0xFF94A3B8)), shape = CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = monthStr,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                    color = Color(0xFF94A3B8),
                                                    lineHeight = 10.sp
                                                )
                                                Text(
                                                    text = dayStr,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFF94A3B8),
                                                    lineHeight = 13.sp
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (tx.merchant.isNotBlank()) tx.merchant else item.name,
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (tx.note.isNotBlank()) {
                                                Text(
                                                    text = tx.note,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = "-$${"%,.2f".format(tx.amount)}",
                                        fontWeight = FontWeight.Black,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                            }
                        }
                        
                        // "Planned This Month" virtual entry
                        if (targetAmountState > 0) {
                            item {
                                val monthStr = try { currentDate.format(DateTimeFormatter.ofPattern("MMM")) } catch (_: Exception) { "M" }
                                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .border(BorderStroke(1.2.dp, BrandEmerald.copy(alpha = 0.55f)), shape = CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Text(monthStr, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = BrandEmerald, lineHeight = 10.sp)
                                                    Text("1", style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp), fontWeight = FontWeight.Bold, color = BrandEmerald, lineHeight = 13.sp)
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(
                                                text = "Planned This Month",
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = BrandEmerald,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        Text(
                                            text = "+$${"%,.2f".format(targetAmountState)}",
                                            fontWeight = FontWeight.Black,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = BrandEmerald,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                                }
                            }
                        }
                    }

                    // 5. Delete Budget Item Button
                    item {
                        Spacer(modifier = Modifier.height(28.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            TextButton(
                                onClick = { showDeleteConfirmation = true },
                                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFDC2626))
                            ) {
                                Text(
                                    text = "Delete Budget Item",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFDC2626)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(40.dp))
                    }
                    }
                }

                // 6. Floating Action Button (Quick Add for this item, clears Android nav bar)
                if (!editMode) {
                    FloatingActionButton(
                        onClick = onAddTransaction,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(20.dp),
                        containerColor = MintAccent,
                        contentColor = MintOnAccent,
                        shape = CircleShape
                    ) {
                        Icon(Lucide.Plus, contentDescription = "Add Transaction", modifier = Modifier.size(24.dp))
                    }
                }

                // 7. KEYBOARD ACCESSORY BAR (Left to Budget)
                if (editMode) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 8.dp,
                        tonalElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = if (projectedUnassigned < -0.001) "OVER BUDGET" else "LEFT TO BUDGET",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (projectedUnassigned < -0.001) Color(0xFFDC2626) else Color(0xFF94A3B8)
                                )
                                Text(
                                    text = com.henry.budgetmvp.util.formatSignedCurrency(projectedUnassigned),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    color = if (projectedUnassigned < -0.001) Color(0xFFDC2626) else Color(0xFF059669)
                                )
                            }
                            
                            Button(
                                onClick = {
                                    val newAmount = textFieldValue.text.toDoubleOrNull() ?: targetAmountState
                                    targetAmountState = newAmount
                                    onUpdateTargetAmount(newAmount)
                                    editMode = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Done", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (showDueDateSheet) {
                    DueDateSheet(
                        initialDueDay = item.dueDay,
                        initialFrequency = item.billFrequency,
                        initialAnchorDate = item.billAnchorDate,
                        initialDaysOfWeek = item.billDaysOfWeek,
                        initialPaymentAmount = item.billPaymentAmount,
                        monthlyTargetAmount = targetAmountState,
                        itemTransactions = allItemTransactions,
                        currentDate = currentDate,
                        onDismiss = { showDueDateSheet = false },
                        onSaveSchedule = { newDay, newFreq, newAnchor, newDaysOfWeek, newPayAmt, syncedMonthlyTarget ->
                            if (syncedMonthlyTarget != null && syncedMonthlyTarget > 0.0) {
                                targetAmountState = syncedMonthlyTarget
                            }
                            if (onUpdateBillSchedule != null) {
                                onUpdateBillSchedule(newDay, newFreq, newAnchor, newDaysOfWeek, newPayAmt, syncedMonthlyTarget)
                            } else {
                                if (syncedMonthlyTarget != null && syncedMonthlyTarget > 0.0) {
                                    onUpdateTargetAmount(syncedMonthlyTarget)
                                }
                                onUpdateDueDay(newDay)
                            }
                        },
                        onDeleteDueDate = {
                            if (onUpdateBillSchedule != null) {
                                onUpdateBillSchedule(null, BillFrequency.MONTHLY, "", "", 0.0, null)
                            } else {
                                onUpdateDueDay(null)
                            }
                        }
                    )
                }

                if (showFundSheet) {
                    FundSettingsSheet(
                        itemName = item.name,
                        initialRollover = item.rollover,
                        initialStartingBalance = item.startingBalance,
                        initialSavingsGoal = item.savingsGoal,
                        plannedThisMonth = targetAmountState,
                        spentThisMonth = spentAmount,
                        onDismiss = { showFundSheet = false },
                        onSave = { isRollover, startingBal, goal ->
                            onUpdateFund(isRollover, startingBal, goal)
                            showFundSheet = false
                        }
                    )
                }

                if (showDeleteConfirmation) {
                    AlertDialog(
                        onDismissRequest = { showDeleteConfirmation = false },
                        title = { Text("Delete Budget Item", fontWeight = FontWeight.Bold) },
                        text = { Text("Are you sure you want to delete '${item.name}'? This cannot be undone.") },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showDeleteConfirmation = false
                                    onDeleteItem()
                                    onDismiss()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                            ) {
                                Text("Delete", color = Color.White)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDeleteConfirmation = false }) {
                                Text("Cancel")
                            }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryEntrySheet(
    targetCategory: BudgetCategory?,
    existingCategories: List<BudgetCategory> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember { mutableStateOf(targetCategory?.name ?: "") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val isDuplicateName = remember(name, existingCategories, targetCategory) {
        val trimmed = name.trim()
        trimmed.isNotBlank() && existingCategories.any {
            it.id != targetCategory?.id && it.name.trim().equals(trimmed, ignoreCase = true)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0) },
        properties = budgetModalBottomSheetProperties()
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = if (targetCategory != null) "Edit Category" else "Add New Category",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Category Name (e.g., Housing, Food)") },
                    modifier = Modifier.fillMaxWidth(),
                    isError = isDuplicateName,
                    supportingText = {
                        if (isDuplicateName) {
                            Text("A category named '${name.trim()}' already exists", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    singleLine = true
                )

                Button(
                    onClick = { onConfirm(name.trim()) },
                    enabled = name.isNotBlank() && !isDuplicateName,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintAccent,
                        contentColor = MintOnAccent
                    )
                ) {
                    Text(
                        text = if (targetCategory != null) "Update Category" else "Save Category",
                        fontWeight = FontWeight.Bold
                    )
                }

                if (targetCategory != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Lucide.Trash2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Delete Category")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnvelopeItemEntrySheet(
    categoryId: String,
    targetItem: EnvelopeItem?,
    existingItems: List<EnvelopeItem> = emptyList(),
    currentDate: LocalDate = LocalDate.now(),
    onDismiss: () -> Unit,
    onConfirm: (
        name: String,
        targetAmount: Double,
        dueDay: Int?,
        billFrequency: String,
        billAnchorDate: String,
        billDaysOfWeek: String,
        billPaymentAmount: Double
    ) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember { mutableStateOf(targetItem?.name ?: "") }
    var isRecurring by remember { mutableStateOf(targetItem != null && BillScheduleUtils.hasSchedule(targetItem)) }
    var billFrequency by remember { mutableStateOf(targetItem?.billFrequency?.ifBlank { BillFrequency.MONTHLY } ?: BillFrequency.MONTHLY) }
    var selectedDate by remember {
        mutableStateOf(
            try {
                when {
                    targetItem != null && targetItem.billAnchorDate.isNotBlank() -> LocalDate.parse(targetItem.billAnchorDate.take(10))
                    targetItem?.dueDay != null -> currentDate.withDayOfMonth(targetItem.dueDay.coerceIn(1, currentDate.lengthOfMonth()))
                    else -> currentDate
                }
            } catch (_: Exception) {
                currentDate
            }
        )
    }
    var targetAmount by remember {
        val initialVal = when {
            targetItem != null && BillScheduleUtils.hasSchedule(targetItem) && targetItem.billPaymentAmount > 0.0 -> targetItem.billPaymentAmount
            targetItem != null && targetItem.targetAmount > 0.0 -> targetItem.targetAmount
            else -> 0.0
        }
        mutableStateOf(if (initialVal > 0.0) "%.2f".format(initialVal) else "")
    }

    val isDuplicateName = remember(name, existingItems, targetItem) {
        val trimmed = name.trim()
        trimmed.isNotBlank() && existingItems.any {
            it.id != targetItem?.id && it.name.trim().equals(trimmed, ignoreCase = true)
        }
    }

    var showDatePicker by remember { mutableStateOf(false) }

    val initialMillis = remember(selectedDate) {
        selectedDate
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        initialDisplayedMonthMillis = initialMillis
    )

    val focusManager = LocalFocusManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val commaTransformation = remember { ThousandsSeparatorTransformation() }

    val enteredAmt = targetAmount.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val previewYM = remember(currentDate) { java.time.YearMonth.from(currentDate) }
    val previewOccurrences = remember(isRecurring, billFrequency, selectedDate, enteredAmt, previewYM) {
        if (!isRecurring) emptyList()
        else {
            val previewItem = EnvelopeItem(
                targetAmount = enteredAmt,
                dueDay = selectedDate.dayOfMonth,
                billFrequency = billFrequency,
                billAnchorDate = selectedDate.toString(),
                billPaymentAmount = enteredAmt
            )
            BillScheduleUtils.getOccurrencesForMonth(previewItem, previewYM)
        }
    }
    val computedMonthlyTotal = remember(isRecurring, previewOccurrences, enteredAmt) {
        if (isRecurring && previewOccurrences.isNotEmpty() && enteredAmt > 0.0) {
            kotlin.math.round(enteredAmt * previewOccurrences.size * 100.0) / 100.0
        } else enteredAmt
    }

    val isFormValid by remember {
        derivedStateOf {
            name.isNotBlank() && !isDuplicateName && ((targetAmount.toDoubleOrNull() ?: 0.0) > 0)
        }
    }

    val monthName = remember(currentDate) { currentDate.format(DateTimeFormatter.ofPattern("MMMM yyyy")) }
    val monthShort = remember(currentDate) { currentDate.format(DateTimeFormatter.ofPattern("MMM")) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0) },
        properties = budgetModalBottomSheetProperties()
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = if (targetItem != null) "Edit Item ($monthShort)" else "Add New Item ($monthShort)",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Item Name (e.g., Mortgage, Groceries)") },
                    modifier = Modifier.fillMaxWidth(),
                    isError = isDuplicateName,
                    supportingText = {
                        if (isDuplicateName) {
                            Text("An item named '${name.trim()}' already exists in this category", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Next,
                        capitalization = KeyboardCapitalization.Words
                    ),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    singleLine = true
                )

                OutlinedTextField(
                    value = targetAmount,
                    onValueChange = { input ->
                        if (input.count { it == '.' } <= 1 && (input.all { it.isDigit() || it == '.' })) {
                            targetAmount = input
                        }
                    },
                    label = { Text(if (isRecurring) "Per-Payment Amount" else "Planned Monthly Amount") },
                    placeholder = { Text("$0.00", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    visualTransformation = commaTransformation,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                // Recurring / Fixed Expense Switch Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = if (isRecurring) NavyCardSurface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, if (isRecurring) MintAccent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Lucide.Repeat,
                                    contentDescription = null,
                                    tint = if (isRecurring) MintAccent else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = "Recurring / Fixed Expense",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isRecurring) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (isRecurring) "Adds due dates to Calendar & Paycheck Planner" else "Turn on for bills like Mortgage, Rent, or Phone",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isRecurring) NavyTextMuted else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = isRecurring,
                                onCheckedChange = { isRecurring = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MintOnAccent,
                                    checkedTrackColor = MintAccent
                                )
                            )
                        }

                        if (isRecurring) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(NavyTrack.copy(alpha = 0.7f))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                listOf(
                                    BillFrequency.MONTHLY to "Monthly",
                                    BillFrequency.BI_WEEKLY to "Every 2 Wks",
                                    BillFrequency.WEEKLY to "Weekly"
                                ).forEach { (code, label) ->
                                    val chosen = billFrequency == code
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (chosen) MintAccent else Color.Transparent)
                                            .clickable { billFrequency = code }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (chosen) MintOnAccent else Color.White
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(NavyTrack.copy(alpha = 0.55f))
                                    .clickable { showDatePicker = true }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = if (billFrequency == BillFrequency.MONTHLY) "Due Day ($monthName)" else "Start / Next Payment Date",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyTextMuted
                                    )
                                    Text(
                                        text = selectedDate.format(DateTimeFormatter.ofPattern("MMM d, yyyy")),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MintAccent
                                    )
                                }
                                Icon(Lucide.Calendar, contentDescription = "Pick Date", tint = MintAccent, modifier = Modifier.size(18.dp))
                            }

                            if (previewOccurrences.isNotEmpty() && enteredAmt > 0.0) {
                                val datesStr = previewOccurrences.joinToString(", ") { it.date.format(DateTimeFormatter.ofPattern("MMM d")) }
                                Text(
                                    text = "$monthShort: ${previewOccurrences.size} payment${if (previewOccurrences.size == 1) "" else "s"} ($datesStr) = \$${"%,.2f".format(computedMonthlyTotal)}/mo",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MintAccent
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        onConfirm(
                            name,
                            computedMonthlyTotal,
                            if (isRecurring) selectedDate.dayOfMonth else null,
                            if (isRecurring) billFrequency else BillFrequency.MONTHLY,
                            if (isRecurring && (billFrequency == BillFrequency.BI_WEEKLY || billFrequency == BillFrequency.WEEKLY)) selectedDate.toString() else "",
                            "",
                            if (isRecurring) enteredAmt else 0.0
                        )
                    },
                    enabled = isFormValid,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintAccent,
                        contentColor = MintOnAccent
                    )
                ) {
                    Text(if (targetItem != null) "Update Item" else "Save Item", fontWeight = FontWeight.ExtraBold)
                }

                if (targetItem != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Lucide.Trash2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Delete Item")
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        val selectedMillis = datePickerState.selectedDateMillis
                        if (selectedMillis != null) {
                            selectedDate = Instant.ofEpochMilli(selectedMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                        }
                        showDatePicker = false
                    }) { Text("OK") }
                },
                dismissButton = {
                    TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
                }
            ) {
                KeepWhiteStatusBarIcons()
                DatePicker(state = datePickerState)
            }
        }
    }
}
