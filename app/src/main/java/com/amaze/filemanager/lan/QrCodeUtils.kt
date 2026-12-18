/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.lan

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR encoding and YUV-frame decoding helpers built on ZXing core. */
object QrCodeUtils {
    @JvmStatic
    fun encode(
        text: String,
        sizePx: Int = 640,
        foreground: Int = Color.BLACK,
        background: Int = Color.WHITE,
    ): Bitmap? {
        if (text.isEmpty() || sizePx <= 0) return null
        return try {
            val hints =
                mapOf(
                    EncodeHintType.CHARACTER_SET to "UTF-8",
                    EncodeHintType.MARGIN to 1,
                    EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                )
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = matrix.width
            val height = matrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (matrix[x, y]) foreground else background
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        } catch (_: Exception) {
            null
        }
    }

    @JvmStatic
    fun decodeYuv(data: ByteArray, width: Int, height: Int, rotationDegrees: Int = 0): String? {
        if (width <= 0 || height <= 0 || data.size < width * height) return null
        return try {
            val (upright, w, h) = rotateLuminance(data, width, height, rotationDegrees)
            val source = PlanarYUVLuminanceSource(upright, w, h, 0, 0, w, h, false)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val hints =
                mapOf(
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                )
            QRCodeReader().decode(bitmap, hints).text
        } catch (_: NotFoundException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /** Rotates a luminance plane clockwise by 90/180/270 degrees. Exposed for unit tests. */
    @JvmStatic
    fun rotateLuminance(
        data: ByteArray,
        width: Int,
        height: Int,
        rotationDegrees: Int,
    ): Triple<ByteArray, Int, Int> {
        val degrees = ((rotationDegrees % 360) + 360) % 360
        if (degrees == 0) return Triple(data.copyOf(width * height), width, height)
        val size = width * height
        val out = ByteArray(size)
        when (degrees) {
            90 -> {
                // (x, y) -> (height - 1 - y, x)
                val newW = height
                for (y in 0 until height) {
                    val row = y * width
                    for (x in 0 until width) {
                        out[x * newW + (height - 1 - y)] = data[row + x]
                    }
                }
                return Triple(out, height, width)
            }
            180 -> {
                for (i in 0 until size) {
                    out[size - 1 - i] = data[i]
                }
                return Triple(out, width, height)
            }
            270 -> {
                // (x, y) -> (y, width - 1 - x)
                val newW = height
                for (y in 0 until height) {
                    val row = y * width
                    for (x in 0 until width) {
                        out[(width - 1 - x) * newW + y] = data[row + x]
                    }
                }
                return Triple(out, height, width)
            }
            else -> return Triple(data.copyOf(width * height), width, height)
        }
    }

    /** Copies the Y plane of a CameraX YUV_420_888 frame into a tightly packed array. */
    @JvmStatic
    fun extractYPlane(yPlane: java.nio.ByteBuffer, width: Int, height: Int, rowStride: Int): ByteArray {
        val out = ByteArray(width * height)
        val duplicate = yPlane.duplicate()
        if (rowStride == width && duplicate.remaining() >= out.size) {
            duplicate.position(0)
            duplicate.get(out, 0, out.size)
            return out
        }
        for (row in 0 until height) {
            val start = row * rowStride
            if (start + width <= duplicate.limit()) {
                duplicate.position(start)
                duplicate.get(out, row * width, width)
            }
        }
        return out
    }

    @JvmStatic
    fun looksLikeWebLink(text: String?): Boolean {
        val value = text?.trim().orEmpty()
        if (value.isEmpty()) return false
        return value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)
    }
}
