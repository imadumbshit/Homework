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

    fun buildTextRequest(
        cleanedOcrText: String,
        answerMode: AnswerMode
    ): AiRequest {
        val clipped = if (cleanedOcrText.length > MAX_OCR_TEXT_CHARS) {
            cleanedOcrText.take(MAX_OCR_TEXT_CHARS) + "\n..."
        } else {
            cleanedOcrText
        }

        val systemPrompt = buildSystemPrompt(answerMode)
        val userPrompt = "Nội dung màn hình (OCR):\n$clipped"
        val maxTokens = when (answerMode) {
            AnswerMode.ANSWER_ONLY -> 80
            AnswerMode.ANSWER_WITH_EXPLANATION -> 180
        }

        return AiRequest(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = null,
            maxOutputTokens = maxTokens,
            temperature = 0.1
        )
    }

    fun buildVisionRequest(
        imageBase64Jpeg: String,
        supplementalOcrText: String,
        answerMode: AnswerMode
    ): AiRequest {
        val systemPrompt = buildSystemPrompt(answerMode)
        val userPrompt = buildString {
            append("Hãy đọc câu hỏi hoặc nội dung chính trong ảnh chụp màn hình và trả lời tối ưu nhất.")
            if (supplementalOcrText.isNotBlank()) {
                append("\nChữ OCR tham khảo (có thể thiếu):\n")
                append(supplementalOcrText.take(800))
            }
        }
        val maxTokens = when (answerMode) {
            AnswerMode.ANSWER_ONLY -> 100
            AnswerMode.ANSWER_WITH_EXPLANATION -> 220
        }

        return AiRequest(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = imageBase64Jpeg,
            maxOutputTokens = maxTokens,
            temperature = 0.1
        )
    }

    private fun buildSystemPrompt(answerMode: AnswerMode): String {
        return when (answerMode) {
            AnswerMode.ANSWER_ONLY -> """
                Bạn là trợ lý giải đáp màn hình siêu ngắn gọn bằng tiếng Việt.
                Quy tắc bắt buộc:
                - Nếu là câu trắc nghiệm: CHỈ trả về đáp án đúng in đậm trên 1 dòng, ví dụ: **B. Hà Nội**
                - Nếu là câu tự luận/tính toán: CHỈ trả về kết quả cuối cùng in đậm.
                - Không chào hỏi, không giải thích, không lặp lại đề bài.
            """.trimIndent()

            AnswerMode.ANSWER_WITH_EXPLANATION -> """
                Bạn là trợ lý giải đáp màn hình siêu ngắn gọn bằng tiếng Việt.
                Quy tắc bắt buộc:
                - Dòng 1: Đáp án đúng in đậm (ví dụ: **C. 42 m/s**).
                - Dòng 2: Đúng 1 câu giải thích ngắn gọn (tối đa 25 từ).
                - Không chào hỏi, không lặp lại đề bài, không thêm dòng thừa.
            """.trimIndent()
        }
    }
}
