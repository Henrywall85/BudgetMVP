package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.round

enum class BillStatusTone { PAID, UPCOMING_SOON, PENDING, NEUTRAL }

data class BillStatusBadge(
    val label: String,
    val tone: BillStatusTone
)

data class BillOccurrence(
    val item: EnvelopeItem,
    val date: LocalDate,
    val dayOfMonth: Int,
    val expectedAmount: Double,
    val occurrenceIndex: Int,
    val totalOccurrencesInMonth: Int
) {
    val occurrenceKey: String get() = "${item.id}_${date}"
}

/**
 * Computes exact per-occurrence due dates, per-payment amounts, and per-occurrence paid status
 * for monthly, bi-weekly, weekly, multi-weekly (e.g., Mon & Thu), and custom-day bills.
 */
object BillScheduleUtils {

    fun hasSchedule(item: EnvelopeItem): Boolean {
        return when (item.billFrequency) {
            BillFrequency.WEEKLY, BillFrequency.BI_WEEKLY ->
                item.billAnchorDate.isNotBlank() || item.dueDay != null
            BillFrequency.MULTI_WEEKLY, BillFrequency.CUSTOM_DAYS ->
                item.billDaysOfWeek.isNotBlank() || item.dueDay != null
            else -> item.dueDay != null
        }
    }

    fun getOccurrencesForMonth(item: EnvelopeItem, yearMonth: YearMonth): List<BillOccurrence> {
        if (!hasSchedule(item)) return emptyList()

        val dates = when (item.billFrequency) {
            BillFrequency.WEEKLY, BillFrequency.BI_WEEKLY -> {
                val interval = if (item.billFrequency == BillFrequency.WEEKLY) 7L else 14L
                val anchor = parseIsoOrFallback(item.billAnchorDate, yearMonth, item.dueDay)
                if (anchor == null) emptyList()
                else {
                    val startOfMonth = yearMonth.atDay(1)
                    val endOfMonth = yearMonth.atEndOfMonth()
                    var current: LocalDate = anchor
                    while (!current.isBefore(startOfMonth)) {
                        current = current.minusDays(interval)
                    }
                    current = current.plusDays(interval)
                    val result = mutableListOf<LocalDate>()
                    while (!current.isAfter(endOfMonth)) {
                        if (!current.isBefore(startOfMonth)) result.add(current)
                        current = current.plusDays(interval)
                    }
                    result
                }
            }
            BillFrequency.MULTI_WEEKLY -> {
                val targetDowValues = item.billDaysOfWeek
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                    .filter { it in 1..7 }
                    .toSet()
                if (targetDowValues.isEmpty()) {
                    singleMonthlyDate(item.dueDay, yearMonth)
                } else {
                    (1..yearMonth.lengthOfMonth())
                        .map { yearMonth.atDay(it) }
                        .filter { it.dayOfWeek.value in targetDowValues }
                }
            }
            BillFrequency.CUSTOM_DAYS -> {
                val days = item.billDaysOfWeek
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                    .filter { it in 1..31 }
                    .distinct()
                    .sorted()
                if (days.isEmpty()) {
                    singleMonthlyDate(item.dueDay, yearMonth)
                } else {
                    days.map { d -> yearMonth.atDay(d.coerceIn(1, yearMonth.lengthOfMonth())) }.distinct()
                }
            }
            else -> singleMonthlyDate(item.dueDay, yearMonth)
        }

        if (dates.isEmpty()) return emptyList()

        val perPayment = when {
            item.billPaymentAmount > 0.0 -> item.billPaymentAmount
            dates.size > 1 && item.targetAmount > 0.0 ->
                round((item.targetAmount / dates.size) * 100.0) / 100.0
            else -> item.targetAmount
        }

        return dates.mapIndexed { idx, date ->
            BillOccurrence(
                item = item,
                date = date,
                dayOfMonth = date.dayOfMonth,
                expectedAmount = perPayment,
                occurrenceIndex = idx + 1,
                totalOccurrencesInMonth = dates.size
            )
        }
    }

