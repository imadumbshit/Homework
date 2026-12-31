package com.screenlens.ai.domain.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSimilarityAndDedupTest {

    @Test
    fun clean_removesNoiseAndPreservesVietnameseDiacritics() {
        val raw = """
            12:45
            LTE 5G 85%
            ...---___
            Câu 1: Thủ đô của Việt Nam là gì?
            A.   Hà   Nội
            B. Đà Nẵng
            ***
        """.trimIndent()

        val cleaned = OcrTextCleaner.clean(raw)

        assertTrue(cleaned.contains("Thủ đô của Việt Nam là gì?"))
        assertTrue(cleaned.contains("A. Hà Nội"))
        assertTrue(cleaned.contains("B. Đà Nẵng"))
        assertFalse(cleaned.contains("12:45"))
        assertFalse(cleaned.contains("...---___"))
        assertFalse(cleaned.contains("***"))
    }

    @Test
    fun isDuplicate_returnsTrueForIdenticalHash() {
        val text = TextSimilarity.normalizeForComparison(
            "Câu 2: Phương trình bậc hai ax² + bx + c = 0 có biệt thức Delta bằng bao nhiêu?"
        )
        val hash = TextSimilarity.sha256(text)

        val (dup, score) = TextSimilarity.isDuplicate(
            previousNormalized = text,
            previousHash = hash,
            currentNormalized = text,
            currentHash = hash,
            threshold = 0.90
        )

        assertTrue(dup)
        assertEquals(1.0, score, 0.0001)
    }

    @Test
    fun isDuplicate_returnsTrueForNearDuplicateOver90Percent() {
        val prev = TextSimilarity.normalizeForComparison(
            "Câu 5: Trong mạng máy tính giao thức nào hoạt động ở tầng giao vận đảm bảo truyền tin tin cậy và đúng thứ tự? A. UDP B. TCP C. ICMP D. ARP"
        )
        val curr = TextSimilarity.normalizeForComparison(
            "Câu 5: Trong mạng máy tính giao thức nào hoạt động ở tầng giao vận đảm bảo truyền tin tin cậy và đúng thứ tự? A. UDP B. TCP C. ICMP D. AR"
        )
        val (dup, score) = TextSimilarity.isDuplicate(
            previousNormalized = prev,
            previousHash = TextSimilarity.sha256(prev),
            currentNormalized = curr,
            currentHash = TextSimilarity.sha256(curr),
            threshold = 0.90
        )

        assertTrue("Expected score >= 0.90 but got $score", dup)
        assertTrue(score >= 0.90)
    }

    @Test
    fun isDuplicate_returnsFalseForDifferentQuestion() {
        val q1 = TextSimilarity.normalizeForComparison(
            "Câu 1: Thủ đô của Việt Nam là thành phố nào? A. Hà Nội B. Huế C. Cần Thơ D. Hải Phòng"
        )
        val q2 = TextSimilarity.normalizeForComparison(
            "Câu 2: Nguyên tử khối trung bình của khí Oxy trong bảng tuần hoàn hóa học là bao nhiêu?"
        )

        val (dup, score) = TextSimilarity.isDuplicate(
            previousNormalized = q1,
            previousHash = TextSimilarity.sha256(q1),
            currentNormalized = q2,
            currentHash = TextSimilarity.sha256(q2),
            threshold = 0.90
        )

        assertFalse(dup)
        assertTrue("Expected score < 0.90 but got $score", score < 0.90)
    }

    @Test
    fun isDuplicate_handlesShortStringsAndEmptyInput() {
        val (emptyDup, emptyScore) = TextSimilarity.isDuplicate(
            previousNormalized = "abc",
            previousHash = TextSimilarity.sha256("abc"),
            currentNormalized = "",
            currentHash = "",
            threshold = 0.90
        )
        assertFalse(emptyDup)
        assertEquals(0.0, emptyScore, 0.0001)

        val sim = TextSimilarity.similarity("chào bạn", "chào bạn")
        assertEquals(1.0, sim, 0.0001)
    }

    @Test
    fun thumbnailDiff_detectsUnchangedVsChangedScreen() {
        val frameA = IntArray(1024) { 120 }
        val frameTinyNoise = IntArray(1024) { if (it % 2 == 0) 122 else 119 }
        val frameChanged = IntArray(1024) { if (it < 512) 20 else 220 }

        assertFalse(ThumbnailDiffDetector.hasSignificantChange(frameA, frameTinyNoise, threshold = 0.04))
        assertTrue(ThumbnailDiffDetector.hasSignificantChange(frameA, frameChanged, threshold = 0.04))
        assertTrue(ThumbnailDiffDetector.hasSignificantChange(null, frameA, threshold = 0.04))
    }
}
