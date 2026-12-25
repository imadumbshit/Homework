package com.screenlens.ai.data.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.screenlens.ai.domain.model.OcrLanguage
import com.screenlens.ai.domain.model.OcrResult
import com.screenlens.ai.domain.ocr.OcrTextCleaner
import com.screenlens.ai.domain.ocr.TextSimilarity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap

/**
 * Thực thi Google ML Kit Text Recognition v2 hoàn toàn cục bộ trên thiết bị (0 token, miễn phí).
 * - Latin/Vietnamese: bundled sẵn trong APK, chạy tức thì offline.
 * - Chinese/Japanese/Korean/Devanagari: tải động qua Play Services, fallback về Latin nếu lỗi.
 */
class MlKitOcrEngine : Closeable {
    private val recognizers = ConcurrentHashMap<OcrLanguage, TextRecognizer>()

    suspend fun recognize(bitmap: Bitmap, language: OcrLanguage): OcrResult =
        withContext(Dispatchers.Default) {
            val startedAt = System.currentTimeMillis()
            val inputImage = InputImage.fromBitmap(bitmap, 0)

            val mlResult: Text = try {
                getOrCreateRecognizer(language).process(inputImage).await()
            } catch (_: Exception) {
                if (language != OcrLanguage.LATIN_VI) {
                    getOrCreateRecognizer(OcrLanguage.LATIN_VI).process(inputImage).await()
                } else {
                    throw IllegalStateException("Không thể chạy ML Kit OCR trên thiết bị")
                }
            }

            val rawText = mlResult.text.orEmpty()
            val cleanedText = OcrTextCleaner.clean(rawText)
            val normalized = TextSimilarity.normalizeForComparison(cleanedText)
            val hash = if (normalized.isNotEmpty()) TextSimilarity.sha256(normalized) else ""

            val (avgConfidence, totalTextArea) = computeMetrics(mlResult)
            val imageArea = (bitmap.width.toFloat() * bitmap.height.toFloat()).coerceAtLeast(1f)
            val density = (totalTextArea / imageArea).coerceIn(0f, 1f)

            OcrResult(
                rawText = rawText,
                cleanedText = cleanedText,
                normalizedHash = hash,
                charCount = cleanedText.length,
                averageConfidence = avgConfidence,
                textDensity = density,
                blockCount = mlResult.textBlocks.size,
                durationMs = System.currentTimeMillis() - startedAt
            )
        }

    private fun getOrCreateRecognizer(language: OcrLanguage): TextRecognizer {
        return recognizers.getOrPut(language) {
            when (language) {
                OcrLanguage.LATIN_VI ->
                    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

                OcrLanguage.CHINESE ->
                    TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())

                OcrLanguage.JAPANESE ->
                    TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())

                OcrLanguage.KOREAN ->
                    TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())

                OcrLanguage.DEVANAGARI ->
                    TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            }
        }
    }

    private fun computeMetrics(result: Text): Pair<Float, Float> {
        var confidenceSum = 0f
        var confidenceCount = 0
        var totalArea = 0f

        for (block in result.textBlocks) {
            val box = block.boundingBox
            if (box != null) {
                totalArea += (box.width().coerceAtLeast(0) * box.height().coerceAtLeast(0)).toFloat()
            }
            for (line in block.lines) {
                val lineConf = line.confidence
                if (lineConf > 0f) {
                    confidenceSum += lineConf
                    confidenceCount++
                }
            }
        }
        val avgConf = if (confidenceCount > 0) confidenceSum / confidenceCount else 0f
        return avgConf to totalArea
    }

    override fun close() {
        for ((_, recognizer) in recognizers) {
            runCatching { recognizer.close() }
        }
        recognizers.clear()
    }
}
