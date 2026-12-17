package com.henry.budgetmvp.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.BillFrequency
import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.PayeeRule
import com.henry.budgetmvp.ui.theme.*
import com.henry.budgetmvp.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs
import kotlin.math.round

data class SetupWizardSubmission(
    val incomeStreams: List<DetectedIncomeStream>,
    val recurringBills: List<DetectedRecurringBill>,
    val variableExpenses: List<SuggestedVariableEnvelope>,
    val startingBankBalance: Double? = null
)

private enum class OnboardingPopupStep(val stepNumber: Int, val shortLabel: String) {
    WELCOME(1, "Welcome"),
    INCOME_NAME(2, "Income Name"),
    INCOME_AMOUNT(3, "Amount"),
    INCOME_DAYS(4, "Paydays"),
    CSV_SCAN(5, "3-Mo Scan"),
    CONFIRM_BILLS(6, "Bills"),
    CONFIRM_SPENDING(7, "Budget")
}

/**
 * Step-by-step guided pop-up onboarding overlay.
 * Renders one focused pop-up card at a time floating cleanly over the app:
 *  1. Welcome
 *  2. Income Source Name
 *  3. Payment Amount
 *  4. Pick Payday(s) on Month Calendar (auto-detects Monthly, Bi-Weekly, or Irregular)
 *  5. Optional 3-Month Bank CSV / PDF Scan (or finish right away with income)
 *  6. Confirm Recurring Bills (if CSV scanned)
 *  7. Review Everyday Spending Averages & Launch Budget (if CSV scanned)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstTimeSetupPopup(
    userName: String,
    targetYearMonth: YearMonth,
    existingCategoriesWithItems: List<CategoryWithItems>,
    payeeRules: List<PayeeRule>,
    isReturningUser: Boolean = false,
    onApplySetup: (SetupWizardSubmission) -> Unit,
    onSkipOrClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentStep by remember { mutableStateOf(OnboardingPopupStep.WELCOME) }
    var isScanning by remember { mutableStateOf(false) }

    var scanError by remember { mutableStateOf<String?>(null) }
    var showExportHelp by remember { mutableStateOf(false) }
    var scanPlan by remember { mutableStateOf<FirstTimeBudgetPlan?>(null) }

    // Current income draft (Pop-Ups 2 -> 3 -> 4)
    var incomeSourceName by remember { mutableStateOf("") }
    var incomeAmountText by remember { mutableStateOf("") }
    var includeCurrentDraftIncome by remember { mutableStateOf(false) }
    val selectedPayDays = remember { mutableStateListOf<Int>() }
    val savedExtraIncomes = remember { mutableStateListOf<DetectedIncomeStream>() }

    // Scanned bills & variable expenses (Pop-Ups 6 -> 7)
    val editableBills = remember { mutableStateListOf<DetectedRecurringBill>() }
    val selectedBillKeys = remember { mutableStateMapOf<String, Boolean>() }

    val editableVariables = remember { mutableStateListOf<SuggestedVariableEnvelope>() }
    val selectedVariableKeys = remember { mutableStateMapOf<String, Boolean>() }

    var useDetectedBalance by remember { mutableStateOf(true) }

    // Inline Edit Dialogs
    var editingBill by remember { mutableStateOf<DetectedRecurringBill?>(null) }
    var editingVariable by remember { mutableStateOf<SuggestedVariableEnvelope?>(null) }

    val parsedAmount = incomeAmountText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val isBlankOrZeroAmount = parsedAmount <= 0.0
    val resolvedIncomeName = incomeSourceName.trim().ifBlank { "Paycheck" }

    androidx.activity.compose.BackHandler(enabled = currentStep != OnboardingPopupStep.WELCOME) {
        currentStep = when {
            currentStep == OnboardingPopupStep.CSV_SCAN && isBlankOrZeroAmount -> OnboardingPopupStep.INCOME_AMOUNT
            currentStep == OnboardingPopupStep.INCOME_NAME && savedExtraIncomes.isNotEmpty() -> OnboardingPopupStep.CSV_SCAN
            else -> OnboardingPopupStep.entries[(currentStep.ordinal - 1).coerceAtLeast(0)]
        }
    }

    val currentDraftIncome: DetectedIncomeStream? = remember(
        resolvedIncomeName,
        parsedAmount,
        includeCurrentDraftIncome,
        selectedPayDays.toList(),
        targetYearMonth
    ) {
        when {
            parsedAmount > 0.0 -> FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
                sourceName = resolvedIncomeName,
                perPaymentAmount = parsedAmount,
                selectedDays = selectedPayDays.toSet(),
                targetYearMonth = targetYearMonth,
                key = "onboarding_primary_income"
            )
            includeCurrentDraftIncome -> FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
                sourceName = resolvedIncomeName,
                perPaymentAmount = 0.0,
                selectedDays = emptySet(),
                targetYearMonth = targetYearMonth,
                key = "onboarding_primary_income"
            )
            else -> null
        }
    }

    val allConfirmedIncomes: List<DetectedIncomeStream> = remember(
        currentDraftIncome,
        savedExtraIncomes.toList()
    ) {
        buildList {
            addAll(savedExtraIncomes)
            currentDraftIncome?.let { add(it) }
        }
    }

    fun populateFromPlan(plan: FirstTimeBudgetPlan) {
        scanPlan = plan

        editableBills.clear()
        selectedBillKeys.clear()
        plan.recurringBills.forEach { bill ->
            editableBills.add(bill)
            selectedBillKeys[bill.key] = true
        }

        editableVariables.clear()
        selectedVariableKeys.clear()
        plan.variableExpenses.forEach { env ->
            editableVariables.add(env)
            selectedVariableKeys[env.key] = true
        }

        if (allConfirmedIncomes.isEmpty() && plan.incomeStreams.isNotEmpty()) {
            savedExtraIncomes.addAll(plan.incomeStreams)
        }

        useDetectedBalance = plan.detectedEndingBalance != null && !isReturningUser
    }

    val multiFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        isScanning = true
        scanError = null
        scope.launch {
            try {
                val parseOutcome = withContext(Dispatchers.IO) {
                    val allRows = mutableListOf<ParsedCsvTransaction>()
                    var latestBalanceDate = ""
                    var latestEndingBalance: Double? = null

                    for (uri in uris) {
                        val fileName = resolveUriDisplayName(context, uri)
                        val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase()
                        val isPdf = mimeType.contains("pdf") || fileName.lowercase().endsWith(".pdf")

                        if (isPdf) {
                            val result = PdfStatementParser.extractAndParsePdf(
                                context = context,
                                uri = uri
                            )
                            allRows.addAll(result.rows)
                            if (result.detectedEndingBalance != null) {
                                val maxRowDate = result.rows.maxOfOrNull { it.date } ?: ""
                                if (maxRowDate >= latestBalanceDate) {
                                    latestBalanceDate = maxRowDate
                                    latestEndingBalance = result.detectedEndingBalance
                                }
                            }
                        } else {
                            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()
                                ?.use { it.readText() } ?: continue
                            val result = CsvStatementParser.parseCsv(csvContent = text)
                            allRows.addAll(result.rows)
                            if (result.detectedEndingBalance != null) {
                                val maxRowDate = result.rows.maxOfOrNull { it.date } ?: ""
                                if (maxRowDate >= latestBalanceDate) {
                                    latestBalanceDate = maxRowDate
                                    latestEndingBalance = result.detectedEndingBalance
                                }
                            }
                        }
                    }

                    val dedupedRows = allRows.distinctBy {
                        "${it.date}|${it.type}|${"%.2f".format(it.amount)}|${it.merchant.trim().lowercase()}"
                    }
                    dedupedRows to latestEndingBalance
                }

                val (dedupedRows, endingBal) = parseOutcome
                if (dedupedRows.isEmpty()) {
                    scanError = "We couldn't find any readable transactions in those file(s). Try exporting a standard bank CSV or PDF statement."
                } else {
                    val plan = withContext(Dispatchers.Default) {
                        FirstTimeBudgetAnalyzer.analyze(
                            rows = dedupedRows,
                            detectedEndingBalance = endingBal,
                            targetYearMonth = targetYearMonth,
                            categoriesWithItems = existingCategoriesWithItems,
                            payeeRules = payeeRules
                        )
                    }
                    populateFromPlan(plan)
                    currentStep = OnboardingPopupStep.CONFIRM_BILLS
                }
            } catch (e: Exception) {
                scanError = "Could not read statement: ${e.localizedMessage ?: "unexpected error"}"
            } finally {
                isScanning = false
            }
        }
    }

    val activeBills = editableBills.filter { selectedBillKeys[it.key] == true }
    val activeVariables = editableVariables.filter { selectedVariableKeys[it.key] == true }
    val totalMonthlyIncome = allConfirmedIncomes.sumOf { it.estimatedMonthlyTotal }
    val totalMonthlyBills = activeBills.sumOf { estimateMonthlyBillAmount(it, targetYearMonth) }
    val totalMonthlyVariable = activeVariables.sumOf { it.suggestedBudget }
    val readyToAssign = totalMonthlyIncome - totalMonthlyBills - totalMonthlyVariable

    val monthLabel = remember(targetYearMonth) {
        targetYearMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
    }
    val firstName = remember(userName) {
        userName.trim().split(" ").firstOrNull().orEmpty().ifBlank { "there" }
    }

    val totalVisualSteps = if (scanPlan != null || currentStep.stepNumber >= 6) 7 else 5

    // Dimmed full-screen modal backdrop hosting one centered pop-up card
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.64f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) { /* Absorb background touches so the user stays focused on the pop-up */ }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 18.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .wrapContentHeight(),
            shape = RoundedCornerShape(26.dp),
            color = NavyCardSurface,
            shadowElevation = 24.dp,
            border = BorderStroke(1.2.dp, MintAccent.copy(alpha = 0.45f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(NavyCardGlow.copy(alpha = 0.45f), NavyCardSurface)
                        )
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // --- COMPACT POP-UP TOP BAR (Step Counter + Progress Dots + Close/Skip) ---
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                color = MintAccent.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "STEP ${currentStep.stepNumber} OF $totalVisualSteps",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MintAccent,
                                    letterSpacing = 0.6.sp
                                )
                            }
                            Text(
                                text = currentStep.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyTextMuted,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        TextButton(
                            onClick = onSkipOrClose,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (isReturningUser) "Close" else "Skip",
                                style = MaterialTheme.typography.labelMedium,
                                color = NavyTextMuted,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Slim segmented progress bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        for (idx in 1..totalVisualSteps) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (idx <= currentStep.stepNumber) MintAccent else NavyTrack
                                    )
                            )
                        }
                    }

                    // --- ANIMATED SINGLE-QUESTION POP-UP BODY ---
                    AnimatedContent(
                        targetState = currentStep,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "onboarding_popup_step"
                    ) { step ->
                        when (step) {
                            OnboardingPopupStep.WELCOME -> {
                                PopupWelcomeBody(
                                    firstName = firstName,
                                    monthLabel = monthLabel,
                                    onStart = { currentStep = OnboardingPopupStep.INCOME_NAME },
                                    onSkip = onSkipOrClose
                                )
                            }

                            OnboardingPopupStep.INCOME_NAME -> {
                                PopupIncomeNameBody(
                                    isAdditional = savedExtraIncomes.isNotEmpty(),
                                    savedCount = savedExtraIncomes.size,
                                    sourceName = incomeSourceName,
                                    onSourceNameChange = { incomeSourceName = it },
                                    onBack = {
                                        if (savedExtraIncomes.isNotEmpty()) {
                                            includeCurrentDraftIncome = false
                                            currentStep = OnboardingPopupStep.CSV_SCAN
                                        } else {
                                            currentStep = OnboardingPopupStep.WELCOME
                                        }
                                    },
                                    onNext = {
                                        includeCurrentDraftIncome = true
                                        currentStep = OnboardingPopupStep.INCOME_AMOUNT
                                    }
                                )
                            }

                            OnboardingPopupStep.INCOME_AMOUNT -> {
                                PopupIncomeAmountBody(
                                    incomeLabel = resolvedIncomeName,
                                    amountText = incomeAmountText,
                                    onAmountChange = { input ->
                                        val filtered = input.filter { it.isDigit() || it == '.' }
                                        if (filtered.count { it == '.' } <= 1) {
                                            incomeAmountText = filtered
                                        }
                                    },
                                    canProceed = true,
                                    onBack = { currentStep = OnboardingPopupStep.INCOME_NAME },
                                    onNext = {
                                        includeCurrentDraftIncome = true
                                        if (parsedAmount > 0.0) {
                                            currentStep = OnboardingPopupStep.INCOME_DAYS
                                        } else {
                                            // Contractor / variable income: skip payday calendar straight to Step 5
                                            selectedPayDays.clear()
                                            currentStep = OnboardingPopupStep.CSV_SCAN
                                        }
                                    }
                                )
                            }

                            OnboardingPopupStep.INCOME_DAYS -> {
                                PopupIncomeDaysBody(
                                    incomeLabel = resolvedIncomeName,
                                    perPaymentAmount = parsedAmount,
                                    targetYearMonth = targetYearMonth,
                                    monthLabel = monthLabel,
                                    selectedDays = selectedPayDays.toSet(),
                                    onToggleDay = { day ->
                                        if (selectedPayDays.contains(day)) {
                                            selectedPayDays.remove(day)
                                        } else {
                                            selectedPayDays.add(day)
                                        }
                                    },
                                    onClearDays = { selectedPayDays.clear() },
                                    onAddAnotherIncome = {
                                        currentDraftIncome?.let { draft ->
                                            savedExtraIncomes.add(
                                                draft.copy(key = "onboarding_extra_${UUID.randomUUID()}")
                                            )
                                            incomeSourceName = ""
                                            incomeAmountText = ""
                                            includeCurrentDraftIncome = false
                                            selectedPayDays.clear()
                                            currentStep = OnboardingPopupStep.INCOME_NAME
                                        }
                                    },
                                    onBack = { currentStep = OnboardingPopupStep.INCOME_AMOUNT },
                                    onNext = { currentStep = OnboardingPopupStep.CSV_SCAN }
                                )
                            }

                            OnboardingPopupStep.CSV_SCAN -> {
                                PopupCsvScanBody(
                                    confirmedIncomes = allConfirmedIncomes,
                                    totalMonthlyIncome = totalMonthlyIncome,
                                    isScanning = isScanning,
                                    scanError = scanError,
                                    showExportHelp = showExportHelp,
                                    skippedPaydays = isBlankOrZeroAmount,
                                    onToggleExportHelp = { showExportHelp = !showExportHelp },
                                    onAddAnotherIncome = {
                                        currentDraftIncome?.let { draft ->
                                            savedExtraIncomes.add(
                                                draft.copy(key = "onboarding_extra_${UUID.randomUUID()}")
                                            )
                                        }
                                        incomeSourceName = ""
                                        incomeAmountText = ""
                                        includeCurrentDraftIncome = false
                                        selectedPayDays.clear()
                                        currentStep = OnboardingPopupStep.INCOME_NAME
                                    },
                                    onBack = {
                                        currentStep = if (isBlankOrZeroAmount) {
                                            OnboardingPopupStep.INCOME_AMOUNT
                                        } else {
                                            OnboardingPopupStep.INCOME_DAYS
                                        }
                                    },
                                    onPickFiles = {
                                        multiFilePicker.launch(
                                            arrayOf(
                                                "text/csv",
                                                "text/comma-separated-values",
                                                "application/csv",
                                                "text/plain",
                                                "application/pdf",
                                                "*/*"
                                            )
                                        )
                                    },
                                    onFinishWithIncomeOnly = {
                                        onApplySetup(
                                            SetupWizardSubmission(
                                                incomeStreams = allConfirmedIncomes,
                                                recurringBills = emptyList(),
                                                variableExpenses = emptyList(),
                                                startingBankBalance = null
                                            )
                                        )
                                    }
                                )
                            }

                            OnboardingPopupStep.CONFIRM_BILLS -> {
                                PopupConfirmBillsBody(
                                    plan = scanPlan,
                                    bills = editableBills,
                                    selectedKeys = selectedBillKeys,
                                    targetYearMonth = targetYearMonth,
                                    totalMonthlyBills = totalMonthlyBills,
                                    onToggle = { key, checked -> selectedBillKeys[key] = checked },
                                    onEdit = { editingBill = it },
                                    onBack = { currentStep = OnboardingPopupStep.CSV_SCAN },
                                    onNext = { currentStep = OnboardingPopupStep.CONFIRM_SPENDING }
                                )
                            }

                            OnboardingPopupStep.CONFIRM_SPENDING -> {
                                PopupConfirmSpendingBody(
                                    monthLabel = monthLabel,
                                    monthsCovered = scanPlan?.monthsCovered ?: 1.0,
                                    totalMonthlyIncome = totalMonthlyIncome,
                                    totalMonthlyBills = totalMonthlyBills,
                                    totalMonthlyVariable = totalMonthlyVariable,
                                    readyToAssign = readyToAssign,
                                    variables = editableVariables,
                                    selectedKeys = selectedVariableKeys,
                                    detectedEndingBalance = scanPlan?.detectedEndingBalance,
                                    useDetectedBalance = useDetectedBalance,
                                    onToggleBalance = { useDetectedBalance = it },
                                    onToggleVariable = { key, checked -> selectedVariableKeys[key] = checked },
                                    onQuickAdjust = { env, delta ->
                                        val idx = editableVariables.indexOfFirst { it.key == env.key }
                                        if (idx >= 0) {
                                            val nextAmt = (env.suggestedBudget + delta).coerceAtLeast(0.0)
                                            editableVariables[idx] = env.copy(suggestedBudget = nextAmt)
                                        }
                                    },
                                    onEditVariable = { editingVariable = it },
                                    onBack = { currentStep = OnboardingPopupStep.CONFIRM_BILLS },
                                    onCreateBudget = {
                                        onApplySetup(
                                            SetupWizardSubmission(
                                                incomeStreams = allConfirmedIncomes,
                                                recurringBills = activeBills,
                                                variableExpenses = activeVariables,
                                                startingBankBalance = if (useDetectedBalance) scanPlan?.detectedEndingBalance else null
                                            )
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // --- EDIT RECURRING BILL DIALOG ---
    editingBill?.let { bill ->
        EditSetupBillDialog(
            bill = bill,
            onDismiss = { editingBill = null },
            onSave = { updated ->
                val idx = editableBills.indexOfFirst { it.key == bill.key }
                if (idx >= 0) editableBills[idx] = updated
                selectedBillKeys[updated.key] = true
                editingBill = null
            }
        )
    }

    // --- EDIT VARIABLE EXPENSE AMOUNT DIALOG ---
    editingVariable?.let { env ->
        EditSetupVariableDialog(
            envelope = env,
            onDismiss = { editingVariable = null },
            onSave = { updated ->
                val idx = editableVariables.indexOfFirst { it.key == env.key }
                if (idx >= 0) editableVariables[idx] = updated
                selectedVariableKeys[updated.key] = true
                editingVariable = null
            }
        )
    }
}

@Composable
private fun PopupWelcomeBody(
    firstName: String,
    monthLabel: String,
    onStart: () -> Unit,
    onSkip: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            color = MintAccent.copy(alpha = 0.16f),
            shape = CircleShape,
            border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.4f)),
            modifier = Modifier.size(62.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Lucide.WandSparkles, null, tint = MintAccent, modifier = Modifier.size(28.dp))
            }
        }

        Text(
            text = "Welcome, $firstName!",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center
        )

        Text(
            text = "Let's build your $monthLabel budget one simple step at a time. We'll start with your income, then optionally scan a 3-month bank CSV to fill in bills and average spending automatically.",
            style = MaterialTheme.typography.bodyMedium,
            color = NavyTextMuted,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MintAccent,
                contentColor = MintOnAccent
            )
        ) {
            Text("Let's Get Started", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Spacer(modifier = Modifier.width(8.dp))
            Icon(Lucide.ArrowRight, null, modifier = Modifier.size(18.dp))
        }

        TextButton(onClick = onSkip) {
            Text(
                text = "Skip for now — I'll explore on my own",
                style = MaterialTheme.typography.labelMedium,
                color = NavyTextMuted
            )
        }
    }
}

