package com.screenlens.ai.service.autofill

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.screenlens.ai.domain.ai.AnswerParser
import com.screenlens.ai.domain.ai.ParsedAnswer
import com.screenlens.ai.domain.ai.QuestionType
import com.screenlens.ai.domain.model.OcrTextLine

enum class FillMethod(val label: String) {
    ACCESSIBILITY_NODE("Trợ năng UI"),
    OCR_GESTURE_TAP("Tọa độ OCR")
}

sealed class FillResult {
    data class SelectedOption(
        val label: String,
        val method: FillMethod
    ) : FillResult()

    data class UnsupportedQuestionType(
        val questionType: QuestionType,
        val message: String,
        val copiedToClipboard: Boolean
    ) : FillResult()

    data object NeedsAccessibilityPermission : FillResult()

    data class TargetNotFound(val reason: String) : FillResult()

    data class Failed(val reason: String) : FillResult()
}

data class FillExecutionContext(
    val appContext: Context,
    val parsedAnswer: ParsedAnswer,
    val ocrLines: List<OcrTextLine>,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val minMatchScore: Float = 0.72f
)

/**
 * Interface chiến lược điền đáp án theo từng dạng câu hỏi.
 * Phiên bản v1.1 hỗ trợ MultipleChoiceFillStrategy (ABCD) và TrueFalseFillStrategy (Đúng/Sai).
 * Phiên bản v1.2 chỉ cần thay ShortAnswerDeferredStrategy bằng chiến lược điền ô EditText.
 */
interface AnswerFillStrategy {
    val supportedTypes: Set<QuestionType>
    suspend fun fill(context: FillExecutionContext): FillResult
}

/**
 * Chiến lược chọn đáp án trắc nghiệm A/B/C/D/E/F:
 * 1. Ưu tiên tìm node tương tác qua AccessibilityService và gọi ACTION_CLICK.
 * 2. Fallback: đối chiếu tọa độ bounding box từ ML Kit OCR và dispatchGesture chạm vào tâm dòng.
 */
class MultipleChoiceFillStrategy : AnswerFillStrategy {
    override val supportedTypes: Set<QuestionType> = setOf(QuestionType.MULTIPLE_CHOICE)

    override suspend fun fill(context: FillExecutionContext): FillResult {
        val service = AnswerFillAccessibilityService.instance
            ?: return FillResult.NeedsAccessibilityPermission

        val displayLabel = context.parsedAnswer.choiceLetter?.let { "đáp án $it" }
            ?: context.parsedAnswer.rawAnswerLine

        // 1. Ưu tiên click trực tiếp bằng Accessibility Node Tree
        val nodeHit = service.findAndClickChoice(
            parsed = context.parsedAnswer,
            minScore = context.minMatchScore
        )
        if (nodeHit) {
            return FillResult.SelectedOption(
                label = displayLabel,
                method = FillMethod.ACCESSIBILITY_NODE
            )
        }

        // 2. Fallback theo tọa độ bounding box từ ML Kit OCR
        val bestLine = findBestOcrLine(context.ocrLines, context.parsedAnswer, context.minMatchScore)
            ?: return FillResult.TargetNotFound("Không tìm thấy nút $displayLabel trên màn hình")

        val tapX = bestLine.centerX.coerceIn(8f, (context.screenWidthPx - 8).coerceAtLeast(8).toFloat())
        val tapY = bestLine.centerY.coerceIn(8f, (context.screenHeightPx - 8).coerceAtLeast(8).toFloat())

        return if (service.tapAt(tapX, tapY)) {
            FillResult.SelectedOption(
                label = displayLabel,
                method = FillMethod.OCR_GESTURE_TAP
            )
        } else {
            FillResult.Failed("Không thể thực hiện cử chỉ chạm vào $displayLabel")
        }
    }
}

/**
 * Chiến lược chọn đáp án Đúng / Sai (True / False):
 * Lọc cẩn thận để tránh chạm vào chữ "đúng/sai" nằm trong đề bài.
 */
