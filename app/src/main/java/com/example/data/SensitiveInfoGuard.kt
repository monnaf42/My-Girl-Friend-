package com.example.data

/**
 * Strict on-device privacy filter ensuring passwords, OTPs, PINs, API keys,
 * recovery codes, card numbers, and private identifiers are never copied into
 * Memory or Style storage.
 */
object SensitiveInfoGuard {

    private val SENSITIVE_KEYWORDS = listOf(
        // English security terms
        "password", "passwd", "passcode", "pwd", "otp", "one-time", "one time password",
        "pin code", "my pin", "atm pin", "security code", "recovery code", "backup code",
        "2fa code", "verification code", "secret key", "api key", "apikey", "access token",
        "auth token", "private key", "cvv", "cvc", "credit card", "debit card",
        "card number", "bank account", "routing number", "ssn", "nid number", "passport number",
        // Bangla security terms
        "পাসওয়ার্ড", "পাসওয়ার্ড", "পাসকোড", "ওটিপি", "পিন", "পিন কোড",
        "গোপন কোড", "ভেরিফিকেশন কোড", "রিকভারি কোড", "ব্যাকআপ কোড",
        "সিকিউরিটি কোড", "কার্ড নম্বর", "ব্যাংক একাউন্ট", "ব্যাংক অ্যাকাউন্ট",
        "এপিআই কি", "সিক্রেট", "এনআইডি", "পাসপোর্ট নম্বর"
    )

    private val SECRET_VALUE_PATTERNS = listOf(
        Regex("\\bAIza[0-9A-Za-z_-]{20,}\\b"),
        Regex("\\bsk-[0-9A-Za-z_-]{16,}\\b"),
        Regex("\\bgh[pousr]_[0-9A-Za-z]{20,}\\b"),
        Regex("\\b(?:\\d[ -]?){13,19}\\b"), // card-like number
        Regex("\\b[0-9a-fA-F]{24,}\\b"), // long hex token
        Regex("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b") // email address
    )

    private val OTP_WITH_DIGITS_REGEX = Regex(
        "(?:otp|pin|code|pass|ওটিপি|পিন|কোড)[^\\d]{0,16}\\d{4,8}",
        RegexOption.IGNORE_CASE
    )

    private val PHONE_REGEX = Regex("(?:\\+?88)?01[3-9]\\d{8}")

    fun containsSensitiveInfo(text: String): Boolean {
        val lower = text.lowercase()
        if (SENSITIVE_KEYWORDS.any { it in lower }) return true
        if (OTP_WITH_DIGITS_REGEX.containsMatchIn(text)) return true
        if (PHONE_REGEX.containsMatchIn(text)) return true
        if (SECRET_VALUE_PATTERNS.any { it.containsMatchIn(text) }) return true
        return false
    }

    /**
     * Detects "মনে রাখো ...", "মনে রেখো ...", "remember that ...", or "remember: ..."
     * and extracts the clean fact to store.
     */
    private val REMEMBER_TRIGGERS = listOf(
        Regex("(?:দয়া করে\\s+|প্লিজ\\s+|একটু\\s+)?মনে\\s+(?:রাখো|রেখো|রাখবে|রাখবেন|রাখিস)(?:\\s+যে|\\s*[:,-])?\\s+(.+)", RegexOption.IGNORE_CASE),
        Regex("(.+?)\\s*[-,—]*\\s*(?:এটা\\s+|এইটা\\s+)?মনে\\s+(?:রাখো|রেখো|রাখবে|রাখবেন|রাখিস)[!।.]*$", RegexOption.IGNORE_CASE),
        Regex("(?:please\\s+)?remember(?:\\s+that|\\s+this|\\s*[:,-])?\\s+(.+)", RegexOption.IGNORE_CASE),
        Regex("save\\s+(?:to|in)\\s+memory[:\\s,-]+(.+)", RegexOption.IGNORE_CASE)
    )

    sealed interface RememberExtraction {
        data object None : RememberExtraction
        data class Fact(val content: String, val suggestedCategory: MemoryCategory) : RememberExtraction
        data object BlockedSensitive : RememberExtraction
    }

    fun extractRememberFact(message: String): RememberExtraction {
        val trimmed = message.trim()
        var candidate: String? = null
        for (regex in REMEMBER_TRIGGERS) {
            val match = regex.find(trimmed)
            if (match != null) {
                candidate = match.groupValues.getOrNull(1)?.trim()
                if (!candidate.isNullOrBlank()) break
            }
        }
        val raw = candidate ?: return RememberExtraction.None
        val cleaned = raw
            .trim()
            .trimEnd('.', '।', '!', ',', ';')
            .trim()

        if (cleaned.length < 2) return RememberExtraction.None

        if (containsSensitiveInfo(trimmed) || containsSensitiveInfo(cleaned)) {
            return RememberExtraction.BlockedSensitive
        }

        val category = inferCategory(cleaned)
        return RememberExtraction.Fact(cleaned, category)
    }

    private fun inferCategory(fact: String): MemoryCategory {
        val lower = fact.lowercase()
        return when {
            listOf("পছন্দ", "ভালোবাসি", "প্রিয়", "love", "like", "favorite", "prefer", "খেতে").any { it in lower } ->
                MemoryCategory.PREFERENCE
            listOf("ঘুম", "সকাল", "রাত", "কাজ", "ব্যায়াম", "sleep", "wake", "routine", "every day", "প্রতিদিন").any { it in lower } ->
                MemoryCategory.ROUTINE
            listOf("লক্ষ্য", "শিখতে", "চাই", "পরীক্ষা", "goal", "learn", "exam", "dream", "project").any { it in lower } ->
                MemoryCategory.GOAL
            else -> MemoryCategory.PERSONAL
        }
    }
}