@Composable
private fun PopupIncomeNameBody(
    isAdditional: Boolean,
    savedCount: Int,
    sourceName: String,
    onSourceNameChange: (String) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val quickNames = listOf("Paycheck", "Salary", "Business", "Contract")

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = if (isAdditional) "Add another income source" else "What's your first income source?",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White
        )

        Text(
            text = if (isAdditional) {
                "You already added $savedCount income${if (savedCount == 1) "" else "s"}. Name this next one (e.g., partner's job or side gig)."
            } else {
                "Give your main paycheck a quick label so you recognize it on your budget and calendar."
            },
            style = MaterialTheme.typography.bodySmall,
            color = NavyTextMuted,
            lineHeight = 18.sp
        )

        OutlinedTextField(
            value = sourceName,
            onValueChange = onSourceNameChange,
            label = { Text("Employer or Income Name") },
            placeholder = { Text("e.g., Main Job, Modine, Consulting") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = darkPopupTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            quickNames.forEach { preset ->
                val selected = sourceName.equals(preset, ignoreCase = true)
                Surface(
                    onClick = { onSourceNameChange(preset) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) MintAccent.copy(alpha = 0.22f) else NavyTrack.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, if (selected) MintAccent else NavyCardBorder)
                ) {
                    Text(
                        text = preset,
                        modifier = Modifier.padding(vertical = 8.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) MintAccent else Color.White,
                        maxLines = 1
                    )
                }
            }
        }

        PopupNavButtons(
            onBack = onBack,
            nextLabel = "Next",
            onNext = onNext
        )
    }
}

