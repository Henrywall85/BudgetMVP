package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.IncomeStream
import com.henry.budgetmvp.data.PayeeRule
import com.henry.budgetmvp.data.TransactionType
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.round

data class DetectedIncomeStream(
    val key: String,
    val sourceName: String,
    val payScheduleType: String, // "WEEKLY", "BI_WEEKLY", "TWICE_MONTHLY", "MONTHLY", "IRREGULAR"
    val perPaycheckAmount: Double, // For IRREGULAR, holds estimated monthly average
    val estimatedMonthlyTotal: Double,
    val anchorDate: String, // ISO yyyy-MM-dd for WEEKLY / BI_WEEKLY
    val payDays: String,    // Comma-separated days for TWICE_MONTHLY / MONTHLY
    val depositCount: Int,
    val monthsSeen: Int,
    val sampleDates: List<String>,
    val scheduleLabel: String
)

data class SuggestedVariableEnvelope(
    val key: String,
    val categoryName: String,
    val itemName: String,
    val monthlyAverage: Double,
    val suggestedBudget: Double,
    val totalSpentInWindow: Double,
    val transactionCount: Int,
    val topMerchants: List<String>,
    val existingItemId: String? = null
)

data class FirstTimeBudgetPlan(
    val incomeStreams: List<DetectedIncomeStream>,
    val recurringBills: List<DetectedRecurringBill>,
    val variableExpenses: List<SuggestedVariableEnvelope>,
    val monthsCovered: Double,
    val distinctCalendarMonths: Int,
    val totalRowsAnalyzed: Int,
    val dateRangeLabel: String,
    val detectedEndingBalance: Double? = null
)

/**
 * Pure read-only 3-month statement analyzer for First-Time Guided Budget Setup.
 * Scans multi-month CSV/PDF rows in memory (never writes transactions to the ledger) and extracts:
 *  1. Paychecks & monthly pay periods (Weekly, Bi-Weekly, Twice Monthly, Monthly, Irregular)
 *  2. Recurring fixed bills & schedules (Monthly, Bi-Weekly, Weekly, Multi-Weekly)
 *  3. Average monthly everyday spending envelopes (Groceries, Dining Out, Gas, Shopping, etc.)
 */
object FirstTimeBudgetAnalyzer {

    private val PAYROLL_POSITIVE_CUES = listOf(
        "payroll", "direct deposit", "salary", "paycheck", "pay cheque", "wage",
        "employer", "eft credit", "msp/div", "canada life", "ceridian", "adp ", "workday", "dayforce"
    )

    private val NON_PAYCHECK_CREDIT_CUES = listOf(
        "refund", "rebate", "cashback", "cash back", "interest credit", "interest paid",
        "dividend", "transfer from", "tfr from", "online transfer", "internal transfer",
        "account transfer", "credit memo", "return", "reversal", "correction", "gst/hst"
    )

    private val INTERNAL_TRANSFER_EXPENSE_CUES = listOf(
        "transfer to", "tfr to", "online transfer", "internal transfer", "account transfer",
        "savings transfer", "tfsa", "rrsp", "visa payment", "mastercard payment",
        "credit card payment", "amex payment", "mbna payment", "pc mastercard payment"
    )

    private val INCOME_NOISY_PREFIXES = listOf(
        Regex("^(?:DIRECT\\s+DEPOSIT|PAYROLL\\s+DEPOSIT|PAYROLL|EFT\\s+CREDIT|EFT\\s+DEPOSIT|CREDIT\\s+MEMO|DEPOSIT)\\s*[-:*]?\\s*", RegexOption.IGNORE_CASE),
        Regex("^(?:MISC\\s+PAYMENT|ELECTRONIC\\s+FUNDS\\s+TRANSFER|ACH\\s+CREDIT)\\s*[-:*]?\\s*", RegexOption.IGNORE_CASE)
    )

