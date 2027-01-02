package com.screenlens.desktop.service.autofill

import com.screenlens.ai.domain.ai.AnswerParser
import com.screenlens.ai.domain.ai.ParsedAnswer
import com.screenlens.ai.domain.ai.QuestionType
import com.screenlens.ai.domain.model.OcrTextLine
import kotlinx.coroutines.delay
import java.awt.Rectangle
import kotlin.math.roundToInt

/**
 * Điều phối bộ chọn chiến lược điền đáp án trên PC Desktop.
 * Sẵn sàng mở rộng cho v1.2 (điền tự luận) thông qua danh sách [strategies].
 */
class DesktopAnswerFillCoordinator(
    private val mouseClicker: DesktopMouseClicker = RobotMouseClicker,
    private val strategies: List<DesktopAnswerFillStrategy> = listOf(
        DesktopMultipleChoiceFillStrategy(),
        DesktopTrueFalseFillStrategy(),
        DesktopShortAnswerDeferredStrategy()
    )
) {
    private val strategyByType: Map<QuestionType, DesktopAnswerFillStrategy> = buildMap {
        for (strategy in strategies) {
            for (type in strategy.supportedTypes) {
                put(type, strategy)
            }
        }
    }

    suspend fun fillAnswer(
        parsedAnswer: ParsedAnswer,
        ocrLines: List<OcrTextLine>,
        captureBounds: Rectangle,
        imageWidth: Int,
        imageHeight: Int,
        minMatchScore: Float,
        hideBubbleTemporarily: suspend (Boolean) -> Unit
    ): DesktopFillResult {
        val strategy = strategyByType[parsedAnswer.questionType]
            ?: DesktopShortAnswerDeferredStrategy()

        val execContext = DesktopFillContext(
            parsedAnswer = parsedAnswer,
            ocrLines = ocrLines,
            captureBounds = captureBounds,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            minMatchScore = minMatchScore.coerceIn(0.60f, 0.95f),
            mouseClicker = mouseClicker
        )

        if (!parsedAnswer.isAutoFillSupportedV1) {
            return strategy.fill(execContext)
        }

        hideBubbleTemporarily(true)
        delay(55)
        return try {
            strategy.fill(execContext)
        } finally {
            hideBubbleTemporarily(false)
        }
    }

    /**
     * Tìm và bấm nút chuyển câu ("Tiếp theo", "Next", "Câu tiếp"...) từ danh sách dòng OCR
     * khi Full Automation bật tùy chọn tự chuyển câu.
     */
    suspend fun tryClickNextQuestion(
        ocrLines: List<OcrTextLine>,
        captureBounds: Rectangle,
        imageWidth: Int,
        imageHeight: Int,
        hideBubbleTemporarily: suspend (Boolean) -> Unit
    ): Boolean {
        val target = ocrLines
            .filter { it.width > 12 && it.height > 8 && AnswerParser.isNextNavigationLabel(it.text) }
            .maxByOrNull { it.bottom }
            ?: return false

        val safeW = imageWidth.coerceAtLeast(1).toDouble()
        val safeH = imageHeight.coerceAtLeast(1).toDouble()
        val sx = captureBounds.x + (target.centerX * (captureBounds.width.toDouble() / safeW)).roundToInt()
        val sy = captureBounds.y + (target.centerY * (captureBounds.height.toDouble() / safeH)).roundToInt()

        hideBubbleTemporarily(true)
        delay(45)
        return try {
            mouseClicker.clickAt(sx, sy)
        } finally {
            hideBubbleTemporarily(false)
        }
    }
}