@Composable
private fun PopupIncomeAmountBody(
    incomeLabel: String,
    amountText: String,
    onAmountChange: (String) -> Unit,
    canProceed: Boolean,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val isBlankAmount = amountText.isBlank() || (amountText.toDoubleOrNull() ?: 0.0) <= 0.0

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "How much do you get paid each time?",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White
        )

        Text(
            text = "Enter your typical take-home payment for \"$incomeLabel\" — or leave it blank if you're a contractor or paid on varying days so you can log payments as they arrive.",
            style = MaterialTheme.typography.bodySmall,
            color = NavyTextMuted,
            lineHeight = 18.sp
        )

        OutlinedTextField(
            value = amountText,
            onValueChange = onAmountChange,
            label = { Text("Amount Per Payment (Optional)") },
            placeholder = { Text("Leave blank for variable / contractor") },
            prefix = {
                Text(
                    text = "$ ",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MintAccent
                )
            },
            textStyle = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = darkPopupTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )

        if (isBlankAmount) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MintAccent.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Lucide.Briefcase, null, tint = MintAccent, modifier = Modifier.size(16.dp))
                    Text(
                        text = "\"$incomeLabel\" will be saved as an Irregular / Contractor source (no fixed paydays) so you can log any payment under it anytime.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        PopupNavButtons(
            onBack = onBack,
            nextLabel = if (isBlankAmount) "Continue Without Amount" else "Next",
            nextEnabled = canProceed,
            onNext = onNext
        )
    }
}

