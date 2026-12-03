package com.example.search

import com.example.data.local.TopicMemoryEntity

enum class QueryIntent {
    CONVERSATIONAL,
    NEW_KNOWLEDGE,
    FOLLOW_UP_EXPANSION
}

data class AnalyzedQuery(
    val intent: QueryIntent,
    val resolvedTopic: String,
    val searchQuery: String,
    val shouldUseWebSearch: Boolean,
    val isFollowUp: Boolean,
    val chosenAngleLabel: String = ""
)

object IntentAndTopicAnalyzer {

    private val greetingKeywords = setOf(
        "مرحبا", "اهلا", "السلام عليكم", "اهلين", "هلا", "صباح الخير", "مساء الخير",
        "كيف حالك", "شكرا", "يعطيك العافيه", "ممتاز", "تمام", "من انت", "ما اسمك",
        "hello", "hi", "thanks", "thank you"
    )

    private val followUpMarkers = listOf(
        "تحدث عنها اكثر", "تحدث عنه اكثر", "تكلم عنها اكثر", "تكلم عنه اكثر",
        "تفاصيل اكثر", "اشرح اكثر", "وضح اكثر", "المزيد", "اكمل", "تابع",
        "زوايا اخرى", "ماذا ايضا", "ما الذي", "كيف يعمل", "كيف تعمل",
        "استخدامات", "تطبيقات", "مميزات", "عيوب", "تاريخه", "تاريخها",
        "امثله", "فوائد", "اضرار", "مقارنه", "لماذا", "اشرح ذلك", "عن ذلك",
        "توسع", "معلومات اضافيه", "اريد المزيد"
    )

    private val questionPrefixes = listOf(
        "ما هو ", "ما هي ", "من هو ", "من هي ", "ما معنى ", "ما المقصود ب",
        "حدثني عن ", "تحدث عن ", "تكلم عن ", "اشرح لي ", "اشرح ", "وضح لي ",
        "نبذه عن ", "معلومات عن ", "اريد معرفه ", "ابحث عن ", "عرفني على ",
        "اخبرني عن ", "ما هي فكره ", "كيف "
    )

    private val expansionAngles = listOf(
        "تطبيقات واستخدامات عملية" to "التطبيقات والاستخدامات",
        "تاريخ ونشأة وتطور" to "التاريخ والتطور",
        "أهمية ومميزات وتحديات" to "المزايا والتحديات",
        "مبادئ علمية وتفاصيل تقنية" to "التفاصيل التقنية والعلمية",
        "أمثلة وحقائق حديثة" to "أمثلة وحقائق إضافية"
    )

    private val arabicStopWords = setOf(
        "في", "من", "على", "الى", "عن", "مع", "هذا", "هذه", "ذلك", "تلك",
        "التي", "الذي", "الذين", "هو", "هي", "هم", "ان", "أن", "كان", "كانت",
        "او", "أو", "ثم", "بل", "كما", "حيث", "قد", "لقد", "لا", "ما", "لم",
        "لن", "كل", "بعض", "بين", "عند", "بعد", "قبل", "خلال", "ضد", "حول",
        "ايضا", "اكثر", "جدا", "مثل", "نحو", "عبر", "فقط", "انه", "انها",
        "the", "is", "are", "and", "or", "in", "of", "to", "for", "with"
    )

    fun analyze(
        userInput: String,
        lastTopic: String,
        topicMemory: TopicMemoryEntity?,
        webSearchEnabled: Boolean
    ): AnalyzedQuery {
        val trimmed = userInput.trim()
        val normalized = normalizeArabic(trimmed)

        if (isConversationalGreeting(normalized)) {
            return AnalyzedQuery(
                intent = QueryIntent.CONVERSATIONAL,
                resolvedTopic = lastTopic,
                searchQuery = "",
                shouldUseWebSearch = false,
                isFollowUp = false
            )
        }

        val isFollowUp = lastTopic.isNotBlank() && detectFollowUp(normalized)

        if (isFollowUp) {
            val usedAngles = topicMemory?.exploredAngles
                ?.split("|")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet() ?: emptySet()

            val nextAngle = expansionAngles.firstOrNull { (_, label) ->
                label !in usedAngles
            } ?: expansionAngles[usedAngles.size % expansionAngles.size]

            // If user wrote a specific angle (e.g. "ما هي تطبيقاته؟"), honor it alongside lastTopic
            val specificFocus = extractSpecificFocus(trimmed)
            val searchQuery = if (specificFocus.isNotBlank()) {
                "$lastTopic $specificFocus"
            } else {
                "$lastTopic ${nextAngle.first}"
            }

            return AnalyzedQuery(
                intent = QueryIntent.FOLLOW_UP_EXPANSION,
                resolvedTopic = lastTopic,
                searchQuery = searchQuery,
                shouldUseWebSearch = webSearchEnabled,
                isFollowUp = true,
                chosenAngleLabel = specificFocus.ifBlank { nextAngle.second }
            )
        }

        val extractedTopic = extractCleanTopic(trimmed)
        return AnalyzedQuery(
            intent = QueryIntent.NEW_KNOWLEDGE,
            resolvedTopic = extractedTopic,
            searchQuery = extractedTopic.ifBlank { trimmed },
            shouldUseWebSearch = webSearchEnabled,
            isFollowUp = false
        )
    }

