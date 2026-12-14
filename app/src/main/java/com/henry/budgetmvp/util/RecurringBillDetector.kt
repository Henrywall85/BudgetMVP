package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.round

data class BillScanSample(
    val date: String, // yyyy-MM-dd
    val merchant: String,
    val amount: Double
)

data class DetectedRecurringBill(
    val key: String,
    val displayName: String,
    val typicalDayOfMonth: Int,
    val typicalAmount: Double,
    val minAmount: Double,
    val maxAmount: Double,
    val isFixedAmount: Boolean,
    val cadence: String, // "Monthly", "Bi-Weekly", "Weekly", "Multi-Weekly", "Recurring"
    val billFrequency: String = BillFrequency.MONTHLY,
    val anchorDate: String = "",
    val daysOfWeek: String = "",
    val monthsSeen: Int,
    val totalMonthsAnalyzed: Int,
    val sampleDates: List<String>,
    val matchedItemId: String?,
    val matchedItemName: String?,
    val matchedCategoryName: String?,
    val alreadyHasDueDate: Boolean,
    val suggestedCategoryName: String,
    val suggestedItemName: String
)

data class RecurringScanReport(
    val bills: List<DetectedRecurringBill>,
    val totalSamplesAnalyzed: Int,
    val distinctMonthsAnalyzed: Int,
    val sourceLabel: String
)

/**
 * Pure read-only recurring bill & subscription detector.
 * Analyzes multi-month expense samples (from CSV/PDF files in memory OR existing in-app history)
 * without writing any transactions to the ledger.
 */
object RecurringBillDetector {

    private val NOISY_PREFIXES = listOf(
        Regex("^(?:OTHER\\s*-\\s*)?(?:INTERAC\\s*-\\s*)?(?:PURCHASE\\s*-\\s*)", RegexOption.IGNORE_CASE),
        Regex("^(?:DEBIT\\s*-\\s*)?(?:EFT\\s+)?WITHDRAWAL\\s*[-:*]\\s*", RegexOption.IGNORE_CASE),
        Regex("^(?:PRE-?AUTH(?:ORIZED)?\\s*(?:DEBIT|PAYMENT|PYMT)?|PAD)\\s*[-:*]?\\s*", RegexOption.IGNORE_CASE),
        Regex("^(?:ONLINE\\s+)?BILL\\s+(?:PAYMENT|PYMT|PMT)\\s*[-:*]?\\s*", RegexOption.IGNORE_CASE),
        Regex("^(?:ELECTRONIC\\s+FUNDS\\s+TRANSFER|EFT|DIRECT\\s+DEBIT|AUTO\\s*PAY|AUTOPAY|RECURRING)\\s*[-:*]?\\s*", RegexOption.IGNORE_CASE),
        Regex("^(?:POS|VISA\\s+DEBIT|DEBIT\\s+CARD|MASTERCARD)\\s+(?:PURCHASE|MERCHANDISE|PYMT)?\\s*[-:*]?\\s*", RegexOption.IGNORE_CASE),
        Regex("^(?:SQ\\s*\\*|TST\\s*\\*|PP\\s*\\*|PAYPAL\\s*\\*|SP\\s+)", RegexOption.IGNORE_CASE)
    )

    // Everyday discretionary / retail merchants that should NOT be suggested as recurring monthly bills
    private val NON_BILL_RETAIL_KEYWORDS = listOf(
        "dollarama", "dollar tree", "dollar general",
        "walmart", "costco", "superstore", "no frills", "nofrills", "sobeys", "safeway",
        "loblaws", "save on", "save-on", "freshco", "fresh co", "metro ", "farm boy", "co-op", "coop ",
        "tim hortons", "starbucks", "mcdonald", "wendy", "burger king", "subway", "a&w",
        "dairy queen", "kfc", "popeyes", "domino", "pizza", "taco bell", "chipotle",
        "skip the dishes", "skipthedishes", "doordash", "uber eats", "ubereats",
        "shell", "esso", "petro", "chevron", "husky", "circle k", "7-eleven", "7 eleven", "fas gas", "mobil",
        "home depot", "canadian tire", "lowe", "rona", "ikea", "winners", "marshalls", "homesense",
        "shoppers drug", "london drugs", "rexall", "cvs", "walgreens", "target",
        "liquor", "lcbo", "beer store", "wine", "bakery", "cafe", "coffee",
        "restaurant", "bistro", "grill", "pub ", "barbershop", "salon", "cinema", "cineplex",
        "atm withdrawal", "cash withdrawal", "interac e-transfer", "e-transfer"
    )

