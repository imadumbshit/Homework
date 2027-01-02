package com.screenlens.ai.service.autofill

import android.content.Context
import com.screenlens.ai.domain.ai.ParsedAnswer
import com.screenlens.ai.domain.ai.QuestionType
import com.screenlens.ai.domain.model.OcrTextLine
import kotlinx.coroutines.delay

/**
 * Điều phối bộ chọn Strategy điền đáp án (Strategy Registry).
 * - v1.1: kích hoạt MultipleChoiceFillStrategy (ABCD) & TrueFalseFillStrategy (Đúng/Sai),
 *   chuyển câu tự luận sang ShortAnswerDeferredStrategy.
 * - Phiên bản sau chỉ cần đăng ký chiến lược mới tại danh sách [strategies].
 */
class AnswerFillCoordinator(
    private val context: Context,
    private val strategies: List<AnswerFillStrategy> = listOf(
        MultipleChoiceFillStrategy(),
        TrueFalseFillStrategy(),
        ShortAnswerDeferredStrategy()
    )
) {
    private val strategyByType: Map<QuestionType, AnswerFillStrategy> = buildMap {
        for (strategy in strategies) {
            for (type in strategy.supportedTypes) {
                put(type, strategy)
            }
        }
    }

    suspend fun fillAnswer(
        parsedAnswer: ParsedAnswer,
        ocrLines: List<OcrTextLine>,
        minMatchScore: Float,
        hideOverlayTemporarily: suspend (Boolean) -> Unit
    ): FillResult {
        val strategy = strategyByType[parsedAnswer.questionType]
            ?: ShortAnswerDeferredStrategy()

        val metrics = context.resources.displayMetrics
        val execContext = FillExecutionContext(
            appContext = context.applicationContext,
            parsedAnswer = parsedAnswer,
            ocrLines = ocrLines,
            screenWidthPx = metrics.widthPixels.coerceAtLeast(1),
            screenHeightPx = metrics.heightPixels.coerceAtLeast(1),
            minMatchScore = minMatchScore.coerceIn(0.60f, 0.95f)
        )

        if (!parsedAnswer.isAutoFillSupportedV1) {
            return strategy.fill(execContext)
        }

        if (AnswerFillAccessibilityService.instance == null) {
            return FillResult.NeedsAccessibilityPermission
        }

        // Ẩn tạm thẻ nổi 60ms để cử chỉ chạm không va vào chính overlay
        hideOverlayTemporarily(true)
        delay(60)
        return try {
            strategy.fill(execContext)
        } finally {
            hideOverlayTemporarily(false)
        }
    }

    suspend fun tryClickNextQuestion(
        hideOverlayTemporarily: suspend (Boolean) -> Unit
    ): Boolean {
        val service = AnswerFillAccessibilityService.instance ?: return false
        hideOverlayTemporarily(true)
        delay(50)
        return try {
            service.clickNextNavigationButton()
        } finally {
            hideOverlayTemporarily(false)
        }
    }
}
