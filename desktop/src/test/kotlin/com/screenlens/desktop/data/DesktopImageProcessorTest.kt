package com.screenlens.desktop.data

import com.screenlens.ai.domain.ocr.ThumbnailDiffDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.util.Base64
import javax.imageio.ImageIO

class DesktopImageProcessorTest {

    @Test
    fun grayscaleThumbnailDetectsChangesCorrectly() {
        val white = solidImage(200, 100, Color.WHITE)
        val whiteCopy = solidImage(200, 100, Color.WHITE)
        val black = solidImage(200, 100, Color.BLACK)

        val thumb1 = DesktopImageProcessor.toGrayscaleThumbnail(white)
        val thumb2 = DesktopImageProcessor.toGrayscaleThumbnail(whiteCopy)
        val thumb3 = DesktopImageProcessor.toGrayscaleThumbnail(black)

        assertEquals(32 * 32, thumb1.size)
        assertFalse(ThumbnailDiffDetector.hasSignificantChange(thumb1, thumb2, threshold = 0.04))
        assertTrue(ThumbnailDiffDetector.hasSignificantChange(thumb1, thumb3, threshold = 0.04))
    }

    @Test
    fun encodeJpegBase64ResizesAndProducesValidJpegFromArgb() {
        val argb = BufferedImage(1600, 800, BufferedImage.TYPE_INT_ARGB).apply {
            val g = createGraphics()
            g.color = Color(15, 118, 110, 200)
            g.fillRect(0, 0, width, height)
            g.dispose()
        }

        val b64 = DesktopImageProcessor.encodeJpegBase64(argb, maxDimensionPx = 800, quality = 70)
        assertTrue(b64.isNotBlank())

        val bytes = Base64.getDecoder().decode(b64)
        // JPEG magic bytes: FF D8
        assertEquals(0xFF.toByte(), bytes[0])
        assertEquals(0xD8.toByte(), bytes[1])

        val decoded = ImageIO.read(ByteArrayInputStream(bytes))
        assertEquals(800, decoded.width)
        assertEquals(400, decoded.height)
    }

    private fun solidImage(w: Int, h: Int, color: Color): BufferedImage {
        return BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply {
            val g = createGraphics()
            g.color = color
            g.fillRect(0, 0, w, h)
            g.dispose()
        }
    }
}