    // True fixed subscriptions that override the retail filter even if the parent brand is retail
    private val SUBSCRIPTION_ALLOWLIST = listOf(
        "amazon prime", "prime video", "apple.com/bill", "icloud", "google one",
        "costco membership", "netflix", "spotify", "disney", "youtube", "microsoft 365", "adobe"
    )

    private val TRAILING_NOISE = listOf(
        Regex("\\s+#\\d+.*$"),
        Regex("\\s+\\*[A-Z0-9-]+$", RegexOption.IGNORE_CASE),
        Regex("\\s+\\b\\d{4,}\\b.*$"),
        Regex("\\s+\\b\\d{1,2}/\\d{1,2}(?:/\\d{2,4})?\\b.*$"),
        Regex("\\s+(?:AB|BC|ON|QC|MB|SK|NS|NB|NL|PE|CA|US)$", RegexOption.IGNORE_CASE)
    )

    fun normalizeMerchantKey(rawMerchant: String): String {
        var cleaned = rawMerchant.trim().replace(Regex("\\s+"), " ")
        var changed = true
        while (changed) {
            changed = false
            for (rx in NOISY_PREFIXES) {
                val next = rx.replace(cleaned, "").trim()
                if (next != cleaned && next.isNotBlank()) {
                    cleaned = next
                    changed = true
                }
            }
        }
        for (rx in TRAILING_NOISE) {
            val next = rx.replace(cleaned, "").trim()
            if (next.length >= 3) {
                cleaned = next
            }
        }
        val alnum = cleaned.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        // Keep up to the first 3 meaningful tokens so "TELUS COMMUNICATIONS INC" & "TELUS COMMUNICATIONS 123" cluster cleanly
        val tokens = alnum.split(" ").filter { it.length >= 2 && !it.all(Char::isDigit) }
        return if (tokens.isNotEmpty()) tokens.take(2).joinToString(" ") else alnum
    }

