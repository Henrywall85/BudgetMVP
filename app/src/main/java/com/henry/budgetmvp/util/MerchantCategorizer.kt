package com.henry.budgetmvp.util

import com.henry.budgetmvp.data.BudgetTransaction
import com.henry.budgetmvp.data.CategoryWithItems
import com.henry.budgetmvp.data.EnvelopeItem
import com.henry.budgetmvp.data.IncomeStream
import com.henry.budgetmvp.data.PayeeRule
import com.henry.budgetmvp.data.TransactionType
import java.util.Locale

/**
 * Matches bank statement / notification merchant descriptions to the user's actual budget envelopes
 * and income streams using:
 * 0. Saved PayeeRules (renames raw bank text + maps envelope across months)
 * 1. Prior transaction history (highest confidence)
 * 2. Direct token match against user's EnvelopeItem names
 * 3. Built-in Canadian & US merchant keyword rules mapped to the user's envelope/category names
 */
data class SuggestedPlacement(
    val existingItemId: String? = null,
    val suggestedCategoryName: String? = null,
    val suggestedItemName: String? = null,
    val cleanPayeeName: String? = null
)

object MerchantCategorizer {

    private data class MerchantRule(
        val merchantKeywords: List<String>,
        val envelopeOrCategoryKeywords: List<String>,
        val defaultCategoryName: String,
        val defaultItemName: String
    )