    fun analyze(
        rows: List<ParsedCsvTransaction>,
        detectedEndingBalance: Double? = null,
        targetYearMonth: YearMonth = YearMonth.now(),
        categoriesWithItems: List<CategoryWithItems> = emptyList(),
        payeeRules: List<PayeeRule> = emptyList()
    ): FirstTimeBudgetPlan {
        val validRows = rows.mapNotNull { row ->
            if (row.amount <= 0.0 || row.merchant.isBlank()) return@mapNotNull null
            val parsedDate = try {
                LocalDate.parse(row.date)
            } catch (_: Exception) {
                null
            } ?: return@mapNotNull null
            row to parsedDate
        }

        if (validRows.isEmpty()) {
            return FirstTimeBudgetPlan(
                incomeStreams = emptyList(),
                recurringBills = emptyList(),
                variableExpenses = emptyList(),
                monthsCovered = 1.0,
                distinctCalendarMonths = 0,
                totalRowsAnalyzed = 0,
                dateRangeLabel = "No transactions found",
                detectedEndingBalance = detectedEndingBalance
            )
        }

        val minDate = validRows.minOf { it.second }
        val maxDate = validRows.maxOf { it.second }
        val distinctMonths = validRows.map { YearMonth.from(it.second) }.distinct().size.coerceAtLeast(1)
        val spanDays = ChronoUnit.DAYS.between(minDate, maxDate).coerceAtLeast(1L)
        // Effective months covered: balances calendar-month count with actual day span so a 75-95 day
        // statement spanning 4 partial calendar months averages over ~3.0 months instead of skewing low.
        val spanMonths = (spanDays + 1.0) / 30.4375
        val monthsCovered = when {
            distinctMonths == 1 -> 1.0
            spanMonths < 1.0 -> 1.0
            else -> round(spanMonths.coerceIn(1.0, distinctMonths.toDouble()) * 10.0) / 10.0
        }

        val dateFmt = DateTimeFormatter.ofPattern("MMM d, yyyy")
        val dateRangeLabel = if (minDate == maxDate) {
            minDate.format(dateFmt)
        } else {
            "${minDate.format(DateTimeFormatter.ofPattern("MMM d"))} – ${maxDate.format(dateFmt)}"
        }

        // 1. Detect Paychecks & Monthly Pay Periods
        val incomeRows = validRows.filter { it.first.type == TransactionType.INCOME }
        val detectedIncome = detectIncomeStreams(incomeRows, monthsCovered, distinctMonths, targetYearMonth)

        // 2. Detect Recurring Bills & Schedules (Monthly, Bi-Weekly, Weekly, Multi-Weekly)
        val expenseRows = validRows.filter { it.first.type == TransactionType.EXPENSE }
        val billSamples = expenseRows.map { (row, _) ->
            BillScanSample(
                date = row.date,
                merchant = row.merchant,
                amount = row.amount
            )
        }
        val billReport = RecurringBillDetector.detect(
            samples = billSamples,
            categoriesWithItems = categoriesWithItems,
            payeeRules = payeeRules,
            sourceLabel = "First-Time Setup"
        )
        val recurringBills = billReport.bills
        val claimedBillKeys = recurringBills.map { it.key }.toSet()

        // 3. Detect Average Monthly Everyday Variable Expenses (excluding recurring bills & internal transfers)
        val variableExpenses = detectVariableExpenses(
            expenseRows = expenseRows,
            claimedBillKeys = claimedBillKeys,
            monthsCovered = monthsCovered,
            categoriesWithItems = categoriesWithItems,
            payeeRules = payeeRules
        )

        return FirstTimeBudgetPlan(
            incomeStreams = detectedIncome,
            recurringBills = recurringBills,
            variableExpenses = variableExpenses,
            monthsCovered = monthsCovered,
            distinctCalendarMonths = distinctMonths,
            totalRowsAnalyzed = validRows.size,
            dateRangeLabel = dateRangeLabel,
            detectedEndingBalance = detectedEndingBalance
        )
    }

