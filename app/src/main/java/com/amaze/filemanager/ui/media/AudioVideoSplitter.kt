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

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** Which tracks should be written by [AudioVideoSplitter.split]. */
enum class AvSplitMode {
    /** Only the first audio track, written as an M4A file. */
    AUDIO_ONLY,
    /** Only the first video track (no audio), written as an MP4 file. */
    VIDEO_ONLY,
    /** Both tracks, written as two separate files. */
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
        CANCELLED,
    }
}

/**
 * Lossless audio/video separation built on the platform [MediaExtractor] and [MediaMuxer].
 *
 * The samples of the selected tracks are copied as-is (no re-encoding), so the operation is fast,
 * keeps the original quality and never modifies the source file. Only the platform supported
 * containers/codecs can be demuxed (typically MP4/MOV/MKV/WebM/3GP with AAC/MP3/FLAC audio and
 * H.264/H.265/VP8/VP9/AV1 video); anything else fails with [AvSplitException.Code.UNSUPPORTED]
 * instead of producing a broken file.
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
     * Splits [source] into the tracks requested by [mode].
     *
     * @param onProgress called with 0..99 while copying and 100 when finished.
     * @param isCancelled polled for every sample; returning true aborts and deletes partial output.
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

        val extractor = MediaExtractor()
        var audioMuxer: MediaMuxer? = null
        var videoMuxer: MediaMuxer? = null
        var audioOut: File? = null
        var videoOut: File? = null

        fun cleanup() {
            try {
                audioMuxer?.release()
            } catch (_: Exception) {}
            try {
                videoMuxer?.release()
            } catch (_: Exception) {}
            audioMuxer = null
            videoMuxer = null
            audioOut?.delete()
            videoOut?.delete()
            audioOut = null
            videoOut = null
        }

        try {
            try {
                extractor.setDataSource(source.absolutePath)
            } catch (e: Exception) {
                throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
            }

            var audioTrack = -1
            var videoTrack = -1
            for (i in 0 until extractor.trackCount) {
                val mime =
                    try {
                        extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                    } catch (_: Exception) {
                        null
                    } ?: continue
                if (audioTrack < 0 && mime.startsWith("audio/")) audioTrack = i
                if (videoTrack < 0 && mime.startsWith("video/")) videoTrack = i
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

            val audioFormat = if (wantAudio) extractor.getTrackFormat(audioTrack) else null
            val videoFormat = if (wantVideo) extractor.getTrackFormat(videoTrack) else null

            val base = baseName(source.name)
            var audioMuxTrack = -1
            if (audioFormat != null) {
                val out = uniqueOutputFile(dir, base, "_audio", "m4a")
                audioOut = out
                try {
                    val muxer =
                        MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    audioMuxTrack = muxer.addTrack(audioFormat)
                    audioMuxer = muxer
                } catch (e: Exception) {
                    out.delete()
                    audioOut = null
                    throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
                }
            }
            var videoMuxTrack = -1
            if (videoFormat != null) {
                val out = uniqueOutputFile(dir, base, "_video", "mp4")
                videoOut = out
                try {
                    val muxer =
                        MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    videoMuxTrack = muxer.addTrack(videoFormat)
                    videoMuxer = muxer
                } catch (e: Exception) {
                    out.delete()
                    videoOut = null
                    throw AvSplitException(AvSplitException.Code.UNSUPPORTED, e)
                }
            }

            try {
                audioMuxer?.start()
                videoMuxer?.start()
            } catch (e: Exception) {
                throw AvSplitException(AvSplitException.Code.MUX_FAILED, e)
            }

            if (audioFormat != null) extractor.selectTrack(audioTrack)
            if (videoFormat != null) extractor.selectTrack(videoTrack)

            val durationUs =
                maxOf(
                    audioFormat?.getLongOrZero(MediaFormat.KEY_DURATION) ?: 0L,
                    videoFormat?.getLongOrZero(MediaFormat.KEY_DURATION) ?: 0L,
                )
            val maxInput =
                maxOf(
                    audioFormat?.getLongOrZero(MediaFormat.KEY_MAX_INPUT_SIZE) ?: 0L,
                    videoFormat?.getLongOrZero(MediaFormat.KEY_MAX_INPUT_SIZE) ?: 0L,
                )
            val initialCapacity =
                maxInput
                    .coerceIn(DEFAULT_BUFFER_SIZE.toLong(), MAX_BUFFER_SIZE.toLong())
                    .toInt()
            var buffer: ByteBuffer = ByteBuffer.allocateDirect(initialCapacity)
            val info = MediaCodec.BufferInfo()
            var audioSamples = 0
            var videoSamples = 0
            var lastPercent = -1

            while (true) {
                if (isCancelled()) {
                    throw AvSplitException(AvSplitException.Code.CANCELLED)
                }
                var sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                if (sampleSize > buffer.capacity()) {
                    val bigger = (sampleSize + 4096).coerceAtMost(MAX_BUFFER_SIZE)
                    if (bigger <= buffer.capacity()) {
                        throw AvSplitException(AvSplitException.Code.MUX_FAILED)
                    }
                    buffer = ByteBuffer.allocateDirect(bigger)
                    sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                }
                val trackIndex = extractor.sampleTrackIndex
                val timeUs = extractor.sampleTime
                val flags = extractor.sampleFlags
                info.set(0, sampleSize, timeUs, flags)
                buffer.position(0)
                buffer.limit(sampleSize)

                val activeAudioMuxer = audioMuxer
                val activeVideoMuxer = videoMuxer
                if (activeAudioMuxer != null && trackIndex == audioTrack) {
                    activeAudioMuxer.writeSampleData(audioMuxTrack, buffer, info)
                    audioSamples++
                } else if (activeVideoMuxer != null && trackIndex == videoTrack) {
                    activeVideoMuxer.writeSampleData(videoMuxTrack, buffer, info)
                    videoSamples++
                }
                extractor.advance()

                if (durationUs > 0 && timeUs >= 0) {
                    val percent = ((timeUs * 100L) / durationUs).toInt().coerceIn(0, 99)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        onProgress(percent)
                    }
                }
            }

            if (isCancelled()) {
                throw AvSplitException(AvSplitException.Code.CANCELLED)
            }
            val finishedAudioMuxer = audioMuxer
            if (finishedAudioMuxer != null) {
                if (audioSamples <= 0) {
                    throw AvSplitException(AvSplitException.Code.NO_AUDIO_TRACK)
                }
                finishedAudioMuxer.stop()
                finishedAudioMuxer.release()
                audioMuxer = null
            }
            val finishedVideoMuxer = videoMuxer
            if (finishedVideoMuxer != null) {
                if (videoSamples <= 0) {
                    throw AvSplitException(AvSplitException.Code.NO_VIDEO_TRACK)
                }
                finishedVideoMuxer.stop()
                finishedVideoMuxer.release()
                videoMuxer = null
            }
            onProgress(100)
            return Result(audioOut, videoOut)
        } catch (e: AvSplitException) {
            cleanup()
            throw e
        } catch (e: IOException) {
            cleanup()
            throw AvSplitException(AvSplitException.Code.IO_ERROR, e)
        } catch (e: Exception) {
            cleanup()
            throw AvSplitException(AvSplitException.Code.MUX_FAILED, e)
        } finally {
            try {
                audioMuxer?.release()
            } catch (_: Exception) {}
            try {
                videoMuxer?.release()
            } catch (_: Exception) {}
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }

    private fun MediaFormat.getLongOrZero(key: String): Long =
        try {
            if (containsKey(key)) getLong(key) else 0L
        } catch (_: Exception) {
            0L
        }
}
