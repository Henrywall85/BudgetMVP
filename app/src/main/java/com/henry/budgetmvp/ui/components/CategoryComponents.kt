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
import com.henry.budgetmvp.data.BudgetCategory
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.ui.theme.*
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
            val rem = plannedAmount - spentAmount
            val color = if (rem < -0.001) CoralSoft else MintAccent
            Triple("$${"%,.0f".format(rem)}", "remaining", color)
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

    // Due Date Logic
    val dueStatus = remember(item.dueDay, todayDay, spentAmount, goalAmount) {
        val dueDay = item.dueDay ?: return@remember null
        val daysUntil = dueDay - todayDay

        when {
            daysUntil < 0 && spentAmount < goalAmount -> "Overdue"
            daysUntil == 0 -> "Due Today"
            daysUntil in 1..5 -> "Due in ${daysUntil}d"
            else -> "Due ${dueDay}${getOrdinalSuffix(dueDay)}"
        }
    }

    val dueBadgeColor = when {
        dueStatus == "Overdue" || dueStatus == "Due Today" -> CoralSoft
        dueStatus?.startsWith("Due in") == true -> Color(0xFFFBBF24)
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
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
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
    currentDate: LocalDate = LocalDate.now(),
    onDismiss: () -> Unit,
    onSaveDueDay: (Int?) -> Unit,
    onDeleteDueDate: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedDueDay by remember { mutableIntStateOf(initialDueDay ?: 1) }

    var showCalendarPicker by remember { mutableStateOf(false) }

    val initialMillis = remember(currentDate, selectedDueDay) {
        val day = selectedDueDay.coerceIn(1, currentDate.lengthOfMonth())
        currentDate.withDayOfMonth(day)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        initialDisplayedMonthMillis = initialMillis
    )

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
        contentWindowInsets = { WindowInsets(0) }
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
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
                        text = "Due Date",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Lucide.X, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Grouped Settings Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        // Row 1: Date Picker Trigger
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCalendarPicker = true }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Date",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "$selectedDueDay$suffix",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF0284C7) // EveryDollar Blue
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Lucide.ChevronDown,
                                    contentDescription = "Select Date",
                                    tint = Color(0xFF0284C7),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Lucide.Repeat,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Repeats on this day each month when copied to a new budget.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))

                // Save Button
                Button(
                    onClick = {
                        onSaveDueDay(selectedDueDay)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A)) // Dark Navy
                ) {
                    Text(
                        text = "Save",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Delete Due Date Button
                TextButton(
                    onClick = {
                        onDeleteDueDate()
                        onDismiss()
                    }
                ) {
                    Text(
                        text = "Delete Due Date",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFDC2626)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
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
                            val localDate = Instant.ofEpochMilli(selectedMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            selectedDueDay = localDate.dayOfMonth
                        }
                        showCalendarPicker = false
                    }) { Text("OK") }
                },
                dismissButton = {
                    TextButton(onClick = { showCalendarPicker = false }) { Text("Cancel") }
                }
            ) {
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
        contentWindowInsets = { WindowInsets(0) }
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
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
                                    "$${"%,.2f".format(previewBalance)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    color = if (previewBalance < 0) Color(0xFFDC2626) else Color(0xFF0D9488)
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
        contentWindowInsets = { WindowInsets(0) }
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.8f)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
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
    unassignedFunds: Double = 0.0,
    currentDate: LocalDate = LocalDate.now(),
    onDismiss: () -> Unit,
    onEditItem: () -> Unit,
    onUpdateTargetAmount: (Double) -> Unit = {},
    onUpdateDueDay: (Int?) -> Unit = {},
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

    val dueDayText = remember(item.dueDay) {
        item.dueDay?.let { day ->
            val suffix = when {
                day in 11..13 -> "th"
                day % 10 == 1 -> "st"
                day % 10 == 2 -> "nd"
                day % 10 == 3 -> "rd"
                else -> "th"
            }
            "Day $day$suffix, repeats monthly"
        } ?: "No due date set"
    }

    // Real-time projected balance for the keyboard bar
    val newAmountTyped = textFieldValue.text.toDoubleOrNull() ?: 0.0
    val projectedUnassigned = unassignedFunds + (item.targetAmount - newAmountTyped)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = { WindowInsets(0) }
    ) {
        val view = LocalView.current
        SideEffect {
            val window = (view.context as? Activity)?.window
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            val targetWindow = dialogWindow ?: window
            targetWindow?.let { win ->
                WindowCompat.getInsetsController(win, view).isAppearanceLightStatusBars = false
            }
        }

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

                                // Row 2: Due Date
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showDueDateSheet = true }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(Lucide.Calendar, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Column {
                                            Text("Due Date", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                                            Text(dueDayText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Icon(Lucide.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                    text = "$${"%,.2f".format(projectedUnassigned)}",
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
                        currentDate = currentDate,
                        onDismiss = { showDueDateSheet = false },
                        onSaveDueDay = { newDay: Int? ->
                            onUpdateDueDay(newDay)
                        },
                        onDeleteDueDate = {
                            onUpdateDueDay(null)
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
        contentWindowInsets = { WindowInsets(0) }
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier.padding(16.dp).padding(bottom = 32.dp),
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
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (targetCategory != null) "Update Category" else "Save Category")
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
    onConfirm: (String, Double, Int?) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember { mutableStateOf(targetItem?.name ?: "") }
    var targetAmount by remember { mutableStateOf(targetItem?.targetAmount?.let { if (it == 0.0) "" else it.toString() } ?: "") }
    var selectedDueDay by remember { mutableStateOf(targetItem?.dueDay) }

    val isDuplicateName = remember(name, existingItems, targetItem) {
        val trimmed = name.trim()
        trimmed.isNotBlank() && existingItems.any {
            it.id != targetItem?.id && it.name.trim().equals(trimmed, ignoreCase = true)
        }
    }

    var showDatePicker by remember { mutableStateOf(false) }
    
    val initialMillis = remember(currentDate, selectedDueDay) {
        val day = (selectedDueDay ?: 1).coerceIn(1, currentDate.lengthOfMonth())
        currentDate.withDayOfMonth(day)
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
        contentWindowInsets = { WindowInsets(0) }
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = if (targetItem != null) "Edit Item ($monthShort)" else "Add New Item ($monthShort)",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Item Name (e.g., Rent, Groceries)") },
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
                    label = { Text("Planned Amount") },
                    placeholder = { Text("$0.00", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    visualTransformation = commaTransformation,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDatePicker = true }
                ) {
                    OutlinedTextField(
                        value = selectedDueDay?.let { "Day $it ($monthShort $it)" } ?: "",
                        onValueChange = { },
                        label = { Text("Due Date in $monthName") },
                        placeholder = { Text("Select due day", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)) },
                        readOnly = true,
                        enabled = false,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            disabledTextColor = MaterialTheme.colorScheme.onSurface,
                            disabledBorderColor = MaterialTheme.colorScheme.outline,
                            disabledPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            disabledSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        trailingIcon = {
                            IconButton(onClick = { showDatePicker = true }) {
                                Icon(Lucide.Calendar, contentDescription = "Select or Change Due Date")
                            }
                        },
                        supportingText = { Text("Recurring bill due day for $monthName") }
                    )
                }

                Button(
                    onClick = { 
                        onConfirm(
                            name, 
                            targetAmount.toDoubleOrNull() ?: 0.0,
                            selectedDueDay
                        ) 
                    },
                    enabled = isFormValid,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (targetItem != null) "Update Item" else "Save Item")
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
                            val localDate = Instant.ofEpochMilli(selectedMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            selectedDueDay = localDate.dayOfMonth
                        }
                        showDatePicker = false
                    }) { Text("OK") }
                },
                dismissButton = {
                    Row {
                        if (selectedDueDay != null) {
                            TextButton(onClick = {
                                selectedDueDay = null
                                showDatePicker = false
                            }) { Text("Clear Date") }
                        }
                        TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
                    }
                }
            ) {
                DatePicker(state = datePickerState)
            }
        }
    }
}