    private fun detectIncomeStreams(
        incomeRows: List<Pair<ParsedCsvTransaction, LocalDate>>,
        monthsCovered: Double,
        totalMonths: Int,
        targetYearMonth: YearMonth
    ): List<DetectedIncomeStream> {
        if (incomeRows.isEmpty()) return emptyList()

        val filtered = incomeRows.filter { (row, _) ->
            val lower = row.merchant.lowercase()
            val hasPayrollCue = PAYROLL_POSITIVE_CUES.any { lower.contains(it) }
            val hasNonPaycheckCue = NON_PAYCHECK_CREDIT_CUES.any { lower.contains(it) }
            if (hasNonPaycheckCue && !hasPayrollCue) return@filter false
            // Keep meaningful deposits (>= $150) or explicit payroll deposits (>= $50)
            row.amount >= 150.0 || (hasPayrollCue && row.amount >= 50.0)
        }

        val grouped = filtered.groupBy { (row, _) -> normalizeIncomeKey(row.merchant) }
        val results = mutableListOf<DetectedIncomeStream>()

        for ((key, entries) in grouped) {
            if (key.length < 2) continue
            val sorted = entries.sortedBy { it.second }
            val rawRepresentative = sorted.last().first.merchant
            val lowerRep = rawRepresentative.lowercase()
            val isEtransfer = lowerRep.contains("e-transfer") || lowerRep.contains("etransfer") || lowerRep.contains("interac")
            val hasPayrollCue = PAYROLL_POSITIVE_CUES.any { lowerRep.contains(it) }

            val distinctMonths = sorted.map { YearMonth.from(it.second) }.distinct().size
            val amounts = sorted.map { it.first.amount }.sorted()
            val medianAmount = round(median(amounts) * 100.0) / 100.0
            val totalAmount = sorted.sumOf { it.first.amount }

            // Skip single one-off non-payroll e-transfers or tiny one-offs in multi-month statements
            if (sorted.size == 1) {
                if (isEtransfer && !hasPayrollCue) continue
                if (totalMonths >= 2 && !hasPayrollCue && medianAmount < 600.0) continue
                if (medianAmount < 300.0 && !hasPayrollCue) continue
            }

            val gaps = sorted.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.second, b.second) }
                .filter { it > 0L }
            val avgGap = if (gaps.isNotEmpty()) gaps.average() else 0.0
            val medianGap = if (gaps.isNotEmpty()) median(gaps.map { it.toDouble() }.sorted()) else 0.0
            val latestDate = sorted.last().second

            // Determine pay schedule type
            val distinctDows = sorted.map { it.second.dayOfWeek }.distinct()
            val dayOfMonthList = sorted.map { it.second.dayOfMonth }
            val twiceMonthlyDays = detectTwiceMonthlyDays(dayOfMonthList)

            val scheduleType: String
            var anchorDate = ""
            var payDays = ""

            when {
                sorted.size >= 3 && medianGap in 5.5..8.5 -> {
                    scheduleType = "WEEKLY"
                    anchorDate = latestDate.toString()
                }
                sorted.size >= 2 && medianGap in 11.0..17.5 -> {
                    // Distinguish Twice Monthly (e.g., 1st & 15th or 15th & 30th) vs Bi-Weekly (every 14 days on same weekday)
                    val sameWeekdayRatio = sorted.groupingBy { it.second.dayOfWeek }.eachCount().values.maxOrNull()
                        ?.let { it.toDouble() / sorted.size } ?: 0.0
                    val isLikelyTwiceMonthly = twiceMonthlyDays != null &&
                        sorted.size >= 3 &&
                        sameWeekdayRatio < 0.75 &&
                        distinctDows.size >= 2

                    if (isLikelyTwiceMonthly) {
                        scheduleType = "TWICE_MONTHLY"
                        payDays = twiceMonthlyDays.joinToString(",")
                    } else {
                        scheduleType = "BI_WEEKLY"
                        anchorDate = latestDate.toString()
                    }
                }
                distinctMonths >= 2 && sorted.size <= distinctMonths + 1 && avgGap in 24.0..37.0 -> {
                    scheduleType = "MONTHLY"
                    val sortedDays = dayOfMonthList.sorted()
                    payDays = sortedDays[sortedDays.size / 2].coerceIn(1, 31).toString()
                }
                sorted.size == 1 && totalMonths == 1 -> {
                    scheduleType = "MONTHLY"
                    payDays = latestDate.dayOfMonth.toString()
                }
                else -> {
                    scheduleType = "IRREGULAR"
                }
            }

            val perPaycheckAmount = if (scheduleType == "IRREGULAR") {
                round((totalAmount / monthsCovered) * 100.0) / 100.0
            } else {
                medianAmount
            }

            val previewStream = IncomeStream(
                sourceName = formatIncomeDisplayName(rawRepresentative),
                monthlyAmount = perPaycheckAmount,
                payScheduleType = scheduleType,
                anchorDate = anchorDate,
                payDays = payDays
            )
            val estimatedMonthly = round(previewStream.getMonthlyGoalForMonth(targetYearMonth) * 100.0) / 100.0

