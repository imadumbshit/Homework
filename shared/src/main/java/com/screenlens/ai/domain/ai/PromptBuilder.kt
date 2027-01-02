package com.screenlens.ai.domain.ai

import com.screenlens.ai.domain.model.AiRequest
import com.screenlens.ai.domain.model.AnswerMode

/**
 * Xây dựng prompt tối giản token nhưng đảm bảo đầu ra dễ đọc trên pop-up nhỏ:
 * - Câu trắc nghiệm: đáp án in đậm ngay dòng đầu (**A. ...**)
 * - Tùy chọn giải thích: tối đa 1 câu tiếng Việt ngắn gọn
 */
object PromptBuilder {
    private const val MAX_OCR_TEXT_CHARS = 3500
    private const val FAST_MAX_OCR_TEXT_CHARS = 2200

    fun buildTextRequest(
        cleanedOcrText: String,
        answerMode: AnswerMode,
        fastMode: Boolean = false
    ): AiRequest {
        val charLimit = if (fastMode) FAST_MAX_OCR_TEXT_CHARS else MAX_OCR_TEXT_CHARS
        val clipped = if (cleanedOcrText.length > charLimit) {
            cleanedOcrText.take(charLimit) + "\n..."
        } else {
            cleanedOcrText
        }

        val systemPrompt = buildSystemPrompt(answerMode, fastMode)
        val userPrompt = "Nội dung màn hình (OCR):\n$clipped"
        val maxTokens = when (answerMode) {
            AnswerMode.ANSWER_ONLY -> if (fastMode) 48 else 80
            AnswerMode.ANSWER_WITH_EXPLANATION -> if (fastMode) 128 else 180
        }

        return AiRequest(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = null,
            maxOutputTokens = maxTokens,
            temperature = 0.05
        )
    }

    fun buildVisionRequest(
        imageBase64Jpeg: String,
        supplementalOcrText: String,
        answerMode: AnswerMode,
        fastMode: Boolean = false
    ): AiRequest {
        val systemPrompt = buildSystemPrompt(answerMode, fastMode)
        val userPrompt = buildString {
            append("Đọc câu hỏi chính trong ảnh và trả về đáp án đúng nhất.")
            if (supplementalOcrText.isNotBlank()) {
                append("\nOCR tham khảo:\n")
                append(supplementalOcrText.take(if (fastMode) 500 else 800))
            }
        }
        val maxTokens = when (answerMode) {
            AnswerMode.ANSWER_ONLY -> if (fastMode) 64 else 100
            AnswerMode.ANSWER_WITH_EXPLANATION -> if (fastMode) 150 else 220
        }

        return AiRequest(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = imageBase64Jpeg,
            maxOutputTokens = maxTokens,
            temperature = 0.05
        )
    }

    private fun buildSystemPrompt(answerMode: AnswerMode, fastMode: Boolean): String {
        return when (answerMode) {
            AnswerMode.ANSWER_ONLY -> """
                Trợ lý giải đáp màn hình siêu nhanh bằng tiếng Việt.
                Quy tắc bắt buộc:
                - Trắc nghiệm ABCD: CHỈ trả về 1 dòng dạng **B. Nội dung đáp án**
                - Câu Đúng/Sai: CHỈ trả về **Đúng** hoặc **Sai**
                - Câu khác: CHỈ trả về kết quả cuối cùng in đậm.
                - Không giải thích, không lặp lại đề bài.
            """.trimIndent()

            AnswerMode.ANSWER_WITH_EXPLANATION -> {
                val maxWords = if (fastMode) 18 else 25
                """
                    Trợ lý giải đáp màn hình ngắn gọn bằng tiếng Việt.
                    Quy tắc bắt buộc:
                    - Dòng 1: Đáp án đúng in đậm. Nếu trắc nghiệm ghi dạng **C. Nội dung**; nếu Đúng/Sai chỉ ghi **Đúng** hoặc **Sai**.
                    - Dòng 2: Đúng 1 câu giải thích ngắn gọn (tối đa $maxWords từ).
                    - Không chào hỏi, không lặp đề bài.
                """.trimIndent()
            }
        }
    }
}