    private val MERCHANT_RULES = listOf(
        // Groceries
        MerchantRule(
            merchantKeywords = listOf(
                "loblaws", "no frills", "nofrills", "sobeys", "metro ", "freshco", "food basics",
                "superstore", "real canadian", "safeway", "save-on", "save on foods", "farm boy",
                "costco", "walmart", "wal-mart", "trader joe", "kroger", "aldi", "whole foods",
                "publix", "instacart", "maxi", "iga ", "provigo", "giant tiger", "longos",
                "fortinos", "zehrs", "independent grocer", "valu-mart", "t&t supermarket",
                "grocery", "supermarket", "market"
            ),
            envelopeOrCategoryKeywords = listOf("grocer", "supermarket", "food"),
            defaultCategoryName = "Food",
            defaultItemName = "Groceries"
        ),
        // Gas & Fuel
        MerchantRule(
            merchantKeywords = listOf(
                "shell", "esso", "petro-canada", "petro canada", "petrocan", "chevron",
                "ultramar", "pioneer", "mobil", "circle k", "husky", "sunoco", "exxon",
                "couche-tard", "irving", "co-op gas", "costco gas", "canadian tire gas",
                "gas bar", "fuel", "gas station"
            ),
            envelopeOrCategoryKeywords = listOf("gas", "fuel", "petrol", "auto", "car", "transport", "vehicle"),
            defaultCategoryName = "Auto",
            defaultItemName = "Gas"
        ),
        // Dining, Coffee & Takeout
        MerchantRule(
            merchantKeywords = listOf(
                "tim hortons", "tims", "starbucks", "second cup", "dunkin", "mcdonald",
                "wendy", "burger king", "a&w", "subway", "chipotle", "popeyes", "kfc",
                "taco bell", "domino", "pizza", "little caesars", "uber eats", "ubereats",
                "doordash", "skip the dishes", "skipthedishes", "grubhub", "harveys",
                "mary brown", "swiss chalet", "boston pizza", "kelseys", "montana",
                "cactus club", "earls", "joey", "restaurant", "cafe", "coffee", "bakery",
                "bistro", "sushi", "shawarma", "thai", "noodle", "ramen", "grill", "diner",
                "pub ", "bar ", "dairy queen", "five guys", "panera"
            ),
            envelopeOrCategoryKeywords = listOf("dining", "eat", "restaurant", "coffee", "takeout", "fast food", "lunch", "date", "fun", "food"),
            defaultCategoryName = "Food",
            defaultItemName = "Dining Out"
        ),
        // Utilities (Electric, Hydro, Water, Gas)
        MerchantRule(
            merchantKeywords = listOf(
                "hydro", "enbridge", "fortis", "epcor", "atco", "saskpower", "saskenergy",
                "manitoba hydro", "bc hydro", "hydro one", "toronto hydro", "alectra",
                "nova scotia power", "nb power", "direct energy", "reliance home", "enercare",
                "water bill", "municipal", "city of ", "utility", "utilities", "electric", "power"
            ),
            envelopeOrCategoryKeywords = listOf("hydro", "electric", "power", "water", "gas", "heat", "utilit", "bill"),
            defaultCategoryName = "Utilities",
            defaultItemName = "Hydro & Utilities"
        ),
        // Internet, Phone & Cable
        MerchantRule(
            merchantKeywords = listOf(
                "rogers", "bell canada", "bell mobility", "bell aliant", "telus", "fido",
                "koodo", "virgin plus", "virgin mobile", "freedom mobile", "public mobile",
                "chatr", "lucky mobile", "shaw", "cogeco", "videotron", "teksavvy", "oxio",
                "starlink", "eastlink", "verizon", "at&t", "t-mobile", "comcast", "xfinity"
            ),
            envelopeOrCategoryKeywords = listOf("internet", "phone", "cell", "mobile", "wifi", "cable", "telecom", "utilit"),
            defaultCategoryName = "Utilities",
            defaultItemName = "Internet & Phone"
        ),
        // Subscriptions & Streaming
        MerchantRule(
            merchantKeywords = listOf(
                "netflix", "spotify", "disney+", "disney plus", "apple.com/bill", "apple music",
                "icloud", "google *youtube", "youtube premium", "amazon prime", "prime video",
                "crave", "hulu", "paramount", "audible", "kindle", "openai", "chatgpt",
                "microsoft 365", "microsoft*store", "adobe", "dropbox", "patreon",
                "playstation", "xbox", "nintendo", "steamgames", "crunchyroll"
            ),
            envelopeOrCategoryKeywords = listOf("subscription", "stream", "netflix", "spotify", "entertainment", "media", "app", "fun", "personal"),
            defaultCategoryName = "Personal",
            defaultItemName = "Subscriptions"
        ),
        // Insurance
        MerchantRule(
            merchantKeywords = listOf(
                "intact", "aviva", "belairdirect", "td insurance", "rbc insurance", "desjardins",
                "sonnet", "co-operators", "wawanesa", "economical", "caa insurance", "manulife",
                "sun life", "canada life", "blue cross", "geico", "progressive", "state farm",
                "allstate", "insurance"
            ),
            envelopeOrCategoryKeywords = listOf("insurance", "auto", "car", "home", "health"),
            defaultCategoryName = "Insurance",
            defaultItemName = "Insurance"
        ),
        // Housing / Rent / Mortgage
        MerchantRule(
            merchantKeywords = listOf(
                "mortgage", "rent", "property management", "condo fee", "strata", "hoa ",
                "landlord", "first national", "mcap", "merix", "rfa mortgage"
            ),
            envelopeOrCategoryKeywords = listOf("mortgage", "rent", "housing", "home", "condo"),
            defaultCategoryName = "Housing",
            defaultItemName = "Housing"
        ),
        // Auto Maintenance, Parking & Transit
        MerchantRule(
            merchantKeywords = listOf(
                "canadian tire", "jiffy lube", "mr. lube", "kal tire", "midas", "fountain tire",
                "autozone", "napa auto", "car wash", "parking", "impark", "green p", "honkmobile",
                "407 etr", "presto", "ttc ", "translink", "stm ", "go transit", "uber trip",
                "uber *trip", "lyft", "auto ", "toyota", "honda", "ford ", "chevrolet", "hyundai"
            ),
            envelopeOrCategoryKeywords = listOf("auto", "car", "vehicle", "maint", "parking", "transit", "transport", "uber"),
            defaultCategoryName = "Auto",
            defaultItemName = "Auto & Transit"
        ),
        // Health, Pharmacy & Medical
        MerchantRule(
            merchantKeywords = listOf(
                "shoppers drug", "pharmaprix", "rexall", "london drugs", "jean coutu",
                "pharmacy", "cvs", "walgreens", "dental", "dentist", "optomet", "optical",
                "clinic", "medical", "physio", "chiro", "massage", "hospital", "lifelabs"
            ),
            envelopeOrCategoryKeywords = listOf("health", "medical", "pharmacy", "drug", "dental", "care", "personal"),
            defaultCategoryName = "Health",
            defaultItemName = "Health & Pharmacy"
        ),
        // Gym & Fitness
        MerchantRule(
            merchantKeywords = listOf(
                "goodlife", "planet fitness", "fit4less", "ymca", "la fitness", "anytime fitness",
                "movati", "altea", "equinox", "orangetheory", "peloton", "crossfit", "gym"
            ),
            envelopeOrCategoryKeywords = listOf("gym", "fitness", "workout", "health", "sport", "personal"),
            defaultCategoryName = "Health",
            defaultItemName = "Fitness"
        ),
        // Shopping, Home Improvement & Retail
        MerchantRule(
            merchantKeywords = listOf(
                "amazon", "amzn", "home depot", "rona", "lowes", "ikea", "dollarama",
                "dollar tree", "winners", "marshalls", "homesense", "best buy", "staples",
                "indigo", "chapters", "sephora", "lululemon", "old navy", "gap ", "zara",
                "h&m", "uniqlo", "sport chek", "marks", "hudson bay", "simons", "target",
                "apple store", "wayfair", "etsy", "shein", "temu"
            ),
            envelopeOrCategoryKeywords = listOf("shopping", "household", "home", "cloth", "personal", "misc", "gift", "fun", "amazon"),
            defaultCategoryName = "Personal",
            defaultItemName = "Shopping"
        ),
        // Pets
        MerchantRule(
            merchantKeywords = listOf(
                "petsmart", "pet valu", "petland", "mondou", "chewy", "vet ", "veterinary", "animal hospital"
            ),
            envelopeOrCategoryKeywords = listOf("pet", "dog", "cat", "vet"),
            defaultCategoryName = "Personal",
            defaultItemName = "Pets"
        ),
        // Childcare & Kids
        MerchantRule(
            merchantKeywords = listOf(
                "daycare", "childcare", "montessori", "school", "tuition", "toys r us", "carters"
            ),
            envelopeOrCategoryKeywords = listOf("kid", "child", "daycare", "school", "baby", "family"),
            defaultCategoryName = "Family",
            defaultItemName = "Childcare & Kids"
        ),
        // Bank Fees & Interest
        MerchantRule(
            merchantKeywords = listOf(
                "monthly account fee", "monthly plan fee", "service charge", "nsf fee",
                "overdraft fee", "interest charge", "annual fee"
            ),
            envelopeOrCategoryKeywords = listOf("fee", "bank", "misc", "debt", "finance"),
            defaultCategoryName = "Personal",
            defaultItemName = "Bank Fees"
        )
    )