    /**
     * Computes how much has been paid specifically toward [occurrence] (and not double-counted
     * across sibling occurrences of a bi-weekly/weekly/multi-weekly bill in the same month).
     */
    fun isOccurrencePaid(occurrence: BillOccurrence, paid: Double): Boolean {
        return occurrence.expectedAmount > 0.0 && paid >= occurrence.expectedAmount - 0.01
    }

    fun remainingAmountForOccurrence(occurrence: BillOccurrence, paid: Double): Double {
        return (occurrence.expectedAmount - paid).coerceAtLeast(0.0)
    }

    fun paidAmountForOccurrences(
        occurrences: List<BillOccurrence>,
        transactions: List<BudgetTransaction>
    ): Map<String, Double> {
        if (occurrences.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, Double>()
        val byItemId = occurrences.groupBy { it.item.id }

        for ((_, itemOccurrences) in byItemId) {
            val item = itemOccurrences.first().item
            val matchingTxs = transactions.filter { tx ->
                tx.type == TransactionType.EXPENSE &&
                    !TransactionSource.isBalanceOnly(tx) && (
                    tx.itemId == item.id ||
                        (tx.itemId.isNullOrBlank() && tx.merchant.isNotBlank() && tx.merchant.trim().equals(item.name.trim(), ignoreCase = true))
                    )
            }

            if (itemOccurrences.size == 1) {
                val occ = itemOccurrences.first()
                result[occ.occurrenceKey] = matchingTxs.sumOf { it.amount }
                continue
            }

            // Multiple occurrences in this month: first assign each transaction to the nearest occurrence
            // within ±4 days (or ±2 days for high-frequency multi-weekly bills). Any remaining in-month
            // payments outside that window are allocated chronologically to the earliest unpaid occurrence
            // so early/late bill payments are never silently dropped.
            val sortedOccs = itemOccurrences.sortedBy { it.date }
            val maxWindowDays = if (item.billFrequency == BillFrequency.MULTI_WEEKLY) 2L else 4L
            val totals = sortedOccs.associate { it.occurrenceKey to 0.0 }.toMutableMap()
            val unmatchedTxs = mutableListOf<Pair<LocalDate, BudgetTransaction>>()

            for (tx in matchingTxs) {
                val txDate = try {
                    LocalDate.parse(tx.date.take(10))
                } catch (_: Exception) {
                    null
                } ?: continue

                val nearest = sortedOccs
                    .map { occ -> occ to abs(ChronoUnit.DAYS.between(occ.date, txDate)) }
                    .filter { it.second <= maxWindowDays }
                    .minByOrNull { it.second }
                    ?.first

                if (nearest != null) {
                    totals[nearest.occurrenceKey] = (totals[nearest.occurrenceKey] ?: 0.0) + tx.amount
                } else {
                    unmatchedTxs.add(txDate to tx)
                }
            }

            for ((_, tx) in unmatchedTxs.sortedBy { it.first }) {
                val targetOcc = sortedOccs.firstOrNull { occ ->
                    val currentPaid = totals[occ.occurrenceKey] ?: 0.0
                    occ.expectedAmount <= 0.0 || currentPaid < occ.expectedAmount - 0.01
                } ?: sortedOccs.last()
                totals[targetOcc.occurrenceKey] = (totals[targetOcc.occurrenceKey] ?: 0.0) + tx.amount
            }
            result.putAll(totals)
        }
        return result
    }

    fun formatScheduleSummary(item: EnvelopeItem): String {
        if (!hasSchedule(item)) return "No due date set"
        val amtSuffix = if (item.billPaymentAmount > 0.0) " • $${"%,.2f".format(item.billPaymentAmount)}/pmt" else ""
        return when (item.billFrequency) {
            BillFrequency.BI_WEEKLY -> {
                val startHint = item.billAnchorDate.ifBlank { item.dueDay?.let { "Day $it" } ?: "" }
                if (startHint.isNotBlank()) "Every 2 weeks (from $startHint)$amtSuffix" else "Every 2 weeks$amtSuffix"
            }
            BillFrequency.WEEKLY -> {
                val startHint = item.billAnchorDate.ifBlank { item.dueDay?.let { "Day $it" } ?: "" }
                if (startHint.isNotBlank()) "Weekly (from $startHint)$amtSuffix" else "Weekly$amtSuffix"
            }
            BillFrequency.MULTI_WEEKLY -> {
                val labels = item.billDaysOfWeek
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                    .filter { it in 1..7 }
                    .sorted()
                    .map { shortDayName(it) }
                val daysStr = if (labels.isNotEmpty()) labels.joinToString(", ") else "Weekly"
                "Every $daysStr$amtSuffix"
            }
            BillFrequency.CUSTOM_DAYS -> {
                val days = item.billDaysOfWeek
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                    .filter { it in 1..31 }
                    .sorted()
                val daysStr = if (days.isNotEmpty()) days.joinToString(", ") { "${it}${ordinal(it)}" } else "Custom"
                "Days $daysStr monthly$amtSuffix"
            }
            else -> {
                val day = item.dueDay ?: return "Not recurring"
                "Monthly on the $day${ordinal(day)}$amtSuffix"
            }
        }
    }

    fun shortFrequencyBadge(item: EnvelopeItem): String? {
        if (!hasSchedule(item)) return null
        return when (item.billFrequency) {
            BillFrequency.BI_WEEKLY -> "BI-WEEKLY"
            BillFrequency.WEEKLY -> "WEEKLY"
            BillFrequency.MULTI_WEEKLY -> "MULTI-WK"
            else -> "FIXED"
        }
    }

    /**
     * Finds the tracked expense amount for this item on [targetDate] (exact date match first,
     * falling back to same day-of-month from the most recent expense if no exact date match).
     * Used to auto-fill the recurring per-payment amount from what was actually tracked that day
     * so every upcoming due date automatically reuses that exact amount.
     */
    fun findTrackedPaymentForDate(
        targetDate: LocalDate,
        transactions: List<BudgetTransaction>
    ): Pair<LocalDate, Double>? {
        val realExpenses = transactions
            .filter { it.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(it) && it.amount > 0.0 }
            .mapNotNull { tx ->
                val d = try { LocalDate.parse(tx.date.take(10)) } catch (_: Exception) { null }
                d?.let { it to tx.amount }
            }
        if (realExpenses.isEmpty()) return null

        // 1. Exact date match (sum if multiple transactions posted on that exact day)
        val exactDayMatches = realExpenses.filter { it.first == targetDate }
        if (exactDayMatches.isNotEmpty()) {
            val total = round(exactDayMatches.sumOf { it.second } * 100.0) / 100.0
            return targetDate to total
        }

        // 2. Same day-of-month match from most recent month
        val sameDomMatches = realExpenses
            .filter { it.first.dayOfMonth == targetDate.dayOfMonth }
            .sortedByDescending { it.first }
        if (sameDomMatches.isNotEmpty()) {
            val latestDate = sameDomMatches.first().first
            val sameDayTotal = round(
                sameDomMatches.filter { it.first == latestDate }.sumOf { it.second } * 100.0
            ) / 100.0
            return latestDate to sameDayTotal
        }

        return null
    }

    /**
     * Returns the most recent tracked expense (date, amount) for this item so enabling
     * Recurring / Fixed Expense can pre-select that date and auto-fill its tracked amount.
     */
    fun findLatestTrackedPayment(transactions: List<BudgetTransaction>): Pair<LocalDate, Double>? {
        val realExpenses = transactions
            .filter { it.type == TransactionType.EXPENSE && !TransactionSource.isBalanceOnly(it) && it.amount > 0.0 }
            .mapNotNull { tx ->
                val d = try { LocalDate.parse(tx.date.take(10)) } catch (_: Exception) { null }
                d?.let { it to tx.amount }
            }
            .sortedByDescending { it.first }
        val latestDate = realExpenses.firstOrNull()?.first ?: return null
        val totalOnLatestDate = round(
            realExpenses.filter { it.first == latestDate }.sumOf { it.second } * 100.0
        ) / 100.0
        return latestDate to totalOnLatestDate
    }

    /**
     * Computes a calm, accurate per-occurrence status badge for a Budget screen row:
     *  - All scheduled payments paid -> "Paid ✓"
     *  - Earlier installment paid, next one in future -> "Next: Dec 25" / "Due in 3d" / "Due Today"
     *  - Past unpaid date in current month -> calm "Pending (Dec 11)" (never alarming "Overdue" for auto-pay bank bills)
     *  - Future months never falsely compare against today's day-of-month.
     */
    fun computeBudgetRowStatus(
        item: EnvelopeItem,
        yearMonth: YearMonth,
        monthTransactions: List<BudgetTransaction>,
        today: LocalDate = LocalDate.now()
    ): BillStatusBadge? {
        if (!hasSchedule(item)) return null
        val occurrences = getOccurrencesForMonth(item, yearMonth)
        if (occurrences.isEmpty()) return null

        val paidMap = paidAmountForOccurrences(occurrences, monthTransactions)
        val unpaid = occurrences.filter { occ ->
            occ.expectedAmount <= 0.0 || (paidMap[occ.occurrenceKey] ?: 0.0) < occ.expectedAmount - 0.01
        }
        val paidCount = occurrences.size - unpaid.size
        val dateFmt = DateTimeFormatter.ofPattern("MMM d")

        if (unpaid.isEmpty()) {
            return BillStatusBadge("Paid ✓", BillStatusTone.PAID)
        }

        val todayYm = YearMonth.from(today)
        if (yearMonth.isAfter(todayYm)) {
            val first = occurrences.first()
            return BillStatusBadge("Due ${first.date.format(dateFmt)}", BillStatusTone.NEUTRAL)
        }
        if (yearMonth.isBefore(todayYm)) {
            val label = if (paidCount > 0) "$paidCount/${occurrences.size} paid" else "Due ${occurrences.first().date.format(dateFmt)}"
            return BillStatusBadge(label, BillStatusTone.NEUTRAL)
        }

        // Current month:
        val pastUnpaid = unpaid.filter { it.date.isBefore(today) }
        val upcomingUnpaid = unpaid.filter { !it.date.isBefore(today) }

        if (pastUnpaid.isEmpty()) {
            val next = upcomingUnpaid.first()
            val daysUntil = ChronoUnit.DAYS.between(today, next.date).toInt()
            return when {
                daysUntil == 0 -> BillStatusBadge("Due Today", BillStatusTone.UPCOMING_SOON)
                daysUntil in 1..5 -> BillStatusBadge("Due in ${daysUntil}d", BillStatusTone.UPCOMING_SOON)
                else -> BillStatusBadge(
                    if (paidCount > 0) "Next: ${next.date.format(dateFmt)}" else "Due ${next.date.format(dateFmt)}",
                    BillStatusTone.NEUTRAL
                )
            }
        }

        val oldestPending = pastUnpaid.first()
        return BillStatusBadge("Pending (${oldestPending.date.format(dateFmt)})", BillStatusTone.PENDING)
    }

    fun shortDayName(dayOfWeekValue: Int): String = when (dayOfWeekValue) {
        DayOfWeek.MONDAY.value -> "Mon"
        DayOfWeek.TUESDAY.value -> "Tue"
        DayOfWeek.WEDNESDAY.value -> "Wed"
        DayOfWeek.THURSDAY.value -> "Thu"
        DayOfWeek.FRIDAY.value -> "Fri"
        DayOfWeek.SATURDAY.value -> "Sat"
        DayOfWeek.SUNDAY.value -> "Sun"
        else -> ""
    }

    private fun singleMonthlyDate(dueDay: Int?, yearMonth: YearMonth): List<LocalDate> {
        val day = dueDay ?: return emptyList()
        return listOf(yearMonth.atDay(day.coerceIn(1, yearMonth.lengthOfMonth())))
    }

    private fun parseIsoOrFallback(anchor: String, yearMonth: YearMonth, dueDay: Int?): LocalDate? {
        if (anchor.isNotBlank()) {
            try {
                return LocalDate.parse(anchor.trim().take(10))
            } catch (_: Exception) {}
        }
        return dueDay?.let { yearMonth.atDay(it.coerceIn(1, yearMonth.lengthOfMonth())) }
    }

    private fun ordinal(day: Int): String {
        return if (day in 11..13) "th"
        else when (day % 10) {
            1 -> "st"
            2 -> "nd"
            3 -> "rd"
            else -> "th"
        }
    }
}
