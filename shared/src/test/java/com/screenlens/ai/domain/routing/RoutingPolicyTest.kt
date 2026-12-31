package com.screenlens.ai.domain.routing

import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.CachedOcrEntry
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.OcrResult
import com.screenlens.ai.domain.model.RoutingDecision
import com.screenlens.ai.domain.ocr.TextSimilarity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingPolicyTest {

    private val policy = RoutingPolicy()

    private fun makeOcr(
        text: String,
        confidence: Float = 0.88f,
        density: Float = 0.25f
    ): OcrResult {
        val normalized = TextSimilarity.normalizeForComparison(text)
        return OcrResult(
            rawText = text,
            cleanedText = text,
            normalizedHash = if (normalized.isNotEmpty()) TextSimilarity.sha256(normalized) else "",
            charCount = text.length,
            averageConfidence = confidence,
            textDensity = density,
            blockCount = if (text.isBlank()) 0 else 2,
            durationMs = 45L
        )
    }

    @Test
    fun strongOcr_routesToCheapTextOnly() {
        val ocr = makeOcr("Câu 1: Động năng của vật khối lượng m chuyển động với vận tốc v được tính như thế nào?")
        val settings = AppSettings(preferOcrFirst = true, minOcrCharsThreshold = 25)

        val decision = policy.decide(ocrResult = ocr, settings = settings, lastCache = null)

        assertTrue(decision is RoutingDecision.UseOcrText)
        assertEquals(ocr.cleanedText, (decision as RoutingDecision.UseOcrText).cleanedText)
    }

    @Test
    fun duplicateOcrOver90Percent_skipsApiWithCacheHit() {
        val text = "Câu 3: Trong lập trình Kotlin, từ khóa nào dùng để khai báo biến bất biến? A. var B. val C. const D. let"
        val norm = TextSimilarity.normalizeForComparison(text)
        val cache = CachedOcrEntry(
            normalizedText = norm,
            hash = TextSimilarity.sha256(norm),
            answerText = "**B. val**",
            modelLabel = "Gemini 3.5 Flash-Lite",
            path = ExecutionPath.OCR_TEXT,
            timestampMs = 1_000L
        )
        val slightlyNoisyOcr = makeOcr(
            "Câu 3: Trong lập trình Kotlin, từ khóa nào dùng để khai báo biến bất biến? A. var B. val C. const D. le"
        )

        val decision = policy.decide(
            ocrResult = slightlyNoisyOcr,
            settings = AppSettings(preferOcrFirst = true, duplicateSimilarityThreshold = 0.90),
            lastCache = cache
        )

        assertTrue("Expected UseCache but got $decision", decision is RoutingDecision.UseCache)
        assertEquals("**B. val**", (decision as RoutingDecision.UseCache).cachedEntry.answerText)
    }

    @Test
    fun shortOcr_withAutoVisionEnabled_fallsBackToVision() {
        val ocr = makeOcr("f(x) = ?", confidence = 0.80f)
        val settings = AppSettings(
            preferOcrFirst = true,
            autoVisionOnWeakOcr = true,
            minOcrCharsThreshold = 25
        )

        val decision = policy.decide(ocrResult = ocr, settings = settings, lastCache = null)

        assertTrue(decision is RoutingDecision.UseVision)
        assertFalse((decision as RoutingDecision.UseVision).forcedByUser)
    }

    @Test
    fun shortOcr_withAutoVisionDisabled_skipsAndPromptsUser() {
        val ocr = makeOcr("y = ax + b", confidence = 0.90f)
        val settings = AppSettings(
            preferOcrFirst = true,
            autoVisionOnWeakOcr = false,
            minOcrCharsThreshold = 25
        )

        val decision = policy.decide(ocrResult = ocr, settings = settings, lastCache = null)

        assertTrue(decision is RoutingDecision.SkipInsufficientOcr)
    }

    @Test
    fun lowConfidenceOrSymbolNoise_fallsBackToVision() {
        val lowConfOcr = makeOcr(
            text = "Đây là đoạn chữ mờ bị nhiễu nặng không chắc chắn kết quả nhận dạng",
            confidence = 0.25f
        )
        val settings = AppSettings(
            preferOcrFirst = true,
            autoVisionOnWeakOcr = true,
            minOcrConfidence = 0.45f
        )

        assertTrue(policy.decide(lowConfOcr, settings, lastCache = null) is RoutingDecision.UseVision)

        val symbolNoiseOcr = makeOcr(
            text = "∑ ∫ √ ± ≠ ≤ ≥ ∞ ≈ ∑ ∫ √ ± ≠ ≤ ≥ ∞ ≈ x + y",
            confidence = 0.85f
        )
        assertTrue(policy.decide(symbolNoiseOcr, settings, lastCache = null) is RoutingDecision.UseVision)
    }

    @Test
    fun forceVisionByUser_bypassesCacheAndUsesVision() {
        val text = "Câu 3: Đồ thị hàm số bên dưới cắt trục tung tại điểm nào? A. 0 B. 1 C. -2 D. 3"
        val norm = TextSimilarity.normalizeForComparison(text)
        val cache = CachedOcrEntry(
            normalizedText = norm,
            hash = TextSimilarity.sha256(norm),
            answerText = "**A. 0**",
            modelLabel = "Gemini 3.5 Flash-Lite",
            path = ExecutionPath.OCR_TEXT,
            timestampMs = 1_000L
        )
        val ocr = makeOcr(text)

        val decision = policy.decide(
            ocrResult = ocr,
            settings = AppSettings(preferOcrFirst = true, autoVisionOnWeakOcr = false),
            lastCache = cache,
            forceVisionByUser = true
        )

        assertTrue(decision is RoutingDecision.UseVision)
        assertTrue((decision as RoutingDecision.UseVision).forcedByUser)
    }

    @Test
    fun preferOcrDisabledOrForceVisionAlways_routesToVision() {
        val ocr = makeOcr("Đoạn văn bản hoàn toàn rõ ràng và đủ dài để OCR đọc chính xác 100%.")
        val noOcrFirst = AppSettings(preferOcrFirst = false)
        assertTrue(policy.decide(ocr, noOcrFirst, null) is RoutingDecision.UseVision)

        val forceVisionSetting = AppSettings(preferOcrFirst = true, forceVisionAlways = true)
        assertTrue(policy.decide(ocr, forceVisionSetting, null) is RoutingDecision.UseVision)
    }
}
