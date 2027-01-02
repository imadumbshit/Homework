package com.screenlens.ai.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerParserTest {

    @Test
    fun parseMultipleChoiceBoldWithExplanation() {
        val raw = "**B. Hà Nội**\nHà Nội là thủ đô của Việt Nam."
        val parsed = AnswerParser.parse(raw)

        assertEquals(QuestionType.MULTIPLE_CHOICE, parsed.questionType)
        assertEquals("B", parsed.choiceLetter)
        assertEquals("Hà Nội", parsed.choiceContent)
        assertEquals("Hà Nội là thủ đô của Việt Nam.", parsed.explanation)
        assertTrue(parsed.isAutoFillSupportedV1)
        assertTrue(parsed.confidence >= 0.90f)
    }

    @Test
    fun parseMultipleChoiceVariants() {
        val c1 = AnswerParser.parse("C) 42 m/s")
        assertEquals(QuestionType.MULTIPLE_CHOICE, c1.questionType)
        assertEquals("C", c1.choiceLetter)
        assertEquals("42 m/s", c1.choiceContent)

        val c2 = AnswerParser.parse("Đáp án đúng: **D**")
        assertEquals(QuestionType.MULTIPLE_CHOICE, c2.questionType)
        assertEquals("D", c2.choiceLetter)

        val c3 = AnswerParser.parse("(A) Quang hợp")
        assertEquals(QuestionType.MULTIPLE_CHOICE, c3.questionType)
        assertEquals("A", c3.choiceLetter)
        assertEquals("Quang hợp", c3.choiceContent)
    }

    @Test
    fun parseTrueFalseVietnameseAndEnglish() {
        val t1 = AnswerParser.parse("**Đúng**\nTrái Đất quay quanh Mặt Trời.")
        assertEquals(QuestionType.TRUE_FALSE, t1.questionType)
        assertEquals(true, t1.booleanAnswer)
        assertTrue(t1.isAutoFillSupportedV1)

        val f1 = AnswerParser.parse("**Sai**")
        assertEquals(QuestionType.TRUE_FALSE, f1.questionType)
        assertEquals(false, f1.booleanAnswer)

        val t2 = AnswerParser.parse("True")
        assertEquals(QuestionType.TRUE_FALSE, t2.questionType)
        assertEquals(true, t2.booleanAnswer)

        val f2 = AnswerParser.parse("Đáp án: False")
        assertEquals(QuestionType.TRUE_FALSE, f2.questionType)
        assertEquals(false, f2.booleanAnswer)
    }

    @Test
    fun parseShortAnswerMarkedAsDeferredForNextVersion() {
        val short1 = AnswerParser.parse("**42 m/s**\nÁp dụng v = s / t.")
        assertEquals(QuestionType.SHORT_ANSWER, short1.questionType)
        assertEquals("42 m/s", short1.choiceContent)
        assertFalse(short1.isAutoFillSupportedV1)

        val short2 = AnswerParser.parse("**x = 5**")
        assertEquals(QuestionType.SHORT_ANSWER, short2.questionType)
        assertFalse(short2.isAutoFillSupportedV1)
    }

    @Test
    fun matchChoiceScorePrefersExactLetterAndRejectsWrongLetter() {
        val parsed = AnswerParser.parse("**B. Hà Nội**")

        val matchB = AnswerParser.matchChoiceScore("B. Hà Nội", parsed)
        val matchBOnly = AnswerParser.matchChoiceScore("B", parsed)
        val matchContentOnly = AnswerParser.matchChoiceScore("Hà Nội", parsed)
        val wrongA = AnswerParser.matchChoiceScore("A. Đà Nẵng", parsed)
        val wrongPrefixWithRightText = AnswerParser.matchChoiceScore("C. Hà Nội", parsed)

        assertTrue("Expected high score for B. Hà Nội, got $matchB", matchB >= 0.95f)
        assertTrue("Expected high score for B button, got $matchBOnly", matchBOnly >= 0.85f)
        assertTrue("Expected high score for content-only option, got $matchContentOnly", matchContentOnly >= 0.90f)
        assertEquals(0f, wrongA, 0.001f)
        assertEquals(0f, wrongPrefixWithRightText, 0.001f)
    }

    @Test
    fun matchTrueFalseIgnoresLongQuestionContainingTrueWord() {
        val parsed = AnswerParser.parse("**Đúng**")

        val btnTrue = AnswerParser.matchChoiceScore("Đúng", parsed)
        val btnFalse = AnswerParser.matchChoiceScore("Sai", parsed)
        val questionSentence = AnswerParser.matchChoiceScore(
            "Câu 3: Phát biểu nào sau đây là đúng khi nói về định luật Newton?",
            parsed
        )

        assertTrue(btnTrue >= 0.95f)
        assertEquals(0f, btnFalse, 0.001f)
        assertEquals(0f, questionSentence, 0.001f)
    }

    @Test
    fun detectsNextNavigationButtonsSafely() {
        assertTrue(AnswerParser.isNextNavigationLabel("Tiếp theo"))
        assertTrue(AnswerParser.isNextNavigationLabel("Câu tiếp"))
        assertTrue(AnswerParser.isNextNavigationLabel("Next"))
        assertFalse(AnswerParser.isNextNavigationLabel("B. Hà Nội"))
        assertFalse(AnswerParser.isNextNavigationLabel("Câu tiếp theo trong đoạn văn sau đây là gì?"))
    }
}
