package com.amaze.filemanager.lan

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class QrCodeUtilsTest {
    @Test
    fun encodesAndDecodesUrl() {
        val link = "http://192.168.1.20:8899/"
        val bitmap = QrCodeUtils.encode(link, 480)
        assertNotNull(bitmap)
        val width = bitmap!!.width
        val height = bitmap.height
        assertEquals(480, width)
        assertEquals(480, height)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val luminance = ByteArray(width * height)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            luminance[i] = ((r + g + b) / 3).toByte()
        }
        assertEquals(link, QrCodeUtils.decodeYuv(luminance, width, height, 0))
    }

    @Test
    fun decodeYuvHandlesRotation() {
        val link = "http://10.0.0.8:8899/"
        val bitmap = QrCodeUtils.encode(link, 420)!!
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        // Rotate the luminance data 90 degrees clockwise, then tell the decoder to undo it.
        val upright = ByteArray(width * height) { i ->
            val p = pixels[i]
            ((Color.red(p) + Color.green(p) + Color.blue(p)) / 3).toByte()
        }
        val (rotatedCw, _, _) = QrCodeUtils.rotateLuminance(upright, width, height, 90)
        // The decoder expects rotationDegrees to be the clockwise rotation needed to make it upright:
        // rotatedCw is the upright image rotated clockwise, so rotating it 270 more makes it upright.
        assertEquals(link, QrCodeUtils.decodeYuv(rotatedCw, height, width, 270))
    }

    @Test
    fun rotateLuminanceMatchesExpectedLayout() {
        val data = byteArrayOf(1, 2, 3, 4, 5, 6) // 2x3: [1,2][3,4][5,6]
        val (cw, cwW, cwH) = QrCodeUtils.rotateLuminance(data, 2, 3, 90)
        assertEquals(3, cwW)
        assertEquals(2, cwH)
        assertArrayEquals(byteArrayOf(5, 3, 1, 6, 4, 2), cw)

        val (half, _, _) = QrCodeUtils.rotateLuminance(data, 2, 3, 180)
        assertArrayEquals(byteArrayOf(6, 5, 4, 3, 2, 1), half)

        val (ccw, ccwW, ccwH) = QrCodeUtils.rotateLuminance(data, 2, 3, 270)
        assertEquals(3, ccwW)
        assertEquals(2, ccwH)
        assertArrayEquals(byteArrayOf(2, 4, 6, 1, 3, 5), ccw)

        val (same, sameW, sameH) = QrCodeUtils.rotateLuminance(data, 2, 3, 0)
        assertEquals(2, sameW)
        assertEquals(3, sameH)
        assertArrayEquals(data, same)
    }

    @Test
    fun extractYPlanePacksRowsWithStride() {
        // width=3, height=2, rowStride=5
        val buffer = ByteBuffer.wrap(byteArrayOf(1, 2, 3, 9, 9, 4, 5, 6, 9, 9))
        val plane = QrCodeUtils.extractYPlane(buffer, 3, 2, 5)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), plane)
    }

    @Test
    fun validatesWebLinks() {
        assertTrue(QrCodeUtils.looksLikeWebLink("http://192.168.0.2:8899/"))
        assertTrue(QrCodeUtils.looksLikeWebLink("HTTPS://example.com/file"))
        assertFalse(QrCodeUtils.looksLikeWebLink("wifi:WPA:1234"))
        assertFalse(QrCodeUtils.looksLikeWebLink(""))
        assertFalse(QrCodeUtils.looksLikeWebLink(null))
        assertNull(QrCodeUtils.encode("", 400))
    }
}