    fun buildHistoryMap(existingTransactions: List<BudgetTransaction>): Map<String, String?> {
        return existingTransactions
            .filter { it.type == TransactionType.EXPENSE && !it.itemId.isNullOrBlank() && it.merchant.isNotBlank() }
            .groupBy { normalize(it.merchant) }
            .mapValues { (_, txs) ->
                txs.groupingBy { it.itemId!! }.eachCount().maxByOrNull { it.value }?.key
            }
    }

    fun suggestEnvelopeItemId(
        merchant: String,
        historyMap: Map<String, String?>,
        categoriesWithItems: List<CategoryWithItems> = emptyList(),
        fallbackItems: List<EnvelopeItem> = emptyList()
    ): String? {
        val normMerchant = normalize(merchant)
        if (normMerchant.isBlank()) return null

        // 1. Exact or partial match from the user's own past transactions
        historyMap[normMerchant]?.let { return it }
        historyMap.entries.firstOrNull { (key, _) ->
            key.length >= 4 && (normMerchant.contains(key) || key.contains(normMerchant))
        }?.value?.let { return it }

        val itemsWithCatName: List<Pair<EnvelopeItem, String>> = if (categoriesWithItems.isNotEmpty()) {
            categoriesWithItems.flatMap { catWithItems ->
                catWithItems.items.map { item -> item to catWithItems.category.name }
            }
        } else {
            fallbackItems.map { it to "" }
        }
        if (itemsWithCatName.isEmpty()) return null

        // 2. Direct token match against user's EnvelopeItem names (e.g. "HYDRO ONE" -> "Hydro")
        itemsWithCatName.firstOrNull { (item, _) ->
            val itemNorm = normalize(item.name)
            if (itemNorm.length < 3) return@firstOrNull false
            normMerchant.contains(itemNorm) || itemNorm.split(" ").any { word ->
                word.length >= 4 && normMerchant.contains(word)
            }
        }?.first?.id?.let { return it }

        // 3. Built-in Canadian & US merchant keyword rules -> match user's EnvelopeItem or Category names
        val matchedRule = MERCHANT_RULES.firstOrNull { rule ->
            rule.merchantKeywords.any { kw -> normMerchant.contains(kw.trim()) }
        }
        if (matchedRule != null) {
            // First try matching an EnvelopeItem's own name in priority order
            for (targetKw in matchedRule.envelopeOrCategoryKeywords) {
                itemsWithCatName.firstOrNull { (item, _) ->
                    normalize(item.name).contains(targetKw)
                }?.first?.id?.let { return it }
            }
            // Next try matching the parent Category's name (picking the first/largest envelope in that category)
            for (targetKw in matchedRule.envelopeOrCategoryKeywords) {
                itemsWithCatName
                    .filter { (_, catName) -> normalize(catName).contains(targetKw) }
                    .maxByOrNull { (item, _) -> item.targetAmount }
                    ?.first?.id?.let { return it }
            }
        }

        // 4. Direct fallback match against parent Category name
        itemsWithCatName.firstOrNull { (_, catName) ->
            val catNorm = normalize(catName)
            catNorm.length >= 4 && normMerchant.contains(catNorm)
        }?.first?.id?.let { return it }

        return null
    }