    fun formatDisplayName(rawMerchant: String): String {
        var cleaned = rawMerchant.trim().replace(Regex("\\s+"), " ")
        var changed = true
        while (changed) {
            changed = false
            for (rx in NOISY_PREFIXES) {
                val next = rx.replace(cleaned, "").trim()
                if (next != cleaned && next.isNotBlank()) {
                    cleaned = next
                    changed = true
                }
            }
        }
        for (rx in TRAILING_NOISE) {
            val next = rx.replace(cleaned, "").trim()
            if (next.length >= 3) {
                cleaned = next
            }
        }
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }.take(4)
        if (words.isEmpty()) return rawMerchant.trim().ifBlank { "Recurring Bill" }
        return words.joinToString(" ") { w ->
            if (w.length <= 3 && w.all(Char::isUpperCase)) w
            else w.lowercase().replaceFirstChar { it.titlecase() }
        }
    }

    fun detect(
        samples: List<BillScanSample>,
        categoriesWithItems: List<CategoryWithItems> = emptyList(),
        payeeRules: List<PayeeRule> = emptyList(),
        sourceLabel: String = "Statement Scan"
    ): RecurringScanReport {
        val parsed = samples.mapNotNull { sample ->
            if (sample.amount <= 0.0 || sample.merchant.isBlank()) return@mapNotNull null
            val date = try {
                LocalDate.parse(sample.date)
            } catch (_: Exception) {
                null
            } ?: return@mapNotNull null
            val key = normalizeMerchantKey(sample.merchant)
            if (key.length < 2) return@mapNotNull null
            Triple(key, date, sample)
        }

        val allMonths = parsed.map { YearMonth.from(it.second) }.distinct()
        val totalMonths = allMonths.size.coerceAtLeast(1)

        val allItems = categoriesWithItems.flatMap { it.items }
        val categoryById = categoriesWithItems.associate { it.category.id to it.category.name }

        val grouped = parsed.groupBy { it.first }
        val detected = mutableListOf<DetectedRecurringBill>()

        for ((key, entries) in grouped) {
            val sorted = entries.sortedBy { it.second }
            val distinctMonths = sorted.map { YearMonth.from(it.second) }.distinct()
            val monthsSeen = distinctMonths.size

            val gaps = sorted.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.second, b.second) }
                .filter { it > 0L }
            val avgGap = if (gaps.isNotEmpty()) gaps.average() else 0.0
            val isMultiWeekly = sorted.size >= 4 && avgGap in 1.5..5.4
            val isWeekly = sorted.size >= 3 && avgGap in 5.5..8.5
            val isBiWeekly = sorted.size >= 2 && avgGap in 11.0..17.5
            val isMonthly = monthsSeen >= 2

            if (!isMonthly && !isBiWeekly && !isWeekly && !isMultiWeekly) continue

            val amounts = sorted.map { it.third.amount }.sorted()
            val minAmount = amounts.first()
            val maxAmount = amounts.last()
            val medianAmount = round(median(amounts) * 100.0) / 100.0
            val maxDeviation = maxOf(abs(maxAmount - medianAmount), abs(medianAmount - minAmount))
            val isFixed = maxDeviation <= maxOf(2.0, medianAmount * 0.05)

            // Filter out noisy frequent everyday spending (e.g., coffee shops or grocery trips with varying amounts),
            // while ALLOWING fixed-amount bills that recur weekly, bi-weekly, or multiple times per week!
            val chargesPerActiveMonth = sorted.size.toDouble() / monthsSeen.coerceAtLeast(1)
            if (!isFixed && chargesPerActiveMonth > 2.5) continue
            if (!isFixed && (isWeekly || isMultiWeekly)) continue

            // Check day-of-month consistency for variable monthly bills so random sporadic purchases aren't misclassified as bills
            val days = sorted.map { it.second.dayOfMonth }.sorted()
            val typicalDay = days[days.size / 2].coerceIn(1, 31)
            val daySpread = days.last() - days.first()
            val circularSpread = if (daySpread > 15) 31 - daySpread else daySpread
            if (!isFixed && !isBiWeekly && !isWeekly && !isMultiWeekly && circularSpread > 10 && monthsSeen < 3) {
                continue
            }

            val latestDate = sorted.last().second
            val detectedBillFrequency = when {
                isMultiWeekly -> BillFrequency.MULTI_WEEKLY
                isWeekly -> BillFrequency.WEEKLY
                isBiWeekly -> BillFrequency.BI_WEEKLY
                else -> BillFrequency.MONTHLY
            }
            val detectedDaysOfWeek = if (isMultiWeekly) {
                // Keep weekdays that appeared at least twice (or top recurring weekdays)
                val dowCounts = sorted.groupingBy { it.second.dayOfWeek.value }.eachCount()
                val repeated = dowCounts.filterValues { it >= 2 }.keys.sorted()
                (if (repeated.isNotEmpty()) repeated else dowCounts.keys.sorted()).joinToString(",")
            } else ""

            val cadence = when (detectedBillFrequency) {
                BillFrequency.MULTI_WEEKLY -> "Multi-Weekly"
                BillFrequency.WEEKLY -> "Weekly"
                BillFrequency.BI_WEEKLY -> "Bi-Weekly"
                else -> if (avgGap in 24.0..37.0 || monthsSeen >= 2) "Monthly" else "Recurring"
            }

            val representativeRaw = sorted.last().third.merchant
            val rawLower = representativeRaw.lowercase()
            val isExplicitSubscription = SUBSCRIPTION_ALLOWLIST.any { rawLower.contains(it) || key.contains(it) }
            val isRetailStore = !isExplicitSubscription && NON_BILL_RETAIL_KEYWORDS.any { kw ->
                rawLower.contains(kw) || key.contains(kw.trim())
            }
            if (isRetailStore) continue

            val displayName = formatDisplayName(representativeRaw)

            // Try matching an existing EnvelopeItem via MerchantCategorizer / PayeeRules / name overlap
            val placement = MerchantCategorizer.suggestPlacement(
                merchant = representativeRaw,
                historyMap = emptyMap(),
                fallbackItems = allItems,
                payeeRules = payeeRules
            )
            val matchedItem = placement.existingItemId?.let { id -> allItems.find { it.id == id } }
                ?: allItems.find { item ->
                    val normItem = item.name.trim().lowercase()
                    normItem.length >= 3 && (key.contains(normItem) || normItem.contains(key))
                }
            val matchedCategoryName = matchedItem?.let { categoryById[it.categoryId] }

            val cleanDisplay = placement.cleanPayeeName?.takeIf { it.isNotBlank() } ?: displayName

            detected.add(
                DetectedRecurringBill(
                    key = key,
                    displayName = cleanDisplay,
                    typicalDayOfMonth = typicalDay,
                    typicalAmount = medianAmount,
                    minAmount = minAmount,
                    maxAmount = maxAmount,
                    isFixedAmount = isFixed,
                    cadence = cadence,
                    billFrequency = detectedBillFrequency,
                    anchorDate = latestDate.toString(),
                    daysOfWeek = detectedDaysOfWeek,
                    monthsSeen = monthsSeen,
                    totalMonthsAnalyzed = totalMonths,
                    sampleDates = sorted.map { it.second.toString() }.distinct().sortedDescending(),
                    matchedItemId = matchedItem?.id,
                    matchedItemName = matchedItem?.name,
                    matchedCategoryName = matchedCategoryName,
                    alreadyHasDueDate = matchedItem?.let { BillScheduleUtils.hasSchedule(it) } == true,
                    suggestedCategoryName = matchedCategoryName ?: placement.suggestedCategoryName ?: "Bills",
                    suggestedItemName = matchedItem?.name ?: cleanDisplay
                )
            )
        }

        // Sort: Fixed & untracked first, then by monthsSeen desc, then by day of month
        val sortedBills = detected.sortedWith(
            compareByDescending<DetectedRecurringBill> { it.isFixedAmount }
                .thenBy { it.alreadyHasDueDate }
                .thenByDescending { it.monthsSeen }
                .thenBy { it.typicalDayOfMonth }
        )

        return RecurringScanReport(
            bills = sortedBills,
            totalSamplesAnalyzed = parsed.size,
            distinctMonthsAnalyzed = totalMonths,
            sourceLabel = sourceLabel
        )
    }

    fun detectFromTransactions(
        transactions: List<BudgetTransaction>,
        categoriesWithItems: List<CategoryWithItems> = emptyList(),
        payeeRules: List<PayeeRule> = emptyList()
    ): RecurringScanReport {
        val expenseSamples = transactions
            .asSequence()
            .filter { it.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(it) }
            .map { BillScanSample(date = it.date, merchant = it.merchant, amount = it.amount) }
            .toList()
        return detect(
            samples = expenseSamples,
            categoriesWithItems = categoriesWithItems,
            payeeRules = payeeRules,
            sourceLabel = "In-App History"
        )
    }

    private fun median(sortedValues: List<Double>): Double {
        if (sortedValues.isEmpty()) return 0.0
        val mid = sortedValues.size / 2
        return if (sortedValues.size % 2 == 1) sortedValues[mid]
        else (sortedValues[mid - 1] + sortedValues[mid]) / 2.0
    }
}