    private fun isConversationalGreeting(normalized: String): Boolean {
        if (normalized.length <= 24 && greetingKeywords.any { normalized == it || normalized.startsWith("$it ") }) {
            return true
        }
        return false
    }

    private fun detectFollowUp(normalized: String): Boolean {
        if (followUpMarkers.any { normalized.contains(it) }) return true
        // Short pronoun-based follow-ups like "وهل له أضرار؟" or "وماذا عن تكلفتها؟"
        val words = normalized.split(" ").filter { it.isNotBlank() }
        if (words.size <= 6 && (normalized.startsWith("وهل ") || normalized.startsWith("وما ") ||
                normalized.startsWith("وكيف ") || normalized.startsWith("ولماذا ") ||
                normalized.endsWith("ها") || normalized.endsWith("ه"))
        ) {
            return true
        }
        return false
    }

    private fun extractSpecificFocus(raw: String): String {
        val normalized = normalizeArabic(raw)
        val genericOnly = setOf(
            "تحدث عنها اكثر", "تحدث عنه اكثر", "تفاصيل اكثر", "اشرح اكثر",
            "المزيد", "اكمل", "توسع", "توسع في الموضوع", "ماذا ايضا", "زوايا اخرى"
        )
        if (genericOnly.any { normalized == it || normalized.contains(it) && normalized.length < 28 }) {
            return ""
        }
        return raw.replace(Regex("[؟?!.]"), "").trim()
    }

    fun extractCleanTopic(rawQuery: String): String {
        var cleaned = rawQuery.trim().replace(Regex("[؟?!.،,]"), " ").replace(Regex("\\s+"), " ").trim()
        val norm = normalizeArabic(cleaned)
        for (prefix in questionPrefixes) {
            if (norm.startsWith(prefix)) {
                cleaned = cleaned.drop(prefix.length).trim()
                break
            }
        }
        return cleaned.take(64).ifBlank { rawQuery.take(64) }
    }

    /**
     * Filters out sentences from newly fetched web snippets that heavily overlap with
     * previously covered points stored in TopicMemory.
     */
    fun filterRedundantText(
        rawText: String,
        coveredPoints: List<String>,
        maxChars: Int = 600
    ): String {
        if (rawText.isBlank()) return ""
        val sentences = rawText
            .split(Regex("(?<=[.!؟\\n])\\s+"))
            .map { it.trim() }
            .filter { it.length >= 18 }

        if (sentences.isEmpty()) return rawText.take(maxChars)

        val coveredTokensList = coveredPoints.map { tokenizeContentWords(it) }.filter { it.isNotEmpty() }
        val kept = mutableListOf<String>()
        var currentLen = 0

        for (sentence in sentences) {
            val sentTokens = tokenizeContentWords(sentence)
            val isDuplicate = coveredTokensList.any { coveredTokens ->
                if (sentTokens.isEmpty() || coveredTokens.isEmpty()) false
                else {
                    val intersection = sentTokens.intersect(coveredTokens).size
                    val overlapRatio = intersection.toFloat() / sentTokens.size.coerceAtLeast(1)
                    overlapRatio >= 0.55f
                }
            }
            if (!isDuplicate) {
                if (currentLen + sentence.length > maxChars && kept.isNotEmpty()) break
                kept.add(sentence)
                currentLen += sentence.length + 1
            }
        }

        // If every sentence matched partially, return at least the most distinct trailing sentence
        if (kept.isEmpty() && sentences.size > 1) {
            return sentences.last().take(maxChars)
        }
        return kept.joinToString(" ").take(maxChars)
    }

    /**
     * Extracts 2-3 concise, distinct key bullet points from an assistant answer
     * to persist in TopicMemoryEntity and prevent future repetition.
     */
    fun extractKeyPoints(
        responseText: String,
        existingPoints: List<String>,
        maxTotalPoints: Int = 8
    ): List<String> {
        val candidates = responseText
            .split(Regex("[.\\n!؟]+"))
            .map { it.replace(Regex("^[•\\-*\\d.)]+\\s*"), "").trim() }
            .filter { it.length in 22..140 }

        val merged = existingPoints.toMutableList()
        for (candidate in candidates) {
            val candTokens = tokenizeContentWords(candidate)
            val alreadyExists = merged.any { prev ->
                val prevTokens = tokenizeContentWords(prev)
                if (candTokens.isEmpty() || prevTokens.isEmpty()) false
                else (candTokens.intersect(prevTokens).size.toFloat() / candTokens.size) >= 0.55f
            }
            if (!alreadyExists) {
                merged.add(candidate)
            }
            if (merged.size >= maxTotalPoints) break
        }
        return merged.takeLast(maxTotalPoints)
    }

    fun tokenizeContentWords(text: String): Set<String> {
        return normalizeArabic(text)
            .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.length >= 3 && it !in arabicStopWords }
            .toSet()
    }

    fun normalizeArabic(input: String): String {
        val noDiacritics = input.replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
        return noDiacritics
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .lowercase()
            .trim()
    }
}