    fun matchPayeeRule(
        merchant: String,
        payeeRules: List<PayeeRule>
    ): PayeeRule? {
        if (payeeRules.isEmpty()) return null
        val normMerchant = normalize(merchant)
        if (normMerchant.isBlank()) return null

        // Priority 1: Exact IS rules (matches YNAB PayeeRenameConditionOperator.Is)
        payeeRules.firstOrNull { rule ->
            rule.matchOperator.equals("IS", ignoreCase = true) &&
                rule.matchText.isNotBlank() &&
                normMerchant == normalize(rule.matchText)
        }?.let { return it }

        // Priority 2: CONTAINS rules (longest match first for specificity)
        return payeeRules
            .filter { rule ->
                rule.matchText.isNotBlank() && normMerchant.contains(normalize(rule.matchText))
            }
            .maxByOrNull { it.matchText.length }
    }

    fun suggestPlacement(
        merchant: String,
        historyMap: Map<String, String?>,
        categoriesWithItems: List<CategoryWithItems> = emptyList(),
        fallbackItems: List<EnvelopeItem> = emptyList(),
        payeeRules: List<PayeeRule> = emptyList()
    ): SuggestedPlacement {
        // 0. Saved PayeeRule (highest priority: renames ugly bank text + resolves envelope across months!)
        val matchedPayeeRule = matchPayeeRule(merchant, payeeRules)
        if (matchedPayeeRule != null) {
            val allItems = if (categoriesWithItems.isNotEmpty()) {
                categoriesWithItems.flatMap { it.items }
            } else {
                fallbackItems
            }
            val resolvedId = matchedPayeeRule.defaultItemId?.takeIf { id -> allItems.any { it.id == id } }
                ?: matchedPayeeRule.defaultItemName.takeIf { it.isNotBlank() }?.let { targetName ->
                    allItems.firstOrNull { it.name.trim().equals(targetName.trim(), ignoreCase = true) }?.id
                }
            val cleanName = matchedPayeeRule.cleanPayeeName.takeIf { it.isNotBlank() }
            if (resolvedId != null) {
                return SuggestedPlacement(
                    existingItemId = resolvedId,
                    cleanPayeeName = cleanName
                )
            }
            if (matchedPayeeRule.defaultItemName.isNotBlank()) {
                return SuggestedPlacement(
                    existingItemId = null,
                    suggestedCategoryName = matchedPayeeRule.defaultCategoryName.ifBlank { "Other" },
                    suggestedItemName = matchedPayeeRule.defaultItemName,
                    cleanPayeeName = cleanName
                )
            }
        }

        val existingId = suggestEnvelopeItemId(
            merchant = merchant,
            historyMap = historyMap,
            categoriesWithItems = categoriesWithItems,
            fallbackItems = fallbackItems
        )
        if (existingId != null) {
            return SuggestedPlacement(
                existingItemId = existingId,
                cleanPayeeName = matchedPayeeRule?.cleanPayeeName?.takeIf { it.isNotBlank() }
            )
        }

        val normMerchant = normalize(merchant)
        val matchedRule = MERCHANT_RULES.firstOrNull { rule ->
            rule.merchantKeywords.any { kw -> normMerchant.contains(kw.trim()) }
        }
        return if (matchedRule != null) {
            SuggestedPlacement(
                existingItemId = null,
                suggestedCategoryName = matchedRule.defaultCategoryName,
                suggestedItemName = matchedRule.defaultItemName,
                cleanPayeeName = matchedPayeeRule?.cleanPayeeName?.takeIf { it.isNotBlank() }
            )
        } else {
            SuggestedPlacement(
                existingItemId = null,
                suggestedCategoryName = "Other",
                suggestedItemName = "Miscellaneous",
                cleanPayeeName = matchedPayeeRule?.cleanPayeeName?.takeIf { it.isNotBlank() }
            )
        }
    }

