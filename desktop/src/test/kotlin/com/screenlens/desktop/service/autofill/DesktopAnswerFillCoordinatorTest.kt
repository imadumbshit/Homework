package com.screenlens.desktop.service.autofill

import com.screenlens.ai.domain.ai.AnswerParser
import com.screenlens.ai.domain.ai.QuestionType
import com.screenlens.ai.domain.model.OcrTextLine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Rectangle

class DesktopAnswerFillCoordinatorTest {

    @Test
    fun clicksScaledMultipleChoiceCoordinatesOnOffsetMonitor() = runTest {
        var clickedPoint: Pair<Int, Int>? = null
        val coordinator = DesktopAnswerFillCoordinator(
            mouseClicker = { x, y ->
                clickedPoint = x to y
                true
            }
        )

        val parsed = AnswerParser.parse("**B. Hà Nội**\nThủ đô của Việt Nam.")
        val ocrLines = listOf(
            OcrTextLine("Câu 1: Thủ đô của Việt Nam là gì?", 40, 40, 800, 90, 0.95f),
            OcrTextLine("A. Đà Nẵng", 60, 140, 260, 180, 0.95f),
            OcrTextLine("B. Hà Nội", 60, 220, 260, 260, 0.96f),
            OcrTextLine("C. Huế", 60, 300, 220, 340, 0.94f)
        )

        // Màn hình phụ đặt tại x=1920, y=100 với tỷ lệ ảnh 2x (ảnh 2000x1200 -> màn hình 1000x600)
        val result = coordinator.fillAnswer(
            parsedAnswer = parsed,
            ocrLines = ocrLines,
            captureBounds = Rectangle(1920, 100, 1000, 600),
            imageWidth = 2000,
            imageHeight = 1200,
            minMatchScore = 0.75f,
            hideBubbleTemporarily = {}
        )

        assertTrue(result is DesktopFillResult.SelectedOption)
        val selected = result as DesktopFillResult.SelectedOption
        assertEquals("đáp án B", selected.label)
        // centerX = (60+260)/2 = 160 -> 160 * 0.5 = 80 -> 1920 + 80 = 2000
        // centerY = (220+260)/2 = 240 -> 240 * 0.5 = 120 -> 100 + 120 = 220
        assertEquals(2000 to 220, clickedPoint)
    }

    @Test
    fun selectsTrueFalseButtonAndIgnoresQuestionSentence() = runTest {
        var clickedPoint: Pair<Int, Int>? = null
        val coordinator = DesktopAnswerFillCoordinator(
            mouseClicker = { x, y ->
                clickedPoint = x to y
                true
            }
        )

        val parsed = AnswerParser.parse("**Đúng**")
        val ocrLines = listOf(
            OcrTextLine("Phát biểu sau đây là đúng hay sai về định luật bảo toàn?", 40, 60, 760, 100, 0.94f),
            OcrTextLine("Đúng", 100, 320, 200, 360, 0.98f),
            OcrTextLine("Sai", 300, 320, 400, 360, 0.98f)
        )

        val result = coordinator.fillAnswer(
            parsedAnswer = parsed,
            ocrLines = ocrLines,
            captureBounds = Rectangle(0, 0, 1000, 600),
            imageWidth = 1000,
            imageHeight = 600,
            minMatchScore = 0.75f,
            hideBubbleTemporarily = {}
        )

        assertTrue(result is DesktopFillResult.SelectedOption)
        assertEquals(150 to 340, clickedPoint)
    }

    @Test
    fun shortAnswerIsDeferredToNextVersionWithoutClicking() = runTest {
        var clickedPoint: Pair<Int, Int>? = null
        val coordinator = DesktopAnswerFillCoordinator(
            mouseClicker = { x, y ->
                clickedPoint = x to y
                true
            }
        )

        val parsed = AnswerParser.parse("**42 m/s**\nTính theo công thức v = s/t.")
        val result = coordinator.fillAnswer(
            parsedAnswer = parsed,
            ocrLines = listOf(OcrTextLine("42 m/s", 100, 200, 200, 240, 0.95f)),
            captureBounds = Rectangle(0, 0, 1000, 600),
            imageWidth = 1000,
            imageHeight = 600,
            minMatchScore = 0.75f,
            hideBubbleTemporarily = {}
        )

        assertTrue(result is DesktopFillResult.UnsupportedQuestionType)
        assertEquals(QuestionType.SHORT_ANSWER, (result as DesktopFillResult.UnsupportedQuestionType).questionType)
        assertNull(clickedPoint)
    }

    @Test
    fun clicksBottomMostNextQuestionButton() = runTest {
        var clickedPoint: Pair<Int, Int>? = null
        val coordinator = DesktopAnswerFillCoordinator(
            mouseClicker = { x, y ->
                clickedPoint = x to y
                true
            }
        )

        val ocrLines = listOf(
            OcrTextLine("Câu 1/10", 40, 40, 140, 70, 0.95f),
            OcrTextLine("Tiếp theo", 700, 500, 860, 540, 0.96f)
        )

        val clicked = coordinator.tryClickNextQuestion(
            ocrLines = ocrLines,
            captureBounds = Rectangle(0, 0, 1000, 600),
            imageWidth = 1000,
            imageHeight = 600,
            hideBubbleTemporarily = {}
        )

        assertTrue(clicked)
        assertEquals(780 to 520, clickedPoint)

        val noNext = coordinator.tryClickNextQuestion(
            ocrLines = listOf(OcrTextLine("A. Hà Nội", 60, 200, 240, 240, 0.95f)),
            captureBounds = Rectangle(0, 0, 1000, 600),
            imageWidth = 1000,
            imageHeight = 600,
            hideBubbleTemporarily = {}
        )
        assertFalse(noNext)
    }
}
