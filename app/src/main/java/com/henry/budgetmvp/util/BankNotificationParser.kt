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

    const val DEDUPE_WINDOW_MILLIS: Long = 30L * 60L * 1000L // 30-minute cross-app sliding dedupe window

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
        "com.pcfinancial",
        "ca.pcfinancial",
        "com.rogers.bank",
        "com.canadiantire.ctfs",
        "com.neo.financial",
        "com.koho",
        "com.mbna",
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

    // Email client packages where store/processor receipts often duplicate bank/card alerts
    val EMAIL_PACKAGES = setOf(
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.samsung.android.email.provider",
        "com.yahoo.mobile.client.android.mail",
        "ch.protonmail.android",
        "me.bluemail.mail",
        "com.readdle.spark",
        "com.fastmail.app",
        "com.fsck.k9",
        "net.thunderbird.android"
    )

    // Signals that an email notification is an authoritative bank/card alert (keep)
    private val PRIMARY_BANK_EMAIL_CUES = listOf(
        "mastercard",
        "visa",
        "amex",
        "american express",
        "purchase notice",
        "purchase alert",
        "transaction alert",
        "spending alert",
        "debit alert",
        "credit alert",
        "card ending",
        "ending in",
        "interac",
        "e-transfer",
        "etransfer",
        "direct deposit",
        "debited",
        "credited",
        "withdrawal",
        "pc financial",
        "td canada",
        "td easyweb",
        "rbc royal",
        "scotiabank",
        "cibc",
        "tangerine",
        "simplii",
        "wealthsimple",
        "eq bank",
        "capital one",
        "chase bank",
        "chase card",
        "chase alert"
    )

    // Secondary merchant/processor receipt emails that duplicate the bank/card alert (ignore from email apps)
    private val SECONDARY_RECEIPT_EMAIL_CUES = listOf(
        "order receipt",
        "order confirmation",
        "receipt - do not reply",
        "receipt-do not reply",
        "receipt — do not reply",
        "thank you for your order",
        "thanks for your order",
        "your order has been",
        "order summary",
        "shipping confirmation",
        "has shipped",
        "delivery confirmation",
        "your receipt from",
        "digital receipt",
        "e-receipt",
        "booking confirmation",
        "reservation confirmation"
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

    // Unambiguous bank deposit / money-in cues (avoids false positives like "no refunds" or "we sent you this email")
    private val INCOME_CUES = listOf(
        "direct deposit",
        "deposited into your",
        "deposited to your",
        "has been deposited",
        "was deposited",
        "you received",
        "you've received",
        "you have received",
        "received an e-transfer",
        "received a deposit",
        "received a refund",
        "refund issued",
        "refund processed",
        "refund of",
        "refunded to your",
        "credited to your account",
        "credited to your card",
        "e-transfer from",
        "interac e-transfer from",
        "payroll",
        "paycheck",
        "paycheque",
        "salary deposit",
        "cash back redeemed",
        "cashback redeemed",
        "deposit of"
    )

    // Matches money transfers sent TO the user (e.g. "Alex sent you $150.00" or "sent you an Interac e-Transfer"),
    // while ignoring email boilerplate like "we sent you this confirmation email".
    private val SENT_YOU_MONEY_REGEX = Regex(
        """\bsent\s+you\s+(?:an?\s+)?(?:interac\s+)?(?:e-?transfer|(?:ca|us)?\$|cad\s*\d|usd\s*\d)""",
        RegexOption.IGNORE_CASE
    )

    // Strong unambiguous deposit cues that override generic card wording
    private val STRONG_DEPOSIT_CUES = listOf(
        "direct deposit",
        "payroll",
        "paycheck",
        "paycheque",
        "deposited into your",
        "deposited to your",
        "has been deposited",
        "was deposited",
        "received an e-transfer",
        "e-transfer from",
        "interac e-transfer from",
        "you received a refund",
        "received a refund",
        "refund issued",
        "refund processed",
        "refunded to your",
        "credited to your account",
        "credited to your card",
        "cash back redeemed",
        "cashback redeemed"
    )

    // Strong purchase / outgoing spending cues that prevent accidental INCOME classification
    private val STRONG_EXPENSE_CUES = listOf(
        "purchase",
        "spent",
        "charged",
        "debited",
        "withdrawal",
        "withdrew",
        "pos purchase",
        "interac purchase",
        "tap to pay",
        "e-transfer sent",
        "bill payment",
        "pre-authorized",
        "autopay",
        "auto-pay",
        "order confirmation",
        "order receipt",
        "non-refundable",
        "no refund"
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
        """(?:(?:CA|US)?\$|CAD\s*|USD\s*)(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    private val AT_ONLY_MERCHANT_REGEX = Regex(
        """(?:\bat\b|\bmerchant\s*:|\bstore\s*:)\s+([A-Za-z0-9][A-Za-z0-9 &'.\-/#*]{1,42}?)(?=\s+(?:on|with|using|ending|was|has|for|in|card|dated|via|is|are|\(|\.|,)|[\r\n(\.,]|$)""",
        RegexOption.IGNORE_CASE
    )

    private val FROM_ONLY_MERCHANT_REGEX = Regex(
        """\bfrom\s+([A-Za-z0-9][A-Za-z0-9 &'.\-/#*]{1,42}?)(?=\s+(?:on|with|using|ending|was|has|for|in|card|dated|via|to|\(|\.|,)|[\r\n(\.,]|$)""",
        RegexOption.IGNORE_CASE
    )

    private val TO_ONLY_MERCHANT_REGEX = Regex(
        """\bto\s+([A-Za-z0-9][A-Za-z0-9 &'.\-/#*]{1,42}?)(?=\s+(?:on|with|using|ending|was|has|for|in|card|dated|via|from|\(|\.|,)|[\r\n(\.,]|$)""",
        RegexOption.IGNORE_CASE
    )

    private val MERCHANT_STOPWORDS = setOf(
        "your", "my", "our", "the", "this", "that", "a", "an", "you", "us", "me", "it",
        "card", "account", "bank", "bank alert", "email", "order", "receipt", "purchase",
        "transaction", "payment", "notice", "alert", "confirmation", "do not reply",
        "noreply", "no-reply", "gmail", "outlook", "inbox", "view", "see", "check",
        "manage", "learn", "verify", "confirm", "review", "details", "summary", "pay",
        "your card", "your account", "my card", "my account", "the card", "the account",
        "online", "store", "website", "app", "mobile", "wallet", "credit card", "debit card"
    )

    private val GENERIC_TITLE_SUBSTRINGS = listOf(
        "purchase notice",
        "purchase alert",
        "transaction alert",
        "spending alert",
        "debit alert",
        "credit alert",
        "payment alert",
        "do not reply",
        "no-reply",
        "noreply",
        "order receipt",
        "order confirmation",
        "interac e-transfer",
        "direct deposit"
    )

    fun isEmailPackage(packageName: String): Boolean {
        return EMAIL_PACKAGES.any { emailPkg ->
            packageName.equals(emailPkg, ignoreCase = true) || packageName.startsWith("$emailPkg.", ignoreCase = true)
        }
    }

    private val BOILERPLATE_MERCHANT_PREFIXES = listOf(
        "your ", "my ", "our ", "view ", "click ", "open ", "read ", "see ",
        "manage ", "verify ", "confirm ", "update ", "check ", "learn ", "track ",
        "unsubscribe", "reply ", "contact ", "visit ", "download ", "print ",
        "log in", "sign in", "access "
    )

    private val BOILERPLATE_MERCHANT_SUBSTRINGS = listOf(
        "this email", "in your browser", "view email", "web browser", "do not reply", "noreply", "no-reply"
    )

    /**
     * Rates how informative a parsed merchant name is so that when duplicate alerts
     * within the sliding window are merged, the cleanest real merchant name wins.
     */
    fun merchantQualityScore(merchant: String): Int {
        val cleaned = merchant.trim()
        if (cleaned.isBlank() || cleaned.length < 2) return 0
        val lower = cleaned.lowercase(Locale.US)
        if (lower in MERCHANT_STOPWORDS) return 0
        if (BOILERPLATE_MERCHANT_PREFIXES.any { lower.startsWith(it) }) return 0
        if (BOILERPLATE_MERCHANT_SUBSTRINGS.any { lower.contains(it) }) return 0
        if (lower == "bank alert" || lower == "gmail" || lower == "outlook") return 0
        if (GENERIC_TITLE_SUBSTRINGS.any { lower.contains(it) }) return 1
        // Known generic bank names are better than "Bank Alert" but weaker than the actual store name
        val bankOnlyNames = setOf(
            "td", "rbc", "bmo", "scotiabank", "cibc", "tangerine", "simplii",
            "pc mastercard", "pc financial", "mastercard", "visa", "amex", "chase", "wealthsimple"
        )
        if (lower in bankOnlyNames) return 1
        // Single very short generic word (<= 5 chars, all lowercase) is lower confidence than multi-word/proper names
        if (!cleaned.contains(" ") && cleaned.length <= 5 && cleaned == lower) return 1
        return 3
    }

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
        val isEmailApp = isEmailPackage(packageName)

        // Filter out secondary merchant/processor receipt emails (e.g., "Order Receipt", "Receipt - Do Not Reply")
        // unless the email is an authoritative bank/card alert (e.g., "PC Mastercard purchase notice").
        if (isEmailApp) {
            val isPrimaryBankEmail = PRIMARY_BANK_EMAIL_CUES.any { lower.contains(it) }
            val isSecondaryReceipt = SECONDARY_RECEIPT_EMAIL_CUES.any { lower.contains(it) }
            if (isSecondaryReceipt && !isPrimaryBankEmail) {
                return null
            }
        }

        val hasIncomeCue = INCOME_CUES.any { lower.contains(it) } || SENT_YOU_MONEY_REGEX.containsMatchIn(lower)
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
        val hasStrongDeposit = STRONG_DEPOSIT_CUES.any { lower.contains(it) } || SENT_YOU_MONEY_REGEX.containsMatchIn(lower)
        val hasStrongExpense = STRONG_EXPENSE_CUES.any { lower.contains(it) }
        val type = when {
            isOutgoingPaymentOverride -> "EXPENSE"
            hasStrongDeposit -> "INCOME"
            hasStrongExpense -> "EXPENSE"
            hasIncomeCue && !hasExpenseCue -> "INCOME"
            else -> "EXPENSE"
        }

        val merchant = extractMerchant(title, text, type)
        val date = Instant.ofEpochMilli(timestampMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(DateTimeFormatter.ISO_LOCAL_DATE)

        val minuteBucket = timestampMillis / 120_000L
        val dedupeKey = "${packageName.lowercase(Locale.US)}|$type|${"%.2f".format(Locale.US, amount)}|${merchant.lowercase(Locale.US)}|$minuteBucket"

        return ParsedBankNotification(
            amount = amount,
            merchant = merchant,
            type = type,
            date = date,
            dedupeKey = dedupeKey
        )
    }

    private fun cleanCandidateMerchant(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var cleaned = raw.trim()
            .trimEnd('.', ',', ';', ':', '-', '—')
            .replace(Regex("""\s+"""), " ")
            .trim()
        // Strip leading possessive/article prefixes if followed by a real merchant name
        val lower = cleaned.lowercase(Locale.US)
        if (lower in MERCHANT_STOPWORDS) return null
        if (BOILERPLATE_MERCHANT_PREFIXES.any { lower.startsWith(it) }) return null
        if (BOILERPLATE_MERCHANT_SUBSTRINGS.any { lower.contains(it) }) return null
        if (cleaned.length < 2 || cleaned.all { it.isDigit() }) return null
        return cleaned.take(48)
    }

    private fun extractMerchant(title: String, text: String, type: String): String {
        val patternOrder = if (type == "INCOME") {
            listOf(FROM_ONLY_MERCHANT_REGEX, AT_ONLY_MERCHANT_REGEX)
        } else {
            listOf(AT_ONLY_MERCHANT_REGEX, TO_ONLY_MERCHANT_REGEX, FROM_ONLY_MERCHANT_REGEX)
        }

        for (regex in patternOrder) {
            for (source in listOf(text, title)) {
                for (match in regex.findAll(source)) {
                    val candidate = cleanCandidateMerchant(match.groupValues.getOrNull(1))
                    if (candidate != null && merchantQualityScore(candidate) >= 2) {
                        return candidate
                    }
                }
            }
        }

        // Clean up notification title (e.g. Google Wallet puts the merchant in title, or email subject has merchant)
        val cleanTitle = title.trim()
            .replace(Regex("""(?i)\s*[-—|]\s*(order receipt|order confirmation|receipt|do not reply|purchase notice|purchase alert).*$"""), "")
            .replace(Regex("""(?i)\b(order receipt|order confirmation|purchase notice|purchase alert|transaction alert)\b"""), "")
            .replace("®", "")
            .replace("™", "")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val genericTitles = listOf(
            "td", "rbc", "bmo", "scotiabank", "cibc", "tangerine", "chase",
            "transaction alert", "purchase alert", "debit alert", "credit alert",
            "payment alert", "interac e-transfer", "direct deposit", "receipt",
            "gmail", "outlook", "bank alert"
        )
        if (cleanTitle.length >= 2 &&
            genericTitles.none { cleanTitle.equals(it, ignoreCase = true) } &&
            cleanTitle.lowercase(Locale.US) !in MERCHANT_STOPWORDS &&
            !cleanTitle.contains("$")
        ) {
            return cleanTitle.take(48)
        }

        return "Bank Alert"
    }
}
