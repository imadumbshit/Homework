package com.screenlens.ai.domain.ai

import com.screenlens.ai.domain.ocr.TextSimilarity

/**
 * Loại câu hỏi được nhận diện từ câu trả lời AI.
 * Phiên bản v1.1 hỗ trợ điền tự động cho MULTIPLE_CHOICE (A/B/C/D) và TRUE_FALSE (Đúng/Sai).
 * SHORT_ANSWER được định nghĩa sẵn để cắm thêm bộ điền tự luận ở phiên bản tiếp theo.
 */
enum class QuestionType(val badgeLabel: String) {
    MULTIPLE_CHOICE("Trắc nghiệm"),
    TRUE_FALSE("Đúng / Sai"),
    SHORT_ANSWER("Tự luận"),
    UNKNOWN("Chưa rõ")
}

data class ParsedAnswer(
    val questionType: QuestionType,
    val choiceLetter: String? = null,
    val booleanAnswer: Boolean? = null,
    val choiceContent: String = "",
    val rawAnswerLine: String = "",
    val explanation: String? = null,
    val confidence: Float = 0f
) {
    val isAutoFillSupportedV1: Boolean
        get() = questionType == QuestionType.MULTIPLE_CHOICE || questionType == QuestionType.TRUE_FALSE

    val displayChipLabel: String
        get() = when (questionType) {
            QuestionType.MULTIPLE_CHOICE -> "Chọn ${choiceLetter.orEmpty()}"
            QuestionType.TRUE_FALSE -> if (booleanAnswer == true) "Đúng" else "Sai"
            QuestionType.SHORT_ANSWER -> "Tự luận (bản sau)"
            QuestionType.UNKNOWN -> "Xem đáp án"
        }
}

/**
 * Phân tích đầu ra ngắn gọn từ AI thành cấu trúc rõ ràng (ABCD / Đúng-Sai / Tự luận)
 * và chấm điểm mức độ khớp với từng lựa chọn trên màn hình.
 */
object AnswerParser {
    private val prefixNoiseRegex = Regex(
        "^(?:đáp\\s*án(?:\\s*đúng)?|kết\\s*quả|chọn|câu\\s*trả\\s*lời|answer)\\s*[:\\-–]?\\s*",
        RegexOption.IGNORE_CASE
    )

    // Khớp dạng: "A. Hà Nội", "B) 42", "(C) 10", "D: Phương án", hoặc chỉ "A"
    private val choiceWithSeparatorRegex = Regex(
        "^\\(?([A-Fa-f])\\)?\\s*[\\.\\)\\:\\-–]\\s*(.*)$"
    )
    private val singleChoiceLetterRegex = Regex(
        "^\\(?([A-Fa-f])\\)?$"
    )
    private val choiceInSentenceRegex = Regex(
        "\\b(?:đáp\\s*án|chọn|phương\\s*án|answer)\\s*[:\\-]?\\s*\\(?([A-Fa-f])\\)?(?:[\\.\\)\\:\\s]|$)",
        RegexOption.IGNORE_CASE
    )

    private val trueExactRegex = Regex(
        "^(?:đúng|dung|true|đ|t|yes|có|co)(?:[\\.!\\s].*)?$",
        RegexOption.IGNORE_CASE
    )
    private val falseExactRegex = Regex(
        "^(?:sai|false|s|f|no|không|khong)(?:[\\.!\\s].*)?$",
        RegexOption.IGNORE_CASE
    )

    private val candidateChoicePrefixRegex = Regex(
        "^\\s*\\(?([A-Fa-f])\\)?\\s*(?:[\\.\\)\\:\\-–]|\\s+|$)(.*)$"
    )

    private val nextButtonKeywords = listOf(
        "tiếp theo",
        "câu tiếp",
        "câu sau",
        "kế tiếp",
        "next",
        "continue",
        "tiếp tục",
        "tiếp"
    )

