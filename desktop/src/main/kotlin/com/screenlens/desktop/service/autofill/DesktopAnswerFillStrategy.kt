package com.screenlens.desktop.service.autofill

import com.screenlens.ai.domain.ai.AnswerParser
import com.screenlens.ai.domain.ai.ParsedAnswer
import com.screenlens.ai.domain.ai.QuestionType
import com.screenlens.ai.domain.model.OcrTextLine
import com.screenlens.desktop.service.DesktopScreenCapture
import java.awt.Rectangle
import java.awt.event.InputEvent
import kotlin.math.roundToInt

fun interface DesktopMouseClicker {
    fun clickAt(screenX: Int, screenY: Int): Boolean
}

object RobotMouseClicker : DesktopMouseClicker {
    override fun clickAt(screenX: Int, screenY: Int): Boolean {
        val robot = DesktopScreenCapture.getRobotOrNull() ?: return false
        return runCatching {
            synchronized(robot) {
                robot.mouseMove(screenX, screenY)
                robot.delay(25)
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
                robot.delay(35)
                robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            }
            true
        }.getOrDefault(false)
    }
}

sealed class DesktopFillResult {
    data class SelectedOption(
        val label: String,
        val screenX: Int,
        val screenY: Int
    ) : DesktopFillResult()

    data class UnsupportedQuestionType(
        val questionType: QuestionType,
        val message: String,
        val copiedToClipboard: Boolean
    ) : DesktopFillResult()

    data class TargetNotFound(val reason: String) : DesktopFillResult()

    data class Failed(val reason: String) : DesktopFillResult()
}

data class DesktopFillContext(
    val parsedAnswer: ParsedAnswer,
    val ocrLines: List<OcrTextLine>,
    val captureBounds: Rectangle,
    val imageWidth: Int,
    val imageHeight: Int,
    val minMatchScore: Float = 0.72f,
    val mouseClicker: DesktopMouseClicker = RobotMouseClicker,
    val clipboardCopy: (String) -> Boolean = DesktopScreenCapture::copyTextToClipboard
) {
    fun toScreenPoint(line: OcrTextLine): Pair<Int, Int> {
        val safeW = imageWidth.coerceAtLeast(1).toDouble()
        val safeH = imageHeight.coerceAtLeast(1).toDouble()
        val scaleX = captureBounds.width.toDouble() / safeW
        val scaleY = captureBounds.height.toDouble() / safeH
        val screenX = captureBounds.x + (line.centerX * scaleX).roundToInt()
        val screenY = captureBounds.y + (line.centerY * scaleY).roundToInt()
        return screenX to screenY
    }
}

/**
 * Interface chiến lược điền đáp án cho PC Desktop.
 * v1.1 hỗ trợ ABCD & Đúng/Sai; v1.2 chỉ cần thay DesktopShortAnswerDeferredStrategy
 * bằng chiến lược gõ/dán vào ô nhập liệu (Robot Ctrl+V).
 */
interface DesktopAnswerFillStrategy {
    val supportedTypes: Set<QuestionType>
    suspend fun fill(context: DesktopFillContext): DesktopFillResult
}

class DesktopMultipleChoiceFillStrategy : DesktopAnswerFillStrategy {
    override val supportedTypes: Set<QuestionType> = setOf(QuestionType.MULTIPLE_CHOICE)

    override suspend fun fill(context: DesktopFillContext): DesktopFillResult {
        val displayLabel = context.parsedAnswer.choiceLetter?.let { "đáp án $it" }
            ?: context.parsedAnswer.rawAnswerLine

        if (context.ocrLines.isEmpty()) {
            return DesktopFillResult.TargetNotFound(
                "Chưa có tọa độ OCR (cần cài Tesseract OCR để tự click $displayLabel trên PC)"
            )
        }

        val bestLine = findBestOcrLine(
            lines = context.ocrLines,
            parsed = context.parsedAnswer,
            minScore = context.minMatchScore,
            preferLowerOnScreen = false
        ) ?: return DesktopFillResult.TargetNotFound("Không tìm thấy lựa chọn $displayLabel trên màn hình")

        val (sx, sy) = context.toScreenPoint(bestLine)
        return if (context.mouseClicker.clickAt(sx, sy)) {
            DesktopFillResult.SelectedOption(label = displayLabel, screenX = sx, screenY = sy)
        } else {
            DesktopFillResult.Failed("Không thể click chuột tại ($sx, $sy) cho $displayLabel")
        }
    }
}

class DesktopTrueFalseFillStrategy : DesktopAnswerFillStrategy {
    override val supportedTypes: Set<QuestionType> = setOf(QuestionType.TRUE_FALSE)

    override suspend fun fill(context: DesktopFillContext): DesktopFillResult {
        val label = if (context.parsedAnswer.booleanAnswer == true) "Đúng" else "Sai"

        if (context.ocrLines.isEmpty()) {
            return DesktopFillResult.TargetNotFound(
                "Chưa có tọa độ OCR (cần cài Tesseract OCR để tự click \"$label\" trên PC)"
            )
        }

        val strictThreshold = context.minMatchScore.coerceAtLeast(0.82f)
        val bestLine = findBestOcrLine(
            lines = context.ocrLines,
            parsed = context.parsedAnswer,
            minScore = strictThreshold,
            preferLowerOnScreen = true
        ) ?: return DesktopFillResult.TargetNotFound("Không tìm thấy nút \"$label\" trên màn hình")

        val (sx, sy) = context.toScreenPoint(bestLine)
        return if (context.mouseClicker.clickAt(sx, sy)) {
            DesktopFillResult.SelectedOption(label = label, screenX = sx, screenY = sy)
        } else {
            DesktopFillResult.Failed("Không thể click chuột vào \"$label\"")
        }
    }
}

class DesktopShortAnswerDeferredStrategy : DesktopAnswerFillStrategy {
    override val supportedTypes: Set<QuestionType> = setOf(
        QuestionType.SHORT_ANSWER,
        QuestionType.UNKNOWN
    )

    override suspend fun fill(context: DesktopFillContext): DesktopFillResult {
        val textToCopy = context.parsedAnswer.choiceContent
            .ifBlank { context.parsedAnswer.rawAnswerLine }
            .trim()
        val copied = textToCopy.isNotEmpty() && context.clipboardCopy(textToCopy)
        val msg = if (copied) {
            "Tự luận sẽ hỗ trợ ở bản sau (v1.2) · Đã chép đáp án"
        } else {
            "Hiện chỉ hỗ trợ tự chọn ABCD & Đúng/Sai"
        }
        return DesktopFillResult.UnsupportedQuestionType(
            questionType = context.parsedAnswer.questionType,
            message = msg,
            copiedToClipboard = copied
        )
    }
}

internal fun findBestOcrLine(
    lines: List<OcrTextLine>,
    parsed: ParsedAnswer,
    minScore: Float,
    preferLowerOnScreen: Boolean
): OcrTextLine? {
    var bestLine: OcrTextLine? = null
    var bestComposite = 0f

    for (line in lines) {
        if (line.width <= 4 || line.height <= 4) continue
        val score = AnswerParser.matchChoiceScore(line.text, parsed)
        if (score < minScore) continue

        val verticalBonus = if (preferLowerOnScreen) (line.top.coerceAtLeast(0) / 100_000f) else 0f
        val composite = score + verticalBonus
        if (composite > bestComposite) {
            bestComposite = composite
            bestLine = line
        }
    }
    return bestLine
}
