package com.henry.budgetmvp.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.util.BankReconciler
import com.henry.budgetmvp.util.CsvParseResult
import com.henry.budgetmvp.util.CsvStatementParser
import com.henry.budgetmvp.util.MerchantCategorizer
import com.henry.budgetmvp.util.ParsedCsvTransaction
import com.henry.budgetmvp.util.PdfStatementParser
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
    pendingCaptures: List<CapturedNotification>,
    onToggleCleared: (BudgetTransaction) -> Unit,
    onSetAllCleared: (Boolean) -> Unit = {},
    onEditTransaction: (BudgetTransaction) -> Unit,
    onReconcile: (actualBankBalance: Double, createAdjustment: Boolean) -> Unit,
    onImportCsvRows: (List<ParsedCsvTransaction>, Boolean) -> Unit,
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

    // Strictly user-entered! Never auto-overwrite when transactions are imported or checked off.
    var actualBalanceInput by remember { mutableStateOf("") }
    var activeTab by remember { mutableIntStateOf(0) } // 0: Unreconciled, 1: Locked History
    var csvParseResult by remember { mutableStateOf<CsvParseResult?>(null) }
    var csvError by remember { mutableStateOf<String?>(null) }
    var isParsingStatement by remember { mutableStateOf(false) }
    var showCaptureInboxSheet by remember { mutableStateOf(false) }

    val parsedActualBalance = remember(actualBalanceInput) {
        actualBalanceInput.replace(",", "").replace("$", "").trim().toDoubleOrNull()
    }
    val difference = remember(parsedActualBalance, summary.clearedBalance) {
        parsedActualBalance?.let { BankReconciler.computeDifference(it, summary.clearedBalance) }
    }
    val isBalanced = difference != null && BankReconciler.isBalanced(difference)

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
                        incomeStreams = incomeStreams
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
    val reconciledItems = remember(transactions) {
        transactions
            .filter { it.reconcileStatus == ReconcileStatus.RECONCILED }
            .sortedByDescending { it.date }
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
                                text = if (summary.hasEverReconciled) {
                                    "Last reconciled ${formatShortDate(summary.reconciledAt)}"
                                } else {
                                    "Match BudgetQuest to your real bank"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyTextMuted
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
        },
        bottomBar = {
            if (parsedActualBalance != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isBalanced) {
                            Button(
                                onClick = {
                                    onReconcile(parsedActualBalance, false)
                                    actualBalanceInput = ""
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MintAccent,
                                    contentColor = MintOnAccent
                                )
                            ) {
                                Icon(Lucide.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Match & Lock at $${"%,.2f".format(parsedActualBalance)}",
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        } else if (!summary.hasEverReconciled) {
                            Button(
                                onClick = {
                                    onReconcile(parsedActualBalance, false)
                                    actualBalanceInput = ""
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MintAccent,
                                    contentColor = MintOnAccent
                                )
                            ) {
                                Icon(Lucide.CheckCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Set Bank Balance to $${"%,.2f".format(parsedActualBalance)}",
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        } else {
                            val diffVal = difference ?: 0.0
                            val sign = if (diffVal > 0) "+" else "-"
                            Button(
                                onClick = {
                                    onReconcile(parsedActualBalance, true)
                                    actualBalanceInput = ""
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NavyCardSurface,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Lucide.Scale, contentDescription = null, tint = MintAccent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Adjust by $sign$${"%,.2f".format(abs(diffVal))} & Lock",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(
                                onClick = {
                                    onReconcile(parsedActualBalance, false)
                                    actualBalanceInput = ""
                                },
                                modifier = Modifier.fillMaxWidth().height(36.dp)
                            ) {
                                Text(
                                    text = "Just Sync Balance to $${"%,.2f".format(parsedActualBalance)} (No Adjustment)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. HERO BALANCE & ACTUAL BANK INPUT CARD
            item(key = "reconcile_hero_card") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(NavyCardGlow, NavyCardSurface),
                                center = Offset(480f, 180f),
                                radius = 660f
                            )
                        )
                        .border(1.dp, NavyCardBorder, RoundedCornerShape(20.dp))
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // Top Stats Row: App Balance vs Pending Items
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "APP BANK BALANCE",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = NavyTextMuted,
                                    letterSpacing = 0.7.sp
                                )
                                Text(
                                    text = formatSignedCurrency(summary.clearedBalance),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "UNCHECKED PENDING",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = NavyTextMuted,
                                    letterSpacing = 0.7.sp
                                )
                                Text(
                                    text = if (summary.unclearedCount == 0) {
                                        "None"
                                    } else {
                                        "${summary.unclearedCount} (${formatSignedCurrency(summary.unclearedNetDelta)})"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MintAccent
                                )
                            }
                        }

                        HorizontalDivider(color = NavyCardBorder)

                        // Actual Bank Balance Input (Strictly user-typed!)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "What does your banking app show right now?",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFD6DAE8),
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (!summary.hasEverReconciled) {
                                    "Type your current checking balance below to sync BudgetQuest to your real bank."
                                } else {
                                    "Check off transactions below that posted in your bank, then enter your real balance."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyTextMuted
                            )

                            OutlinedTextField(
                                value = actualBalanceInput,
                                onValueChange = { input ->
                                    val filtered = input.filter { it.isDigit() || it == '.' || it == '-' }
                                    actualBalanceInput = filtered
                                },
                                placeholder = {
                                    Text(
                                        text = "Type real bank balance (e.g. 2450.75)",
                                        color = NavyTextMuted.copy(alpha = 0.6f)
                                    )
                                },
                                prefix = {
                                    Text(
                                        text = "$",
                                        color = MintAccent,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Done
                                ),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = MintAccent,
                                    unfocusedBorderColor = NavyCardBorder,
                                    cursorColor = MintAccent,
                                    focusedContainerColor = Color(0xFF131628),
                                    unfocusedContainerColor = Color(0xFF131628)
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Live Difference Pill
                        if (difference != null) {
                            val badgeBg = when {
                                isBalanced -> MintAccent.copy(alpha = 0.18f)
                                difference > 0 -> StatusAmber.copy(alpha = 0.18f)
                                else -> CoralSoft.copy(alpha = 0.18f)
                            }
                            val badgeFg = when {
                                isBalanced -> MintAccent
                                difference > 0 -> Color(0xFFFBBF24)
                                else -> CoralSoft
                            }
                            val badgeLabel = when {
                                isBalanced -> "In sync — $0.00 difference!"
                                !summary.hasEverReconciled -> "First reconcile — tap below to set starting balance"
                                difference > 0 -> "Bank is +$${"%,.2f".format(difference)} higher than cleared"
                                else -> "Bank is -$${"%,.2f".format(-difference)} lower than cleared"
                            }

                            Surface(
                                color = badgeBg,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (isBalanced) Lucide.CircleCheck else Lucide.CircleAlert,
                                        contentDescription = null,
                                        tint = badgeFg,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = badgeLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = badgeFg
                                    )
                                }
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
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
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
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isParsingStatement) "Reading PDF..." else "Import PDF / CSV",
                                style = MaterialTheme.typography.labelLarge,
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
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Lucide.BellRing,
                                contentDescription = null,
                                tint = if (pendingCaptures.isNotEmpty()) MintAccent else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (pendingCaptures.isNotEmpty()) "Alerts (${pendingCaptures.size})" else "Bank Alerts",
                                style = MaterialTheme.typography.labelLarge,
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

            // 3. TAB SWITCHER: UNRECONCILED vs LOCKED HISTORY
            item(key = "reconcile_tabs") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        val tabs = listOf(
                            "Unreconciled (${openItems.size})",
                            "Locked (${reconciledItems.size})"
                        )
                        tabs.forEachIndexed { idx, label ->
                            val selected = activeTab == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) NavyCardSurface else Color.Transparent)
                                    .clickable { activeTab = idx }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (activeTab == 0 && openItems.isNotEmpty()) {
                        val allChecked = openItems.all { it.reconcileStatus == ReconcileStatus.CLEARED }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${summary.clearedCount} checked • ${summary.unclearedCount} pending",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = { onSetAllCleared(!allChecked) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text(
                                    text = if (allChecked) "Uncheck All" else "Check All",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            val visibleList = if (activeTab == 0) openItems else reconciledItems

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
                                imageVector = if (activeTab == 0) Lucide.CircleCheck else Lucide.Lock,
                                contentDescription = null,
                                tint = BrandEmerald,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = if (activeTab == 0) "All caught up!" else "No locked transactions yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (activeTab == 0) {
                                    "Import a bank CSV statement or log transactions to clear them here."
                                } else {
                                    "Transactions lock here once you complete a reconciliation."
                                },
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
                            .clickable {
                                if (!isLocked) onToggleCleared(tx) else onEditTransaction(tx)
                            },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isCleared) NavyCardSurface else MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(
                            1.dp,
                            when {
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
                            // Status Checkbox / Lock Icon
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

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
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
                                    if (tx.source != TransactionSource.MANUAL) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        val sourceTag = when (tx.source) {
                                            TransactionSource.CSV_IMPORT -> "CSV"
                                            TransactionSource.PDF_IMPORT -> "PDF"
                                            TransactionSource.NOTIFICATION -> "ALERT"
                                            TransactionSource.ADJUSTMENT -> "ADJ"
                                            else -> ""
                                        }
                                        if (sourceTag.isNotEmpty()) {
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
                                }
                                Text(
                                    text = buildString {
                                        append(formatShortDate(tx.date))
                                        if (envName != null) append(" • $envName")
                                        else if (!isIncome) append(" • Uncategorized")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCleared) NavyTextMuted else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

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
                        }
                    }
                }
            }
        }
    }

    // STATEMENT IMPORT PREVIEW SHEET (with interactive category picker + auto-create toggle!)
    csvParseResult?.let { result ->
        CsvImportPreviewSheet(
            parseResult = result,
            itemById = itemById,
            categoriesWithItems = categoriesWithItems,
            onDismiss = { csvParseResult = null },
            onConfirmImport = { selectedRows, autoCreate ->
                onImportCsvRows(selectedRows, autoCreate)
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CsvImportPreviewSheet(
    parseResult: CsvParseResult,
    itemById: Map<String, EnvelopeItem>,
    categoriesWithItems: List<CategoryWithItems> = emptyList(),
    onDismiss: () -> Unit,
    onConfirmImport: (List<ParsedCsvTransaction>, Boolean) -> Unit
) {
    val selectedRowIndices = remember(parseResult) {
        mutableStateMapOf<Int, Boolean>().apply {
            parseResult.rows.forEach { row ->
                // Auto-select non-duplicates; leave probable duplicates unchecked by default
                put(row.rowIndex, !row.isProbableDuplicate)
            }
        }
    }

    // Allows user to assign or override each row's budget envelope before importing!
    val assignedItemByRow = remember(parseResult) {
        mutableStateMapOf<Int, String?>().apply {
            parseResult.rows.forEach { row ->
                put(row.rowIndex, row.suggestedItemId)
            }
        }
    }
    var autoCreateMissing by remember(parseResult) { mutableStateOf(true) }
    var pickingRowForEnvelope by remember { mutableStateOf<ParsedCsvTransaction?>(null) }

    val selectedCount = selectedRowIndices.values.count { it }
    val duplicateCount = parseResult.rows.count { it.isProbableDuplicate }
    val expenseRows = parseResult.rows.filter { it.type == TransactionType.EXPENSE && selectedRowIndices[it.rowIndex] == true }
    val categorizedCount = expenseRows.count { assignedItemByRow[it.rowIndex] != null }
    val uncategorizedCount = expenseRows.size - categorizedCount

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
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
                        text = "${parseResult.detectedFormat} • ${parseResult.rows.size} rows found",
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

            // Auto-Create Missing Categories & Items Toggle
            if (uncategorizedCount > 0 || categoriesWithItems.isEmpty()) {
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

            if (duplicateCount > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = StatusAmber.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "$duplicateCount probable duplicate${if (duplicateCount == 1) "" else "s"} unchecked automatically.",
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
                    val currentItemId = assignedItemByRow[row.rowIndex]
                    val matchedEnv = currentItemId?.let { itemById[it]?.name }
                    val willAutoCreate = !isIncome && matchedEnv == null && autoCreateMissing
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
                            if (checked) BrandEmerald.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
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
                                    if (row.isProbableDuplicate) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "• Duplicate?",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = StatusWarning
                                        )
                                    }
                                }
                                if (!isIncome) {
                                    val pillBg = when {
                                        matchedEnv != null -> BrandEmerald.copy(alpha = 0.14f)
                                        willAutoCreate -> BrandTeal.copy(alpha = 0.14f)
                                        else -> StatusAmber.copy(alpha = 0.16f)
                                    }
                                    val pillFg = when {
                                        matchedEnv != null -> BrandEmeraldDark
                                        willAutoCreate -> BrandTeal
                                        else -> Color(0xFFB45309)
                                    }
                                    val pillText = when {
                                        matchedEnv != null -> matchedEnv
                                        willAutoCreate -> autoCreateLabel
                                        else -> "+ Assign Category"
                                    }
                                    Surface(
                                        onClick = {
                                            if (categoriesWithItems.isNotEmpty()) {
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
                                            if (willAutoCreate) {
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
                                            if (categoriesWithItems.isNotEmpty()) {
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
                        .map { row -> row.copy(suggestedItemId = assignedItemByRow[row.rowIndex]) }
                    onConfirmImport(chosen, autoCreateMissing)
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
                    text = "Import $selectedCount Transactions",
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
            onSelect = { _, pickedItem ->
                val newId = pickedItem?.id
                assignedItemByRow[targetRow.rowIndex] = newId
                // Auto-apply to other unassigned rows from the same merchant in this statement!
                if (newId != null) {
                    val targetNorm = MerchantCategorizer.normalize(targetRow.merchant)
                    val targetPrefix = targetNorm.split(" ").take(2).joinToString(" ")
                    if (targetPrefix.length >= 4) {
                        parseResult.rows.forEach { other ->
                            if (other.type == TransactionType.EXPENSE && assignedItemByRow[other.rowIndex] == null) {
                                val otherNorm = MerchantCategorizer.normalize(other.merchant)
                                if (otherNorm == targetNorm || otherNorm.startsWith(targetPrefix)) {
                                    assignedItemByRow[other.rowIndex] = newId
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
    var captureEnabled by remember { mutableStateOf(NotificationCapturePrefs.isEnabled(context)) }
    var hasPermission by remember { mutableStateOf(NotificationCapturePrefs.hasSystemPermission(context)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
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

            // Permission & Enable Status Banner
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
                            border = BorderStroke(1.dp, NavyCardBorder)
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
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = capture.parsedMerchant,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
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
                                        fontWeight = FontWeight.Bold,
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
    incomeStreams: List<IncomeStream> = emptyList()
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
            incomeStreams = incomeStreams
        )
    } else {
        withContext(Dispatchers.IO) {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            CsvStatementParser.parseCsv(
                csvContent = content,
                existingTransactions = existingTransactions,
                envelopeItems = envelopeItems,
                categoriesWithItems = categoriesWithItems,
                incomeStreams = incomeStreams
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