@Composable
private fun PopupIncomeDaysBody(
    incomeLabel: String,
    perPaymentAmount: Double,
    targetYearMonth: YearMonth,
    monthLabel: String,
    selectedDays: Set<Int>,
    onToggleDay: (Int) -> Unit,
    onClearDays: () -> Unit,
    onAddAnotherIncome: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val sortedDays = remember(selectedDays) { selectedDays.sorted() }
    val inferredDraft = remember(incomeLabel, perPaymentAmount, sortedDays, targetYearMonth) {
        FirstTimeBudgetAnalyzer.buildIncomeFromSelectedDays(
            sourceName = incomeLabel,
            perPaymentAmount = perPaymentAmount,
            selectedDays = selectedDays,
            targetYearMonth = targetYearMonth
        )
    }

    val badgeTitle = remember(sortedDays, inferredDraft) {
        when {
            sortedDays.isEmpty() -> "Tap your payday(s) on the calendar"
            inferredDraft.payScheduleType == "MONTHLY" ->
                "Monthly • ${formatOrdinalDay(sortedDays.first())} (\$${"%,.2f".format(inferredDraft.estimatedMonthlyTotal)}/mo)"
            inferredDraft.payScheduleType == "BI_WEEKLY" ->
                "Bi-Weekly • ${formatOrdinalDay(sortedDays[0])} & ${formatOrdinalDay(sortedDays[1])} (\$${"%,.2f".format(inferredDraft.estimatedMonthlyTotal)}/mo)"
            else ->
                "Irregular • ${sortedDays.joinToString(", ") { formatOrdinalDay(it) }} (\$${"%,.2f".format(inferredDraft.estimatedMonthlyTotal)}/mo)"
        }
    }

    val badgeHint = remember(sortedDays, inferredDraft) {
        when {
            sortedDays.isEmpty() -> "1 day = Monthly • 2 days 2 weeks apart = Bi-Weekly • Anything else = Irregular"
            inferredDraft.payScheduleType == "MONTHLY" -> "1 day selected — automatically set as Monthly income."
            inferredDraft.payScheduleType == "BI_WEEKLY" -> "2 days exactly 14 days apart — automatically set as Bi-Weekly."
            else -> "Custom payday pattern — automatically set as Irregular payment."
        }
    }

    val isIrregularSelected = sortedDays.isNotEmpty() && inferredDraft.payScheduleType == "IRREGULAR"
    val badgeAccent = when {
        sortedDays.isEmpty() -> NavyTextMuted
        isIrregularSelected -> Color(0xFFFBBF24)
        else -> MintAccent
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Which day(s) do you get paid?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
                Text(
                    text = "$monthLabel • \$${"%,.2f".format(perPaymentAmount)} per payment",
                    style = MaterialTheme.typography.labelSmall,
                    color = MintAccent,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (selectedDays.isNotEmpty()) {
                TextButton(
                    onClick = onClearDays,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("Clear", color = NavyTextMuted, fontSize = 12.sp)
                }
            }
        }

        // Weekday header row
        Row(modifier = Modifier.fillMaxWidth()) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach { letter ->
                Text(
                    text = letter,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = NavyTextMuted
                )
            }
        }

        // Compact 7-column calendar grid
        val daysInMonth = targetYearMonth.lengthOfMonth()
        val firstOffset = targetYearMonth.atDay(1).dayOfWeek.value % 7
        val totalRows = (firstOffset + daysInMonth + 6) / 7

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (row in 0 until totalRows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (col in 0 until 7) {
                        val dayNum = row * 7 + col - firstOffset + 1
                        if (dayNum in 1..daysInMonth) {
                            val selected = dayNum in selectedDays
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) MintAccent else NavyTrack.copy(alpha = 0.6f))
                                    .clickable { onToggleDay(dayNum) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dayNum.toString(),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                                    color = if (selected) MintOnAccent else Color.White
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.weight(1f).height(36.dp))
                        }
                    }
                }
            }
        }

        // Live auto-detected schedule badge
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = if (sortedDays.isEmpty()) NavyTrack.copy(alpha = 0.65f) else badgeAccent.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, badgeAccent.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = badgeTitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (sortedDays.isEmpty()) Color.White else badgeAccent
                )
                Text(
                    text = badgeHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = NavyTextMuted,
                    lineHeight = 15.sp
                )
            }
        }

        // Subtle option to add another income source
        TextButton(
            onClick = onAddAnotherIncome,
            modifier = Modifier.align(Alignment.CenterHorizontally),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Icon(Lucide.Plus, null, tint = MintAccent, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Save & add another income source",
                style = MaterialTheme.typography.labelMedium,
                color = MintAccent,
                fontWeight = FontWeight.Bold
            )
        }

        PopupNavButtons(
            onBack = onBack,
            nextLabel = "Next",
            onNext = onNext
        )
    }
}

