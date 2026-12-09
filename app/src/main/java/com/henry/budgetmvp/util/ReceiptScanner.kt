package com.henry.budgetmvp.util

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ReceiptParseResult(
    val merchant: String? = null,
    val amount: Double? = null,
    val dateIso: String? = null,
    val rawText: String = ""
)

object ReceiptScanner {

    fun createTempReceiptUri(context: Context): Uri {
        val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
        val file = File(dir, "receipt_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun scanReceiptUri(
        context: Context,
        uri: Uri,
        onResult: (ReceiptParseResult) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val image = InputImage.fromFilePath(context, uri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val raw = visionText.text
                    if (raw.isBlank()) {
                        onError("No readable text detected on this receipt. Try better lighting or a closer shot.")
                    } else {
                        onResult(parseReceiptText(raw))
                    }
                    recognizer.close()
                }
                .addOnFailureListener { e ->
                    onError(e.localizedMessage ?: "Receipt scan failed.")
                    recognizer.close()
                }
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Unable to read receipt image.")
        }
    }

    fun parseReceiptText(rawText: String): ReceiptParseResult {
        val lines = rawText
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }

        return ReceiptParseResult(
            merchant = extractMerchant(lines),
            amount = extractTotalAmount(lines),
            dateIso = extractDateIso(rawText),
            rawText = rawText
        )
    }

    private fun extractMerchant(lines: List<String>): String? {
        val skipPatterns = listOf(
            Regex("""^\d+[\d\s\-/.,:]+$"""),
            Regex("""\b(welcome|thank\s*you|receipt|customer\s*copy|merchant\s*copy|store\s*#|tel|phone|fax|www\.|http|\.com|invoice|order\s*#|date|time|cashier|register|terminal|approved|visa|mastercard|debit|credit)\b""", RegexOption.IGNORE_CASE),
            Regex("""\b\d{3}[-.\s]?\d{3}[-.\s]?\d{4}\b"""), // Phone
            Regex("""^\d+\s+[A-Za-z]+\s+(st|street|ave|avenue|rd|road|blvd|dr|drive|ln|lane|way|hwy|nw|ne|sw|se)\b""", RegexOption.IGNORE_CASE)
        )

        val candidate = lines.take(8).firstOrNull { line ->
            val letters = line.count { it.isLetter() }
            line.length in 3..42 &&
                letters >= 3 &&
                letters.toFloat() / line.length >= 0.45f &&
                skipPatterns.none { it.containsMatchIn(line) }
        } ?: return null

        val cleaned = candidate
            .replace(Regex("""[^A-Za-z0-9&' \-]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        if (cleaned.length < 2) return null

        // Normalize ALL-CAPS receipt headers into readable Title Case
        return if (cleaned == cleaned.uppercase(Locale.US)) {
            cleaned.lowercase(Locale.US)
                .split(" ")
                .joinToString(" ") { word ->
                    word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                }
        } else {
            cleaned
        }
    }

    private fun extractTotalAmount(lines: List<String>): Double? {
        val amountRegex = Regex("""\$?\s*(\d{1,3}(?:,\d{3})*\.\d{2}|\d+\.\d{2})\b""")
        val totalKeywords = Regex("""\b(grand\s*total|total\s*due|amount\s*due|balance\s*due|total\s*paid|order\s*total|sale\s*total|total)\b""", RegexOption.IGNORE_CASE)
        val excludeKeywords = Regex("""\b(sub\s*-?\s*total|subtotal|tax|gst|pst|hst|vat|change|cash\s*back|savings|discount|you\s*saved|points|items|qty)\b""", RegexOption.IGNORE_CASE)

        val prioritized = mutableListOf<Double>()

        for (i in lines.indices) {
            val line = lines[i]
            if (totalKeywords.containsMatchIn(line) && !excludeKeywords.containsMatchIn(line)) {
                val matchesOnLine = amountRegex.findAll(line)
                    .mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }
                    .filter { it > 0.0 && it < 100000.0 }
                    .toList()
                if (matchesOnLine.isNotEmpty()) {
                    prioritized.add(matchesOnLine.last())
                } else if (i + 1 < lines.size) {
                    // Sometimes the total label is on one line and the amount is on the next line
                    val nextLine = lines[i + 1]
                    val nextMatches = amountRegex.findAll(nextLine)
                        .mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }
                        .filter { it > 0.0 && it < 100000.0 }
                        .toList()
                    if (nextMatches.isNotEmpty()) {
                        prioritized.add(nextMatches.last())
                    }
                }
            }
        }

        if (prioritized.isNotEmpty()) {
            return prioritized.last()
        }

        // Fallback: largest plausible currency amount across the receipt
        val allAmounts = lines.flatMap { line ->
            if (excludeKeywords.containsMatchIn(line)) emptyList()
            else amountRegex.findAll(line)
                .mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }
                .filter { it > 0.0 && it < 50000.0 }
                .toList()
        }
        return allAmounts.maxOrNull()
    }

    private fun extractDateIso(rawText: String): String? {
        // 1. YYYY-MM-DD or YYYY/MM/DD
        Regex("""\b(20\d{2})[-/](\d{1,2})[-/](\d{1,2})\b""").find(rawText)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            safeIsoDate(y, mo, d)?.let { return it }
        }

        // 2. MM/DD/YYYY or MM-DD-YYYY or MM/DD/YY
        Regex("""\b(\d{1,2})[-/](\d{1,2})[-/](20\d{2}|\d{2})\b""").find(rawText)?.let { m ->
            val p1 = m.groupValues[1].toIntOrNull()
            val p2 = m.groupValues[2].toIntOrNull()
            val rawYear = m.groupValues[3].toIntOrNull()
            val year = if (rawYear != null && rawYear < 100) 2000 + rawYear else rawYear
            // Prefer MM/DD/YYYY, fall back to DD/MM/YYYY if first > 12
            if (p1 != null && p2 != null) {
                if (p1 in 1..12 && p2 in 1..31) {
                    safeIsoDate(year, p1, p2)?.let { return it }
                } else if (p2 in 1..12 && p1 in 1..31) {
                    safeIsoDate(year, p2, p1)?.let { return it }
                }
            }
        }

        // 3. Mon DD, YYYY (e.g., Dec 08, 2026)
        val namedMonthRegex = Regex(
            """\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\.?\s+(\d{1,2}),?\s+(20\d{2})\b""",
            RegexOption.IGNORE_CASE
        )
        namedMonthRegex.find(rawText)?.let { m ->
            val monStr = m.groupValues[1].take(3).lowercase(Locale.US)
            val month = when (monStr) {
                "jan" -> 1; "feb" -> 2; "mar" -> 3; "apr" -> 4
                "may" -> 5; "jun" -> 6; "jul" -> 7; "aug" -> 8
                "sep" -> 9; "oct" -> 10; "nov" -> 11; "dec" -> 12
                else -> null
            }
            val day = m.groupValues[2].toIntOrNull()
            val year = m.groupValues[3].toIntOrNull()
            safeIsoDate(year, month, day)?.let { return it }
        }

        return null
    }

    private fun safeIsoDate(year: Int?, month: Int?, day: Int?): String? {
        if (year == null || month == null || day == null) return null
        if (year !in 2020..2035 || month !in 1..12 || day !in 1..31) return null
        return try {
            LocalDate.of(year, month, day).format(DateTimeFormatter.ISO_LOCAL_DATE)
        } catch (_: Exception) {
            null
        }
    }
}
