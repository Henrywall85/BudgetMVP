package com.henry.budgetmvp.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.*
import com.henry.budgetmvp.ui.screens.parseStatementUri
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.util.BillScanSample
import com.henry.budgetmvp.util.DetectedRecurringBill
import com.henry.budgetmvp.util.RecurringBillDetector
import com.henry.budgetmvp.util.RecurringScanReport
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringBillScannerSheet(
    allTransactions: List<BudgetTransaction>,
    categoriesWithItems: List<CategoryWithItems>,
    payeeRules: List<PayeeRule>,
    onDismiss: () -> Unit,
    onApplySelectedBills: (List<DetectedRecurringBill>) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var isScanning by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var report by remember {
        mutableStateOf<RecurringScanReport?>(
            RecurringBillDetector.detectFromTransactions(
                transactions = allTransactions,
                categoriesWithItems = categoriesWithItems,
                payeeRules = payeeRules
            ).takeIf { it.bills.isNotEmpty() }
        )
    }

    val selectedKeys = remember(report) {
        mutableStateMapOf<String, Boolean>().apply {
            report?.bills?.forEach { bill ->
                // Pre-select fixed bills not yet tracked on Calendar
                put(bill.key, bill.isFixedAmount && !bill.alreadyHasDueDate)
            }
        }
    }

    // Per-bill overrides so users can rename generic labels (e.g. "Debit - EFT Withdrawal" -> "Mortgage")
    // or link directly to an existing Budget Item before tracking on Calendar.
    val editedBillsByKey = remember(report) {
        mutableStateMapOf<String, DetectedRecurringBill>()
    }
    var editingBill by remember { mutableStateOf<DetectedRecurringBill?>(null) }

    val allItemsList = remember(categoriesWithItems) {
        categoriesWithItems.flatMap { it.items }
    }

    val multiFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            isScanning = true
            scanError = null
            coroutineScope.launch {
                try {
                    val collectedSamples = mutableListOf<BillScanSample>()
                    for (uri in uris) {
                        val parsed = parseStatementUri(
                            context = context,
                            uri = uri,
                            existingTransactions = emptyList(),
                            envelopeItems = allItemsList,
                            categoriesWithItems = categoriesWithItems,
                            incomeStreams = emptyList(),
                            payeeRules = payeeRules
                        )
                        parsed.rows
                            .filter { it.type == TransactionType.EXPENSE && it.amount > 0.0 }
                            .forEach { row ->
                                collectedSamples.add(
                                    BillScanSample(
                                        date = row.date,
                                        merchant = row.rawBankMerchant.ifBlank { row.merchant },
                                        amount = row.amount
                                    )
                                )
                            }
                    }

                    if (collectedSamples.isEmpty()) {
                        scanError = "No expense rows could be read from the selected file(s)."
                    } else {
                        val fileWord = if (uris.size == 1) "1 statement file" else "${uris.size} statement files"
                        report = RecurringBillDetector.detect(
                            samples = collectedSamples,
                            categoriesWithItems = categoriesWithItems,
                            payeeRules = payeeRules,
                            sourceLabel = fileWord
                        )
                    }
                } catch (e: Exception) {
                    scanError = e.localizedMessage ?: "Could not scan the selected statement file(s)."
                } finally {
                    isScanning = false
                }
            }
        }
    }

    val selectedBills = remember(report, selectedKeys.toMap(), editedBillsByKey.toMap()) {
        report?.bills
            ?.filter { selectedKeys[it.key] == true }
            ?.map { editedBillsByKey[it.key] ?: it }
            .orEmpty()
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
                    .fillMaxHeight(0.88f)
                    .navigationBarsPadding()
            ) {
                // Midnight Navy Header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NavyHeader)
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Recurring Bill Scanner",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Surface(
                                color = MintAccent.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = "Read-Only • Zero Transactions Imported",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MintAccent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Lucide.X, contentDescription = "Close", tint = Color.White)
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Pick a multi-month CSV or multiple monthly PDF statements (e.g., last 3 months) to spot consistent bills and add their due dates to your Calendar — without importing any expenses.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Source Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (!isScanning) {
                                    multiFileLauncher.launch(arrayOf("application/pdf", "text/*", "application/csv", "*/*"))
                                }
                            },
                            enabled = !isScanning,
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MintAccent,
                                contentColor = MintOnAccent
                            )
                        ) {
                            Icon(Lucide.FileSearch, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("CSV / PDFs", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold)
                        }

                        OutlinedButton(
                            onClick = {
                                scanError = null
                                report = RecurringBillDetector.detectFromTransactions(
                                    transactions = allTransactions,
                                    categoriesWithItems = categoriesWithItems,
                                    payeeRules = payeeRules
                                )
                            },
                            enabled = !isScanning,
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, NavyCardBorder)
                        ) {
                            Icon(Lucide.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("App History", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (scanError != null) {
                        Surface(
                            color = CoralSoft.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CoralSoft.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = scanError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = CoralSoft,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    if (isScanning) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = MintAccent)
                                Text(
                                    text = "Scanning statements in memory...\nNo transactions will be added.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        val currentReport = report
                        if (currentReport == null) {
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                shape = RoundedCornerShape(18.dp),
                                color = NavyCardSurface,
                                border = BorderStroke(1.dp, NavyCardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Lucide.CalendarCheck, contentDescription = null, tint = MintAccent, modifier = Modifier.size(34.dp))
                                    Text(
                                        text = "Ready to Scan for Recurring Bills",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Tip: Select 2–6 monthly PDF statements or one multi-month CSV export so we can spot bills that repeat every month (like Telus, utilities, insurance, or subscriptions).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NavyTextMuted,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else if (currentReport.bills.isEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                shape = RoundedCornerShape(18.dp),
                                color = NavyCardSurface,
                                border = BorderStroke(1.dp, NavyCardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Lucide.SearchX, contentDescription = null, tint = NavyTextMuted, modifier = Modifier.size(32.dp))
                                    Text(
                                        text = "No Recurring Bills Spotted Yet",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "Analyzed ${currentReport.totalSamplesAnalyzed} expenses across ${currentReport.distinctMonthsAnalyzed} month(s) from ${currentReport.sourceLabel}. Try selecting 2 or more months of statements so repeating bills stand out.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NavyTextMuted,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            // Summary Strip
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${currentReport.bills.size} recurring bill${if (currentReport.bills.size == 1) "" else "s"} • ${currentReport.distinctMonthsAnalyzed} mo (${currentReport.sourceLabel})",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = if (selectedBills.size == currentReport.bills.size) "Unselect All" else "Select All",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MintAccent,
                                    modifier = Modifier.clickable {
                                        val selectAll = selectedBills.size != currentReport.bills.size
                                        currentReport.bills.forEach { selectedKeys[it.key] = selectAll }
                                    }
                                )
                            }

                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 12.dp)
                            ) {
                                items(currentReport.bills, key = { it.key }) { rawBill ->
                                    val bill = editedBillsByKey[rawBill.key] ?: rawBill
                                    val isChecked = selectedKeys[bill.key] == true
                                    Surface(
                                        onClick = { selectedKeys[bill.key] = !isChecked },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(16.dp),
                                        color = NavyCardSurface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isChecked) MintAccent.copy(alpha = 0.65f) else NavyCardBorder
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = isChecked,
                                                onCheckedChange = { selectedKeys[bill.key] = it },
                                                colors = CheckboxDefaults.colors(
                                                    checkedColor = MintAccent,
                                                    checkmarkColor = MintOnAccent,
                                                    uncheckedColor = NavyTextMuted
                                                )
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Column(
                                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = bill.displayName,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Surface(
                                                        color = if (bill.isFixedAmount) MintAccent.copy(alpha = 0.18f) else Color(0xFFF59E0B).copy(alpha = 0.18f),
                                                        shape = RoundedCornerShape(6.dp)
                                                    ) {
                                                        Text(
                                                            text = if (bill.isFixedAmount) "Fixed" else "Variable",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = if (bill.isFixedAmount) MintAccent else Color(0xFFFBBF24),
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                    Text(
                                                        text = "${bill.cadence} • Day ${bill.typicalDayOfMonth} • ${bill.monthsSeen} mo",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = NavyTextMuted,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Text(
                                                    text = when {
                                                        bill.alreadyHasDueDate && bill.matchedItemName != null ->
                                                            "✓ On Calendar (${bill.matchedItemName}) • Day ${bill.typicalDayOfMonth}"
                                                        bill.matchedItemName != null ->
                                                            "Links to: ${bill.matchedCategoryName ?: "Budget"} › ${bill.matchedItemName}"
                                                        else ->
                                                            "Creates: ${bill.suggestedCategoryName} › ${bill.suggestedItemName}"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (bill.alreadyHasDueDate) MintAccent else Color(0xFF7DD3FC),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }

                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    text = "$${"%,.2f".format(bill.typicalAmount)}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Black,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                                Text(
                                                    text = if (bill.isFixedAmount) "consistent" else "$${"%.0f".format(bill.minAmount)}–$${"%.0f".format(bill.maxAmount)}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = NavyTextMuted,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Surface(
                                                    onClick = { editingBill = bill },
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = NavyTrack
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(
                                                            imageVector = Lucide.Pencil,
                                                            contentDescription = "Edit or link bill",
                                                            tint = MintAccent,
                                                            modifier = Modifier.size(11.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(3.dp))
                                                        Text(
                                                            text = "Edit",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                            fontWeight = FontWeight.Bold,
                                                            color = Color.White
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

                    // Bottom Confirm CTA
                    if ((report?.bills?.isNotEmpty() == true) && !isScanning) {
                        Button(
                            onClick = {
                                if (selectedBills.isNotEmpty()) {
                                    onApplySelectedBills(selectedBills)
                                }
                            },
                            enabled = selectedBills.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MintAccent,
                                contentColor = MintOnAccent,
                                disabledContainerColor = NavyTrack,
                                disabledContentColor = NavyTextMuted
                            )
                        ) {
                            Icon(Lucide.CalendarPlus, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (selectedBills.isEmpty()) {
                                    "Select Bills to Track"
                                } else {
                                    "Track ${selectedBills.size} Bill${if (selectedBills.size == 1) "" else "s"} on Calendar"
                                },
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }

    editingBill?.let { target ->
        EditDetectedBillDialog(
            bill = target,
            categoriesWithItems = categoriesWithItems,
            onDismiss = { editingBill = null },
            onSave = { updated ->
                editedBillsByKey[updated.key] = updated
                selectedKeys[updated.key] = true
                editingBill = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditDetectedBillDialog(
    bill: DetectedRecurringBill,
    categoriesWithItems: List<CategoryWithItems>,
    onDismiss: () -> Unit,
    onSave: (DetectedRecurringBill) -> Unit
) {
    val allExistingPairs = remember(categoriesWithItems) {
        categoriesWithItems.flatMap { cat -> cat.items.map { cat.category.name to it } }
    }
    var linkedItemId by remember(bill) { mutableStateOf(bill.matchedItemId) }
    var customName by remember(bill) { mutableStateOf(bill.suggestedItemName) }
    var dueDayText by remember(bill) { mutableStateOf(bill.typicalDayOfMonth.toString()) }
    var amountText by remember(bill) { mutableStateOf("%.2f".format(bill.typicalAmount)) }
    var dropdownExpanded by remember { mutableStateOf(false) }

    val selectedPair = allExistingPairs.find { it.second.id == linkedItemId }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = MintAccent,
        unfocusedBorderColor = NavyCardBorder,
        focusedLabelColor = MintAccent,
        unfocusedLabelColor = NavyTextMuted,
        cursorColor = MintAccent
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NavyCardSurface,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text("Edit or Link Bill", fontWeight = FontWeight.Bold, color = Color.White)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Link this recurring charge to an existing budget item (like Mortgage) or rename it before adding to Calendar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NavyTextMuted
                )

                if (allExistingPairs.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = dropdownExpanded,
                        onExpandedChange = { dropdownExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = selectedPair?.let { "${it.first} › ${it.second.name}" } ?: "Create New Budget Item",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Budget Item") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                            colors = fieldColors,
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("+ Create New Budget Item", fontWeight = FontWeight.Bold) },
                                onClick = {
                                    linkedItemId = null
                                    dropdownExpanded = false
                                }
                            )
                            allExistingPairs.forEach { (catName, item) ->
                                DropdownMenuItem(
                                    text = { Text("$catName › ${item.name}") },
                                    onClick = {
                                        linkedItemId = item.id
                                        customName = item.name
                                        dropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (linkedItemId == null) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("Bill Name") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = dueDayText,
                        onValueChange = { input ->
                            if (input.all { it.isDigit() } && input.length <= 2) dueDayText = input
                        },
                        label = { Text("Due Day (1–31)") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { input ->
                            if (input.count { it == '.' } <= 1 && input.all { it.isDigit() || it == '.' }) {
                                amountText = input
                            }
                        },
                        label = { Text("Amount ($)") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanDay = (dueDayText.toIntOrNull() ?: bill.typicalDayOfMonth).coerceIn(1, 31)
                    val cleanAmt = (amountText.toDoubleOrNull() ?: bill.typicalAmount).coerceAtLeast(0.0)
                    val linked = allExistingPairs.find { it.second.id == linkedItemId }
                    val cleanLabel = linked?.second?.name ?: customName.trim().ifBlank { bill.displayName }
                    onSave(
                        bill.copy(
                            displayName = cleanLabel,
                            typicalDayOfMonth = cleanDay,
                            typicalAmount = cleanAmt,
                            matchedItemId = linked?.second?.id,
                            matchedItemName = linked?.second?.name,
                            matchedCategoryName = linked?.first,
                            alreadyHasDueDate = linked?.second?.dueDay != null,
                            suggestedItemName = cleanLabel
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = MintAccent, contentColor = MintOnAccent)
            ) {
                Text("Save", fontWeight = FontWeight.ExtraBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = NavyTextMuted)
            }
        }
    )
}
