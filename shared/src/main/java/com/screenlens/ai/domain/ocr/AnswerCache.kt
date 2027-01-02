package com.screenlens.ai.domain.ocr

import com.screenlens.ai.domain.model.CachedOcrEntry

/**
 * Bộ nhớ đệm LRU lưu nhiều câu hỏi OCR gần nhất (mặc định 20 câu)
 * giúp trả về kết quả 0ms / 0 token khi người dùng quay lại câu cũ hoặc màn hình nhấp nháy.
 */
class LruOcrAnswerCache(
    private val maxEntries: Int = 20
) {
    private val entries = LinkedHashMap<String, CachedOcrEntry>(maxEntries + 1, 0.75f, true)

    @Synchronized
    fun put(entry: CachedOcrEntry) {
        if (entry.hash.isBlank()) return
        entries[entry.hash] = entry
        while (entries.size > maxEntries) {
            val eldestKey = entries.entries.firstOrNull()?.key ?: break
            entries.remove(eldestKey)
        }
    }

    /**
     * Tra cứu nhanh O(1) theo hash trước, sau đó kiểm tra độ tương đồng với các câu gần nhất.
     */
    @Synchronized
    fun findMatch(
        normalizedText: String,
        hash: String,
        threshold: Double
    ): Pair<CachedOcrEntry, Double>? {
        if (normalizedText.isBlank()) return null

        if (hash.isNotBlank()) {
            entries[hash]?.let { exact ->
                return exact to 1.0
            }
        }

        var bestEntry: CachedOcrEntry? = null
        var bestScore = 0.0
        for (candidate in entries.values) {
            val (isDup, score) = TextSimilarity.isDuplicate(
                previousNormalized = candidate.normalizedText,
                previousHash = candidate.hash,
                currentNormalized = normalizedText,
                currentHash = hash,
                threshold = threshold
            )
            if (isDup && score > bestScore) {
                bestScore = score
                bestEntry = candidate
            }
        }

        return bestEntry?.let { it to bestScore }
    }

    @Synchronized
    fun latest(): CachedOcrEntry? = entries.values.lastOrNull()

    @Synchronized
    fun size(): Int = entries.size

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
