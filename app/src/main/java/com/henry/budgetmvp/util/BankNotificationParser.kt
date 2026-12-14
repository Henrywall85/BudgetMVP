package com.henry.budgetmvp.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ParsedBankNotification(
    val amount: Double,
    val merchant: String,
    val type: String, // "EXPENSE" or "INCOME"
    val date: String, // ISO yyyy-MM-dd
    val dedupeKey: String
)

object BankNotificationParser {

    // Known Canadian, US, and mobile wallet package prefixes/ids
    val KNOWN_FINANCE_PACKAGES = setOf(
        "com.td",
        "com.rbc.mobile.android",
        "com.bmo.mobile",
        "com.scotiabank.banking",
        "com.cibc.android.mobi",
        "ca.tangerine.clients.mobile",
        "com.simplii.android.mobi",
        "com.wealthsimple.trade",
        "com.wealthsimple.cash",
        "ca.eqbank.mobile",
        "com.desjardins.mobile",
        "com.chase.sig.android",
        "com.infonow.bofa",
        "com.wf.wellsfargomobile",
        "com.konylabs.capitalone",
        "com.americanexpress.android.acctsvcs.us",
        "com.americanexpress.android.acctsvcs.ca",
        "com.google.android.apps.walletnfcrel",
        "com.samsung.android.spay",
        "com.paypal.android.p2pmobile",
        "com.venmo",
        "com.squareup.cash",
        "com.revolut.revolut",
        "com.transferwise.android"
    )

    private val IGNORE_KEYWORDS = listOf(
        "verification code",
        "security code",
        "one-time",
        "otp",
        "passcode",
        "sign-in code",
        "2fa",
        "two-factor",
        "statement is ready",
        "e-statement",
        "offer",
        "cashback promo",
        "credit score"
    )

    private val EXPENSE_CUES = listOf(
        "spent",
        "purchase",
        "charged",
        "debited",
        "withdrawal",
        "withdrew",
        "paid",
        "payment to",
        "payment received",
        "received your payment",
        "thank you for your payment",
        "your payment",
        "bill payment",
        "amount due",
        "payment due",
        "total due",
        "autopay",
        "auto-pay",
        "sent",
        "tap to pay",
        "transaction of",
        "authorized",
        "authorization",
        "card ending",
        "pos purchase",
        "pre-authorized",
        "interac purchase",
        "e-transfer sent"
    )

    private val INCOME_CUES = listOf(
        "direct deposit",
        "deposited",
        "you received",
        "you've received",
        "you have received",
        "received an e-transfer",
        "received a deposit",
        "received from",
        "credited",
        "refund",
        "e-transfer from",
        "sent you",
        "payroll",
        "paycheck",
        "cash back redeemed",
        "deposit of"
    )

    // Phrases where a company/biller confirms receiving *your* outgoing payment (always an EXPENSE)
    private val OUTGOING_PAYMENT_OVERRIDES = listOf(
        "e-transfer sent",
        "payment to",
        "payment received",
        "received your payment",
        "received your",
        "thank you for your payment",
        "your payment",
        "bill payment",
        "amount due",
        "payment due",
        "total due",
        "autopay",
        "auto-pay"
    )

    private val AMOUNT_REGEX = Regex(
        """(?:(?:CA|US)?\$|CAD\s*|USD\s*)(\d{1,3}(?:,\d{3})*(?:\.\d{2})|\d+(?:\.\d{2})?)""",
        RegexOption.IGNORE_CASE
    )

    private val AT_MERCHANT_REGEX = Regex(
        """(?:\bat\b|\bfrom\b|\bto\b)\s+([A-Za-z0-9][A-Za-z0-9 &'.\-/#]{1,36}?)(?=\s+(?:on|with|using|ending|was|has|for|in|card|\.)|$)""",
        RegexOption.IGNORE_CASE
    )

    fun parse(
        packageName: String,
        title: String,
        text: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): ParsedBankNotification? {
        val combined = listOf(title.trim(), text.trim()).filter { it.isNotBlank() }.joinToString(" — ")
        if (combined.isBlank()) return null

        val lower = combined.lowercase(Locale.US)

        // Ignore OTPs, 2FA codes, and marketing promos
        if (IGNORE_KEYWORDS.any { lower.contains(it) }) return null

        val isKnownFinanceApp = KNOWN_FINANCE_PACKAGES.any { known ->
            packageName.equals(known, ignoreCase = true) || packageName.startsWith("$known.", ignoreCase = true)
        }
        val hasIncomeCue = INCOME_CUES.any { lower.contains(it) }
        val hasExpenseCue = EXPENSE_CUES.any { lower.contains(it) }

        // Require either a known finance app with an amount, or explicit transaction wording
        if (!isKnownFinanceApp && !hasIncomeCue && !hasExpenseCue) return null
        if (isKnownFinanceApp && !hasIncomeCue && !hasExpenseCue && lower.contains("balance is")) {
            return null // Skip pure "Your balance is $X" reminders without a transaction
        }

        val amountMatch = AMOUNT_REGEX.find(combined) ?: return null
        val amount = amountMatch.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        if (amount < 0.01 || amount > 500_000.0) return null

        val isOutgoingPaymentOverride = OUTGOING_PAYMENT_OVERRIDES.any { lower.contains(it) }
        val type = when {
            isOutgoingPaymentOverride -> "EXPENSE"
            hasIncomeCue -> "INCOME"
            else -> "EXPENSE"
        }

        val merchant = extractMerchant(title, text)
        val date = Instant.ofEpochMilli(timestampMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(DateTimeFormatter.ISO_LOCAL_DATE)

        val minuteBucket = timestampMillis / 120_000L // 2-minute window dedupe
        val dedupeKey = "${packageName.lowercase(Locale.US)}|${"%.2f".format(Locale.US, amount)}|${merchant.lowercase(Locale.US)}|$minuteBucket"

        return ParsedBankNotification(
            amount = amount,
            merchant = merchant,
            type = type,
            date = date,
            dedupeKey = dedupeKey
        )
    }

    private fun extractMerchant(title: String, text: String): String {
        val match = AT_MERCHANT_REGEX.find(text) ?: AT_MERCHANT_REGEX.find(title)
        val extracted = match?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.', ',', ';', ':')
        if (!extracted.isNullOrBlank() && extracted.length >= 2 && !extracted.all { it.isDigit() }) {
            return extracted.take(48)
        }

        // Google Wallet often puts the merchant right in the notification title
        val cleanTitle = title.trim()
        val genericTitles = listOf("td", "rbc", "bmo", "scotiabank", "cibc", "tangerine", "chase", "transaction alert", "purchase alert", "debit alert", "credit alert", "payment alert", "interac e-transfer", "direct deposit")
        if (cleanTitle.isNotBlank() && genericTitles.none { cleanTitle.equals(it, ignoreCase = true) } && !cleanTitle.contains("$")) {
            return cleanTitle.take(48)
        }

        return "Bank Alert"
    }
}
