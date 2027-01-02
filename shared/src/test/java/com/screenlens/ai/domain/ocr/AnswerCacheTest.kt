package com.screenlens.ai.domain.ocr

import com.screenlens.ai.domain.model.CachedOcrEntry
import com.screenlens.ai.domain.model.ExecutionPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerCacheTest {

    private fun entryFor(text: String, answer: String): CachedOcrEntry {
        val norm = TextSimilarity.normalizeForComparison(text)
        return CachedOcrEntry(
            normalizedText = norm,
            hash = TextSimilarity.sha256(norm),
            answerText = answer,
            modelLabel = "TestModel",
            path = ExecutionPath.OCR_TEXT,
            timestampMs = 1L
        )
    }

    @Test
    fun exactAndNearDuplicateHitsReturnCachedAnswer() {
        val cache = LruOcrAnswerCache(maxEntries = 5)
        val q1 = "Câu 1: Thủ đô của Việt Nam là thành phố nào? A. Huế B. Hà Nội C. Đà Nẵng"
        val e1 = entryFor(q1, "**B. Hà Nội**")
        cache.put(e1)

        // Khớp hash O(1)
        val exact = cache.findMatch(e1.normalizedText, e1.hash, threshold = 0.90)
        assertNotNull(exact)
        assertEquals("**B. Hà Nội**", exact!!.first.answerText)
        assertEquals(1.0, exact.second, 0.0001)

        // Khớp gần giống (lệch nhẹ 1 ký tự do OCR)
        val noisy = TextSimilarity.normalizeForComparison(
            "Câu 1: Thủ đô của Việt Nam là thành phố nào? A. Huế B. Hà Nội C. Đà Năng"
        )
        val near = cache.findMatch(noisy, TextSimilarity.sha256(noisy), threshold = 0.90)
        assertNotNull(near)
        assertEquals("**B. Hà Nội**", near!!.first.answerText)
        assertTrue(near.second >= 0.90)
    }

    @Test
    fun evictsLeastRecentlyUsedWhenCapacityExceeded() {
        val cache = LruOcrAnswerCache(maxEntries = 2)
        val e1 = entryFor("Câu hỏi số một về lịch sử Việt Nam hiện đại", "**A**")
        val e2 = entryFor("Câu hỏi số hai về địa lý đồng bằng sông Hồng", "**B**")
        val e3 = entryFor("Câu hỏi số ba về vật lý quang học cơ bản", "**C**")

        cache.put(e1)
        cache.put(e2)
        // Truy cập e1 để biến e2 thành mục ít dùng nhất
        assertNotNull(cache.findMatch(e1.normalizedText, e1.hash, 0.90))

        cache.put(e3)
        assertEquals(2, cache.size())
        assertNotNull(cache.findMatch(e1.normalizedText, e1.hash, 0.90))
        assertNull(cache.findMatch(e2.normalizedText, e2.hash, 0.90))
        assertNotNull(cache.findMatch(e3.normalizedText, e3.hash, 0.90))
    }
}
