package com.henry.budgetmvp.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.*
import com.henry.budgetmvp.service.NotificationCapturePrefs
import com.henry.budgetmvp.ui.components.EnvelopePickerSheet
import com.henry.budgetmvp.ui.components.ReconcileTutorialPrefs
import com.henry.budgetmvp.ui.components.ReconcileTutorialSheet
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.util.BankReconciler
import com.henry.budgetmvp.util.CsvParseResult
import com.henry.budgetmvp.util.CsvStatementParser
import com.henry.budgetmvp.util.MerchantCategorizer
import com.henry.budgetmvp.util.ParsedCsvTransaction
import com.henry.budgetmvp.util.PdfStatementParser
import com.henry.budgetmvp.util.ReconcileMatchVerdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReconcileScreen(
    userProfile: UserProfile?,
    transactions: List<BudgetTransaction>,
    categoriesWithItems: List<CategoryWithItems>,
    incomeStreams: List<IncomeStream> = emptyList(),
    payeeRules: List<PayeeRule> = emptyList(),
    pendingCaptures: List<CapturedNotification>,
    onToggleCleared: (BudgetTransaction) -> Unit,
    onSetAllCleared: (Boolean) -> Unit = {},
    onApproveTransaction: (BudgetTransaction) -> Unit = {},
    onApproveAllTransactions: () -> Unit = {},
    onLearnPayeeRule: (rawMerchant: String, cleanName: String, itemId: String?, itemName: String, catName: String) -> Unit = { _, _, _, _, _ -> },
    onEditTransaction: (BudgetTransaction) -> Unit,
    onReconcile: (actualBankBalance: Double, createAdjustment: Boolean) -> Unit,
    onImportCsvRows: (List<ParsedCsvTransaction>, Boolean, Boolean) -> Unit,
    onApproveCaptureQuick: (CapturedNotification) -> Unit,
    onReviewCaptureInEditor: (CapturedNotification) -> Unit,
    onDismissCapture: (String) -> Unit,
    onInjectSampleCapture: () -> Unit,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val allItems = remember(categoriesWithItems) {
        categoriesWithItems.flatMap { it.items }
    }
    val itemById = remember(allItems) { allItems.associateBy { it.id } }

    val summary = remember(userProfile, transactions) {
        BankReconciler.computeBalanceSummary(userProfile, transactions)
    }

    // Guided YNAB Reconcile Dialog State
    var showReconcileDialog by remember { mutableStateOf(false) }
    var reconcileStep by remember { mutableIntStateOf(0) } // 0: "Does it match $X?", 1: Enter Real Balance
    var enteredBankBalance by remember { mutableStateOf("") }
    var showSuccessCelebration by remember { mutableStateOf(false) }
    var lastCelebratedBalance by remember { mutableDoubleStateOf(0.0) }

    // If the user clicked "Return & Check Transactions" from a discrepancy, pin their target bank balance at the top!
    var activeTargetBankBalance by remember { mutableStateOf<Double?>(null) }

    // Hide Reconciled by default (YNAB style)
    var showReconciledRows by remember { mutableStateOf(false) }

    // Interactive Tutorial Sheet (auto-opens once on first visit, always reopenable via ? icon)
    var showTutorialSheet by remember { mutableStateOf(!ReconcileTutorialPrefs.hasSeen(context)) }
    var tipStripDismissed by remember { mutableStateOf(false) }

    var csvParseResult by remember { mutableStateOf<CsvParseResult?>(null) }
    var csvError by remember { mutableStateOf<String?>(null) }
    var isParsingStatement by remember { mutableStateOf(false) }
    var showCaptureInboxSheet by remember { mutableStateOf(false) }

    val statementFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            isParsingStatement = true
            csvError = null
            coroutineScope.launch {
                try {
                    val result = parseStatementUri(
                        context = context,
                        uri = uri,
                        existingTransactions = transactions,
                        envelopeItems = allItems,
                        categoriesWithItems = categoriesWithItems,
                        incomeStreams = incomeStreams,
                        payeeRules = payeeRules,
                        lastReconciledAt = summary.reconciledAt
                    )
                    if (result.rows.isEmpty()) {
                        csvError = "No transaction rows were found in that file. Try a monthly PDF e-statement or CSV export."
                    } else {
                        csvParseResult = result
                    }
                } catch (e: Exception) {
                    csvError = e.localizedMessage ?: "Could not read statement file."
                } finally {
                    isParsingStatement = false
                }
            }
        }
    }

    val openItems = remember(transactions) {
        transactions
            .filter { it.reconcileStatus != ReconcileStatus.RECONCILED }
            .sortedByDescending { it.date }
    }
    val visibleList = remember(transactions, showReconciledRows) {
        val list = if (showReconciledRows) transactions else openItems
        list.sortedByDescending { it.date }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NavyHeader)
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 10.dp)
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
                                contentDescription = "Back",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Column {
                            Text(
                                text = "Reconcile Account",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = if (summary.reconciledAt.isNotBlank()) {
                                    "Last reconciled ${formatShortDate(summary.reconciledAt)}"
                                } else {
                                    "Reconciled never"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyTextMuted
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Help / Tutorial (?) Icon Button
                        IconButton(
                            onClick = { showTutorialSheet = true },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .border(1.5.dp, Color.White.copy(alpha = 0.75f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "?",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White
                                )
                            }
                        }

                        // Quick PDF / CSV Statement Import button in header
                        Surface(
                            onClick = {
                                if (!isParsingStatement) {
                                    statementFileLauncher.launch(arrayOf("application/pdf", "text/*", "application/csv", "*/*"))
                                }
                            },
                            shape = RoundedCornerShape(50),
                            color = MintAccent
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isParsingStatement) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(13.dp),
                                        strokeWidth = 2.dp,
                                        color = MintOnAccent
                                    )
                                } else {
                                    Icon(
                                        imageVector = Lucide.Upload,
                                        contentDescription = "Import Statement",
                                        tint = MintOnAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isParsingStatement) "Reading..." else "PDF/CSV",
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
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. YNAB-STYLE 3-PART BALANCE HERO CARD + GUIDED "RECONCILE NOW" BUTTON
            item(key = "reconcile_hero_card") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(NavyCardGlow, NavyCardSurface),
                                center = Offset(480f, 160f),
                                radius = 640f
                            )
                        )
                        .border(1.dp, NavyCardBorder, RoundedCornerShape(20.dp))
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    text = "CLEARED BALANCE",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = NavyTextMuted,
                                    letterSpacing = 0.7.sp
                                )
                                Text(
                                    text = formatSignedCurrency(summary.clearedBalance),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "WORKING BALANCE",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = NavyTextMuted,
                                    letterSpacing = 0.7.sp
                                )
                                Text(
                                    text = formatSignedCurrency(summary.workingBalance),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MintAccent
                                )
                                if (summary.unclearedCount > 0) {
                                    Text(
                                        text = "${summary.unclearedCount} pending (${formatSignedCurrency(summary.unclearedNetDelta)})",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = NavyTextMuted
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                reconcileStep = if (summary.hasEverReconciled || summary.hasStartingBalance) 0 else 1
                                enteredBankBalance = activeTargetBankBalance?.let { "%.2f".format(it) } ?: ""
                                showReconcileDialog = true
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MintAccent,
                                contentColor = MintOnAccent
                            )
                        ) {
                            Icon(Lucide.Scale, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (summary.hasEverReconciled || summary.hasStartingBalance) {
                                    "Reconcile Now"
                                } else {
                                    "Set Starting Bank Balance"
                                },
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            // 1a. ADAPTIVE CONTEXTUAL NEXT-STEP GUIDE STRIP
            if (!tipStripDismissed) {
                item(key = "reconcile_contextual_tip") {
                    val nextStepTip = when {
                        !summary.hasEverReconciled && !summary.hasStartingBalance ->
                            "Step 1: Tap 'Set Starting Bank Balance' above and enter what your banking app shows right now."
                        summary.unapprovedCount > 0 ->
                            "Step 2: Review & approve your newly imported items below so categories stay accurate."
                        summary.unclearedCount > 0 ->
                            "Step 3: Tap circles next to transactions that posted in your bank (✓), then tap 'Reconcile Now'."
                        summary.clearedCount > 0 ->
                            "Ready to save your checkpoint! Tap 'Reconcile Now' above to confirm and lock your cleared items."
                        else ->
                            "You're in sync! Check back next week or after importing your next bank PDF statement."
                    }

                    Surface(
                        onClick = { showTutorialSheet = true },
                        shape = RoundedCornerShape(12.dp),
                        color = BrandEmerald.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, BrandEmerald.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Lucide.Lightbulb,
                                contentDescription = null,
                                tint = BrandEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = nextStepTip,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Tap for 4-step walkthrough",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = BrandEmerald
                                )
                            }
                            IconButton(
                                onClick = { tipStripDismissed = true },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Lucide.X,
                                    contentDescription = "Hide tip",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 1b. ACTIVE TARGET BALANCE TRACKER (when user tapped "Return & Check Transactions")
            activeTargetBankBalance?.let { targetBal ->
                item(key = "active_target_tracker") {
                    val liveDiff = BankReconciler.computeDifference(targetBal, summary.clearedBalance)
                    val matchedNow = BankReconciler.isBalanced(liveDiff)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (matchedNow) MintAccent.copy(alpha = 0.16f) else StatusAmber.copy(alpha = 0.14f),
                        border = BorderStroke(
                            1.dp,
                            if (matchedNow) MintAccent else StatusAmber.copy(alpha = 0.55f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Target Bank Balance: ${formatSignedCurrency(targetBal)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (matchedNow) {
                                        "Difference is $0.00 — ready to lock!"
                                    } else {
                                        val sign = if (liveDiff > 0) "+" else "-"
                                        "Remaining difference: $sign$${"%,.2f".format(abs(liveDiff))}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (matchedNow) BrandEmeraldDark else Color(0xFFB45309)
                                )
                            }
                            if (matchedNow) {
                                Button(
                                    onClick = {
                                        onReconcile(targetBal, false)
                                        lastCelebratedBalance = targetBal
                                        activeTargetBankBalance = null
                                        showSuccessCelebration = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MintAccent, contentColor = MintOnAccent)
                                ) {
                                    Text("Lock", fontWeight = FontWeight.ExtraBold)
                                }
                            } else {
                                TextButton(onClick = { activeTargetBankBalance = null }) {
                                    Text("Clear")
                                }
                            }
                        }
                    }
                }
            }

            // 1c. NEEDS APPROVAL REVIEW STRIP (YNAB separate approval workflow!)
            if (summary.unapprovedCount > 0) {
                item(key = "reconcile_unapproved_banner") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF0284C7).copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, Color(0xFF0284C7).copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Lucide.CheckCheck,
                                    contentDescription = null,
                                    tint = Color(0xFF0284C7),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${summary.unapprovedCount} to approve or review",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Button(
                                onClick = onApproveAllTransactions,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF0284C7),
                                    contentColor = Color.White
                                )
                            ) {
                                Text("Approve All", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // 2. QUICK IMPORT & NOTIFICATION CAPTURE TOOLS ROW
            item(key = "reconcile_tools_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = {
                            if (!isParsingStatement) {
                                statementFileLauncher.launch(arrayOf("application/pdf", "text/*", "application/csv", "*/*"))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            if (isParsingStatement) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = BrandEmerald
                                )
                            } else {
                                Icon(
                                    imageVector = Lucide.FileText,
                                    contentDescription = null,
                                    tint = BrandEmerald,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isParsingStatement) "Reading..." else "Import PDF / CSV",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Surface(
                        onClick = { showCaptureInboxSheet = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = if (pendingCaptures.isNotEmpty()) NavyCardSurface else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (pendingCaptures.isNotEmpty()) MintAccent.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Lucide.BellRing,
                                contentDescription = null,
                                tint = if (pendingCaptures.isNotEmpty()) MintAccent else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (pendingCaptures.isNotEmpty()) "Alerts (${pendingCaptures.size})" else "Bank Alerts",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (pendingCaptures.isNotEmpty()) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (csvError != null) {
                item(key = "csv_error_banner") {
                    Surface(
                        color = StatusDanger.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, StatusDanger.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = csvError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusDanger,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { csvError = null }, modifier = Modifier.size(24.dp)) {
                                Icon(Lucide.X, contentDescription = "Dismiss", tint = StatusDanger, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            // 3. LIST CONTROLS: HIDE/SHOW RECONCILED + CHECK ALL
            item(key = "reconcile_controls") {
                val allChecked = openItems.isNotEmpty() && openItems.all { it.reconcileStatus == ReconcileStatus.CLEARED }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = showReconciledRows,
                        onClick = { showReconciledRows = !showReconciledRows },
                        label = {
                            Text(
                                text = if (showReconciledRows) "Hide Reconciled (${summary.reconciledCount})" else "Show Reconciled (${summary.reconciledCount})",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (showReconciledRows) Lucide.EyeOff else Lucide.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    )

                    if (openItems.isNotEmpty()) {
                        TextButton(
                            onClick = { onSetAllCleared(!allChecked) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text(
                                text = if (allChecked) "Uncheck All" else "Check All (${openItems.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (visibleList.isEmpty()) {
                item(key = "reconcile_empty_list") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Lucide.CircleCheck,
                                contentDescription = null,
                                tint = BrandEmerald,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "All transactions reconciled!",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Tap 'Show Reconciled' above to view locked history, or import a bank PDF/CSV statement.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(visibleList, key = { it.id }) { tx ->
                    val isIncome = tx.type == TransactionType.INCOME
                    val isCleared = tx.reconcileStatus == ReconcileStatus.CLEARED
                    val isLocked = tx.reconcileStatus == ReconcileStatus.RECONCILED
                    val envName = tx.itemId?.let { itemById[it]?.name }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEditTransaction(tx) },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isCleared) NavyCardSurface else MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(
                            1.dp,
                            when {
                                !tx.approved -> Color(0xFF0284C7).copy(alpha = 0.65f)
                                isCleared -> MintAccent.copy(alpha = 0.45f)
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Cleared / Locked Indicator (tap circle to toggle Cleared; tap row body to edit/categorize)
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isLocked) { onToggleCleared(tx) },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isLocked -> BrandEmerald.copy(alpha = 0.14f)
                                                isCleared -> MintAccent
                                                else -> Color.Transparent
                                            }
                                        )
                                        .border(
                                            width = if (isCleared || isLocked) 0.dp else 1.5.dp,
                                            color = MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                when {
                                    isLocked -> Icon(
                                        imageVector = Lucide.Lock,
                                        contentDescription = "Reconciled",
                                        tint = BrandEmerald,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    isCleared -> Icon(
                                        imageVector = Lucide.Check,
                                        contentDescription = "Cleared",
                                        tint = MintOnAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = tx.merchant.ifBlank { if (isIncome) "Income" else "Expense" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCleared) Color.White else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    val sourceTag = when (tx.source) {
                                        TransactionSource.CSV_IMPORT -> "CSV"
                                        TransactionSource.PDF_IMPORT -> "PDF"
                                        TransactionSource.NOTIFICATION -> "ALERT"
                                        TransactionSource.ADJUSTMENT -> "ADJ"
                                        TransactionSource.STARTING_BALANCE -> "START"
                                        else -> ""
                                    }
                                    if (sourceTag.isNotEmpty()) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            color = if (isCleared) MintAccent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.primaryContainer,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = sourceTag,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (isCleared) MintAccent else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = buildString {
                                        append(formatShortDate(tx.date))
                                        when {
                                            tx.source == TransactionSource.STARTING_BALANCE -> append(" • Opening Balance")
                                            tx.source == TransactionSource.ADJUSTMENT -> append(" • Bank Balance Adjustment")
                                            envName != null -> append(" • $envName")
                                            !isIncome -> append(" • Uncategorized")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCleared) NavyTextMuted else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (tx.matchedNote.isNotBlank()) {
                                    Text(
                                        text = "🔗 ${tx.matchedNote}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (isCleared) MintAccent else BrandTeal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${if (isIncome) "+" else "-"}$${"%,.2f".format(tx.amount)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isIncome -> if (isCleared) MintAccent else BrandEmerald
                                        isCleared -> Color.White
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                if (!tx.approved) {
                                    Surface(
                                        onClick = { onApproveTransaction(tx) },
                                        shape = RoundedCornerShape(50),
                                        color = Color(0xFF0284C7)
                                    ) {
                                        Text(
                                            text = "Approve",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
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

    // GUIDED YNAB-STYLE RECONCILE DIALOG
    if (showReconcileDialog) {
        val parsedEntered = enteredBankBalance.replace(",", "").replace("$", "").trim().toDoubleOrNull()
        val verdict = parsedEntered?.let { BankReconciler.classifyDiscrepancy(it, summary) }
        val diffFromCleared = parsedEntered?.let { BankReconciler.computeDifference(it, summary.clearedBalance) }

        AlertDialog(
            onDismissRequest = { showReconcileDialog = false },
            title = {
                Text(
                    text = if (reconcileStep == 0) "Reconcile Account" else "Enter Current Bank Balance",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (reconcileStep == 0) {
                        Text(
                            text = "Is your bank's current cleared balance ${formatSignedCurrency(summary.clearedBalance)}?",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Check your banking app's posted balance (excluding pending transactions). Confirming locks all ${summary.clearedCount} checked transactions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "What is the current posted balance in your banking app right now?",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        OutlinedTextField(
                            value = enteredBankBalance,
                            onValueChange = { input ->
                                enteredBankBalance = input.filter { it.isDigit() || it == '.' || it == '-' }
                            },
                            placeholder = { Text("e.g. 2450.75") },
                            prefix = { Text("$", fontWeight = FontWeight.Bold) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Done
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (parsedEntered != null && verdict != null && diffFromCleared != null) {
                            when (verdict) {
                                ReconcileMatchVerdict.MATCHES_CLEARED -> {
                                    Surface(
                                        color = BrandEmerald.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Your account looks great! Your cleared balance matches your bank ($0.00 difference).",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = BrandEmeraldDark,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                ReconcileMatchVerdict.DIFFERS_BY_UNCLEARED -> {
                                    Surface(
                                        color = BrandTeal.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Your balances are off by ${formatSignedCurrency(abs(diffFromCleared))}, which is the exact total of your ${summary.unclearedCount} pending/uncleared transaction${if (summary.unclearedCount == 1) "" else "s"}! You can reconcile your cleared items now and balances will match once pending items clear.",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = BrandTeal,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                ReconcileMatchVerdict.NEEDS_ADJUSTMENT -> {
                                    val dir = if (diffFromCleared < 0) "higher" else "lower"
                                    Surface(
                                        color = StatusAmber.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = if (!summary.hasStartingBalance && !summary.hasEverReconciled) {
                                                "We'll record a Starting Balance of ${formatSignedCurrency(diffFromCleared)} so your Cleared Balance matches ${formatSignedCurrency(parsedEntered)}."
                                            } else {
                                                "Your Cleared Balance in BudgetQuest is $${"%,.2f".format(abs(diffFromCleared))} $dir than your actual bank. You can return to check off missing items or create a balance adjustment."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFFB45309),
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (reconcileStep == 0) {
                    Button(
                        onClick = {
                            onReconcile(summary.clearedBalance, false)
                            lastCelebratedBalance = summary.clearedBalance
                            activeTargetBankBalance = null
                            showReconcileDialog = false
                            showSuccessCelebration = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MintAccent, contentColor = MintOnAccent)
                    ) {
                        Text("Yes, It Matches!", fontWeight = FontWeight.ExtraBold)
                    }
                } else {
                    val actual = parsedEntered
                    when (verdict) {
                        ReconcileMatchVerdict.MATCHES_CLEARED -> {
                            Button(
                                onClick = {
                                    onReconcile(actual, false)
                                    lastCelebratedBalance = actual
                                    activeTargetBankBalance = null
                                    showReconcileDialog = false
                                    showSuccessCelebration = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MintAccent, contentColor = MintOnAccent)
                            ) {
                                Text("Lock Reconciled", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        ReconcileMatchVerdict.DIFFERS_BY_UNCLEARED -> {
                            Button(
                                onClick = {
                                    onReconcile(summary.clearedBalance, false)
                                    lastCelebratedBalance = summary.clearedBalance
                                    activeTargetBankBalance = null
                                    showReconcileDialog = false
                                    showSuccessCelebration = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MintAccent, contentColor = MintOnAccent)
                            ) {
                                Text("Reconcile Cleared", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        ReconcileMatchVerdict.NEEDS_ADJUSTMENT -> {
                            Button(
                                onClick = {
                                    onReconcile(actual, true)
                                    lastCelebratedBalance = actual
                                    activeTargetBankBalance = null
                                    showReconcileDialog = false
                                    showSuccessCelebration = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MintAccent, contentColor = MintOnAccent)
                            ) {
                                Text(
                                    text = if (!summary.hasStartingBalance && !summary.hasEverReconciled) "Set Starting Balance" else "Create Adjustment & Finish",
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                        null -> {
                            Button(onClick = {}, enabled = false) {
                                Text("Continue")
                            }
                        }
                    }
                }
            },
            dismissButton = {
                if (reconcileStep == 0) {
                    TextButton(onClick = { reconcileStep = 1 }) {
                        Text("No, Enter Balance")
                    }
                } else if (verdict == ReconcileMatchVerdict.NEEDS_ADJUSTMENT) {
                    TextButton(
                        onClick = {
                            activeTargetBankBalance = parsedEntered
                            showReconcileDialog = false
                        }
                    ) {
                        Text("Check Transactions")
                    }
                } else {
                    TextButton(onClick = { showReconcileDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    // YNAB-STYLE RECONCILIATION SUCCESS CELEBRATION DIALOG
    if (showSuccessCelebration) {
        AlertDialog(
            onDismissRequest = { showSuccessCelebration = false },
            icon = {
                Icon(
                    imageVector = Lucide.CircleCheck,
                    contentDescription = null,
                    tint = BrandEmerald,
                    modifier = Modifier.size(36.dp)
                )
            },
            title = { Text("Account Reconciled!", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Your cleared balance (${formatSignedCurrency(lastCelebratedBalance)}) is locked in sync with your bank. Time for the reconciliation dance!",
                    textAlign = TextAlign.Center
                )
            },
            confirmButton = {
                Button(
                    onClick = { showSuccessCelebration = false },
                    colors = ButtonDefaults.buttonColors(containerColor = MintAccent, contentColor = MintOnAccent)
                ) {
                    Text("Done", fontWeight = FontWeight.ExtraBold)
                }
            }
        )
    }

    // STATEMENT IMPORT PREVIEW SHEET (with 10-day Match badges, 3-day cutoff, auto-create & PayeeRule learning!)
    csvParseResult?.let { result ->
        CsvImportPreviewSheet(
            parseResult = result,
            itemById = itemById,
            categoriesWithItems = categoriesWithItems,
            currentClearedBalance = summary.clearedBalance,
            onLearnPayeeRule = onLearnPayeeRule,
            onDismiss = { csvParseResult = null },
            onConfirmImport = { selectedRows, autoCreate, deferCategorization ->
                onImportCsvRows(selectedRows, autoCreate, deferCategorization)
                result.detectedEndingBalance?.let { csvBal ->
                    activeTargetBankBalance = csvBal
                }
                csvParseResult = null
            }
        )
    }

    // NOTIFICATION CAPTURE INBOX SHEET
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

    // INTERACTIVE RECONCILIATION TUTORIAL SHEET
    if (showTutorialSheet) {
        ReconcileTutorialSheet(
            onDismiss = {
                ReconcileTutorialPrefs.markSeen(context)
                showTutorialSheet = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CsvImportPreviewSheet(
    parseResult: CsvParseResult,
    itemById: Map<String, EnvelopeItem>,
    categoriesWithItems: List<CategoryWithItems> = emptyList(),
    currentClearedBalance: Double? = null,
    onLearnPayeeRule: (rawMerchant: String, cleanName: String, itemId: String?, itemName: String, catName: String) -> Unit = { _, _, _, _, _ -> },
    onDismiss: () -> Unit,
    onConfirmImport: (List<ParsedCsvTransaction>, Boolean, Boolean) -> Unit
) {
    val selectedRowIndices = remember(parseResult) {
        mutableStateMapOf<Int, Boolean>().apply {
            parseResult.rows.forEach { row ->
                // Auto-select new rows & 10-day matches; uncheck duplicates & rows older than lastReconciled - 3 days
                put(row.rowIndex, !row.isProbableDuplicate && !row.isBeforeReconciledCutoff)
            }
        }
    }

    val assignedItemByRow = remember(parseResult) {
        mutableStateMapOf<Int, String?>().apply {
            parseResult.rows.forEach { row ->
                put(row.rowIndex, row.suggestedItemId)
            }
        }
    }
    var organizeLater by remember(parseResult) { mutableStateOf(false) }
    var autoCreateMissing by remember(parseResult) { mutableStateOf(true) }
    var pickingRowForEnvelope by remember { mutableStateOf<ParsedCsvTransaction?>(null) }

    val selectedCount = selectedRowIndices.values.count { it }
    val duplicateCount = parseResult.rows.count { it.isProbableDuplicate }
    val beforeCutoffCount = parseResult.rows.count { it.isBeforeReconciledCutoff }
    val matchedExistingCount = parseResult.rows.count { it.matchedTransactionId != null && selectedRowIndices[it.rowIndex] == true }
    val expenseRows = parseResult.rows.filter { it.type == TransactionType.EXPENSE && selectedRowIndices[it.rowIndex] == true && it.matchedTransactionId == null }
    val hasAnyExpenses = parseResult.rows.any { it.type == TransactionType.EXPENSE }
    val categorizedCount = expenseRows.count { assignedItemByRow[it.rowIndex] != null }
    val uncategorizedCount = expenseRows.size - categorizedCount

    val previewSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = previewSheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        properties = budgetModalBottomSheetProperties()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Statement Import Preview",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = buildString {
                            append("${parseResult.detectedFormat} • ${parseResult.rows.size} rows")
                            if (matchedExistingCount > 0) append(" • $matchedExistingCount matched")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = {
                        val allSelected = selectedCount == parseResult.rows.size
                        parseResult.rows.forEach { row ->
                            selectedRowIndices[row.rowIndex] = !allSelected
                        }
                    }
                ) {
                    Text(if (selectedCount == parseResult.rows.size) "Deselect All" else "Select All")
                }
            }

            // Live Projected Balance & CSV Ending Balance Verification Strip
            if (currentClearedBalance != null) {
                val selectedNetDelta = parseResult.rows
                    .filter { selectedRowIndices[it.rowIndex] == true }
                    .sumOf { row -> if (row.type == TransactionType.INCOME) row.amount else -row.amount }
                val projectedCleared = currentClearedBalance + selectedNetDelta
                val csvEndingBal = parseResult.detectedEndingBalance
                val csvDiff = if (csvEndingBal != null) projectedCleared - csvEndingBal else null
                val matchesCsv = csvDiff != null && abs(csvDiff) <= 0.01

                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = NavyCardSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        when {
                            matchesCsv -> MintAccent.copy(alpha = 0.65f)
                            csvDiff != null -> Color(0xFFF59E0B).copy(alpha = 0.6f)
                            else -> NavyCardBorder
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Projected Cleared Balance",
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyTextMuted
                            )
                            Text(
                                text = formatSignedCurrency(projectedCleared),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                        }
                        if (csvEndingBal != null && csvDiff != null) {
                            Text(
                                text = if (matchesCsv) {
                                    "✓ Matches CSV Ending Balance (${formatSignedCurrency(csvEndingBal)})"
                                } else {
                                    "CSV Ending Balance: ${formatSignedCurrency(csvEndingBal)} (diff ${formatSignedCurrency(csvDiff)} — check unchecked rows below)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (matchesCsv) MintAccent else Color(0xFFFBBF24)
                            )
                        }
                    }
                }
            }

            // Organize in Envelopes Later Toggle (sends all expenses to Uncategorized, keeps incomes linked)
            if (hasAnyExpenses) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = if (organizeLater) StatusAmber.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (organizeLater) StatusAmber.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { organizeLater = !organizeLater }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Organize in envelopes later",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (organizeLater) {
                                    "All ${expenseRows.size} expense${if (expenseRows.size == 1) "" else "s"} will go to Uncategorized (Assign Later) — incomes stay linked"
                                } else {
                                    "Switch on to skip categorizing now and sort expenses later"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = organizeLater,
                            onCheckedChange = { organizeLater = it }
                        )
                    }
                }
            }

            // Auto-Create Missing Categories & Items Toggle (only when organizing envelopes during import)
            if (!organizeLater && (uncategorizedCount > 0 || categoriesWithItems.isEmpty())) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = if (autoCreateMissing) BrandTeal.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (autoCreateMissing) BrandTeal.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { autoCreateMissing = !autoCreateMissing }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Auto-create missing categories & items",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (autoCreateMissing) {
                                    "Creates missing envelopes for $uncategorizedCount unmatched expense${if (uncategorizedCount == 1) "" else "s"}"
                                } else {
                                    "Unmatched expenses will import as Uncategorized"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoCreateMissing,
                            onCheckedChange = { autoCreateMissing = it }
                        )
                    }
                }
            }

            if (duplicateCount > 0 || beforeCutoffCount > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = StatusAmber.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val notes = buildList {
                        if (beforeCutoffCount > 0) add("$beforeCutoffCount older than last reconcile")
                        if (duplicateCount > 0) add("$duplicateCount probable duplicate${if (duplicateCount == 1) "" else "s"}")
                    }
                    Text(
                        text = "${notes.joinToString(" • ")} unchecked automatically.",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFB45309),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(parseResult.rows, key = { it.rowIndex }) { row ->
                    val checked = selectedRowIndices[row.rowIndex] == true
                    val isIncome = row.type == TransactionType.INCOME
                    val isMatched = row.matchedTransactionId != null
                    val currentItemId = assignedItemByRow[row.rowIndex]
                    val matchedEnv = currentItemId?.let { itemById[it]?.name }
                    val willAutoCreate = !isIncome && !isMatched && matchedEnv == null && autoCreateMissing
                    val autoCreateLabel = remember(row) {
                        val c = row.suggestedCategoryName?.takeIf { it.isNotBlank() } ?: "Other"
                        val i = row.suggestedItemName?.takeIf { it.isNotBlank() } ?: "Miscellaneous"
                        if (c.equals(i, ignoreCase = true)) "New: $i" else "New: $c • $i"
                    }

                    Surface(
                        onClick = { selectedRowIndices[row.rowIndex] = !checked },
                        shape = RoundedCornerShape(12.dp),
                        color = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(
                            1.dp,
                            when {
                                isMatched && checked -> BrandTeal.copy(alpha = 0.65f)
                                checked -> BrandEmerald.copy(alpha = 0.45f)
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { selectedRowIndices[row.rowIndex] = it },
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = row.merchant,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = formatShortDate(row.date),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (row.isBeforeReconciledCutoff) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "• Before Reconcile",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = StatusWarning
                                        )
                                    } else if (row.isProbableDuplicate) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "• Duplicate?",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = StatusWarning
                                        )
                                    }
                                }
                                if (isMatched) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = BrandTeal.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = "🔗 Matches: ${row.matchedTransactionLabel ?: "Existing entry"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = BrandTeal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                } else if (!isIncome) {
                                    val pillBg = when {
                                        organizeLater -> StatusAmber.copy(alpha = 0.16f)
                                        matchedEnv != null -> BrandEmerald.copy(alpha = 0.14f)
                                        willAutoCreate -> BrandTeal.copy(alpha = 0.14f)
                                        else -> StatusAmber.copy(alpha = 0.16f)
                                    }
                                    val pillFg = when {
                                        organizeLater -> Color(0xFFD97706)
                                        matchedEnv != null -> BrandEmeraldDark
                                        willAutoCreate -> BrandTeal
                                        else -> Color(0xFFD97706)
                                    }
                                    val pillText = when {
                                        organizeLater -> "Uncategorized (Assign Later)"
                                        matchedEnv != null -> matchedEnv
                                        willAutoCreate -> autoCreateLabel
                                        else -> "+ Assign Category"
                                    }
                                    Surface(
                                        onClick = {
                                            if (!organizeLater && categoriesWithItems.isNotEmpty()) {
                                                pickingRowForEnvelope = row
                                            }
                                        },
                                        shape = RoundedCornerShape(50),
                                        color = pillBg
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (!organizeLater && willAutoCreate) {
                                                Icon(
                                                    imageVector = Lucide.Sparkles,
                                                    contentDescription = null,
                                                    tint = pillFg,
                                                    modifier = Modifier.size(11.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                            }
                                            Text(
                                                text = pillText,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = pillFg
                                            )
                                            if (!organizeLater && categoriesWithItems.isNotEmpty()) {
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Icon(
                                                    imageVector = Lucide.ChevronDown,
                                                    contentDescription = null,
                                                    tint = pillFg,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "Income Deposit",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = BrandEmerald
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${if (isIncome) "+" else "-"}$${"%,.2f".format(row.amount)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isIncome) BrandEmerald else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = {
                    val chosen = parseResult.rows
                        .filter { selectedRowIndices[it.rowIndex] == true }
                        .map { row ->
                            if (organizeLater && row.type == TransactionType.EXPENSE) {
                                row.copy(
                                    suggestedItemId = null,
                                    suggestedCategoryName = null,
                                    suggestedItemName = null
                                )
                            } else {
                                row.copy(suggestedItemId = assignedItemByRow[row.rowIndex])
                            }
                        }
                    onConfirmImport(chosen, if (organizeLater) false else autoCreateMissing, organizeLater)
                },
                enabled = selectedCount > 0,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MintAccent,
                    contentColor = MintOnAccent
                )
            ) {
                Icon(Lucide.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (organizeLater) {
                        "Import $selectedCount (Assign Later)"
                    } else {
                        "Import $selectedCount Transactions"
                    },
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }

    pickingRowForEnvelope?.let { targetRow ->
        EnvelopePickerSheet(
            categoriesWithItems = categoriesWithItems,
            selectedItemId = assignedItemByRow[targetRow.rowIndex],
            onDismiss = { pickingRowForEnvelope = null },
            onSelect = { pickedCat, pickedItem ->
                val newId = pickedItem?.id
                assignedItemByRow[targetRow.rowIndex] = newId
                if (pickedItem != null) {
                    // Save a persistent PayeeRule so future months auto-categorize & rename this merchant!
                    onLearnPayeeRule(
                        targetRow.rawBankMerchant.ifBlank { targetRow.merchant },
                        targetRow.merchant,
                        pickedItem.id,
                        pickedItem.name,
                        pickedCat?.category?.name.orEmpty()
                    )
                    // Also auto-apply to other unassigned rows from the same merchant in this statement
                    val targetNorm = MerchantCategorizer.normalize(targetRow.merchant)
                    val targetPrefix = targetNorm.split(" ").take(2).joinToString(" ")
                    if (targetPrefix.length >= 4) {
                        parseResult.rows.forEach { other ->
                            if (other.type == TransactionType.EXPENSE && assignedItemByRow[other.rowIndex] == null) {
                                val otherNorm = MerchantCategorizer.normalize(other.merchant)
                                if (otherNorm == targetNorm || otherNorm.startsWith(targetPrefix)) {
                                    assignedItemByRow[other.rowIndex] = pickedItem.id
                                }
                            }
                        }
                    }
                }
                pickingRowForEnvelope = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CapturedNotificationsSheet(
    pendingCaptures: List<CapturedNotification>,
    onDismiss: () -> Unit,
    onApproveQuick: (CapturedNotification) -> Unit,
    onReviewInEditor: (CapturedNotification) -> Unit,
    onDismissCapture: (String) -> Unit,
    onInjectSample: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var captureEnabled by remember { mutableStateOf(NotificationCapturePrefs.isEnabled(context)) }
    var hasPermission by remember { mutableStateOf(NotificationCapturePrefs.hasSystemPermission(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasPermission = NotificationCapturePrefs.hasSystemPermission(context)
                captureEnabled = NotificationCapturePrefs.isEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val captureSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = captureSheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        properties = budgetModalBottomSheetProperties()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Bank Alert Capture Inbox",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "100% on-device — approve captured alerts into your budget",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!hasPermission || !captureEnabled) {
                Surface(
                    color = NavyCardSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, NavyCardBorder)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (!hasPermission) "Notification Access Needed" else "Auto-Capture Paused",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = if (!hasPermission) {
                                        "Allow BudgetQuest to read bank & wallet push alerts locally."
                                    } else {
                                        "Turn on Auto-Capture to queue bank purchase alerts automatically."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NavyTextMuted
                                )
                            }
                            if (hasPermission) {
                                Switch(
                                    checked = captureEnabled,
                                    onCheckedChange = {
                                        captureEnabled = it
                                        NotificationCapturePrefs.setEnabled(context, it)
                                    }
                                )
                            }
                        }

                        if (!hasPermission) {
                            Button(
                                onClick = {
                                    NotificationCapturePrefs.setEnabled(context, true)
                                    captureEnabled = true
                                    NotificationCapturePrefs.openSystemListenerSettings(context)
                                    hasPermission = NotificationCapturePrefs.hasSystemPermission(context)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MintAccent,
                                    contentColor = MintOnAccent
                                )
                            ) {
                                Icon(Lucide.ShieldCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Grant Notification Access", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (pendingCaptures.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Lucide.Bell,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "No pending bank alerts",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "When your bank or Google Wallet sends a purchase or deposit alert, it will appear here for 1-tap approval.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        OutlinedButton(onClick = onInjectSample) {
                            Icon(Lucide.Sparkles, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Sample Alert")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(pendingCaptures, key = { it.id }) { capture ->
                        val isIncome = capture.parsedType == "INCOME"
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = NavyCardSurface),
                            border = BorderStroke(
                                1.dp,
                                if (isIncome) MintAccent.copy(alpha = 0.5f) else NavyCardBorder
                            )
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (isIncome) MintAccent.copy(alpha = 0.16f) else CoralSoft.copy(alpha = 0.16f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (isIncome) Lucide.ArrowDownLeft else Lucide.ArrowUpRight,
                                                    contentDescription = null,
                                                    tint = if (isIncome) MintAccent else CoralSoft,
                                                    modifier = Modifier.size(11.dp)
                                                )
                                                Text(
                                                    text = if (isIncome) "INCOME DEPOSIT" else "EXPENSE",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = if (isIncome) MintAccent else CoralSoft
                                                )
                                            }
                                        }
                                        Text(
                                            text = capture.parsedMerchant,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${capture.appLabel} • ${formatCaptureTime(capture.capturedAtMillis)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NavyTextMuted
                                        )
                                    }
                                    Text(
                                        text = "${if (isIncome) "+" else "-"}$${"%,.2f".format(capture.parsedAmount)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Black,
                                        color = if (isIncome) MintAccent else Color.White
                                    )
                                }

                                if (capture.text.isNotBlank()) {
                                    Text(
                                        text = capture.text,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyTextMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onReviewInEditor(capture) },
                                        modifier = Modifier.weight(1f).height(36.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MintAccent,
                                            contentColor = MintOnAccent
                                        )
                                    ) {
                                        Text("Categorize", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold)
                                    }
                                    OutlinedButton(
                                        onClick = { onApproveQuick(capture) },
                                        modifier = Modifier.weight(1f).height(36.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, NavyCardBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                                    ) {
                                        Text("Quick Add", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    }
                                    IconButton(
                                        onClick = { onDismissCapture(capture.id) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Lucide.Trash2,
                                            contentDescription = "Dismiss",
                                            tint = CoralSoft,
                                            modifier = Modifier.size(16.dp)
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

suspend fun parseStatementUri(
    context: Context,
    uri: Uri,
    existingTransactions: List<BudgetTransaction>,
    envelopeItems: List<EnvelopeItem>,
    categoriesWithItems: List<CategoryWithItems> = emptyList(),
    incomeStreams: List<IncomeStream> = emptyList(),
    payeeRules: List<PayeeRule> = emptyList(),
    lastReconciledAt: String = ""
): CsvParseResult {
    val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase()
    val displayName = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
        }.orEmpty()
    } catch (_: Exception) {
        uri.lastPathSegment.orEmpty()
    }.lowercase()

    val isPdf = mimeType.contains("pdf") || displayName.endsWith(".pdf")
    return if (isPdf) {
        PdfStatementParser.extractAndParsePdf(
            context = context,
            uri = uri,
            existingTransactions = existingTransactions,
            envelopeItems = envelopeItems,
            categoriesWithItems = categoriesWithItems,
            incomeStreams = incomeStreams,
            payeeRules = payeeRules,
            lastReconciledAt = lastReconciledAt
        )
    } else {
        withContext(Dispatchers.IO) {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            CsvStatementParser.parseCsv(
                csvContent = content,
                existingTransactions = existingTransactions,
                envelopeItems = envelopeItems,
                categoriesWithItems = categoriesWithItems,
                incomeStreams = incomeStreams,
                payeeRules = payeeRules,
                lastReconciledAt = lastReconciledAt
            )
        }
    }
}

private fun formatSignedCurrency(amount: Double): String {
    val clean = if (abs(amount) < 0.005) 0.0 else amount
    return if (clean < 0) "-$${"%,.2f".format(-clean)}" else "$${"%,.2f".format(clean)}"
}

private fun formatShortDate(isoDate: String): String {
    return try {
        LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
    } catch (_: Exception) {
        isoDate.ifBlank { "Today" }
    }
}

private fun formatCaptureTime(millis: Long): String {
    return try {
        Instant.ofEpochMilli(millis)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))
    } catch (_: Exception) {
        "Just now"
    }
}
