package com.screenlens.desktop.data

import com.screenlens.ai.domain.model.OcrLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopOcrEngineTest {

    @Test
    fun parsesTsvWordsLinesBlocksAndConfidence() {
        val tsv = listOf(
            "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext",
            "1\t1\t0\t0\t0\t0\t0\t0\t1000\t500\t-1\t",
            "5\t1\t1\t1\t1\t1\t10\t10\t40\t20\t95.0\tCâu",
            "5\t1\t1\t1\t1\t2\t55\t10\t30\t20\t90.0\t1:",
            "5\t1\t1\t1\t1\t3\t90\t10\t60\t20\t85.0\tThủ",
            "5\t1\t1\t1\t1\t4\t155\t10\t40\t20\t90.0\tđô",
            "5\t1\t2\t1\t1\t1\t10\t60\t40\t20\t80.0\tA.",
            "5\t1\t2\t1\t1\t2\t55\t60\t60\t20\t90.0\tHà",
            "5\t1\t2\t1\t1\t3\t120\t60\t60\t20\t100.0\tNội"
        ).joinToString("\n")

        val result = DesktopOcrEngine.parseTsvOutput(
            tsv = tsv,
            imageWidth = 1000,
            imageHeight = 500,
            durationMs = 42L
        )

        assertTrue(result.rawText.contains("Câu 1: Thủ đô"))
        assertTrue(result.rawText.contains("A. Hà Nội"))
        assertEquals(2, result.blockCount)
        assertEquals(0.90f, result.averageConfidence, 0.01f)
        assertTrue(result.textDensity > 0f)
        assertTrue(result.normalizedHash.isNotBlank())
        assertEquals(42L, result.durationMs)
        assertEquals(2, result.lines.size)
        assertEquals("A. Hà Nội", result.lines[1].text)
        assertEquals(10, result.lines[1].left)
        assertEquals(60, result.lines[1].top)
        assertEquals(180, result.lines[1].right)
        assertEquals(80, result.lines[1].bottom)
    }

    @Test
    fun resolvesPreferredLanguagesFromInstalledPacks() {
        assertEquals(
            "vie+eng",
            DesktopOcrEngine.resolveTesseractLanguage(OcrLanguage.LATIN_VI, setOf("vie", "eng", "osd"))
        )
        assertEquals(
            "eng",
            DesktopOcrEngine.resolveTesseractLanguage(OcrLanguage.LATIN_VI, setOf("eng"))
        )
        assertEquals(
            "jpn+eng",
            DesktopOcrEngine.resolveTesseractLanguage(OcrLanguage.JAPANESE, setOf("jpn", "eng"))
        )
    }
}
