package com.henry.budgetmvp.ui.components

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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.BudgetCategory
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.TransactionType
import com.henry.budgetmvp.ui.theme.CoralSoft
import com.henry.budgetmvp.ui.theme.KeepWhiteStatusBarIcons
import com.henry.budgetmvp.ui.theme.MintAccent
import com.henry.budgetmvp.ui.theme.MintOnAccent
import com.henry.budgetmvp.ui.theme.NavyCardBorder
import com.henry.budgetmvp.ui.theme.NavyCardGlow
import com.henry.budgetmvp.ui.theme.NavyCardSurface
import com.henry.budgetmvp.ui.theme.NavyHeader
import com.henry.budgetmvp.ui.theme.NavyTextMuted
import com.henry.budgetmvp.ui.theme.NavyTrack
import com.henry.budgetmvp.ui.theme.StatusAmber
import com.henry.budgetmvp.ui.theme.budgetModalBottomSheetProperties
import com.henry.budgetmvp.util.ReceiptScanner
import com.henry.budgetmvp.util.ThousandsSeparatorTransformation
import com.henry.budgetmvp.util.formatIsoDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionPage(
    categoriesWithItems: List<CategoryWithItems>,
    incomeStreams: List<com.henry.budgetmvp.data.IncomeStream>,
    onConfirm: (TransactionType, Double, String, String, String, String?, String?) -> Unit
) {
    var type by remember { mutableStateOf(TransactionType.EXPENSE) }
    var amount by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var selectedItemId by remember { mutableStateOf<String?>(null) }
    var selectedIncomeStreamId by remember { mutableStateOf<String?>(null) }
    var selectedDateIso by remember { mutableStateOf(LocalDate.now().toString()) }
    var showDatePicker by remember { mutableStateOf(false) }

    var categoryExpanded by remember { mutableStateOf(false) }
    var itemExpanded by remember { mutableStateOf(false) }
    var incomeSourceExpanded by remember { mutableStateOf(false) }
    var showEnvelopePicker by remember { mutableStateOf(false) }

    var selectedCategory by remember { mutableStateOf<CategoryWithItems?>(null) }

    val focusManager = LocalFocusManager.current
    val commaTransformation = remember { ThousandsSeparatorTransformation() }

    val isFormValid by remember {
        derivedStateOf {
            val amountValue = amount.toDoubleOrNull() ?: 0.0
            amountValue > 0 && (
                (type == TransactionType.EXPENSE && selectedItemId != null) || 
                (type == TransactionType.INCOME && selectedIncomeStreamId != null)
            )
        }
    }

    val displayDateStr = remember(selectedDateIso) {
        try {
            LocalDate.parse(selectedDateIso).format(DateTimeFormatter.ofPattern("MMM dd, yyyy"))
        } catch (e: Exception) {
            selectedDateIso
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 170.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            text = "Record Transaction",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Type Toggle
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = type == TransactionType.EXPENSE,
                        onClick = { type = TransactionType.EXPENSE },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primary,
                            activeContentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text("Expense")
                    }
                    SegmentedButton(
                        selected = type == TransactionType.INCOME,
                        onClick = { type = TransactionType.INCOME },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primary,
                            activeContentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text("Income")
                    }
                }

                OutlinedTextField(
                    value = amount,
                    onValueChange = { input ->
                        if (input.count { it == '.' } <= 1 && (input.all { it.isDigit() || it == '.' })) {
                            amount = input
                        }
                    },
                    label = { Text("Amount") },
                    placeholder = { Text("$0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
                    visualTransformation = commaTransformation,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = displayDateStr,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Transaction Date") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(modifier = Modifier.matchParentSize().clickable { focusManager.clearFocus(); showDatePicker = true })
                }

                if (type == TransactionType.EXPENSE) {
                    OutlinedTextField(
                        value = merchant,
                        onValueChange = { merchant = it },
                        label = { Text("Merchant") },
                        placeholder = { Text("e.g., Walmart, Amazon") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Next,
                            capitalization = KeyboardCapitalization.Words
                        ),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
                        singleLine = true
                    )
                }

                if (type == TransactionType.INCOME) {
                    ExposedDropdownMenuBox(
                        expanded = incomeSourceExpanded,
                        onExpandedChange = { incomeSourceExpanded = it }
                    ) {
                        val selectedSource = incomeStreams.find { it.id == selectedIncomeStreamId }
                        OutlinedTextField(
                            value = selectedSource?.sourceName ?: "Select Income Source",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Income Source") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = incomeSourceExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = incomeSourceExpanded,
                            onDismissRequest = { incomeSourceExpanded = false }
                        ) {
                            incomeStreams.forEach { stream ->
                                DropdownMenuItem(
                                    text = { Text(stream.sourceName) },
                                    onClick = {
                                        selectedIncomeStreamId = stream.id
                                        merchant = stream.sourceName // Set merchant to source name for display
                                        incomeSourceExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (type == TransactionType.EXPENSE) {
                    // Category Selector
                    ExposedDropdownMenuBox(
                        expanded = categoryExpanded,
                        onExpandedChange = { categoryExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = selectedCategory?.category?.name ?: "Select Category",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Category") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = categoryExpanded,
                            onDismissRequest = { categoryExpanded = false }
                        ) {
                            categoriesWithItems.forEach { catWithItems ->
                                DropdownMenuItem(
                                    text = { Text(catWithItems.category.name) },
                                    onClick = {
                                        selectedCategory = catWithItems
                                        selectedItemId = null
                                        categoryExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // Item Selector
                    if (selectedCategory != null) {
                        ExposedDropdownMenuBox(
                            expanded = itemExpanded,
                            onExpandedChange = { itemExpanded = it }
                        ) {
                            val selectedItem = selectedCategory?.items?.find { it.id == selectedItemId }
                            OutlinedTextField(
                                value = selectedItem?.name ?: "Select Item",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Item") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = itemExpanded) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = itemExpanded,
                                onDismissRequest = { itemExpanded = false }
                            ) {
                                selectedCategory?.items?.forEach { item ->
                                    DropdownMenuItem(
                                        text = { Text(item.name) },
                                        onClick = {
                                            selectedItemId = item.id
                                            itemExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Done,
                        capitalization = KeyboardCapitalization.Sentences
                    ),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    singleLine = true
                )
            }
        }

        Button(
            onClick = {
                onConfirm(
                    type,
                    amount.toDoubleOrNull() ?: 0.0,
                    selectedDateIso,
                    merchant,
                    note,
                    selectedItemId,
                    selectedIncomeStreamId
                )
                // Reset form
                amount = ""
                merchant = ""
                note = ""
                selectedItemId = null
                selectedIncomeStreamId = null
                selectedCategory = null
                selectedDateIso = LocalDate.now().toString()
            },
            enabled = isFormValid,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
        ) {
            Text("SAVE TRANSACTION", fontWeight = FontWeight.Bold)
        }

        if (showDatePicker) {
            val datePickerState = rememberDatePickerState(
                initialSelectedDateMillis = try {
                    LocalDate.parse(selectedDateIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                } catch (e: Exception) {
                    System.currentTimeMillis()
                }
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                DatePickerDialog(
                    onDismissRequest = { showDatePicker = false },
                    confirmButton = {
                        TextButton(onClick = {
                            datePickerState.selectedDateMillis?.let {
                                selectedDateIso = Instant.ofEpochMilli(it).atZone(ZoneId.of("UTC")).toLocalDate().toString()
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
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEntrySheet(
    targetTransaction: BudgetTransaction? = null,
    isExistingTransaction: Boolean = targetTransaction != null,
    categoriesWithItems: List<CategoryWithItems>,
    incomeStreams: List<com.henry.budgetmvp.data.IncomeStream>,
    allTransactions: List<BudgetTransaction> = emptyList(),
    onCreateCategoryAndItem: ((
        existingCategoryId: String?,
        newCategoryName: String,
        itemName: String,
        plannedAmount: Double,
        onCreated: (BudgetCategory, EnvelopeItem) -> Unit
    ) -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (TransactionType, Double, String, String, String, String?, String?) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var type by remember { mutableStateOf(targetTransaction?.type ?: TransactionType.EXPENSE) }
    var amount by remember {
        mutableStateOf(
            if (targetTransaction != null && targetTransaction.amount > 0.0) targetTransaction.amount.toString() else ""
        )
    }
    var merchant by remember { mutableStateOf(targetTransaction?.merchant ?: "") }
    var note by remember { mutableStateOf(targetTransaction?.note ?: "") }
    var selectedItemId by remember { mutableStateOf(targetTransaction?.itemId) }
    var selectedIncomeStreamId by remember { mutableStateOf(targetTransaction?.incomeStreamId) }
    var selectedDateIso by remember { mutableStateOf(targetTransaction?.date ?: LocalDate.now().toString()) }
    var showDatePicker by remember { mutableStateOf(false) }

    var categoryExpanded by remember { mutableStateOf(false) }
    var itemExpanded by remember { mutableStateOf(false) }
    var incomeSourceExpanded by remember { mutableStateOf(false) }
    var showEnvelopePicker by remember { mutableStateOf(false) }
    var showQuickCreateDialog by remember { mutableStateOf(false) }
    var quickCreatePrefillCategoryId by remember { mutableStateOf<String?>(null) }
    var quickCreatePrefillItemName by remember { mutableStateOf("") }
    var newlyCreatedEnvelopeDisplay by remember { mutableStateOf<Pair<String, String>?>(null) }
    
    var selectedCategory by remember { 
        mutableStateOf(
            if (targetTransaction?.itemId != null) {
                categoriesWithItems.find { cat -> cat.items.any { it.id == targetTransaction.itemId } }
            } else null
        )
    }

    val merchantCategoryMap = remember(allTransactions) {
        allTransactions.asSequence()
            .filter { it.type == TransactionType.EXPENSE && it.merchant.isNotBlank() && !it.itemId.isNullOrBlank() }
            .groupBy { it.merchant.trim().lowercase() }
            .mapValues { (_, txs) -> txs.last().itemId!! }
    }

    var isAutoCategorized by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    // On-device ML Kit Receipt Scanner state
    val context = LocalContext.current
    var isScanningReceipt by remember { mutableStateOf(false) }
    var receiptScanMessage by remember { mutableStateOf<String?>(null) }
    var receiptScanIsError by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    fun processReceiptUri(uri: Uri) {
        isScanningReceipt = true
        receiptScanMessage = null
        receiptScanIsError = false
        ReceiptScanner.scanReceiptUri(
            context = context,
            uri = uri,
            onResult = { parsed ->
                isScanningReceipt = false
                val detectedFields = mutableListOf<String>()
                parsed.amount?.let { detectedAmount ->
                    amount = "%.2f".format(detectedAmount)
                    detectedFields.add("$$amount")
                }
                parsed.merchant?.let { detectedMerchant ->
                    merchant = detectedMerchant
                    detectedFields.add(detectedMerchant)
                    val trimmed = detectedMerchant.trim().lowercase()
                    var matchedItemId = merchantCategoryMap[trimmed]
                    if (matchedItemId == null && trimmed.isNotBlank()) {
                        matchedItemId = categoriesWithItems.flatMap { it.items }
                            .find { it.name.trim().lowercase() == trimmed }?.id
                    }
                    if (matchedItemId != null) {
                        val cat = categoriesWithItems.find { c -> c.items.any { it.id == matchedItemId } }
                        if (cat != null) {
                            selectedCategory = cat
                            selectedItemId = matchedItemId
                            isAutoCategorized = true
                        }
                    }
                }
                parsed.dateIso?.let { detectedDate ->
                    selectedDateIso = detectedDate
                    detectedFields.add(detectedDate)
                }

                if (detectedFields.isEmpty()) {
                    receiptScanIsError = true
                    receiptScanMessage = "Receipt read, but no total or merchant was recognized. Please enter manually."
                } else {
                    receiptScanIsError = false
                    receiptScanMessage = "Auto-filled from receipt: ${detectedFields.joinToString(" • ")}"
                }
            },
            onError = { err ->
                isScanningReceipt = false
                receiptScanIsError = true
                receiptScanMessage = err
            }
        )
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            processReceiptUri(uri)
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            processReceiptUri(uri)
        }
    }

    val typedAmount = amount.toDoubleOrNull() ?: 0.0

    val possibleDuplicateTx = remember(typedAmount, merchant, selectedDateIso, allTransactions, targetTransaction) {
        if (typedAmount <= 0 || merchant.isBlank()) null else {
            allTransactions.find { tx ->
                tx.id != targetTransaction?.id &&
                tx.amount == typedAmount &&
                tx.date == selectedDateIso &&
                tx.merchant.equals(merchant.trim(), ignoreCase = true)
            }
        }
    }

    val focusManager = LocalFocusManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val commaTransformation = remember { ThousandsSeparatorTransformation() }

    val isFormValid by remember {
        derivedStateOf {
            val amountValue = amount.toDoubleOrNull() ?: 0.0
            amountValue > 0
        }
    }

    val displayDateStr = remember(selectedDateIso) {
        try {
            LocalDate.parse(selectedDateIso).format(DateTimeFormatter.ofPattern("MMM dd, yyyy"))
        } catch (e: Exception) {
            selectedDateIso
        }
    }

    val isExpense = type == TransactionType.EXPENSE
    val typeAccent = if (isExpense) CoralSoft else MintAccent

    val navyFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = typeAccent,
        unfocusedBorderColor = NavyCardBorder,
        focusedContainerColor = NavyHeader,
        unfocusedContainerColor = NavyHeader,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedLabelColor = typeAccent,
        unfocusedLabelColor = NavyTextMuted,
        focusedPlaceholderColor = NavyTextMuted.copy(alpha = 0.65f),
        unfocusedPlaceholderColor = NavyTextMuted.copy(alpha = 0.65f),
        focusedLeadingIconColor = typeAccent,
        unfocusedLeadingIconColor = NavyTextMuted,
        focusedTrailingIconColor = Color.White,
        unfocusedTrailingIconColor = NavyTextMuted,
        cursorColor = typeAccent
    )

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
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Drag Handle Pill
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f))
                        .align(Alignment.CenterHorizontally)
                )

                // 1. Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(typeAccent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isExpense) Lucide.ArrowUpRight else Lucide.ArrowDownLeft,
                                contentDescription = null,
                                tint = typeAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isExistingTransaction) "Edit Transaction" else "Add Transaction",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isExpense) "Track spending against an envelope" else "Log a deposit to an income source",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = NavyCardSurface,
                        border = BorderStroke(1.dp, NavyCardBorder),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Lucide.X,
                                contentDescription = "Close",
                                tint = NavyTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // 2. Midnight Navy Segmented Type Toggle
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = NavyCardSurface,
                    border = BorderStroke(1.dp, NavyCardBorder)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = {
                                type = TransactionType.EXPENSE
                                selectedIncomeStreamId = null
                            },
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = if (isExpense) CoralSoft else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Lucide.ArrowUpRight,
                                    contentDescription = null,
                                    tint = if (isExpense) MintOnAccent else NavyTextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Expense",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isExpense) MintOnAccent else NavyTextMuted
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                type = TransactionType.INCOME
                                selectedItemId = null
                                selectedCategory = null
                            },
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = if (!isExpense) MintAccent else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Lucide.ArrowDownLeft,
                                    contentDescription = null,
                                    tint = if (!isExpense) MintOnAccent else NavyTextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Income",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (!isExpense) MintOnAccent else NavyTextMuted
                                )
                            }
                        }
                    }
                }

                // 3. Hero Midnight Navy Amount & Date Card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(NavyCardGlow, NavyCardSurface),
                                center = Offset(440f, 90f),
                                radius = 580f
                            )
                        )
                        .border(1.dp, NavyCardBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isExpense) "EXPENSE AMOUNT" else "INCOME AMOUNT",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.Bold,
                                color = NavyTextMuted,
                                letterSpacing = 0.8.sp
                            )

                            Surface(
                                onClick = {
                                    focusManager.clearFocus()
                                    showDatePicker = true
                                },
                                shape = RoundedCornerShape(50),
                                color = NavyTrack.copy(alpha = 0.85f),
                                border = BorderStroke(1.dp, NavyCardBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Lucide.Calendar,
                                        contentDescription = "Transaction Date",
                                        tint = MintAccent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = displayDateStr,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isExpense) "-$" else "+$",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black,
                                color = typeAccent
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (amount.isEmpty()) {
                                    Text(
                                        text = "0.00",
                                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp),
                                        fontWeight = FontWeight.Black,
                                        color = NavyTextMuted.copy(alpha = 0.4f)
                                    )
                                }
                                BasicTextField(
                                    value = amount,
                                    onValueChange = { input ->
                                        if (input.count { it == '.' } <= 1 && (input.all { it.isDigit() || it == '.' })) {
                                            amount = input
                                        }
                                    },
                                    textStyle = TextStyle(
                                        color = Color.White,
                                        fontSize = 32.sp,
                                        fontWeight = FontWeight.Black
                                    ),
                                    cursorBrush = SolidColor(typeAccent),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal,
                                        imeAction = ImeAction.Next
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }
                                    ),
                                    visualTransformation = commaTransformation,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // 4. Midnight Navy Receipt Scanner Card (Expenses)
                if (isExpense) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = NavyCardSurface,
                        border = BorderStroke(1.dp, NavyCardBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(MintAccent.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Lucide.ScanLine,
                                            contentDescription = null,
                                            tint = MintAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "Scan Receipt",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "On-device auto-fill",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NavyTextMuted
                                        )
                                    }
                                }

                                if (isScanningReceipt) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp,
                                        color = MintAccent
                                    )
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilledTonalButton(
                                            onClick = {
                                                focusManager.clearFocus()
                                                try {
                                                    val uri = ReceiptScanner.createTempReceiptUri(context)
                                                    pendingCameraUri = uri
                                                    cameraLauncher.launch(uri)
                                                } catch (e: Exception) {
                                                    receiptScanIsError = true
                                                    receiptScanMessage = e.localizedMessage ?: "Camera unavailable"
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.height(34.dp),
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = MintAccent,
                                                contentColor = MintOnAccent
                                            )
                                        ) {
                                            Icon(Lucide.Camera, contentDescription = "Camera", modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Camera", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                focusManager.clearFocus()
                                                galleryLauncher.launch("image/*")
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.height(34.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = NavyTrack.copy(alpha = 0.6f),
                                                contentColor = Color.White
                                            ),
                                            border = BorderStroke(1.dp, NavyCardBorder)
                                        ) {
                                            Icon(Lucide.Image, contentDescription = "Gallery", tint = MintAccent, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Photo", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White)
                                        }
                                    }
                                }
                            }

                            if (receiptScanMessage != null) {
                                val msgColor = if (receiptScanIsError) StatusAmber else MintAccent
                                Surface(
                                    color = msgColor.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (receiptScanIsError) Lucide.CircleAlert else Lucide.CircleCheck,
                                            contentDescription = null,
                                            tint = msgColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = receiptScanMessage!!,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = msgColor
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Midnight Navy Transaction Details Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = NavyCardSurface,
                    border = BorderStroke(1.dp, NavyCardBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "DETAILS",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = NavyTextMuted,
                            letterSpacing = 0.8.sp
                        )

                        if (isExpense) {
                            OutlinedTextField(
                                value = merchant,
                                onValueChange = { input ->
                                    merchant = input
                                    val trimmed = input.trim().lowercase()
                                    var matchedItemId = merchantCategoryMap[trimmed]
                                    if (matchedItemId == null && trimmed.isNotBlank()) {
                                        matchedItemId = categoriesWithItems.flatMap { it.items }.find { it.name.trim().lowercase() == trimmed }?.id
                                    }
                                    if (matchedItemId != null) {
                                        val cat = categoriesWithItems.find { c -> c.items.any { it.id == matchedItemId } }
                                        if (cat != null) {
                                            selectedCategory = cat
                                            selectedItemId = matchedItemId
                                            isAutoCategorized = true
                                        }
                                    }
                                },
                                label = { Text("Merchant") },
                                placeholder = { Text("e.g., Walmart, Amazon") },
                                leadingIcon = {
                                    Icon(Lucide.Store, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = navyFieldColors,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Next,
                                    capitalization = KeyboardCapitalization.Words
                                ),
                                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
                                singleLine = true
                            )

                            if (isAutoCategorized && selectedCategory != null) {
                                Surface(
                                    color = MintAccent.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.35f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Lucide.Sparkles, contentDescription = null, tint = MintAccent, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Auto-matched envelope: ${selectedCategory?.category?.name ?: ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MintAccent,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Single-step Searchable Envelope Picker Trigger
                            val selectedItem = remember(selectedItemId, categoriesWithItems) {
                                categoriesWithItems.flatMap { it.items }.find { it.id == selectedItemId }
                            }
                            val selectedParentCategory = remember(selectedItem, categoriesWithItems) {
                                selectedItem?.let { item ->
                                    categoriesWithItems.find { it.category.id == item.categoryId }?.category?.name
                                }
                            }
                            val resolvedEnvelopeName = when {
                                selectedItem != null -> selectedItem.name
                                selectedItemId != null && newlyCreatedEnvelopeDisplay != null -> newlyCreatedEnvelopeDisplay!!.first
                                else -> "Uncategorized (Assign Later)"
                            }
                            val resolvedCategorySubtitle = when {
                                selectedItem != null -> selectedParentCategory ?: "Budget Envelope"
                                selectedItemId != null && newlyCreatedEnvelopeDisplay != null -> newlyCreatedEnvelopeDisplay!!.second
                                else -> "Tap to choose an envelope"
                            }
                            val hasSelectedEnvelope = selectedItem != null || (selectedItemId != null && newlyCreatedEnvelopeDisplay != null)

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    onClick = {
                                        focusManager.clearFocus()
                                        showEnvelopePicker = true
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = NavyHeader,
                                    border = BorderStroke(
                                        1.dp,
                                        if (hasSelectedEnvelope) MintAccent.copy(alpha = 0.55f) else NavyCardBorder
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        when {
                                                            selectedItem?.rollover == true -> Color(0xFF0D9488).copy(alpha = 0.18f)
                                                            selectedItem?.favorite == true -> StatusAmber.copy(alpha = 0.18f)
                                                            hasSelectedEnvelope -> MintAccent.copy(alpha = 0.16f)
                                                            else -> NavyTrack.copy(alpha = 0.7f)
                                                        }
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = when {
                                                        selectedItem?.rollover == true -> Lucide.PiggyBank
                                                        selectedItem?.favorite == true -> Lucide.Star
                                                        else -> Lucide.Wallet
                                                    },
                                                    contentDescription = null,
                                                    tint = when {
                                                        selectedItem?.rollover == true -> Color(0xFF2DD4BF)
                                                        selectedItem?.favorite == true -> StatusAmber
                                                        hasSelectedEnvelope -> MintAccent
                                                        else -> NavyTextMuted
                                                    },
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = resolvedEnvelopeName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (hasSelectedEnvelope) Color.White else NavyTextMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = resolvedCategorySubtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (hasSelectedEnvelope) MintAccent else NavyTextMuted.copy(alpha = 0.75f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = Lucide.ChevronRight,
                                            contentDescription = "Pick Envelope",
                                            tint = NavyTextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                if (onCreateCategoryAndItem != null) {
                                    Surface(
                                        onClick = {
                                            focusManager.clearFocus()
                                            quickCreatePrefillCategoryId = selectedCategory?.category?.id
                                            quickCreatePrefillItemName = if (selectedItemId == null && merchant.isNotBlank()) merchant else ""
                                            showQuickCreateDialog = true
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (!hasSelectedEnvelope) MintAccent.copy(alpha = 0.12f) else NavyHeader.copy(alpha = 0.7f),
                                        border = BorderStroke(
                                            1.dp,
                                            if (!hasSelectedEnvelope) MintAccent.copy(alpha = 0.45f) else NavyCardBorder
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                Icon(
                                                    imageVector = Lucide.FolderPlus,
                                                    contentDescription = null,
                                                    tint = MintAccent,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = if (!hasSelectedEnvelope) {
                                                        "No matching envelope? Create category & item"
                                                    } else {
                                                        "Create a new category or item"
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Icon(
                                                imageVector = Lucide.Plus,
                                                contentDescription = "Create",
                                                tint = MintAccent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            ExposedDropdownMenuBox(
                                expanded = incomeSourceExpanded,
                                onExpandedChange = { incomeSourceExpanded = it }
                            ) {
                                val selectedSource = incomeStreams.find { it.id == selectedIncomeStreamId }
                                OutlinedTextField(
                                    value = selectedSource?.sourceName ?: "Select Income Source",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Income Source") },
                                    leadingIcon = {
                                        Icon(Lucide.Banknote, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = incomeSourceExpanded) },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = navyFieldColors,
                                    modifier = Modifier
                                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true)
                                        .fillMaxWidth()
                                )
                                ExposedDropdownMenu(
                                    expanded = incomeSourceExpanded,
                                    onDismissRequest = { incomeSourceExpanded = false },
                                    containerColor = NavyHeader
                                ) {
                                    incomeStreams.forEach { stream ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stream.sourceName,
                                                    color = Color.White,
                                                    fontWeight = if (stream.id == selectedIncomeStreamId) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (stream.payScheduleType == "IRREGULAR") Lucide.Briefcase else Lucide.Banknote,
                                                    contentDescription = null,
                                                    tint = MintAccent,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            onClick = {
                                                selectedIncomeStreamId = stream.id
                                                merchant = stream.sourceName
                                                incomeSourceExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text("Note (Optional)") },
                            placeholder = { Text("Add a quick memo...") },
                            leadingIcon = {
                                Icon(Lucide.FileText, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = navyFieldColors,
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Done,
                                capitalization = KeyboardCapitalization.Sentences
                            ),
                            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                            singleLine = true
                        )
                    }
                }

                // 6. Potential Duplicate Warning
                if (possibleDuplicateTx != null) {
                    Surface(
                        color = StatusAmber.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Lucide.TriangleAlert,
                                contentDescription = "Possible Duplicate",
                                tint = StatusAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Potential Duplicate Transaction",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusAmber
                                )
                                Text(
                                    text = "You already logged $${"%,.2f".format(possibleDuplicateTx.amount)} at '${possibleDuplicateTx.merchant}' on ${displayDateStr}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 7. Primary Save CTA Button
                Button(
                    onClick = {
                        if (isSubmitting) return@Button
                        isSubmitting = true
                        val finalMerchant = if (type == TransactionType.EXPENSE && merchant.isBlank()) "Quick Expense" else merchant
                        onConfirm(
                            type,
                            amount.toDoubleOrNull() ?: 0.0,
                            selectedDateIso,
                            finalMerchant,
                            note,
                            if (type == TransactionType.EXPENSE) selectedItemId else null,
                            if (type == TransactionType.INCOME) selectedIncomeStreamId else null
                        )
                    },
                    enabled = isFormValid && !isSubmitting,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintAccent,
                        contentColor = MintOnAccent,
                        disabledContainerColor = NavyTrack,
                        disabledContentColor = NavyTextMuted
                    )
                ) {
                    Icon(
                        imageVector = Lucide.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isExistingTransaction) "Update Transaction" else "Save Transaction",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                if (isExistingTransaction && onDelete != null) {
                    Surface(
                        onClick = onDelete,
                        shape = RoundedCornerShape(14.dp),
                        color = CoralSoft.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, CoralSoft.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Lucide.Trash2,
                                contentDescription = null,
                                tint = CoralSoft,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Delete Transaction",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = CoralSoft
                            )
                        }
                    }
                }
            }

            if (showEnvelopePicker) {
                EnvelopePickerSheet(
                    categoriesWithItems = categoriesWithItems,
                    selectedItemId = selectedItemId,
                    onRequestCreateNew = if (onCreateCategoryAndItem != null) {
                        { prefillCategoryId, prefillItemName ->
                            showEnvelopePicker = false
                            quickCreatePrefillCategoryId = prefillCategoryId
                            quickCreatePrefillItemName = prefillItemName.ifBlank {
                                if (selectedItemId == null && merchant.isNotBlank()) merchant else ""
                            }
                            showQuickCreateDialog = true
                        }
                    } else null,
                    onDismiss = { showEnvelopePicker = false },
                    onSelect = { cat, item ->
                        selectedCategory = cat
                        selectedItemId = item?.id
                        newlyCreatedEnvelopeDisplay = null
                        isAutoCategorized = false
                        showEnvelopePicker = false
                    }
                )
            }

            if (showQuickCreateDialog && onCreateCategoryAndItem != null) {
                QuickCreateEnvelopeDialog(
                    categoriesWithItems = categoriesWithItems,
                    initialCategoryId = quickCreatePrefillCategoryId,
                    initialItemName = quickCreatePrefillItemName,
                    suggestedPlannedAmount = amount.toDoubleOrNull()?.takeIf { it > 0.0 },
                    onDismiss = { showQuickCreateDialog = false },
                    onConfirmCreate = { existingCategoryId, newCategoryName, itemName, plannedAmount ->
                        onCreateCategoryAndItem(
                            existingCategoryId,
                            newCategoryName,
                            itemName,
                            plannedAmount
                        ) { createdCat, createdItem ->
                            selectedCategory = CategoryWithItems(createdCat, listOf(createdItem))
                            selectedItemId = createdItem.id
                            newlyCreatedEnvelopeDisplay = createdItem.name to createdCat.name
                            isAutoCategorized = false
                        }
                        showQuickCreateDialog = false
                    }
                )
            }

            if (showDatePicker) {
                val datePickerState = rememberDatePickerState(
                    initialSelectedDateMillis = try {
                        LocalDate.parse(selectedDateIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    } catch (e: Exception) {
                        System.currentTimeMillis()
                    }
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    DatePickerDialog(
                        onDismissRequest = { showDatePicker = false },
                        confirmButton = {
                            TextButton(onClick = {
                                datePickerState.selectedDateMillis?.let {
                                    selectedDateIso = Instant.ofEpochMilli(it).atZone(ZoneId.of("UTC")).toLocalDate().toString()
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
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnvelopePickerSheet(
    categoriesWithItems: List<CategoryWithItems>,
    selectedItemId: String?,
    onRequestCreateNew: ((prefillCategoryId: String?, prefillItemName: String) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSelect: (CategoryWithItems?, com.henry.budgetmvp.data.EnvelopeItem?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }

    val favoriteEntries = remember(categoriesWithItems, query) {
        categoriesWithItems.flatMap { cat ->
            cat.items.filter { item ->
                item.favorite && (
                    query.isBlank() ||
                    item.name.contains(query, ignoreCase = true) ||
                    cat.category.name.contains(query, ignoreCase = true)
                )
            }.map { cat to it }
        }
    }

    val filteredCategories = remember(categoriesWithItems, query) {
        if (query.isBlank()) categoriesWithItems
        else categoriesWithItems.mapNotNull { cat ->
            val catMatches = cat.category.name.contains(query, ignoreCase = true)
            val matchingItems = if (catMatches) cat.items else cat.items.filter { it.name.contains(query, ignoreCase = true) }
            if (!catMatches && matchingItems.isEmpty()) null else cat.copy(items = matchingItems)
        }
    }

    val searchFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MintAccent,
        unfocusedBorderColor = NavyCardBorder,
        focusedContainerColor = NavyCardSurface,
        unfocusedContainerColor = NavyCardSurface,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedPlaceholderColor = NavyTextMuted,
        unfocusedPlaceholderColor = NavyTextMuted,
        focusedLeadingIconColor = MintAccent,
        unfocusedLeadingIconColor = NavyTextMuted,
        focusedTrailingIconColor = Color.White,
        unfocusedTrailingIconColor = NavyTextMuted,
        cursorColor = MintAccent
    )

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
                    .fillMaxHeight(0.84f)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Drag Handle Pill
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f))
                        .align(Alignment.CenterHorizontally)
                )

                Spacer(modifier = Modifier.height(12.dp))

                // 1. Themed Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MintAccent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Lucide.Wallet,
                                contentDescription = null,
                                tint = MintAccent,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Select Envelope",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Assign this expense to a budget envelope",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = NavyCardSurface,
                        border = BorderStroke(1.dp, NavyCardBorder),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Lucide.X,
                                contentDescription = "Close",
                                tint = NavyTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 2. Midnight Navy Search Field
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search envelopes or categories...") },
                    leadingIcon = { Icon(Lucide.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (query.isNotBlank()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Lucide.X, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = searchFieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                // 3. Quick Create Card
                if (onRequestCreateNew != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                brush = Brush.radialGradient(
                                    colors = listOf(NavyCardGlow, NavyCardSurface),
                                    center = Offset(420f, 70f),
                                    radius = 520f
                                )
                            )
                            .border(1.dp, MintAccent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                            .clickable { onRequestCreateNew(null, query.trim()) }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MintAccent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Lucide.FolderPlus,
                                        contentDescription = null,
                                        tint = MintAccent,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (query.isNotBlank()) "Create \"${query.trim()}\"" else "Create New Category or Item",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Add to your budget and select right away",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyTextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MintAccent
                            ) {
                                Text(
                                    text = "+ New",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MintOnAccent,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    // Option to leave uncategorized
                    if (query.isBlank()) {
                        item(key = "uncategorized_opt") {
                            val isUncatSelected = selectedItemId == null
                            Surface(
                                onClick = { onSelect(null, null) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = NavyCardSurface,
                                border = BorderStroke(
                                    1.dp,
                                    if (isUncatSelected) MintAccent else NavyCardBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (isUncatSelected) MintAccent.copy(alpha = 0.08f) else Color.Transparent)
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(StatusAmber.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Lucide.CircleHelp,
                                                contentDescription = null,
                                                tint = StatusAmber,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = "Uncategorized (Assign Later)",
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = Color.White
                                            )
                                            Text(
                                                text = "Organize into an envelope later",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NavyTextMuted
                                            )
                                        }
                                    }
                                    if (isUncatSelected) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(MintAccent),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Lucide.Check,
                                                contentDescription = "Selected",
                                                tint = MintOnAccent,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Pinned Favorites group at top
                    if (favoriteEntries.isNotEmpty()) {
                        item(key = "favorites_header") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 2.dp)
                            ) {
                                Icon(Lucide.Star, contentDescription = null, tint = StatusAmber, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "FAVORITES",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.8.sp,
                                    color = StatusAmber
                                )
                            }
                        }
                        item(key = "favorites_card") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = NavyCardSurface,
                                border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.35f))
                            ) {
                                Column {
                                    favoriteEntries.forEachIndexed { index, (cat, item) ->
                                        val isSelected = item.id == selectedItemId
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(if (isSelected) MintAccent.copy(alpha = 0.12f) else Color.Transparent)
                                                .clickable { onSelect(cat, item) }
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(34.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (item.rollover) Color(0xFF0D9488).copy(alpha = 0.18f)
                                                            else StatusAmber.copy(alpha = 0.16f)
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = if (item.rollover) Lucide.PiggyBank else Lucide.Star,
                                                        contentDescription = null,
                                                        tint = if (item.rollover) Color(0xFF2DD4BF) else StatusAmber,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = item.name,
                                                        fontWeight = FontWeight.Bold,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = Color.White,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = cat.category.name,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = NavyTextMuted,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = NavyTrack.copy(alpha = 0.75f)
                                                ) {
                                                    Text(
                                                        text = "$${"%,.0f".format(item.targetAmount)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                                if (isSelected) {
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Box(
                                                        modifier = Modifier
                                                            .size(22.dp)
                                                            .clip(CircleShape)
                                                            .background(MintAccent),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = Lucide.Check,
                                                            contentDescription = "Selected",
                                                            tint = MintOnAccent,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (index < favoriteEntries.lastIndex) {
                                            HorizontalDivider(
                                                color = NavyCardBorder.copy(alpha = 0.65f),
                                                modifier = Modifier.padding(horizontal = 14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // All Categories & Envelopes (Grouped Midnight Navy Cards)
                    filteredCategories.forEach { cat ->
                        if (cat.items.isNotEmpty() || onRequestCreateNew != null) {
                            item(key = "cat_${cat.category.id}") {
                                Column(
                                    modifier = Modifier.padding(top = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(MintAccent)
                                            )
                                            Spacer(modifier = Modifier.width(7.dp))
                                            Text(
                                                text = cat.category.name.uppercase(),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = 0.8.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (onRequestCreateNew != null) {
                                            Surface(
                                                onClick = { onRequestCreateNew(cat.category.id, query.trim()) },
                                                shape = RoundedCornerShape(50),
                                                color = NavyCardSurface,
                                                border = BorderStroke(1.dp, NavyCardBorder)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = Lucide.Plus,
                                                        contentDescription = "Add item to ${cat.category.name}",
                                                        tint = MintAccent,
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = "Add Item",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (cat.items.isNotEmpty()) {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(16.dp),
                                            color = NavyCardSurface,
                                            border = BorderStroke(1.dp, NavyCardBorder)
                                        ) {
                                            Column {
                                                cat.items.forEachIndexed { index, item ->
                                                    val isSelected = item.id == selectedItemId
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .background(if (isSelected) MintAccent.copy(alpha = 0.12f) else Color.Transparent)
                                                            .clickable { onSelect(cat, item) }
                                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            modifier = Modifier.weight(1f).padding(end = 10.dp)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(32.dp)
                                                                    .clip(CircleShape)
                                                                    .background(
                                                                        when {
                                                                            item.rollover -> Color(0xFF0D9488).copy(alpha = 0.18f)
                                                                            isSelected -> MintAccent.copy(alpha = 0.2f)
                                                                            else -> NavyTrack.copy(alpha = 0.7f)
                                                                        }
                                                                    ),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(
                                                                    imageVector = if (item.rollover) Lucide.PiggyBank else Lucide.Wallet,
                                                                    contentDescription = null,
                                                                    tint = when {
                                                                        item.rollover -> Color(0xFF2DD4BF)
                                                                        isSelected -> MintAccent
                                                                        else -> NavyTextMuted
                                                                    },
                                                                    modifier = Modifier.size(15.dp)
                                                                )
                                                            }
                                                            Spacer(modifier = Modifier.width(12.dp))
                                                            Text(
                                                                text = item.name,
                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                color = Color.White,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Surface(
                                                                shape = RoundedCornerShape(8.dp),
                                                                color = NavyTrack.copy(alpha = 0.75f)
                                                            ) {
                                                                Text(
                                                                    text = "$${"%,.0f".format(item.targetAmount)}",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = if (isSelected) MintAccent else NavyTextMuted,
                                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                                )
                                                            }
                                                            if (isSelected) {
                                                                Spacer(modifier = Modifier.width(8.dp))
                                                                Box(
                                                                    modifier = Modifier
                                                                        .size(22.dp)
                                                                        .clip(CircleShape)
                                                                        .background(MintAccent),
                                                                    contentAlignment = Alignment.Center
                                                                ) {
                                                                    Icon(
                                                                        imageVector = Lucide.Check,
                                                                        contentDescription = "Selected",
                                                                        tint = MintOnAccent,
                                                                        modifier = Modifier.size(13.dp)
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                    if (index < cat.items.lastIndex) {
                                                        HorizontalDivider(
                                                            color = NavyCardBorder.copy(alpha = 0.65f),
                                                            modifier = Modifier.padding(horizontal = 14.dp)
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

                    // Empty search result state
                    if (query.isNotBlank() && filteredCategories.isEmpty() && favoriteEntries.isEmpty()) {
                        item(key = "empty_search") {
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = NavyCardSurface,
                                border = BorderStroke(1.dp, NavyCardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Lucide.SearchX,
                                        contentDescription = null,
                                        tint = NavyTextMuted,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Text(
                                        text = "No matching envelopes",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "Try another keyword or create \"${query.trim()}\" above",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NavyTextMuted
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickCreateEnvelopeDialog(
    categoriesWithItems: List<CategoryWithItems>,
    initialCategoryId: String?,
    initialItemName: String,
    suggestedPlannedAmount: Double?,
    onDismiss: () -> Unit,
    onConfirmCreate: (
        existingCategoryId: String?,
        newCategoryName: String,
        itemName: String,
        plannedAmount: Double
    ) -> Unit
) {
    val hasCategories = categoriesWithItems.isNotEmpty()
    var createNewCategory by remember(initialCategoryId, hasCategories) {
        mutableStateOf(!hasCategories || initialCategoryId == null)
    }
    var selectedExistingCategoryId by remember(initialCategoryId, categoriesWithItems) {
        mutableStateOf(
            initialCategoryId?.takeIf { id -> categoriesWithItems.any { it.category.id == id } }
                ?: categoriesWithItems.firstOrNull()?.category?.id
        )
    }
    var categoryDropdownExpanded by remember { mutableStateOf(false) }
    var newCategoryName by remember { mutableStateOf("") }
    var itemName by remember(initialItemName) { mutableStateOf(initialItemName) }
    var plannedAmountText by remember { mutableStateOf("") }

    val canSubmit = itemName.trim().isNotEmpty() && (
        if (createNewCategory) newCategoryName.trim().isNotEmpty()
        else !selectedExistingCategoryId.isNullOrBlank()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NavyCardSurface,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        icon = {
            Icon(
                imageVector = Lucide.FolderPlus,
                contentDescription = null,
                tint = MintAccent,
                modifier = Modifier.size(26.dp)
            )
        },
        title = {
            Text(
                text = "Create Budget Envelope",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        },
        text = {
            KeepWhiteStatusBarIcons()
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Add a category and item to your budget and attach it to this transaction right away.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NavyTextMuted
                )

                if (hasCategories) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(NavyTrack.copy(alpha = 0.7f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        val options = listOf(false to "Existing Category", true to "+ New Category")
                        options.forEach { (isNew, label) ->
                            val selected = createNewCategory == isNew
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) MintAccent else Color.Transparent)
                                    .clickable { createNewCategory = isNew }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                    color = if (selected) MintOnAccent else NavyTextMuted
                                )
                            }
                        }
                    }
                }

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MintAccent,
                    unfocusedBorderColor = NavyCardBorder,
                    focusedLabelColor = MintAccent,
                    unfocusedLabelColor = NavyTextMuted,
                    cursorColor = MintAccent
                )

                if (createNewCategory) {
                    OutlinedTextField(
                        value = newCategoryName,
                        onValueChange = { newCategoryName = it },
                        label = { Text("New Category Name") },
                        placeholder = { Text("e.g., Pets, Subscriptions, Auto", color = NavyTextMuted) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Next,
                            capitalization = KeyboardCapitalization.Words
                        ),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    val selectedCatName = categoriesWithItems
                        .find { it.category.id == selectedExistingCategoryId }
                        ?.category?.name ?: "Choose Category"
                    ExposedDropdownMenuBox(
                        expanded = categoryDropdownExpanded,
                        onExpandedChange = { categoryDropdownExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = selectedCatName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Category") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryDropdownExpanded) },
                            colors = fieldColors,
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = categoryDropdownExpanded,
                            onDismissRequest = { categoryDropdownExpanded = false },
                            containerColor = NavyHeader
                        ) {
                            categoriesWithItems.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat.category.name, color = Color.White) },
                                    onClick = {
                                        selectedExistingCategoryId = cat.category.id
                                        categoryDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = itemName,
                    onValueChange = { itemName = it },
                    label = { Text("Item / Envelope Name") },
                    placeholder = { Text("e.g., Vet Visit, Netflix, Gas", color = NavyTextMuted) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Next,
                        capitalization = KeyboardCapitalization.Words
                    ),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = plannedAmountText,
                    onValueChange = { input ->
                        if (input.count { it == '.' } <= 1 && input.all { it.isDigit() || it == '.' }) {
                            plannedAmountText = input
                        }
                    },
                    label = { Text("Monthly Planned Budget ($, Optional)") },
                    placeholder = {
                        Text(
                            text = if (suggestedPlannedAmount != null) "0.00 (tx is $${"%.2f".format(suggestedPlannedAmount)})" else "0.00",
                            color = NavyTextMuted
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmCreate(
                        if (createNewCategory) null else selectedExistingCategoryId,
                        newCategoryName.trim(),
                        itemName.trim(),
                        plannedAmountText.toDoubleOrNull() ?: 0.0
                    )
                },
                enabled = canSubmit,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MintAccent,
                    contentColor = MintOnAccent,
                    disabledContainerColor = NavyTrack,
                    disabledContentColor = NavyTextMuted
                )
            ) {
                Text("Create & Select", fontWeight = FontWeight.ExtraBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = NavyTextMuted)
            }
        }
    )
}