@Composable
private fun PopupCsvScanBody(
    confirmedIncomes: List<DetectedIncomeStream>,
    totalMonthlyIncome: Double,
    isScanning: Boolean,
    scanError: String?,
    showExportHelp: Boolean,
    skippedPaydays: Boolean = false,
    onToggleExportHelp: () -> Unit,
    onAddAnotherIncome: () -> Unit = {},
    onBack: () -> Unit,
    onPickFiles: () -> Unit,
    onFinishWithIncomeOnly: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Saved income recap chip
        if (confirmedIncomes.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MintAccent.copy(alpha = 0.13f),
                border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Lucide.CircleCheck, null, tint = MintAccent, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = confirmedIncomes.joinToString(" + ") { it.sourceName },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (totalMonthlyIncome <= 0.0) {
                                confirmedIncomes.last().scheduleLabel
                            } else {
                                "${confirmedIncomes.last().scheduleLabel} • \$${"%,.2f".format(totalMonthlyIncome)}/mo"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MintAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    TextButton(
                        onClick = onAddAnotherIncome,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Icon(Lucide.Plus, null, tint = MintAccent, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text("Add", style = MaterialTheme.typography.labelSmall, color = MintAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Text(
            text = "Scan 3 months of bank statements?",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White
        )

        Text(
            text = "Import a 3-month bank CSV (or PDF) and we'll automatically spot your recurring bills and average monthly spending — without importing any old transactions.",
            style = MaterialTheme.typography.bodySmall,
            color = NavyTextMuted,
            lineHeight = 18.sp
        )

        if (scanError != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = CoralSoft.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, CoralSoft.copy(alpha = 0.45f))
            ) {
                Text(
                    text = scanError,
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White
                )
            }
        }

        Button(
            onClick = onPickFiles,
            enabled = !isScanning,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MintAccent,
                contentColor = MintOnAccent
            )
        ) {
            if (isScanning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.5.dp,
                    color = MintOnAccent
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Scanning Statements...", fontWeight = FontWeight.ExtraBold)
            } else {
                Icon(Lucide.FileSpreadsheet, null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Select 3-Month CSV / PDF", fontWeight = FontWeight.ExtraBold)
            }
        }

        OutlinedButton(
            onClick = onFinishWithIncomeOnly,
            enabled = !isScanning,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, NavyCardBorder)
        ) {
            Text(
                text = "Skip CSV & Start Budgeting",
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }

        // Collapsible bank export help
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { onToggleExportHelp() },
            shape = RoundedCornerShape(10.dp),
            color = NavyTrack.copy(alpha = 0.55f)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "How do I export a 3-month CSV?",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MintAccent
                    )
                    Icon(
                        imageVector = if (showExportHelp) Lucide.ChevronUp else Lucide.ChevronDown,
                        contentDescription = null,
                        tint = NavyTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
                AnimatedVisibility(visible = showExportHelp) {
                    Text(
                        text = "Open your Checking account on your bank's site or app → Export / Download Transactions → Last 90 days → CSV (or pick 3 monthly PDFs at once).",
                        modifier = Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = NavyTextMuted,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        TextButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.Start),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
        ) {
            Icon(Lucide.ArrowLeft, null, tint = NavyTextMuted, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (skippedPaydays) "Back to Amount" else "Back to Paydays",
                color = NavyTextMuted,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun PopupConfirmBillsBody(
    plan: FirstTimeBudgetPlan?,
    bills: List<DetectedRecurringBill>,
    selectedKeys: Map<String, Boolean>,
    targetYearMonth: YearMonth,
    totalMonthlyBills: Double,
    onToggle: (String, Boolean) -> Unit,
    onEdit: (DetectedRecurringBill) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Confirm Recurring Bills (${bills.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White
        )
        Text(
            text = if (plan != null) {
                "Scanned ${plan.totalRowsAnalyzed} entries (${plan.dateRangeLabel}). Uncheck non-bills or tap the pencil to rename."
            } else {
                "Uncheck anything you don't want on your bill calendar, or tap the pencil to rename."
            },
            style = MaterialTheme.typography.bodySmall,
            color = NavyTextMuted,
            lineHeight = 17.sp
        )

        if (bills.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = NavyTrack.copy(alpha = 0.6f)
            ) {
                Text(
                    text = "No fixed recurring bills found in those statements — tap Next to review your average everyday spending.",
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = NavyTextMuted,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(bills, key = { it.key }) { bill ->
                    val checked = selectedKeys[bill.key] == true
                    val monthlyEst = estimateMonthlyBillAmount(bill, targetYearMonth)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = if (checked) NavyTrack.copy(alpha = 0.8f) else NavyTrack.copy(alpha = 0.35f),
                        border = BorderStroke(
                            1.dp,
                            if (checked) MintAccent.copy(alpha = 0.35f) else NavyCardBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggle(bill.key, !checked) }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggle(bill.key, it) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = MintAccent,
                                    checkmarkColor = MintOnAccent
                                )
                            )
                            Column(
                                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = bill.suggestedItemName.ifBlank { bill.displayName },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatBillBadge(bill)} • \$${"%,.2f".format(bill.typicalAmount)}${if (bill.billFrequency != BillFrequency.MONTHLY) "/pmt (~\$${"%,.0f".format(monthlyEst)}/mo)" else "/mo"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MintAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onEdit(bill) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Lucide.Pencil, "Edit bill", tint = MintAccent, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Est. Monthly Bills", style = MaterialTheme.typography.labelSmall, color = NavyTextMuted)
            Text(
                text = "\$${"%,.2f".format(totalMonthlyBills)}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            )
        }

        PopupNavButtons(
            onBack = onBack,
            nextLabel = "Next",
            onNext = onNext
        )
    }
}

@Composable
private fun PopupConfirmSpendingBody(
    monthLabel: String,
    monthsCovered: Double,
    totalMonthlyIncome: Double,
    totalMonthlyBills: Double,
    totalMonthlyVariable: Double,
    readyToAssign: Double,
    variables: List<SuggestedVariableEnvelope>,
    selectedKeys: Map<String, Boolean>,
    detectedEndingBalance: Double?,
    useDetectedBalance: Boolean,
    onToggleBalance: (Boolean) -> Unit,
    onToggleVariable: (String, Boolean) -> Unit,
    onQuickAdjust: (SuggestedVariableEnvelope, Double) -> Unit,
    onEditVariable: (SuggestedVariableEnvelope) -> Unit,
    onBack: () -> Unit,
    onCreateBudget: () -> Unit
) {
    val isOverBudget = readyToAssign < -0.01

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Review Your $monthLabel Budget",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White
        )

        // Compact live balance summary
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = NavyTrack.copy(alpha = 0.75f),
            border = BorderStroke(1.dp, if (isOverBudget) CoralSoft.copy(alpha = 0.55f) else MintAccent.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MiniStat("Income", "\$${"%,.0f".format(totalMonthlyIncome)}", MintAccent)
                    MiniStat("Bills", "\$${"%,.0f".format(totalMonthlyBills)}", Color.White)
                    MiniStat("Everyday", "\$${"%,.0f".format(totalMonthlyVariable)}", Color.White)
                }
                HorizontalDivider(color = NavyCardBorder)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isOverBudget) "Over Planned Income" else "Ready to Assign (${"%.1f".format(monthsCovered)}-mo avg)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isOverBudget) CoralSoft else MintAccent
                    )
                    Text(
                        text = "${if (isOverBudget) "-" else "+"}\$${"%,.0f".format(abs(readyToAssign))}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black,
                        color = if (isOverBudget) CoralSoft else MintAccent
                    )
                }
            }
        }

        // Optional starting checking balance switch
        if (detectedEndingBalance != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = NavyTrack.copy(alpha = 0.55f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Set Starting Balance (\$${"%,.2f".format(detectedEndingBalance)})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "Anchors your Paycheck Planner to checking",
                            style = MaterialTheme.typography.labelSmall,
                            color = NavyTextMuted
                        )
                    }
                    Switch(
                        checked = useDetectedBalance,
                        onCheckedChange = onToggleBalance,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MintOnAccent,
                            checkedTrackColor = MintAccent
                        )
                    )
                }
            }
        }

        if (variables.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 225.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(variables, key = { it.key }) { env ->
                    val checked = selectedKeys[env.key] == true
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = if (checked) NavyTrack.copy(alpha = 0.8f) else NavyTrack.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, NavyCardBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onToggleVariable(env.key, it) },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = MintAccent,
                                        checkmarkColor = MintOnAccent
                                    )
                                )
                                Column(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
                                    Text(
                                        text = "${env.itemName} • ${env.categoryName}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val hint = if (env.topMerchants.isNotEmpty()) {
                                        "${env.topMerchants.joinToString(", ")} • "
                                    } else ""
                                    Text(
                                        text = "${hint}Avg \$${"%,.0f".format(env.monthlyAverage)}/mo",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyTextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (checked) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 44.dp, end = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Target", style = MaterialTheme.typography.labelSmall, color = NavyTextMuted)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilledTonalIconButton(
                                            onClick = { onQuickAdjust(env, -25.0) },
                                            modifier = Modifier.size(28.dp),
                                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                containerColor = NavyCardSurface,
                                                contentColor = Color.White
                                            )
                                        ) {
                                            Icon(Lucide.Minus, "Decrease $25", modifier = Modifier.size(13.dp))
                                        }
                                        Surface(
                                            onClick = { onEditVariable(env) },
                                            shape = RoundedCornerShape(8.dp),
                                            color = NavyCardSurface,
                                            border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.45f))
                                        ) {
                                            Text(
                                                text = "\$${"%,.0f".format(env.suggestedBudget)}",
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MintAccent
                                            )
                                        }
                                        FilledTonalIconButton(
                                            onClick = { onQuickAdjust(env, 25.0) },
                                            modifier = Modifier.size(28.dp),
                                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                containerColor = NavyCardSurface,
                                                contentColor = Color.White
                                            )
                                        ) {
                                            Icon(Lucide.Plus, "Increase $25", modifier = Modifier.size(13.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        PopupNavButtons(
            onBack = onBack,
            nextLabel = "Create My Budget",
            onNext = onCreateBudget
        )
    }
}

@Composable
private fun MiniStat(label: String, value: String, valueColor: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = NavyTextMuted)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = valueColor)
    }
}