    fun parse(rawResponse: String): ParsedAnswer {
        val lines = rawResponse
            .replace("\r\n", "\n")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        if (lines.isEmpty()) {
            return ParsedAnswer(questionType = QuestionType.UNKNOWN, confidence = 0f)
        }

        val firstLineRaw = stripMarkdown(lines.first())
        val explanation = lines.drop(1).joinToString(" ").let(::stripMarkdown).ifBlank { null }
        val cleanedFirst = prefixNoiseRegex.replace(firstLineRaw, "").trim()

        // 1. Kiểm tra Đúng / Sai trước khi kiểm tra chữ cái đơn (tránh nhầm "Đ" hoặc "False")
        parseTrueFalse(cleanedFirst)?.let { boolVal ->
            return ParsedAnswer(
                questionType = QuestionType.TRUE_FALSE,
                booleanAnswer = boolVal,
                choiceContent = if (boolVal) "Đúng" else "Sai",
                rawAnswerLine = firstLineRaw,
                explanation = explanation,
                confidence = 0.94f
            )
        }

        // 2. Kiểm tra trắc nghiệm A/B/C/D/E/F với dấu ngăn cách (VD: "B. Hà Nội", "(C) 42")
        choiceWithSeparatorRegex.matchEntire(cleanedFirst)?.let { match ->
            val letter = match.groupValues[1].uppercase()
            val content = match.groupValues[2].trim()
            return ParsedAnswer(
                questionType = QuestionType.MULTIPLE_CHOICE,
                choiceLetter = letter,
                choiceContent = content,
                rawAnswerLine = firstLineRaw,
                explanation = explanation,
                confidence = if (content.isNotBlank()) 0.96f else 0.90f
            )
        }

        // 3. Kiểm tra trắc nghiệm chỉ có 1 chữ cái (VD: "A", "(D)")
        singleChoiceLetterRegex.matchEntire(cleanedFirst)?.let { match ->
            val letter = match.groupValues[1].uppercase()
            return ParsedAnswer(
                questionType = QuestionType.MULTIPLE_CHOICE,
                choiceLetter = letter,
                choiceContent = "",
                rawAnswerLine = firstLineRaw,
                explanation = explanation,
                confidence = 0.88f
            )
        }

        // 4. Kiểm tra câu có chứa "Đáp án B" trong dòng đầu
        choiceInSentenceRegex.find(firstLineRaw)?.let { match ->
            val letter = match.groupValues[1].uppercase()
            val after = firstLineRaw.substring(match.range.last + 1).trim().trimStart('.', ')', ':', '-')
            return ParsedAnswer(
                questionType = QuestionType.MULTIPLE_CHOICE,
                choiceLetter = letter,
                choiceContent = after.trim(),
                rawAnswerLine = firstLineRaw,
                explanation = explanation,
                confidence = 0.84f
            )
        }

        // 5. Fallback: Câu tự luận / tính toán ngắn (dành cho phiên bản v1.2)
        return ParsedAnswer(
            questionType = if (cleanedFirst.isNotBlank()) QuestionType.SHORT_ANSWER else QuestionType.UNKNOWN,
            choiceContent = cleanedFirst,
            rawAnswerLine = firstLineRaw,
            explanation = explanation,
            confidence = if (cleanedFirst.isNotBlank()) 0.72f else 0.2f
        )
    }

    /**
     * Chấm điểm khớp [0f..1f] giữa 1 chuỗi ứng viên trên màn hình (Accessibility node hoặc dòng OCR)
     * với đáp án đã phân tích.
     */
    fun matchChoiceScore(candidateText: String, parsed: ParsedAnswer): Float {
        val trimmed = candidateText.trim()
        if (trimmed.isEmpty()) return 0f

        return when (parsed.questionType) {
            QuestionType.MULTIPLE_CHOICE -> scoreMultipleChoice(trimmed, parsed)
            QuestionType.TRUE_FALSE -> scoreTrueFalse(trimmed, parsed)
            else -> 0f
        }
    }

    /**
     * Kiểm tra một nhãn nút có phải nút chuyển sang câu tiếp theo hay không
     * (chỉ dùng khi người dùng bật Full Automation + Tự chuyển câu).
     */
    fun isNextNavigationLabel(label: String): Boolean {
        val normalized = label.trim().lowercase()
        if (normalized.isEmpty() || normalized.length > 26) return false
        return nextButtonKeywords.any { kw ->
            normalized == kw || normalized.startsWith("$kw ") || normalized.endsWith(" $kw")
        }
    }

