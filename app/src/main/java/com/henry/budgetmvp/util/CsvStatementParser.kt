package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.IncomeStream
import com.henry.budgetmvp.data.PayeeRule
import com.henry.budgetmvp.data.TransactionType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

data class ParsedCsvTransaction(
    val rowIndex: Int,
    val date: String, // ISO yyyy-MM-dd
    val merchant: String,
    val amount: Double,
    val type: TransactionType,
    val note: String = "",
    val isProbableDuplicate: Boolean = false,
    val suggestedItemId: String? = null,
    val suggestedIncomeStreamId: String? = null,
    val suggestedCategoryName: String? = null,
    val suggestedItemName: String? = null,
    val rawBankMerchant: String = "",
    val matchedTransactionId: String? = null,
    val matchedTransactionLabel: String? = null,
    val isBeforeReconciledCutoff: Boolean = false
)

data class CsvParseResult(
    val rows: List<ParsedCsvTransaction>,
    val skippedRows: Int,
    val detectedFormat: String,
    val detectedEndingBalance: Double? = null
)

object CsvStatementParser {

    private val DATE_FORMATTERS_DMY = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US),
        DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.US),
        DateTimeFormatter.ofPattern("dd/MM/yy", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yy", Locale.US),
        DateTimeFormatter.ofPattern("MM/dd/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MM-dd-yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.US),
        DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.US),
        DateTimeFormatter.ofPattern("d-MMM-yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MM/dd/yy", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yy", Locale.US)
    )

    private val NUMERIC_DATE_PARTS = Regex("""^(\d{1,2})[/\-](\d{1,2})[/\-](\d{2,4})$""")

    private val DATE_FORMATTERS = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("MM/dd/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US),
        DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MM-dd-yyyy", Locale.US),
        DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.US),
        DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.US),
        DateTimeFormatter.ofPattern("d-MMM-yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MM/dd/yy", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yy", Locale.US)
    )

    fun parseCsv(
        csvContent: String,
        existingTransactions: List<BudgetTransaction> = emptyList(),
        envelopeItems: List<EnvelopeItem> = emptyList(),
        categoriesWithItems: List<CategoryWithItems> = emptyList(),
        incomeStreams: List<IncomeStream> = emptyList(),
        payeeRules: List<PayeeRule> = emptyList(),
        lastReconciledAt: String = ""
    ): CsvParseResult {
        val rawLines = csvContent
            .replace("\uFEFF", "") // Strip UTF-8 BOM
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toList()

        if (rawLines.isEmpty()) {
            return CsvParseResult(emptyList(), 0, "Empty file")
        }

        val table = rawLines.map { splitCsvLine(it) }
        val firstRow = table.first()

        // Detect whether row 0 is a header row or data row (e.g. TD/CIBC headerless CSVs)
        val firstCellDate = parseDate(firstRow.firstOrNull().orEmpty())
        val hasHeader = firstCellDate == null

        val headerCols = if (hasHeader) firstRow.map { it.trim().lowercase(Locale.US) } else emptyList()
        val dataRows = if (hasHeader) table.drop(1) else table

        var dateIdx = -1
        var descIdx = -1
        var memoIdx = -1
        var amountIdx = -1
        var debitIdx = -1
        var creditIdx = -1
        var typeIdx = -1
        var balanceIdx = -1

        if (hasHeader) {
            headerCols.forEachIndexed { idx, col ->
                when {
                    dateIdx == -1 && (col.contains("date") || col == "posted") -> dateIdx = idx
                    descIdx == -1 && (col.contains("description") || col.contains("merchant") || col.contains("payee") || col == "name" || col == "details" || col == "transaction") -> descIdx = idx
                    memoIdx == -1 && (col.contains("memo") || col.contains("note") || col.contains("description 2")) -> memoIdx = idx
                    debitIdx == -1 && (col.contains("debit") || col.contains("outflow") || col.contains("withdrawal") || col.contains("charge")) -> debitIdx = idx
                    creditIdx == -1 && (col.contains("credit") || col.contains("inflow") || col.contains("deposit")) -> creditIdx = idx
                    balanceIdx == -1 && col.contains("balance") -> balanceIdx = idx
                    amountIdx == -1 && (col.contains("amount") || col == "cad$" || col == "usd$" || col == "value") -> amountIdx = idx
                    typeIdx == -1 && (col == "type" || col.contains("transaction type") || col == "dr/cr") -> typeIdx = idx
                }
            }
        } else {
            // Standard headerless Canadian bank format (TD, CIBC): Date, Description, Debit, Credit [, Balance]
            dateIdx = 0
            descIdx = 1
            if (firstRow.size >= 4) {
                debitIdx = 2
                creditIdx = 3
                if (firstRow.size >= 5) {
                    balanceIdx = 4
                }
            } else if (firstRow.size == 3) {
                amountIdx = 2
            }
        }

        // Fallback heuristics if headers were unusual
        if (dateIdx == -1) dateIdx = 0
        if (descIdx == -1) descIdx = if (firstRow.size > 1) 1 else 0
        if (amountIdx == -1 && debitIdx == -1 && creditIdx == -1 && firstRow.size >= 3) {
            amountIdx = 2
        }

        val formatDesc = when {
            !hasHeader && debitIdx >= 0 && creditIdx >= 0 -> "Headerless Bank CSV (Debit/Credit)"
            debitIdx >= 0 && creditIdx >= 0 -> "Split Debit/Credit CSV"
            else -> "Standard Amount CSV"
        }

        val merchantToItemHistory = MerchantCategorizer.buildHistoryMap(existingTransactions)

        // Pre-scan the date column to detect dd/MM/yyyy files consistently across all rows
        var sawFirstOver12 = false
        var sawSecondOver12 = false
        for (cols in dataRows) {
            val token = cols.getOrNull(dateIdx).orEmpty().trim().substringBefore("T").substringBefore(" ")
            val match = NUMERIC_DATE_PARTS.matchEntire(token) ?: continue
            val first = match.groupValues[1].toIntOrNull() ?: continue
            val second = match.groupValues[2].toIntOrNull() ?: continue
            if (first > 12) sawFirstOver12 = true
            if (second > 12) sawSecondOver12 = true
        }
        val preferDayFirst = sawFirstOver12 && !sawSecondOver12

        val parsed = mutableListOf<ParsedCsvTransaction>()
        val balanceEntries = mutableListOf<Pair<String, Double>>() // (isoDate, runningBalance)
        var skipped = 0

        dataRows.forEachIndexed { idx, cols ->
            val rawDate = cols.getOrNull(dateIdx).orEmpty().trim()
            val isoDate = parseDate(rawDate, preferDayFirst = preferDayFirst)
            if (isoDate == null) {
                skipped++
                return@forEachIndexed
            }

            if (balanceIdx >= 0) {
                val balVal = parseMoney(cols.getOrNull(balanceIdx).orEmpty())
                if (balVal != null) {
                    balanceEntries.add(isoDate to balVal)
                }
            }

            val descPrimary = cols.getOrNull(descIdx).orEmpty().trim()
            val descMemo = if (memoIdx >= 0) cols.getOrNull(memoIdx).orEmpty().trim() else ""
            val merchant = cleanMerchantName(
                when {
                    descPrimary.isNotBlank() && descMemo.isNotBlank() && !descPrimary.equals(descMemo, ignoreCase = true) ->
                        "$descPrimary - $descMemo"
                    descPrimary.isNotBlank() -> descPrimary
                    descMemo.isNotBlank() -> descMemo
                    else -> "Bank Transaction"
                }
            )

            val amountAndType = extractAmountAndType(
                cols = cols,
                amountIdx = amountIdx,
                debitIdx = debitIdx,
                creditIdx = creditIdx,
                typeIdx = typeIdx
            )
            if (amountAndType == null || amountAndType.first < 0.01) {
                skipped++
                return@forEachIndexed
            }

            val (amount, type) = amountAndType
            val placement = if (type == TransactionType.EXPENSE) {
                MerchantCategorizer.suggestPlacement(
                    merchant = merchant,
                    historyMap = merchantToItemHistory,
                    categoriesWithItems = categoriesWithItems,
                    fallbackItems = envelopeItems,
                    payeeRules = payeeRules
                )
            } else null
            val cleanMerchant = placement?.cleanPayeeName ?: merchant
            val suggestedStream = if (type == TransactionType.INCOME) {
                MerchantCategorizer.suggestIncomeStreamId(cleanMerchant, incomeStreams)
            } else null

            parsed.add(
                ParsedCsvTransaction(
                    rowIndex = idx,
                    date = isoDate,
                    merchant = cleanMerchant,
                    amount = amount,
                    type = type,
                    note = "Imported via CSV",
                    isProbableDuplicate = false,
                    suggestedItemId = placement?.existingItemId,
                    suggestedIncomeStreamId = suggestedStream,
                    suggestedCategoryName = placement?.suggestedCategoryName,
                    suggestedItemName = placement?.suggestedItemName,
                    rawBankMerchant = merchant
                )
            )
        }

        val annotated = StatementMatcher.annotateRows(
            rows = parsed.sortedByDescending { it.date },
            existingTransactions = existingTransactions,
            lastReconciledAt = lastReconciledAt
        )

        // Determine the statement's latest ending balance whether the bank lists newest-first or oldest-first
        val detectedEndingBalance = if (balanceEntries.isNotEmpty()) {
            val firstDate = balanceEntries.first().first
            val lastDate = balanceEntries.last().first
            if (firstDate > lastDate) {
                // Newest-first export: the first entry on the latest date is the final ending balance
                balanceEntries.first().second
            } else {
                // Oldest-first (chronological) export: the last entry on the latest date is the final ending balance
                balanceEntries.last().second
            }
        } else null

        return CsvParseResult(
            rows = annotated,
            skippedRows = skipped,
            detectedFormat = formatDesc,
            detectedEndingBalance = detectedEndingBalance
        )
    }

    private fun extractAmountAndType(
        cols: List<String>,
        amountIdx: Int,
        debitIdx: Int,
        creditIdx: Int,
        typeIdx: Int
    ): Pair<Double, TransactionType>? {
        if (debitIdx >= 0 || creditIdx >= 0) {
            val debitVal = parseMoney(cols.getOrNull(debitIdx).orEmpty())
            val creditVal = parseMoney(cols.getOrNull(creditIdx).orEmpty())
            if (debitVal != null && abs(debitVal) >= 0.01) {
                return abs(debitVal) to TransactionType.EXPENSE
            }
            if (creditVal != null && abs(creditVal) >= 0.01) {
                return abs(creditVal) to TransactionType.INCOME
            }
        }

        if (amountIdx >= 0) {
            val rawAmt = parseMoney(cols.getOrNull(amountIdx).orEmpty()) ?: return null
            val typeStr = if (typeIdx >= 0) cols.getOrNull(typeIdx).orEmpty().lowercase(Locale.US) else ""
            val txType = when {
                typeStr.contains("debit") || typeStr == "dr" || typeStr.contains("withdraw") || typeStr.contains("purchase") -> TransactionType.EXPENSE
                typeStr.contains("credit") || typeStr == "cr" || typeStr.contains("deposit") -> TransactionType.INCOME
                rawAmt < 0 -> TransactionType.EXPENSE
                else -> TransactionType.INCOME
            }
            return abs(rawAmt) to txType
        }

        return null
    }

    internal fun splitCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    result.add(current.toString().trim())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        result.add(current.toString().trim())
        return result
    }

    internal fun parseMoney(raw: String): Double? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "-" || trimmed == "--") return null
        val isParenNegative = trimmed.startsWith("(") && trimmed.endsWith(")")
        val cleaned = trimmed
            .removePrefix("(")
            .removeSuffix(")")
            .replace("$", "")
            .replace("CAD", "", ignoreCase = true)
            .replace("USD", "", ignoreCase = true)
            .replace(",", "")
            .replace(" ", "")
            .trim()
        val parsed = cleaned.toDoubleOrNull() ?: return null
        return if (isParenNegative) -abs(parsed) else parsed
    }

    internal fun parseDate(raw: String, preferDayFirst: Boolean = false): String? {
        val formatters = if (preferDayFirst) DATE_FORMATTERS_DMY else DATE_FORMATTERS
        val cleaned = raw.trim().substringBefore("T").substringBefore(" ")
            .takeIf { it.length >= 6 } ?: raw.trim()
        for (formatter in formatters) {
            try {
                val parsed = LocalDate.parse(cleaned, formatter)
                if (parsed.year in 2000..2100) {
                    return parsed.format(DateTimeFormatter.ISO_LOCAL_DATE)
                }
            } catch (_: Exception) {}
        }
        // Try full string in case date had spaces (e.g. "Nov 15, 2026")
        if (cleaned != raw.trim()) {
            for (formatter in formatters) {
                try {
                    val parsed = LocalDate.parse(raw.trim(), formatter)
                    if (parsed.year in 2000..2100) {
                        return parsed.format(DateTimeFormatter.ISO_LOCAL_DATE)
                    }
                } catch (_: Exception) {}
            }
        }
        return null
    }

    private fun isDuplicateTransaction(
        isoDate: String,
        amount: Double,
        type: TransactionType,
        existing: List<BudgetTransaction>
    ): Boolean {
        val targetDate = try { LocalDate.parse(isoDate) } catch (_: Exception) { return false }
        return existing.any { tx ->
            if (tx.type != type || abs(tx.amount - amount) > 0.01) return@any false
            val txDate = try { LocalDate.parse(tx.date) } catch (_: Exception) { return@any false }
            abs(ChronoUnit.DAYS.between(targetDate, txDate)) <= 1L
        }
    }

    private fun suggestEnvelopeItemId(
        merchant: String,
        historyMap: Map<String, String?>,
        items: List<EnvelopeItem>
    ): String? {
        val normalized = normalizeMerchant(merchant)
        historyMap[normalized]?.let { return it }
        // Partial match on prior merchant keys
        historyMap.entries.firstOrNull { (key, _) ->
            key.length >= 4 && (normalized.contains(key) || key.contains(normalized))
        }?.value?.let { return it }
        // Direct match against envelope item names (e.g. "Hydro", "Netflix", "Spotify")
        return items.firstOrNull { item ->
            val itemNorm = normalizeMerchant(item.name)
            itemNorm.length >= 4 && normalized.contains(itemNorm)
        }?.id
    }

    private fun normalizeMerchant(raw: String): String {
        return raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun cleanMerchantName(raw: String): String {
        return raw.replace(Regex("\\s+"), " ")
            .trim()
            .take(64)
    }
}