class TrueFalseFillStrategy : AnswerFillStrategy {
    override val supportedTypes: Set<QuestionType> = setOf(QuestionType.TRUE_FALSE)

    override suspend fun fill(context: FillExecutionContext): FillResult {
        val service = AnswerFillAccessibilityService.instance
            ?: return FillResult.NeedsAccessibilityPermission

        val label = if (context.parsedAnswer.booleanAnswer == true) "Đúng" else "Sai"
        val strictThreshold = context.minMatchScore.coerceAtLeast(0.82f)

        val nodeHit = service.findAndClickChoice(
            parsed = context.parsedAnswer,
            minScore = strictThreshold
        )
        if (nodeHit) {
            return FillResult.SelectedOption(
                label = label,
                method = FillMethod.ACCESSIBILITY_NODE
            )
        }

        // Fallback OCR: ưu tiên dòng nằm ở nửa dưới màn hình nếu có nhiều dòng khớp
        val bestLine = findBestOcrLine(
            lines = context.ocrLines,
            parsed = context.parsedAnswer,
            minScore = strictThreshold,
            preferLowerOnScreen = true
        ) ?: return FillResult.TargetNotFound("Không tìm thấy lựa chọn \"$label\" trên màn hình")

        val tapX = bestLine.centerX.coerceIn(8f, (context.screenWidthPx - 8).coerceAtLeast(8).toFloat())
        val tapY = bestLine.centerY.coerceIn(8f, (context.screenHeightPx - 8).coerceAtLeast(8).toFloat())

        return if (service.tapAt(tapX, tapY)) {
            FillResult.SelectedOption(
                label = label,
                method = FillMethod.OCR_GESTURE_TAP
            )
        } else {
            FillResult.Failed("Không thể chạm vào lựa chọn \"$label\"")
        }
    }
}

/**
 * Placeholder cho câu tự luận (v1.1 chưa điền ô chữ, sẽ triển khai ở v1.2).
 * An toàn sao chép đáp án vào clipboard và thông báo rõ cho người dùng.
 */
class ShortAnswerDeferredStrategy : AnswerFillStrategy {
    override val supportedTypes: Set<QuestionType> = setOf(
        QuestionType.SHORT_ANSWER,
        QuestionType.UNKNOWN
    )

    override suspend fun fill(context: FillExecutionContext): FillResult {
        val textToCopy = context.parsedAnswer.choiceContent
            .ifBlank { context.parsedAnswer.rawAnswerLine }
            .trim()
        var copied = false
        if (textToCopy.isNotEmpty()) {
            runCatching {
                val cm = context.appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("ScreenLens AI", textToCopy))
                copied = true
            }
        }
        val msg = if (copied) {
            "Tự luận sẽ hỗ trợ ở bản sau · Đã chép đáp án"
        } else {
            "Hiện chỉ hỗ trợ điền ABCD & Đúng/Sai"
        }
        return FillResult.UnsupportedQuestionType(
            questionType = context.parsedAnswer.questionType,
            message = msg,
            copiedToClipboard = copied
        )
    }
}

private fun findBestOcrLine(
    lines: List<OcrTextLine>,
    parsed: ParsedAnswer,
    minScore: Float,
    preferLowerOnScreen: Boolean = false
): OcrTextLine? {
    var bestLine: OcrTextLine? = null
    var bestComposite = 0f

    for (line in lines) {
        if (line.width <= 4 || line.height <= 4) continue
        val score = AnswerParser.matchChoiceScore(line.text, parsed)
        if (score < minScore) continue

        // Nếu nhiều dòng có cùng điểm (VD: Đúng/Sai), ưu tiên dòng ở phía dưới câu hỏi
        val verticalBonus = if (preferLowerOnScreen) (line.top.coerceAtLeast(0) / 100_000f) else 0f
        val composite = score + verticalBonus
        if (composite > bestComposite) {
            bestComposite = composite
            bestLine = line
        }
    }
    return bestLine
}