            val scheduleLabel = formatIncomeScheduleLabel(
                scheduleType = scheduleType,
                anchorDate = anchorDate,
                payDays = payDays,
                targetYearMonth = targetYearMonth
            )

            results.add(
                DetectedIncomeStream(
                    key = key,
                    sourceName = previewStream.sourceName,
                    payScheduleType = scheduleType,
                    perPaycheckAmount = perPaycheckAmount,
                    estimatedMonthlyTotal = estimatedMonthly,
                    anchorDate = anchorDate,
                    payDays = payDays,
                    depositCount = sorted.size,
                    monthsSeen = distinctMonths,
                    sampleDates = sorted.map { it.second.toString() },
                    scheduleLabel = scheduleLabel
                )
            )
        }

        return results.sortedByDescending { it.estimatedMonthlyTotal }
    }

    private fun detectVariableExpenses(
        expenseRows: List<Pair<ParsedCsvTransaction, LocalDate>>,
        claimedBillKeys: Set<String>,
        monthsCovered: Double,
        categoriesWithItems: List<CategoryWithItems>,
        payeeRules: List<PayeeRule>
    ): List<SuggestedVariableEnvelope> {
        val allItems = categoriesWithItems.flatMap { it.items }

        data class BucketAcc(
            val categoryName: String,
            val itemName: String,
            val existingItemId: String?,
            var total: Double = 0.0,
            var count: Int = 0,
            val merchantCounts: MutableMap<String, Int> = mutableMapOf()
        )

        val buckets = linkedMapOf<String, BucketAcc>()

        for ((row, _) in expenseRows) {
            val billKey = RecurringBillDetector.normalizeMerchantKey(row.merchant)
            if (billKey in claimedBillKeys) continue

            val lower = row.merchant.lowercase()
            if (INTERNAL_TRANSFER_EXPENSE_CUES.any { lower.contains(it) }) continue

            val placement = MerchantCategorizer.suggestPlacement(
                merchant = row.merchant,
                historyMap = emptyMap(),
                categoriesWithItems = categoriesWithItems,
                fallbackItems = allItems,
                payeeRules = payeeRules
            )

            val matchedItem = placement.existingItemId?.let { id -> allItems.find { it.id == id } }
            val matchedCatName = matchedItem?.let { item ->
                categoriesWithItems.find { it.category.id == item.categoryId }?.category?.name
            }

            val catName = matchedCatName
                ?: placement.suggestedCategoryName?.takeIf { it.isNotBlank() }
                ?: "Personal"
            val itemName = matchedItem?.name
                ?: placement.suggestedItemName?.takeIf { it.isNotBlank() }
                ?: "Everyday & Misc"

            val bucketKey = "${catName.lowercase()}|${itemName.lowercase()}"
            val acc = buckets.getOrPut(bucketKey) {
                BucketAcc(
                    categoryName = catName,
                    itemName = itemName,
                    existingItemId = matchedItem?.id
                )
            }
            acc.total += row.amount
            acc.count++
            val cleanMerch = RecurringBillDetector.formatDisplayName(row.merchant)
            acc.merchantCounts[cleanMerch] = (acc.merchantCounts[cleanMerch] ?: 0) + 1
        }

        return buckets.values
            .mapNotNull { acc ->
                val rawAvg = acc.total / monthsCovered
                if (rawAvg < 5.0 && acc.count < 2) return@mapNotNull null
                val monthlyAvg = round(rawAvg * 100.0) / 100.0
                val suggested = roundFriendlyBudget(monthlyAvg)
                val topMerchants = acc.merchantCounts.entries
                    .sortedByDescending { it.value }
                    .take(3)
                    .map { it.key }
                SuggestedVariableEnvelope(
                    key = "${acc.categoryName.lowercase()}|${acc.itemName.lowercase()}",
                    categoryName = acc.categoryName,
                    itemName = acc.itemName,
                    monthlyAverage = monthlyAvg,
                    suggestedBudget = suggested,
                    totalSpentInWindow = round(acc.total * 100.0) / 100.0,
                    transactionCount = acc.count,
                    topMerchants = topMerchants,
                    existingItemId = acc.existingItemId
                )
            }
            .sortedByDescending { it.monthlyAverage }
    }

    private fun normalizeIncomeKey(rawMerchant: String): String {
        var cleaned = rawMerchant.trim().replace(Regex("\\s+"), " ")
        var changed = true
        while (changed) {
            changed = false
            for (rx in INCOME_NOISY_PREFIXES) {
                val next = rx.replace(cleaned, "").trim()
                if (next != cleaned && next.isNotBlank()) {
                    cleaned = next
                    changed = true
                }
            }
        }
        val key = RecurringBillDetector.normalizeMerchantKey(cleaned)
        return key.ifBlank { RecurringBillDetector.normalizeMerchantKey(rawMerchant) }
    }

    fun formatIncomeDisplayName(rawMerchant: String): String {
        var cleaned = rawMerchant.trim().replace(Regex("\\s+"), " ")
        var changed = true
        while (changed) {
            changed = false
            for (rx in INCOME_NOISY_PREFIXES) {
                val next = rx.replace(cleaned, "").trim()
                if (next != cleaned && next.isNotBlank()) {
                    cleaned = next
                    changed = true
                }
            }
        }
        return RecurringBillDetector.formatDisplayName(cleaned).ifBlank { "Paycheck" }
    }

    fun formatIncomeScheduleLabel(
        scheduleType: String,
        anchorDate: String,
        payDays: String,
        targetYearMonth: YearMonth = YearMonth.now()
    ): String {
        val days = calculatePayDaysForMonth(scheduleType, anchorDate, payDays, targetYearMonth)
        return when (scheduleType) {
            "WEEKLY" -> {
                val dow = try {
                    LocalDate.parse(anchorDate).dayOfWeek.name.take(3).lowercase()
                        .replaceFirstChar { it.uppercase() }
                } catch (_: Exception) {
                    ""
                }
                if (dow.isNotBlank()) "Weekly • Every $dow" else "Weekly"
            }
            "BI_WEEKLY" -> {
                val daySummary = if (days.isNotEmpty()) days.joinToString(" & ") { ordinalDay(it) } else ""
                if (daySummary.isNotBlank()) "Bi-Weekly • $daySummary" else "Bi-Weekly"
            }
            "TWICE_MONTHLY" -> {
                val daySummary = if (days.isNotEmpty()) days.joinToString(" & ") { ordinalDay(it) } else payDays
                if (daySummary.isNotBlank()) "Twice Monthly • $daySummary" else "Twice Monthly"
            }
            "MONTHLY" -> {
                val d = days.firstOrNull() ?: payDays.toIntOrNull()
                if (d != null) "Monthly • ${ordinalDay(d)}" else "Monthly"
            }
            "IRREGULAR" -> "Irregular / Contractor"
            else -> "Custom Schedule"
        }
    }

    private fun detectTwiceMonthlyDays(daysOfMonth: List<Int>): List<Int>? {
        if (daysOfMonth.size < 3) return null
        val early = daysOfMonth.filter { it <= 15 }
        val late = daysOfMonth.filter { it >= 15 }
        // Split strictly around median day
        val sorted = daysOfMonth.sorted()
        val splitPoint = (sorted.first() + sorted.last()) / 2.0
        val lowCluster = sorted.filter { it <= splitPoint }
        val highCluster = sorted.filter { it > splitPoint }
        if (lowCluster.isEmpty() || highCluster.isEmpty()) return null
        val lowSpread = lowCluster.last() - lowCluster.first()
        val highSpread = highCluster.last() - highCluster.first()
        val lowMed = lowCluster[lowCluster.size / 2]
        val highMed = highCluster[highCluster.size / 2]
        val separation = highMed - lowMed
        return if (lowSpread <= 3 && highSpread <= 4 && separation in 11..18) {
            listOf(lowMed, highMed)
        } else if (early.isNotEmpty() && late.isNotEmpty()) {
            null
        } else {
            null
        }
    }

    private fun roundFriendlyBudget(rawMonthlyAverage: Double): Double {
        return when {
            rawMonthlyAverage < 25.0 -> (round(rawMonthlyAverage / 5.0) * 5.0).coerceAtLeast(10.0)
            rawMonthlyAverage < 200.0 -> round(rawMonthlyAverage / 5.0) * 5.0
            else -> round(rawMonthlyAverage / 10.0) * 10.0
        }
    }

    private fun ordinalDay(day: Int): String {
        val suffix = when {
            day in 11..13 -> "th"
            day % 10 == 1 -> "st"
            day % 10 == 2 -> "nd"
            day % 10 == 3 -> "rd"
            else -> "th"
        }
        return "$day$suffix"
    }

    /**
     * Infers the income schedule automatically from the day(s) of the month tapped by the user:
     *  - Exactly 1 day selected -> MONTHLY
     *  - Exactly 2 days selected that are exactly 14 days apart -> BI_WEEKLY
     *  - Any other selection (0 days, 2 days not 14 days apart, or 3+ days) -> IRREGULAR
     */
    fun buildIncomeFromSelectedDays(
        sourceName: String,
        perPaymentAmount: Double,
        selectedDays: Set<Int>,
        targetYearMonth: YearMonth = YearMonth.now(),
        key: String = "onboarding_primary_income"
    ): DetectedIncomeStream {
        val maxDay = targetYearMonth.lengthOfMonth()
        val sortedDays = selectedDays.filter { it in 1..maxDay }.sorted()
        val cleanName = sourceName.trim().ifBlank { "Primary Income" }
        val cleanAmt = perPaymentAmount.coerceAtLeast(0.0)

        val scheduleType: String
        var anchorDate = ""
        var payDays = ""
        val storedAmount: Double
        val estimatedMonthly: Double
        val scheduleLabel: String

        when {
            cleanAmt <= 0.0 -> {
                scheduleType = "IRREGULAR"
                payDays = ""
                anchorDate = ""
                storedAmount = 0.0
                estimatedMonthly = 0.0
                scheduleLabel = "Irregular • Log payments as received"
            }
            sortedDays.size == 1 -> {
                val day = sortedDays.first()
                scheduleType = "MONTHLY"
                payDays = day.toString()
                storedAmount = cleanAmt
                estimatedMonthly = round(cleanAmt * 100.0) / 100.0
                scheduleLabel = "Monthly • ${ordinalDay(day)}"
            }
            sortedDays.size in 2..3 && sortedDays.zipWithNext().all { (a, b) -> b - a == 14 } -> {
                val firstDay = sortedDays.first()
                scheduleType = "BI_WEEKLY"
                anchorDate = targetYearMonth.atDay(firstDay).toString()
                storedAmount = cleanAmt
                val preview = IncomeStream(
                    sourceName = cleanName,
                    monthlyAmount = cleanAmt,
                    payScheduleType = scheduleType,
                    anchorDate = anchorDate
                )
                estimatedMonthly = round(preview.getMonthlyGoalForMonth(targetYearMonth) * 100.0) / 100.0
                scheduleLabel = "Bi-Weekly • ${sortedDays.joinToString(" & ") { ordinalDay(it) }}"
            }
            sortedDays.size == 2 && (
                (sortedDays[0] == 1 && sortedDays[1] in 15..16) ||
                (sortedDays[0] == 15 && sortedDays[1] in 28..31)
            ) -> {
                scheduleType = "TWICE_MONTHLY"
                payDays = sortedDays.joinToString(",")
                storedAmount = cleanAmt
                estimatedMonthly = round(cleanAmt * 2.0 * 100.0) / 100.0
                scheduleLabel = "Twice Monthly • ${ordinalDay(sortedDays[0])} & ${ordinalDay(sortedDays[1])}"
            }
            else -> {
                scheduleType = "IRREGULAR"
                payDays = sortedDays.joinToString(",")
                val multiplier = sortedDays.size.coerceAtLeast(1)
                storedAmount = round(cleanAmt * multiplier * 100.0) / 100.0
                estimatedMonthly = storedAmount
                scheduleLabel = if (sortedDays.isEmpty()) {
                    "Irregular • Flexible dates"
                } else {
                    "Irregular • ${sortedDays.joinToString(", ") { ordinalDay(it) }}"
                }
            }
        }

        return DetectedIncomeStream(
            key = key,
            sourceName = cleanName,
            payScheduleType = scheduleType,
            perPaycheckAmount = storedAmount,
            estimatedMonthlyTotal = estimatedMonthly,
            anchorDate = anchorDate,
            payDays = payDays,
            depositCount = sortedDays.size.coerceAtLeast(1),
            monthsSeen = 1,
            sampleDates = sortedDays.map { targetYearMonth.atDay(it).toString() },
            scheduleLabel = scheduleLabel
        )
    }

    private fun median(sorted: List<Double>): Double {
        if (sorted.isEmpty()) return 0.0
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid]
        }
    }
}
