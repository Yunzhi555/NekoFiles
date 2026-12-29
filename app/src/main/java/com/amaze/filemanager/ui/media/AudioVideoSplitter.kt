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

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Which tracks should be written by [AudioVideoSplitter.split]. */
enum class AvSplitMode {
    /** Only the first audio track, transcoded to an MP3 file. */
    AUDIO_ONLY,
    /** Only the first video track (no audio), copied losslessly into an MP4 file. */
    VIDEO_ONLY,
    /** Both: an MP3 audio file and a video-only MP4 file. */
    BOTH,
}

/** Thrown when a file cannot be split; [code] is mapped to a user-facing message by the UI. */
class AvSplitException(val code: Code, cause: Throwable? = null) : Exception(cause) {
    enum class Code {
        SOURCE_MISSING,
        NO_TRACKS,
        NO_AUDIO_TRACK,
        NO_VIDEO_TRACK,
        UNSUPPORTED,
        IO_ERROR,
        MUX_FAILED,
        AUDIO_FAILED,
        CANCELLED,
    }
}

/**
 * Splits a video into an MP3 audio file and/or a video-only MP4 file.
 *
 * - Video: the video track samples are copied as-is with [MediaExtractor] + [MediaMuxer] (no
 *   re-encoding, lossless, very fast) into an MP4 container.
 * - Audio: Android has no built-in MP3 encoder, so the audio track is decoded to PCM with
 *   [MediaCodec] and encoded to MP3 with [Mp3Encoder] (pure-Java LAME port). The original file is
 *   never modified; partial outputs are removed on failure or cancellation.
 */
object AudioVideoSplitter {

    private const val DEFAULT_BUFFER_SIZE = 2 * 1024 * 1024
    private const val MAX_BUFFER_SIZE = 64 * 1024 * 1024

    data class Result(val audioFile: File?, val videoFile: File?)

    /** Maps the single-choice dialog index (0 audio, 1 video, 2 both) to a mode. */
    fun optionMode(index: Int): AvSplitMode =
        when (index) {
            0 -> AvSplitMode.AUDIO_ONLY
            1 -> AvSplitMode.VIDEO_ONLY
            else -> AvSplitMode.BOTH
        }

    /** "movie.final.mp4" -> "movie.final"; ".nomedia" -> ".nomedia"; "clip" -> "clip". */
    fun baseName(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }

    /** Returns a non-existing output file in [dir], appending " (1)", " (2)"… when needed. */
    fun uniqueOutputFile(dir: File, baseName: String, suffix: String, extension: String): File {
        var candidate = File(dir, "$baseName$suffix.$extension")
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "$baseName$suffix ($index).$extension")
            index++
        }
        return candidate
    }

    /**
     * Splits [source] into the outputs requested by [mode].
     *
     * @param onProgress called with 0..99 while working and 100 when finished.
     * @param isCancelled polled frequently; returning true aborts and deletes partial output.
     * @throws AvSplitException on any failure (partial output files are removed in that case).
     */
    fun split(
        source: File,
        mode: AvSplitMode,
        onProgress: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Result {
        if (!source.isFile) {
            throw AvSplitException(AvSplitException.Code.SOURCE_MISSING)
        }
        val dir = source.parentFile
        if (dir == null || !dir.isDirectory || !dir.canWrite()) {
            throw AvSplitException(AvSplitException.Code.IO_ERROR)
        }

        var audioTrack = -1
        var videoTrack = -1
        val probe = MediaExtractor()
        try {
            try {
                probe.setDataSource(source.absolutePath)
            } catch (e: Exception) {
                throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
            }
            for (i in 0 until probe.trackCount) {
                val mime =
                    try {
                        probe.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                    } catch (_: Exception) {
                        null
                    } ?: continue
                if (audioTrack < 0 && mime.startsWith("audio/")) audioTrack = i
                if (videoTrack < 0 && mime.startsWith("video/")) videoTrack = i
            }
        } finally {
            try {
                probe.release()
            } catch (_: Exception) {}
        }

        if (audioTrack < 0 && videoTrack < 0) {
            throw AvSplitException(AvSplitException.Code.NO_TRACKS)
        }
        val wantAudio = mode != AvSplitMode.VIDEO_ONLY
        val wantVideo = mode != AvSplitMode.AUDIO_ONLY
        if (wantAudio && audioTrack < 0) {
            throw AvSplitException(AvSplitException.Code.NO_AUDIO_TRACK)
        }
        if (wantVideo && videoTrack < 0) {
            throw AvSplitException(AvSplitException.Code.NO_VIDEO_TRACK)
        }

        val base = baseName(source.name)
        val audioOut = if (wantAudio) uniqueOutputFile(dir, base, "_audio", "mp3") else null
        val videoOut = if (wantVideo) uniqueOutputFile(dir, base, "_video", "mp4") else null

        try {
            when (mode) {
                AvSplitMode.AUDIO_ONLY ->
                    encodeAudioToMp3(
                        source,
                        audioTrack,
                        audioOut!!,
                        onProgress = onProgress,
                        isCancelled = isCancelled,
                    )
                AvSplitMode.VIDEO_ONLY ->
                    remuxVideo(
                        source,
                        videoTrack,
                        videoOut!!,
                        onProgress = onProgress,
                        isCancelled = isCancelled,
                    )
                AvSplitMode.BOTH -> {
                    remuxVideo(
                        source,
                        videoTrack,
                        videoOut!!,
                        onProgress = { percent -> onProgress((percent * 45) / 100) },
                        isCancelled = isCancelled,
                    )
                    encodeAudioToMp3(
                        source,
                        audioTrack,
                        audioOut!!,
                        onProgress = { percent -> onProgress(46 + (percent * 53) / 100) },
                        isCancelled = isCancelled,
                    )
                }
            }
            onProgress(100)
            return Result(audioOut, videoOut)
        } catch (e: AvSplitException) {
            audioOut?.delete()
            videoOut?.delete()
            throw e
        } catch (e: IOException) {
            audioOut?.delete()
            videoOut?.delete()
            throw AvSplitException(AvSplitException.Code.IO_ERROR, e)
        } catch (e: Exception) {
            audioOut?.delete()
            videoOut?.delete()
            throw AvSplitException(AvSplitException.Code.MUX_FAILED, e)
        }
    }

    /** Losslessly copies the video track of [source] into an MP4 file. */
    private fun remuxVideo(
        source: File,
        trackIndex: Int,
        outFile: File,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            try {
                extractor.setDataSource(source.absolutePath)
            } catch (e: Exception) {
                throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
            }
            val format = extractor.getTrackFormat(trackIndex)
            val durationUs = format.getLongOrZero(MediaFormat.KEY_DURATION)
            val maxInput = format.getLongOrZero(MediaFormat.KEY_MAX_INPUT_SIZE)
            val initialCapacity =
                maxInput.coerceIn(DEFAULT_BUFFER_SIZE.toLong(), MAX_BUFFER_SIZE.toLong()).toInt()
            var buffer: ByteBuffer = ByteBuffer.allocateDirect(initialCapacity)
            val info = MediaCodec.BufferInfo()
            try {
                val m =
                    MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                muxer = m
                val outTrack = m.addTrack(format)
                m.start()
                extractor.selectTrack(trackIndex)
                var samples = 0
                var lastPercent = -1
                while (true) {
                    if (isCancelled()) {
                        throw AvSplitException(AvSplitException.Code.CANCELLED)
                    }
                    var size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    if (size > buffer.capacity()) {
                        val bigger = (size + 4096).coerceAtMost(MAX_BUFFER_SIZE)
                        if (bigger <= buffer.capacity()) {
                            throw AvSplitException(AvSplitException.Code.MUX_FAILED)
                        }
                        buffer = ByteBuffer.allocateDirect(bigger)
                        size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                    }
                    info.set(0, size, extractor.sampleTime, extractor.sampleFlags)
                    buffer.position(0)
                    buffer.limit(size)
                    m.writeSampleData(outTrack, buffer, info)
                    samples++
                    val timeUs = extractor.sampleTime
                    extractor.advance()
                    if (durationUs > 0 && timeUs >= 0) {
                        val percent = ((timeUs * 100L) / durationUs).toInt().coerceIn(0, 99)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }
                if (samples <= 0) {
                    throw AvSplitException(AvSplitException.Code.NO_VIDEO_TRACK)
                }
                m.stop()
            } catch (e: AvSplitException) {
                throw e
            } catch (e: IllegalArgumentException) {
                throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
            } catch (e: Exception) {
                throw AvSplitException(AvSplitException.Code.MUX_FAILED, e)
            }
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {}
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }

    /** Decodes the audio track of [source] to PCM and encodes it into an MP3 file. */
    private fun encodeAudioToMp3(
        source: File,
        trackIndex: Int,
        outFile: File,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: Mp3Encoder? = null
        var output: FileOutputStream? = null
        try {
            try {
                extractor.setDataSource(source.absolutePath)
            } catch (e: Exception) {
                throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
            }
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime =
                inputFormat.getString(MediaFormat.KEY_MIME)
                    ?: throw AvSplitException(AvSplitException.Code.UNSUPPORTED)
            val codec =
                try {
                    MediaCodec.createDecoderByType(mime)
                } catch (e: Exception) {
                    throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
                }
            decoder = codec
            try {
                inputFormat.setInteger(
                    MediaFormat.KEY_PCM_ENCODING,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
            } catch (_: Exception) {}
            try {
                codec.configure(inputFormat, null, null, 0)
            } catch (e: Exception) {
                throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
            }
            extractor.selectTrack(trackIndex)
            try {
                codec.start()
            } catch (e: Exception) {
                throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
            }
            val durationUs = inputFormat.getLongOrZero(MediaFormat.KEY_DURATION)

            var channels = 0
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var left = IntArray(0)
            var right = IntArray(0)
            var pending = 0
            var totalFrames = 0L
            var lastPercent = -1

            fun ensureEncoder(outFormat: MediaFormat) {
                if (encoder != null) return
                val rate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                pcmEncoding =
                    try {
                        if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                    } catch (_: Exception) {
                        AudioFormat.ENCODING_PCM_16BIT
                    }
                encoder = Mp3Encoder(rate, if (channels == 1) 1 else 2)
                output = FileOutputStream(outFile)
                left = IntArray(Mp3Encoder.CHUNK_FRAMES)
                right = IntArray(Mp3Encoder.CHUNK_FRAMES)
                pending = 0
            }

            fun flushPending() {
                if (pending == 0) return
                val enc = encoder ?: return
                val out = output ?: throw AvSplitException(AvSplitException.Code.AUDIO_FAILED)
                enc.encode(left, right, pending, out)
                totalFrames += pending
                pending = 0
            }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (isCancelled()) {
                    throw AvSplitException(AvSplitException.Code.CANCELLED)
                }
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val inBuf = codec.getInputBuffer(inIndex)
                        if (inBuf == null) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, 0)
                        } else {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(
                                    inIndex,
                                    0,
                                    0,
                                    0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {}
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        ensureEncoder(codec.outputFormat)
                    }
                    outIndex >= 0 -> {
                        if (info.size > 0) {
                            if (encoder == null) ensureEncoder(codec.outputFormat)
                            val outBuf = codec.getOutputBuffer(outIndex)
                            if (outBuf != null) {
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val isFloat = pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT
                                val bytesPerSample = if (isFloat) 4 else 2
                                val frameSize = bytesPerSample * channels
                                val frames = info.size / frameSize
                                for (f in 0 until frames) {
                                    if (channels == 1) {
                                        val sample = readPcmSample(outBuf, isFloat)
                                        left[pending] = sample
                                        right[pending] = sample
                                    } else if (channels == 2) {
                                        left[pending] = readPcmSample(outBuf, isFloat)
                                        right[pending] = readPcmSample(outBuf, isFloat)
                                    } else {
                                        var l = 0
                                        var r = 0
                                        for (c in 0 until channels) {
                                            val sample = readPcmSample(outBuf, isFloat)
                                            if (c == 0) l += sample
                                            else if (c == 1) r += sample
                                            else {
                                                l += sample / 2
                                                r += sample / 2
                                            }
                                        }
                                        left[pending] = l.coerceIn(-32768, 32767)
                                        right[pending] = r.coerceIn(-32768, 32767)
                                    }
                                    pending++
                                    if (pending == Mp3Encoder.CHUNK_FRAMES) flushPending()
                                }
                            }
                            if (durationUs > 0 && info.presentationTimeUs >= 0) {
                                val percent =
                                    ((info.presentationTimeUs * 100L) / durationUs)
                                        .toInt()
                                        .coerceIn(0, 99)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            flushPending()
            val enc = encoder ?: throw AvSplitException(AvSplitException.Code.NO_AUDIO_TRACK)
            if (totalFrames <= 0) {
                throw AvSplitException(AvSplitException.Code.NO_AUDIO_TRACK)
            }
            val out = output ?: throw AvSplitException(AvSplitException.Code.AUDIO_FAILED)
            enc.flush(out)
            out.flush()
            out.close()
            output = null
        } catch (e: AvSplitException) {
            throw e
        } catch (e: IOException) {
            throw AvSplitException(AvSplitException.Code.IO_ERROR, e)
        } catch (e: Exception) {
            throw AvSplitException(AvSplitException.Code.AUDIO_FAILED, e)
        } finally {
            try {
                output?.close()
            } catch (_: Exception) {}
            try {
                encoder?.close()
            } catch (_: Exception) {}
            try {
                decoder?.stop()
            } catch (_: Exception) {}
            try {
                decoder?.release()
            } catch (_: Exception) {}
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }

    private fun readPcmSample(buffer: ByteBuffer, isFloat: Boolean): Int =
        if (isFloat) {
            (buffer.getFloat() * 32767f).toInt().coerceIn(-32768, 32767)
        } else {
            buffer.getShort().toInt()
        }

    private fun MediaFormat.getLongOrZero(key: String): Long =
        try {
            if (containsKey(key)) getLong(key) else 0L
        } catch (_: Exception) {
            0L
        }
}
