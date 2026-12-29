/*
 * Copyright (C) 2014-2026 NekoFiles contributors
 *
 * This file is part of Amaze File Manager / NekoFiles.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.amaze.filemanager.ui.media

import java.io.Closeable
import java.io.OutputStream

/**
 * MP3 encoder backed by native LAME (libmp3lame compiled for Android). The JNI wrapper lives in
 * app/src/main/jni/neko_lame/neko_lame.c; the prebuilt libraries are in app/src/main/jniLibs.
 *
 * Native LAME runs at tens of times realtime on ARM devices, unlike a pure-Java port.
 */
class Mp3Encoder(sampleRate: Int, channels: Int) : Closeable {
    private var handle: Long
    private var closed = false
    private val channelCount = channels
    private val pcmBuffer = ShortArray(CHUNK_FRAMES * 2)
    private val mp3Buffer = ByteArray(MP3_BUFFER_SIZE)

    init {
        require(channels == 1 || channels == 2) { "channels must be 1 or 2" }
        handle = nativeCreate(sampleRate, channels)
        if (handle == 0L) {
            throw AvSplitException(AvSplitException.Code.AUDIO_FAILED)
        }
    }

    /** Encodes [sampleCount] frames (per channel) and writes the resulting MP3 bytes to [out]. */
    fun encode(left: IntArray, right: IntArray, sampleCount: Int, out: OutputStream) {
        if (closed || sampleCount <= 0) return
        val h = handle
        if (h == 0L) {
            throw AvSplitException(AvSplitException.Code.AUDIO_FAILED)
        }
        if (sampleCount > CHUNK_FRAMES) {
            throw IllegalArgumentException("sampleCount exceeds CHUNK_FRAMES")
        }
        if (channelCount == 1) {
            for (i in 0 until sampleCount) {
                pcmBuffer[i] = left[i].coerceIn(-32768, 32767).toShort()
            }
        } else {
            var o = 0
            for (i in 0 until sampleCount) {
                pcmBuffer[o++] = left[i].coerceIn(-32768, 32767).toShort()
                pcmBuffer[o++] = right[i].coerceIn(-32768, 32767).toShort()
            }
        }
        val written = nativeEncode(h, pcmBuffer, sampleCount, mp3Buffer)
        if (written < 0) {
            throw AvSplitException(AvSplitException.Code.AUDIO_FAILED)
        }
        if (written > 0) {
            out.write(mp3Buffer, 0, written)
        }
    }

    /** Flushes buffered frames; call once after the last [encode]. */
    fun flush(out: OutputStream) {
        if (closed) return
        val h = handle
        if (h == 0L) return
        val written = nativeFlush(h, mp3Buffer)
        if (written < 0) {
            throw AvSplitException(AvSplitException.Code.AUDIO_FAILED)
        }
        if (written > 0) {
            out.write(mp3Buffer, 0, written)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        val h = handle
        handle = 0L
        if (h != 0L) {
            try {
                nativeClose(h)
            } catch (_: Throwable) {}
        }
    }

    private external fun nativeCreate(sampleRate: Int, channels: Int): Long

    private external fun nativeEncode(
        handle: Long,
        pcm: ShortArray,
        frames: Int,
        out: ByteArray,
    ): Int

    private external fun nativeFlush(handle: Long, out: ByteArray): Int

    private external fun nativeClose(handle: Long)

    companion object {
        /** Frames per encode call; 2 MPEG-1 granules, plenty small for low latency. */
        const val CHUNK_FRAMES = 2304

        private const val MP3_BUFFER_SIZE = (CHUNK_FRAMES * 5 / 4) + 7200

        init {
            System.loadLibrary("neko_lame")
        }
    }
}
