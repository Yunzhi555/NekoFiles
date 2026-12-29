package com.amaze.filemanager.ui.media

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp3EncoderTest {

    @Test
    fun encodesStereoPcmIntoMp3Frames() {
        val sampleRate = 44100
        val left = IntArray(Mp3Encoder.CHUNK_FRAMES)
        val right = IntArray(Mp3Encoder.CHUNK_FRAMES)
        val out = ByteArrayOutputStream()
        val encoder = Mp3Encoder(sampleRate, 2)
        try {
            // ~0.25 s of a 440 Hz tone, fed in LAME-sized chunks.
            var written = 0
            var phase = 0.0
            val total = sampleRate / 4
            while (written < total) {
                val count = minOf(Mp3Encoder.CHUNK_FRAMES, total - written)
                for (i in 0 until count) {
                    val value = (sin(phase) * 12000).toInt()
                    left[i] = value
                    right[i] = value
                    phase += 2.0 * PI * 440.0 / sampleRate
                }
                encoder.encode(left, right, count, out)
                written += count
            }
            encoder.flush(out)
        } finally {
            encoder.close()
        }
        val bytes = out.toByteArray()
        assertTrue("expected substantial MP3 output, got ${bytes.size}", bytes.size > 2000)
        // First frame must start with the MPEG audio sync word (11 set bits).
        assertEquals(0xFF, bytes[0].toInt() and 0xFF)
        assertEquals(0xE0, bytes[1].toInt() and 0xE0)
        // MPEG-1 Layer III (no CRC) -> 0xFF 0xFB/0xFA/0xF3 etc.
        assertTrue((bytes[1].toInt() and 0xFE) == 0xFA || (bytes[1].toInt() and 0xFE) == 0xF2)
    }

    @Test
    fun encodesMonoPcmIntoMp3Frames() {
        val sampleRate = 48000
        val mono = IntArray(Mp3Encoder.CHUNK_FRAMES) { i -> (sin(i * 0.05) * 8000).toInt() }
        val out = ByteArrayOutputStream()
        val encoder = Mp3Encoder(sampleRate, 1)
        try {
            encoder.encode(mono, mono, mono.size, out)
            encoder.flush(out)
        } finally {
            encoder.close()
        }
        val bytes = out.toByteArray()
        assertTrue(bytes.size > 1000)
        assertEquals(0xFF, bytes[0].toInt() and 0xFF)
        assertEquals(0xE0, bytes[1].toInt() and 0xE0)
    }
}