    /**
     * Derives a concise, reusable match keyword from an ugly bank description
     * (e.g. "TIM HORTONS #4421 TORONTO ON" -> "tim hortons").
     */
    fun deriveMatchKeyword(rawMerchant: String): String {
        val cleaned = normalize(rawMerchant)
            .replace(Regex("""#\d+"""), " ")
            .replace(Regex("""\b\d{3,}\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val words = cleaned.split(" ").filter { it.length >= 2 }
        return words.take(2).joinToString(" ").ifBlank { cleaned.take(24) }
    }

    fun suggestIncomeStreamId(
        merchant: String,
        incomeStreams: List<IncomeStream>
    ): String? {
        if (incomeStreams.isEmpty()) return null
        val norm = normalize(merchant)
        // Match by stream source name first
        incomeStreams.firstOrNull { stream ->
            val streamNorm = normalize(stream.sourceName)
            streamNorm.length >= 3 && (norm.contains(streamNorm) || streamNorm.contains(norm))
        }?.id?.let { return it }
        // If only 1 income stream exists or it's clearly payroll/deposit, link to primary stream
        if (incomeStreams.size == 1 || norm.contains("payroll") || norm.contains("direct dep") || norm.contains("salary") || norm.contains("pay")) {
            return incomeStreams.first().id
        }
        return null
    }

    fun normalize(raw: String): String {
        return raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9 &/+\\-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