    private fun scoreMultipleChoice(candidate: String, parsed: ParsedAnswer): Float {
        val targetLetter = parsed.choiceLetter?.uppercase() ?: return 0f
        val targetContentNorm = TextSimilarity.normalizeForComparison(parsed.choiceContent)

        // Bỏ qua các đoạn văn quá dài (thường là đoạn đọc hiểu/đề bài chứ không phải 1 lựa chọn)
        if (candidate.length > 260) return 0f

        var best = 0f

        candidateChoicePrefixRegex.matchEntire(candidate)?.let { match ->
            val candLetter = match.groupValues[1].uppercase()
            val candRest = match.groupValues[2].trim()

            if (candLetter == targetLetter) {
                // Nếu chỉ có mỗi chữ cái "B" hoặc "B." (ví dụ nút tròn A/B/C/D)
                if (candRest.isEmpty()) {
                    best = maxOf(best, 0.90f)
                } else if (targetContentNorm.isNotEmpty()) {
                    val candNorm = TextSimilarity.normalizeForComparison(candRest)
                    val sim = TextSimilarity.similarity(targetContentNorm, candNorm).toFloat()
                    best = maxOf(best, 0.72f + 0.28f * sim)
                } else {
                    best = maxOf(best, 0.86f)
                }
            } else {
                // Tiền tố khác hẳn chữ cái đáp án -> hạ điểm mạnh
                return 0f
            }
        }

        // Trường hợp app không ghi "A./B./C./D." mà chỉ hiển thị nội dung đáp án trực tiếp
        if (targetContentNorm.length >= 2) {
            val candNorm = TextSimilarity.normalizeForComparison(candidate)
            if (candNorm == targetContentNorm) {
                best = maxOf(best, 0.95f)
            } else if (candNorm.isNotEmpty()) {
                val sim = TextSimilarity.similarity(targetContentNorm, candNorm).toFloat()
                if (sim >= 0.75f) {
                    best = maxOf(best, 0.65f + 0.28f * sim)
                }
            }
        }

        return best.coerceIn(0f, 1f)
    }

    private fun scoreTrueFalse(candidate: String, parsed: ParsedAnswer): Float {
        val expected = parsed.booleanAnswer ?: return 0f
        val clean = candidate.trim().trimEnd('.', '!', ':').trim()
        // Nút Đúng/Sai luôn ngắn; tránh match câu hỏi dài có chứa chữ "đúng" hoặc "sai"
        if (clean.isEmpty() || clean.length > 24) return 0f

        val lower = clean.lowercase()
        val isTrueToken = lower in setOf("đúng", "dung", "true", "đ", "t", "a. đúng", "a. true", "a) đúng", "a) true")
        val isFalseToken = lower in setOf("sai", "false", "s", "f", "b. sai", "b. false", "b) sai", "b) false")

        return when {
            expected && isTrueToken -> if (lower in setOf("đúng", "true", "dung")) 0.98f else 0.90f
            !expected && isFalseToken -> if (lower in setOf("sai", "false")) 0.98f else 0.90f
            else -> 0f
        }
    }

    private fun parseTrueFalse(cleanedFirst: String): Boolean? {
        if (cleanedFirst.length > 32) return null
        val strippedLetterPrefix = cleanedFirst
            .replace(Regex("^(?:[A-Ba-b][\\.\\)\\:]\\s*)"), "")
            .trim()
        val token = strippedLetterPrefix.split(Regex("\\s+")).firstOrNull()?.trimEnd('.', '!', ',', ';')
            ?: return null

        val lowerFull = strippedLetterPrefix.lowercase()
        return when {
            lowerFull == "đúng" || lowerFull == "dung" || lowerFull == "true" -> true
            lowerFull == "sai" || lowerFull == "false" -> false
            token.equals("đúng", ignoreCase = true) || token.equals("true", ignoreCase = true) ->
                if (trueExactRegex.matches(strippedLetterPrefix) && !lowerFull.contains("sai")) true else null
            token.equals("sai", ignoreCase = true) || token.equals("false", ignoreCase = true) ->
                if (falseExactRegex.matches(strippedLetterPrefix) && !lowerFull.contains("đúng")) false else null
            else -> null
        }
    }

    private fun stripMarkdown(input: String): String {
        return input
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .trim()
    }
}
