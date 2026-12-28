package com.example.data

import com.example.ui.theme.hasBangla

/**
 * Lightweight on-device analyzer for "Learn My Style".
 * Inspects safe user messages locally to capture language mix, sentence cadence,
 * recurring signature words, emojis, and everyday topics without any cloud upload.
 */
class StyleLearner(private val styleRepository: StyleRepository) {

    private val emojiRegex = Regex("[\\p{So}\\p{Cs}]+")
    private val wordSplitRegex = Regex("[\\s,.;:!?।\"'()\\[\\]{}/\\\\]+")

    private val englishStopWords = setOf(
        "the", "and", "for", "that", "this", "with", "you", "your", "are", "was", "were",
        "have", "has", "had", "not", "but", "what", "when", "where", "how", "why", "who",
        "from", "they", "them", "will", "would", "could", "should", "can", "about", "just",
        "very", "some", "more", "also", "then", "than", "into", "like", "want", "need",
        "hello", "hey", "please", "thanks", "okay", "yes", "yeah", "now", "here", "there"
    )

    private val banglaStopWords = setOf(
        "আমি", "তুমি", "আপনি", "আমার", "তোমার", "আপনার", "আমাদের", "এটা", "ওটা", "এই",
        "সেই", "আর", "এবং", "কিন্তু", "তবে", "যদি", "কারণ", "কি", "কী", "কেন", "কোথায়",
        "কখন", "কেমন", "করে", "করা", "হয়", "হয়ে", "হচ্ছে", "আছে", "নেই", "না", "নাই",
        "খুব", "একটু", "সব", "ভালো", "কথা", "বলো", "বলুন", "দাও", "দিন", "চাই", "হলো",
        "মনে", "রাখো", "রেখো", "সাথে", "দিয়ে", "থেকে", "জন্য", "তো", "যে", "ও", "বা"
    )

    private val banglishMarkers = listOf(
        "ami", "tumi", "apni", "kemon", "acho", "bhalo", "valo", "khub", "kotha", "ki",
        "amar", "tomar", "korbo", "korchi", "jano", "jaan", "bhai", "vai", "apu", "dost",
        "hoyeche", "hobe", "parbo", "pari", "ektu", "ekhon", "ajke", "kal", "mone", "rakho",
        "khaiso", "kheyecho", "ghum", "klanto", "onek", "sundor", "lagche", "bolbo"
    )

    private val topicKeywords = mapOf(
        "Health & Wellness" to listOf("জ্বর", "মাথা", "ব্যথা", "ঘুম", "খাবার", "ডাক্তার", "স্বাস্থ্য", "গ্যাস্ট্রিক", "sleep", "health", "fever", "diet", "water", "exercise", "tired"),
        "Coding & Tech" to listOf("কোড", "প্রোগ্রাম", "অ্যাপ", "ওয়েব", "গিটহাব", "code", "coding", "kotlin", "react", "python", "java", "github", "bug", "app", "android", "ai"),
        "Study & Learning" to listOf("পড়া", "পরীক্ষা", "ইংরেজি", "গণিত", "বিজ্ঞান", "শেখা", "study", "exam", "english", "math", "science", "lesson", "learn"),
        "Account & Safety" to listOf("gmail", "facebook", "fb", "account", "login", "2fa", "verify", "ফেসবুক", "জিমেইল", "অ্যাকাউন্ট", "লগইন", "ভেরিফিকেশন"),
        "Daily Life & Mood" to listOf("মন", "ক্লান্ত", "খুশি", "কষ্ট", "ভালোবাসা", "বন্ধু", "চা", "mood", "happy", "sad", "stressed", "miss", "tea", "coffee", "day", "food"),
        "Work & Goals" to listOf("কাজ", "অফিস", "প্রজেক্ট", "ব্যবসা", "স্বপ্ন", "work", "job", "project", "goal", "business", "career", "plan")
    )

    suspend fun learnFromMessage(message: String) {
        val trimmed = message.trim()
        if (trimmed.length < 3 || SensitiveInfoGuard.containsSensitiveInfo(trimmed)) {
            return
        }

        val hasBnScript = trimmed.hasBangla()
        val hasLatin = trimmed.any { it in 'a'..'z' || it in 'A'..'Z' }
        val lowerTokens = trimmed.lowercase().split(wordSplitRegex).filter { it.isNotBlank() }

        // 1. Language Mix observation
        val isBanglish = hasLatin && banglishMarkers.any { it in lowerTokens }
        val langObservation = when {
            hasBnScript && hasLatin -> "Mixes Bangla script & English words"
            hasBnScript -> "Prefers Bangla (বাংলা) script"
            isBanglish -> "Uses friendly Banglish (Bangla in English letters)"
            else -> "Uses simple English"
        }
        styleRepository.upsertSafeObservation(StyleCategory.LANGUAGE_MIX, langObservation)

        // 2. Sentence style & cadence
        val wordCount = lowerTokens.size
        val cadence = when {
            wordCount <= 5 -> "Short, punchy, casual messages"
            wordCount <= 14 -> "Warm, natural conversational sentences"
            else -> "Expressive, detailed messages"
        }
        styleRepository.upsertSafeObservation(StyleCategory.TONE, cadence)

        // 3. Emojis the user uses
        emojiRegex.findAll(trimmed)
            .map { it.value }
            .filter { it.isNotBlank() && it != "🎤" }
            .distinct()
            .take(3)
            .forEach { emoji ->
                styleRepository.upsertSafeObservation(StyleCategory.EMOJIS, emoji)
            }

        // 4. Recurring signature words / nicknames (exclude digits & sensitive words)
        val candidateWords = trimmed
            .split(wordSplitRegex)
            .map { it.trim() }
            .filter { w ->
                w.length in 3..18 &&
                    w.none { it.isDigit() } &&
                    !emojiRegex.containsMatchIn(w) &&
                    w.lowercase() !in englishStopWords &&
                    w !in banglaStopWords
            }
            .distinct()
            .take(3)

        candidateWords.forEach { word ->
            styleRepository.upsertSafeObservation(StyleCategory.WORDS, word)
        }

        // 5. Frequent topics
        val lowerText = trimmed.lowercase()
        topicKeywords.forEach { (topic, keywords) ->
            if (keywords.any { kw -> kw in lowerText }) {
                styleRepository.upsertSafeObservation(StyleCategory.TOPICS, topic)
            }
        }
    }
}
