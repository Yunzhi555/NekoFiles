/*
 * Copyright (C) 2026 NekoFiles contributors
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Extracts a bounded text preview from small text-like files for content search/index. */
object TextContentExtractor {
    const val MAX_CONTENT_CHARS = 16384
    const val MAX_FILE_BYTES = 262144L

    fun isTextLike(extLower: String): Boolean = extLower in SearchFileType.TEXT_EXTS

    fun extract(path: String, size: Long): String? {
        if (size <= 0 || size > MAX_FILE_BYTES) return null
        val ext = path.substringAfterLast('.', "").lowercase()
        if (ext.isNotEmpty() && !isTextLike(ext)) return null
        return try {
            extract(File(path))
        } catch (t: Throwable) {
            null
        }
    }

    fun extract(file: File): String? {
        if (!file.isFile) return null
        val length = file.length()
        if (length <= 0 || length > MAX_FILE_BYTES) return null
        val ext = file.extension.lowercase()
        if (ext.isNotEmpty() && !isTextLike(ext)) return null
        val bytes =
            try {
                file.readBytes()
            } catch (t: Throwable) {
                return null
            }
        if (bytes.isEmpty()) return null
        if (looksBinary(bytes)) return null
        val decoded = decode(bytes) ?: return null
        val text = decoded.trim()
        if (text.isEmpty()) return null
        return if (text.length > MAX_CONTENT_CHARS) text.substring(0, MAX_CONTENT_CHARS) else text
    }

    private fun looksBinary(bytes: ByteArray): Boolean {
        // UTF-16 BOMs legitimately contain NUL bytes.
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if ((b0 == 0xFE && b1 == 0xFF) || (b0 == 0xFF && b1 == 0xFE)) return false
        }
        val limit = minOf(bytes.size, 8192)
        for (i in 0 until limit) {
            if (bytes[i].toInt() == 0) return true
        }
        return false
    }

    private fun decode(bytes: ByteArray): String? {
        if (bytes.size >= 3 &&
            bytes[0].toInt() == 0xEF &&
            bytes[1].toInt() == 0xBB &&
            bytes[2].toInt() == 0xBF
        ) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0].toInt() == 0xFF && bytes[1].toInt() == 0xFE) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0].toInt() == 0xFE && bytes[1].toInt() == 0xFF) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        }
        strictDecode(bytes, StandardCharsets.UTF_8)?.let {
            return it
        }
        // GB18030 covers GBK/GB2312 content common on Chinese devices.
        try {
            val charset = Charset.forName("GB18030")
            strictDecode(bytes, charset)?.let { return it }
        } catch (t: Throwable) {
            // charset unavailable: fall through
        }
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? {
        return try {
            val decoder =
                charset
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            null
        } catch (t: Throwable) {
            null
        }
    }
}