@Composable
private fun PopupNavButtons(
    onBack: () -> Unit,
    nextLabel: String,
    nextEnabled: Boolean = true,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onBack,
            modifier = Modifier.height(48.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, NavyCardBorder)
        ) {
            Icon(Lucide.ArrowLeft, null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Back", color = Color.White, fontWeight = FontWeight.SemiBold)
        }

        Button(
            onClick = onNext,
            enabled = nextEnabled,
            modifier = Modifier.weight(1f).height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MintAccent,
                contentColor = MintOnAccent
            )
        ) {
            Text(nextLabel, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            Spacer(modifier = Modifier.width(6.dp))
            Icon(Lucide.ArrowRight, null, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun darkPopupTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = MintAccent,
    unfocusedBorderColor = NavyCardBorder,
    focusedLabelColor = MintAccent,
    unfocusedLabelColor = NavyTextMuted,
    focusedPlaceholderColor = NavyTextMuted.copy(alpha = 0.7f),
    unfocusedPlaceholderColor = NavyTextMuted.copy(alpha = 0.7f),
    cursorColor = MintAccent,
    focusedContainerColor = NavyTrack.copy(alpha = 0.45f),
    unfocusedContainerColor = NavyTrack.copy(alpha = 0.35f)
)

@Composable
private fun EditSetupBillDialog(
    bill: DetectedRecurringBill,
    onDismiss: () -> Unit,
    onSave: (DetectedRecurringBill) -> Unit
) {
    var name by remember { mutableStateOf(bill.suggestedItemName.ifBlank { bill.displayName }) }
    var category by remember { mutableStateOf(bill.suggestedCategoryName.ifBlank { "Bills" }) }
    var amountText by remember { mutableStateOf("%.2f".format(bill.typicalAmount)) }
    var frequency by remember { mutableStateOf(bill.billFrequency) }
    var dayText by remember { mutableStateOf(bill.typicalDayOfMonth.toString()) }

    val quickCategories = listOf("Housing", "Utilities", "Insurance", "Auto", "Personal", "Health", "Debt", "Bills")
    val freqOptions = listOf(
        BillFrequency.MONTHLY to "Monthly",
        BillFrequency.BI_WEEKLY to "Bi-Weekly",
        BillFrequency.WEEKLY to "Weekly"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Recurring Bill", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Bill Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Budget Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickCategories.take(4).forEach { cat ->
                        AssistChip(
                            onClick = { category = cat },
                            label = { Text(cat, fontSize = 11.sp) }
                        )
                    }
                }
                Text("Schedule", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    freqOptions.forEach { (code, label) ->
                        FilterChip(
                            selected = frequency == code,
                            onClick = { frequency = code },
                            label = { Text(label, fontSize = 11.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Per-Payment Amount") },
                    prefix = { Text("$") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (frequency == BillFrequency.MONTHLY) {
                    OutlinedTextField(
                        value = dayText,
                        onValueChange = { dayText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Due Day of Month (1–31)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: bill.typicalAmount
                    val day = (dayText.toIntOrNull() ?: bill.typicalDayOfMonth).coerceIn(1, 31)
                    val cleanName = name.trim().ifBlank { bill.displayName }
                    val cleanCat = category.trim().ifBlank { "Bills" }
                    val cadenceText = when (frequency) {
                        BillFrequency.BI_WEEKLY -> "Bi-Weekly"
                        BillFrequency.WEEKLY -> "Weekly"
                        BillFrequency.MULTI_WEEKLY -> "Multi-Weekly"
                        else -> "Monthly"
                    }
                    onSave(
                        bill.copy(
                            displayName = cleanName,
                            suggestedItemName = cleanName,
                            suggestedCategoryName = cleanCat,
                            typicalAmount = amt,
                            typicalDayOfMonth = day,
                            billFrequency = frequency,
                            cadence = cadenceText
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = MintAccent, contentColor = MintOnAccent)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun EditSetupVariableDialog(
    envelope: SuggestedVariableEnvelope,
    onDismiss: () -> Unit,
    onSave: (SuggestedVariableEnvelope) -> Unit
) {
    var name by remember { mutableStateOf(envelope.itemName) }
    var category by remember { mutableStateOf(envelope.categoryName) }
    var amountText by remember { mutableStateOf("%.0f".format(envelope.suggestedBudget)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Monthly Target", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Your statement average was \$${"%,.2f".format(envelope.monthlyAverage)}/mo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Budget Item Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Monthly Budget") },
                    prefix = { Text("$") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: envelope.suggestedBudget
                    onSave(
                        envelope.copy(
                            itemName = name.trim().ifBlank { envelope.itemName },
                            categoryName = category.trim().ifBlank { envelope.categoryName },
                            suggestedBudget = amt
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = MintAccent, contentColor = MintOnAccent)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun estimateMonthlyBillAmount(bill: DetectedRecurringBill, yearMonth: YearMonth): Double {
    val occurrences = when (bill.billFrequency) {
        BillFrequency.MULTI_WEEKLY -> {
            val dows = bill.daysOfWeek.split(",").count { it.trim().toIntOrNull() in 1..7 }.coerceAtLeast(2)
            dows * 4
        }
        BillFrequency.WEEKLY -> 4
        BillFrequency.BI_WEEKLY -> 2
        else -> 1
    }
    return round(bill.typicalAmount * occurrences * 100.0) / 100.0
}

private fun formatBillBadge(bill: DetectedRecurringBill): String {
    return when (bill.billFrequency) {
        BillFrequency.BI_WEEKLY -> "Bi-Weekly"
        BillFrequency.WEEKLY -> "Weekly"
        BillFrequency.MULTI_WEEKLY -> "Multi-Weekly"
        else -> "Monthly • Day ${bill.typicalDayOfMonth}"
    }
}

private fun formatOrdinalDay(day: Int): String {
    val suffix = when {
        day in 11..13 -> "th"
        day % 10 == 1 -> "st"
        day % 10 == 2 -> "nd"
        day % 10 == 3 -> "rd"
        else -> "th"
    }
    return "$day$suffix"
}

private fun resolveUriDisplayName(context: android.content.Context, uri: Uri): String {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else ""
        }.orEmpty()
    } catch (_: Exception) {
        ""
    }
}
