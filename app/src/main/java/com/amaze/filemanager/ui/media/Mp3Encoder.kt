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

import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.GetAudio
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Parse
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.Closeable
import java.io.OutputStream

/**
 * Minimal MP3 encoder backed by the pure-Java LAME port (jump3r).
 *
 * We deliberately avoid jump3r's `lowlevel.LameEncoder` helper because it depends on
 * `javax.sound.sampled`, which does not exist on Android. Instead the LAME modules are wired
 * exactly like that helper does and PCM samples are fed through `lame_encode_buffer_int`.
 *
 * Input samples are signed 16-bit values stored in `IntArray`s (one array per channel, mono uses
 * [left] only). Output is written straight to [OutputStream] as MP3 frames.
 */
class Mp3Encoder(sampleRate: Int, channels: Int) : Closeable {

    private val lame = Lame()
    private val gaud = GetAudio()
    private val gain = GainAnalysis()
    private val bitStream = BitStream()
    private val presets = Presets()
    private val quantizePvt = QuantizePVT()
    private val quantize = Quantize()
    private val vbrTag = VBRTag()
    private val version = Version()
    private val id3 = ID3Tag()
    private val reservoir = Reservoir()
    private val takehiro = Takehiro()
    private val parse = Parse()
    private val mpglib = MPGLib()
    private val mpgInterface = Interface()
    private val common = Common()
    private val gfp: LameGlobalFlags
    private val mp3Buffer = ByteArray(MP3_BUFFER_SIZE)
    private var closed = false

    init {
        require(channels == 1 || channels == 2) { "channels must be 1 or 2" }
        lame.setModules(
            gain,
            bitStream,
            presets,
            quantizePvt,
            quantize,
            vbrTag,
            version,
            id3,
            mpglib,
        )
        bitStream.setModules(gain, mpglib, version, vbrTag)
        id3.setModules(bitStream, version)
        presets.setModules(lame)
        quantize.setModules(bitStream, reservoir, quantizePvt, takehiro)
        quantizePvt.setModules(takehiro, reservoir, lame.enc.psy)
        reservoir.setModules(bitStream)
        takehiro.setModules(quantizePvt)
        vbrTag.setModules(lame, bitStream, version)
        gaud.setModules(parse, mpglib)
        parse.setModules(version, id3, presets)
        mpglib.setModules(mpgInterface, common)
        mpgInterface.setModules(vbrTag, common)

        gfp = lame.lame_init()
        gfp.num_channels = channels
        gfp.in_samplerate = sampleRate
        gfp.out_samplerate = if (sampleRate in SUPPORTED_RATES) sampleRate else 44100
        gfp.brate = if (channels == 1) 128 else 192
        gfp.mode = if (channels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
        gfp.quality = 5
        gfp.VBR = VbrMode.vbr_off
        gfp.bWriteVbrTag = false
        gfp.write_id3tag_automatic = false
        gfp.findReplayGain = false
        id3.id3tag_init(gfp)
        val result = lame.lame_init_params(gfp)
        if (result < 0) {
            throw AvSplitException(AvSplitException.Code.AUDIO_FAILED)
        }
    }

    /** Encodes [sampleCount] frames (per channel) and writes the resulting MP3 bytes to [out]. */
    fun encode(left: IntArray, right: IntArray, sampleCount: Int, out: OutputStream) {
        if (closed || sampleCount <= 0) return
        val written =
            lame.lame_encode_buffer_int(
                gfp,
                left,
                right,
                sampleCount,
                mp3Buffer,
                0,
                mp3Buffer.size,
            )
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
        val written = lame.lame_encode_flush(gfp, mp3Buffer, 0, mp3Buffer.size)
        if (written > 0) {
            out.write(mp3Buffer, 0, written)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            lame.lame_close(gfp)
        } catch (_: Exception) {}
    }

    companion object {
        /** Frames per encode call; 2 MPEG-1 granules, plenty small for low latency. */
        const val CHUNK_FRAMES = 2304

        private const val MP3_BUFFER_SIZE = (CHUNK_FRAMES * 5 / 4) + 7200

        private val SUPPORTED_RATES = setOf(8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000)
    }
}
