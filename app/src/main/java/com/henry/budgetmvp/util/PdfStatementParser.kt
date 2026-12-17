package com.henry.budgetmvp.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.IncomeStream
import com.henry.budgetmvp.data.PayeeRule
import com.henry.budgetmvp.data.TransactionType
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs

object PdfStatementParser {

    private var pdfBoxInitialized = false

    private val MONTH_MAP = mapOf(
        "jan" to 1, "january" to 1,
        "feb" to 2, "february" to 2,
        "mar" to 3, "march" to 3,
        "apr" to 4, "april" to 4,
        "may" to 5,
        "jun" to 6, "june" to 6,
        "jul" to 7, "july" to 7,
        "aug" to 8, "august" to 8,
        "sep" to 9, "sept" to 9, "september" to 9,
        "oct" to 10, "october" to 10,
        "nov" to 11, "november" to 11,
        "dec" to 12, "december" to 12
    )

    private val YEAR_REGEX = Regex("""\b(20[1-3]\d)\b""")

    // Matches leading dates:
    // - 2026-11-15 or 11/15/2026 or 11/15 or 11-15-2026
    // - Nov 15, 2026 / NOV 15 / NOV15
    // - 15 Nov 2026 / 15-Nov / 15 NOV
    private val LEADING_ISO_DATE = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})\b\s*""")
    private val LEADING_SLASH_DATE = Regex("""^(\d{1,2})[-/](\d{1,2})(?:[-/](\d{2,4}))?\b\s*""")
    private val LEADING_MON_DAY = Regex(
        """^(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\.?\s*(\d{1,2})(?:[,\s]+(20\d{2}))?\b\s*""",
        RegexOption.IGNORE_CASE
    )
    private val LEADING_DAY_MON = Regex(
        """^(\d{1,2})[\s\-]+(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\.?(?:[\s,\-]+(20\d{2}))?\b\s*""",
        RegexOption.IGNORE_CASE
    )

    // Matches currency/decimal amounts like $1,234.56, -45.00, (45.00), 142.30 CR, 6.45-
    private val MONEY_TOKEN_REGEX = Regex(
        """(?<![A-Za-z0-9])(\(?[-+]?\$?\d{1,3}(?:,\d{3})*\.\d{2}-?\)?(?:\s*(?:CR|DR))?|\(?[-+]?\$?\d+\.\d{2}-?\)?(?:\s*(?:CR|DR))?)(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    private val SKIP_LINE_CUES = listOf(
        "opening balance",
        "starting balance",
        "beginning balance",
        "previous balance",
        "balance forward",
        "closing balance",
        "ending balance",
        "new balance",
        "total withdrawals",
        "total deposits",
        "total debits",
        "total credits",
        "total payments",
        "total purchases",
        "subtotal",
        "page ",
        "statement period",
        "statement date",
        "account number",
        "account summary",
        "minimum payment",
        "credit limit",
        "available credit",
        "date description",
        "withdrawals deposits"
    )

    private val OPENING_BALANCE_CUES = listOf(
        "opening balance",
        "starting balance",
        "beginning balance",
        "balance forward",
        "previous balance"
    )

    private val INCOME_DESC_CUES = listOf(
        "payroll",
        "direct deposit",
        "direct dep",
        "deposit",
        "e-transfer received",
        "etransfer received",
        "interac e-transfer from",
        "e-transfer from",
        "refund",
        "cashback",
        "cash back",
        "interest paid",
        "credit interest",
        "reimbursement",
        "canada revenue",
        "gov of canada",
        "government of canada",
        "canada child",
        "service canada",
        "canada carbon",
        "gst/hst",
        "tax refund",
        "payment - thank you",
        "payment received",
        "credit memo",
        "paycheque",
        "paycheck"
    )

    private val EXPENSE_DESC_CUES = listOf(
        "purchase",
        "pos ",
        "withdrawal",
        "atm ",
        "bill payment",
        "pre-authorized",
        "preauthorized",
        "e-transfer sent",
        "etransfer sent",
        "fee",
        "monthly plan",
        "debit",
        "cheque",
        "check #"
    )

    /**
     * Extracts text from a local bank statement PDF (via pdfbox-android first, with automatic
     * Android PdfRenderer + ML Kit OCR fallback for scanned PDFs) and parses transactions.
     */
    suspend fun extractAndParsePdf(
        context: Context,
        uri: Uri,
        existingTransactions: List<BudgetTransaction> = emptyList(),
        envelopeItems: List<EnvelopeItem> = emptyList(),
        categoriesWithItems: List<CategoryWithItems> = emptyList(),
        incomeStreams: List<IncomeStream> = emptyList(),
        payeeRules: List<PayeeRule> = emptyList(),
        lastReconciledAt: String = ""
    ): CsvParseResult = withContext(Dispatchers.IO) {
        if (!pdfBoxInitialized) {
            PDFBoxResourceLoader.init(context.applicationContext)
            pdfBoxInitialized = true
        }

        var pageCount = 0
        var extractedText = ""

        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                PDDocument.load(stream).use { document ->
                    pageCount = document.numberOfPages
                    val stripper = PDFTextStripper().apply {
                        sortByPosition = true
                    }
                    extractedText = stripper.getText(document).orEmpty()
                }
            }
        } catch (e: InvalidPasswordException) {
            throw IllegalArgumentException("This PDF is password-protected. Please save an unlocked copy first.")
        }

        // If the PDF is a scanned image with virtually no embedded text, fall back to PdfRenderer + ML Kit OCR
        val usedOcr = extractedText.count { !it.isWhitespace() } < 40
        if (usedOcr) {
            val ocrResult = extractTextWithOcrFallback(context, uri)
            extractedText = ocrResult.first
            if (pageCount == 0) pageCount = ocrResult.second
        }

        val parsed = parseStatementText(
            rawText = extractedText,
            existingTransactions = existingTransactions,
            envelopeItems = envelopeItems,
            categoriesWithItems = categoriesWithItems,
            incomeStreams = incomeStreams,
            payeeRules = payeeRules,
            lastReconciledAt = lastReconciledAt
        )

        val methodTag = if (usedOcr) "PDF OCR" else "PDF Statement"
        val pagesTag = if (pageCount > 0) " ($pageCount ${if (pageCount == 1) "page" else "pages"})" else ""
        parsed.copy(detectedFormat = "$methodTag$pagesTag")
    }

    private suspend fun extractTextWithOcrFallback(context: Context, uri: Uri): Pair<String, Int> {
        val sb = StringBuilder()
        var pagesRendered = 0
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return "" to 0
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        try {
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val maxPages = renderer.pageCount.coerceAtMost(12)
                    pagesRendered = renderer.pageCount
                    for (i in 0 until maxPages) {
                        renderer.openPage(i).use { page ->
                            val width = (page.width * 2).coerceIn(800, 2200)
                            val height = (page.height * 2).coerceIn(1000, 3200)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            try {
                                val canvas = Canvas(bitmap)
                                canvas.drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                val pageText = recognizeBitmapLines(recognizer, bitmap)
                                sb.append(pageText).append('\n')
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        } finally {
            recognizer.close()
        }
        return sb.toString() to pagesRendered
    }

    private suspend fun recognizeBitmapLines(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap
    ): String = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                // Group visual lines by vertical Y proximity so columns on the same row merge cleanly
                val allLines = visionText.textBlocks.flatMap { it.lines }
                    .filter { it.boundingBox != null }
                    .sortedWith(compareBy({ it.boundingBox!!.top }, { it.boundingBox!!.left }))

                val mergedRows = mutableListOf<MutableList<com.google.mlkit.vision.text.Text.Line>>()
                for (line in allLines) {
                    val box = line.boundingBox!!
                    val centerY = (box.top + box.bottom) / 2
                    val tolerance = ((box.bottom - box.top) * 0.65f).toInt().coerceAtLeast(10)
                    val targetRow = mergedRows.lastOrNull { row ->
                        val refBox = row.first().boundingBox!!
                        val refCenterY = (refBox.top + refBox.bottom) / 2
                        abs(centerY - refCenterY) <= tolerance
                    }
                    if (targetRow != null) {
                        targetRow.add(line)
                    } else {
                        mergedRows.add(mutableListOf(line))
                    }
                }

                val text = mergedRows.joinToString("\n") { row ->
                    row.sortedBy { it.boundingBox!!.left }.joinToString("  ") { it.text.trim() }
                }
                if (cont.isActive) cont.resume(text)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume("")
            }
    }

    /**
     * Pure-Kotlin bank PDF statement text parser (unit-testable without Android runtime).
     * Uses running balance deltas when available to determine EXPENSE vs INCOME with mathematical certainty.
     */
    fun parseStatementText(
        rawText: String,
        existingTransactions: List<BudgetTransaction> = emptyList(),
        envelopeItems: List<EnvelopeItem> = emptyList(),
        defaultYear: Int = LocalDate.now().year,
        categoriesWithItems: List<CategoryWithItems> = emptyList(),
        incomeStreams: List<IncomeStream> = emptyList(),
        payeeRules: List<PayeeRule> = emptyList(),
        lastReconciledAt: String = ""
    ): CsvParseResult {
        val lines = rawText
            .replace("\uFEFF", "")
            .lineSequence()
            .map { it.replace(Regex("[\\t\\u00A0]+"), " ").replace(Regex(" {2,}"), " ").trim() }
            .filter { it.isNotBlank() }
            .toList()

        if (lines.isEmpty()) {
            return CsvParseResult(emptyList(), 0, "PDF Statement")
        }

        val (statementYear, spanEndYear) = detectStatementYears(lines, defaultYear)
        var activeYear = statementYear
        var previousRunningBalance: Double? = null
        var detectedClosingBalance: Double? = null
        var lastSeenDate: String? = null
        var inTransactionSection = false

        val merchantToItemHistory = MerchantCategorizer.buildHistoryMap(existingTransactions)

        val parsed = mutableListOf<ParsedCsvTransaction>()
        var skipped = 0

        for (line in lines) {
            val lower = line.lowercase(Locale.US)

            // Capture opening/previous balance so even the very first row can verify debit vs credit
            if (OPENING_BALANCE_CUES.any { lower.contains(it) }) {
                val amounts = extractMoneyTokens(line)
                if (amounts.isNotEmpty()) {
                    previousRunningBalance = amounts.last().signedValue
                    inTransactionSection = true
                }
                continue
            }

            if (SKIP_LINE_CUES.any { lower.contains(it) }) {
                if (lower.contains("closing balance") || lower.contains("ending balance")) {
                    val amounts = extractMoneyTokens(line)
                    if (amounts.isNotEmpty()) {
                        detectedClosingBalance = amounts.last().signedValue
                    }
                    inTransactionSection = false
                }
                continue
            }

            val dateExtract = extractLeadingDate(line, activeYear, spanEndYear, lastSeenDate)
            val moneyTokens = extractMoneyTokens(line)

            if (moneyTokens.isEmpty()) {
                // Keep track of standalone date headers (e.g. RBC groups transactions under a date line)
                if (dateExtract != null && dateExtract.remainingText.isBlank()) {
                    lastSeenDate = dateExtract.isoDate
                    activeYear = dateExtract.isoDate.substring(0, 4).toIntOrNull() ?: activeYear
                    inTransactionSection = true
                }
                continue
            }

            val rowDate: String
            val bodyBeforeAmounts: String

            if (dateExtract != null) {
                rowDate = dateExtract.isoDate
                lastSeenDate = rowDate
                activeYear = rowDate.substring(0, 4).toIntOrNull() ?: activeYear
                inTransactionSection = true
                bodyBeforeAmounts = stripMoneyTokensFromEnd(dateExtract.remainingText, moneyTokens)
            } else if (inTransactionSection && lastSeenDate != null && line.length >= 8) {
                // Same-day continuation transaction row without repeated date (RBC / BMO style)
                rowDate = lastSeenDate
                bodyBeforeAmounts = stripMoneyTokensFromEnd(line, moneyTokens)
            } else {
                skipped++
                continue
            }

            val merchant = cleanMerchant(bodyBeforeAmounts)
            if (merchant.length < 2 || merchant.all { !it.isLetter() }) {
                skipped++
                continue
            }

            val txToken: MoneyToken
            val currentRunningBalance: Double?

            if (moneyTokens.size >= 2) {
                // Standard checking statement layout: [..., transactionAmount, runningBalance]
                currentRunningBalance = moneyTokens.last().signedValue
                txToken = moneyTokens[moneyTokens.lastIndex - 1]
            } else {
                currentRunningBalance = null
                txToken = moneyTokens.first()
            }

            val absAmount = abs(txToken.signedValue)
            if (absAmount < 0.01 || absAmount > 500_000.0) {
                skipped++
                continue
            }

            val txType = determineTransactionType(
                merchant = merchant,
                txToken = txToken,
                previousBalance = previousRunningBalance,
                currentBalance = currentRunningBalance
            )

            if (currentRunningBalance != null) {
                previousRunningBalance = currentRunningBalance
            }

            val placement = if (txType == TransactionType.EXPENSE) {
                MerchantCategorizer.suggestPlacement(
                    merchant = merchant,
                    historyMap = merchantToItemHistory,
                    categoriesWithItems = categoriesWithItems,
                    fallbackItems = envelopeItems,
                    payeeRules = payeeRules
                )
            } else null
            val cleanMerchant = placement?.cleanPayeeName ?: merchant
            val suggestedStream = if (txType == TransactionType.INCOME) {
                MerchantCategorizer.suggestIncomeStreamId(cleanMerchant, incomeStreams)
            } else null

            parsed.add(
                ParsedCsvTransaction(
                    rowIndex = parsed.size,
                    date = rowDate,
                    merchant = cleanMerchant,
                    amount = absAmount,
                    type = txType,
                    note = "Imported via PDF",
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

        return CsvParseResult(
            rows = annotated,
            skippedRows = skipped,
            detectedFormat = "PDF Bank Statement",
            detectedEndingBalance = detectedClosingBalance ?: previousRunningBalance
        )
    }

    private data class DateExtract(val isoDate: String, val remainingText: String)
    private data class MoneyToken(
        val rawText: String,
        val signedValue: Double,
        val explicitCredit: Boolean,
        val explicitDebit: Boolean,
        val startIndex: Int
    )

    private fun detectStatementYears(lines: List<String>, fallbackYear: Int): Pair<Int, Int?> {
        // Inspect top ~25 header lines first for statement date / period year (including Dec->Jan spans)
        val header = lines.take(25)
        for (line in header) {
            val lower = line.lowercase(Locale.US)
            if (lower.contains("statement") || lower.contains("period") || lower.contains("date") || MONTH_MAP.keys.any { lower.contains(it) }) {
                val matches = YEAR_REGEX.findAll(line).map { it.groupValues[1].toInt() }.distinct().sorted().toList()
                if (matches.size >= 2 && matches.last() - matches.first() == 1) {
                    return matches.first() to matches.last()
                }
                if (matches.isNotEmpty()) return matches.last() to null
            }
        }
        for (line in header) {
            val match = YEAR_REGEX.find(line)
            if (match != null) return match.groupValues[1].toInt() to null
        }
        return fallbackYear to null
    }

    private fun extractLeadingDate(
        line: String,
        defaultYear: Int,
        spanEndYear: Int?,
        previousIsoDate: String?
    ): DateExtract? {
        // 1. YYYY-MM-DD or YYYY/MM/DD
        LEADING_ISO_DATE.find(line)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val d = m.groupValues[3].toIntOrNull() ?: return null
            val iso = safeIsoDate(y, mo, d) ?: return null
            return DateExtract(iso, line.substring(m.range.last + 1).trim())
        }

        // 2. MON DD[, YYYY] (e.g., "NOV 15", "Nov 15, 2026", "NOV15")
        LEADING_MON_DAY.find(line)?.let { m ->
            val monKey = m.groupValues[1].lowercase(Locale.US)
            val mo = MONTH_MAP[monKey] ?: return null
            val d = m.groupValues[2].toIntOrNull() ?: return null
            val explicitYear = m.groupValues[3].toIntOrNull()
            val y = resolveYear(explicitYear, mo, defaultYear, spanEndYear, previousIsoDate)
            val iso = safeIsoDate(y, mo, d) ?: return null
            return DateExtract(iso, line.substring(m.range.last + 1).trim())
        }

        // 3. DD MON [YYYY] (e.g., "15 Nov", "15-Nov-2026")
        LEADING_DAY_MON.find(line)?.let { m ->
            val d = m.groupValues[1].toIntOrNull() ?: return null
            val monKey = m.groupValues[2].lowercase(Locale.US)
            val mo = MONTH_MAP[monKey] ?: return null
            val explicitYear = m.groupValues[3].toIntOrNull()
            val y = resolveYear(explicitYear, mo, defaultYear, spanEndYear, previousIsoDate)
            val iso = safeIsoDate(y, mo, d) ?: return null
            return DateExtract(iso, line.substring(m.range.last + 1).trim())
        }

        // 4. MM/DD[/YYYY] or DD/MM[/YYYY]
        LEADING_SLASH_DATE.find(line)?.let { m ->
            val first = m.groupValues[1].toIntOrNull() ?: return null
            val second = m.groupValues[2].toIntOrNull() ?: return null
            val rawYear = m.groupValues[3].toIntOrNull()
            val explicitYear = when {
                rawYear == null -> null
                rawYear < 100 -> 2000 + rawYear
                else -> rawYear
            }
            val (mo, d) = if (first > 12 && second in 1..12) second to first else first to second
            val y = resolveYear(explicitYear, mo, defaultYear, spanEndYear, previousIsoDate)
            val iso = safeIsoDate(y, mo, d) ?: return null
            return DateExtract(iso, line.substring(m.range.last + 1).trim())
        }

        return null
    }

    private fun resolveYear(
        explicitYear: Int?,
        month: Int,
        activeYear: Int,
        spanEndYear: Int?,
        previousIsoDate: String?
    ): Int {
        if (explicitYear != null) return explicitYear
        if (spanEndYear != null) {
            val spanStartYear = spanEndYear - 1
            if (month >= 11) return spanStartYear
            if (month <= 2) return spanEndYear
        }
        if (previousIsoDate != null) {
            try {
                val prev = LocalDate.parse(previousIsoDate)
                // Handle December -> January rollover in a statement
                if (prev.monthValue == 12 && month == 1) return prev.year + 1
                if (prev.monthValue == 1 && month == 12) return prev.year - 1
                return prev.year
            } catch (_: Exception) {}
        }
        return activeYear
    }

    private fun safeIsoDate(year: Int, month: Int, day: Int): String? {
        if (year !in 2000..2100 || month !in 1..12 || day !in 1..31) return null
        return try {
            LocalDate.of(year, month, day).format(DateTimeFormatter.ISO_LOCAL_DATE)
        } catch (_: Exception) {
            null
        }
    }

    private fun extractMoneyTokens(line: String): List<MoneyToken> {
        return MONEY_TOKEN_REGEX.findAll(line).mapNotNull { match ->
            val raw = match.value.trim()
            val upper = raw.uppercase(Locale.US)
            val isCr = upper.endsWith("CR")
            val isDr = upper.endsWith("DR")
            val isParen = raw.startsWith("(") && raw.endsWith(")")
            val isTrailingMinus = raw.removeSuffix(")").endsWith("-")
            val cleaned = raw
                .replace("CR", "", ignoreCase = true)
                .replace("DR", "", ignoreCase = true)
                .replace("(", "")
                .replace(")", "")
                .replace("$", "")
                .replace(",", "")
                .replace(" ", "")
                .removeSuffix("-")
                .trim()
            val num = cleaned.toDoubleOrNull() ?: return@mapNotNull null
            val signed = if (isParen || isTrailingMinus) -abs(num) else num
            MoneyToken(
                rawText = raw,
                signedValue = signed,
                explicitCredit = isCr,
                explicitDebit = isDr || isParen || isTrailingMinus || signed < 0.0,
                startIndex = match.range.first
            )
        }.toList()
    }

    private fun stripMoneyTokensFromEnd(text: String, tokens: List<MoneyToken>): String {
        // Remove the rightmost 1 or 2 monetary tokens from the description text
        val tokensToStrip = if (tokens.size >= 2) tokens.takeLast(2) else tokens.takeLast(1)
        var result = text
        for (tok in tokensToStrip.reversed()) {
            val idx = result.lastIndexOf(tok.rawText)
            if (idx >= 0) {
                result = result.removeRange(idx, idx + tok.rawText.length)
            }
        }
        return result.trim()
    }

    private fun determineTransactionType(
        merchant: String,
        txToken: MoneyToken,
        previousBalance: Double?,
        currentBalance: Double?
    ): TransactionType {
        val absAmt = abs(txToken.signedValue)

        // 1. Running balance mathematical proof (most accurate on bank PDF statements!)
        if (previousBalance != null && currentBalance != null) {
            val matchesDeposit = abs((previousBalance + absAmt) - currentBalance) <= 0.02
            val matchesWithdrawal = abs((previousBalance - absAmt) - currentBalance) <= 0.02
            if (matchesDeposit && !matchesWithdrawal) return TransactionType.INCOME
            if (matchesWithdrawal && !matchesDeposit) return TransactionType.EXPENSE
        }

        // 2. Explicit CR / negative indicators
        if (txToken.explicitCredit) return TransactionType.INCOME
        if (txToken.signedValue < 0.0) return TransactionType.EXPENSE

        // 3. Description keyword heuristics
        val lower = merchant.lowercase(Locale.US)
        if (INCOME_DESC_CUES.any { lower.contains(it) } && EXPENSE_DESC_CUES.none { lower.contains(it) }) {
            return TransactionType.INCOME
        }

        // Default bank/card statement line without credit indicator is an expense
        return TransactionType.EXPENSE
    }

    private fun cleanMerchant(raw: String): String {
        // Strip secondary posting date if credit card statement shows "Nov 15 Nov 16 MERCHANT"
        var cleaned = raw.trim()
        LEADING_MON_DAY.find(cleaned)?.let { m ->
            cleaned = cleaned.substring(m.range.last + 1).trim()
        }
        LEADING_SLASH_DATE.find(cleaned)?.let { m ->
            cleaned = cleaned.substring(m.range.last + 1).trim()
        }
        return cleaned
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '|', '•', '.')
            .take(64)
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
        historyMap.entries.firstOrNull { (key, _) ->
            key.length >= 4 && (normalized.contains(key) || key.contains(normalized))
        }?.value?.let { return it }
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
}
