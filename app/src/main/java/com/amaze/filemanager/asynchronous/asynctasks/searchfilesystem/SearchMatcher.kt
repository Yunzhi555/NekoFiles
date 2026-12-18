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

import java.util.Locale
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/** A content match found inside an extracted text snippet. */
data class ContentMatch(val snippet: String, val range: IntRange)

/** Shared name/content matcher honoring regex, case sensitivity and whole-word options. */
object SearchMatcher {

    fun nameMatch(name: String, query: String, options: SearchFilterOptions): IntRange? {
        if (query.isEmpty()) return null
        if (options.regex) {
            val pattern = compileRegex(query, options.caseSensitive) ?: return null
            val matcher = pattern.matcher(name)
            while (matcher.find()) {
                val start = matcher.start()
                val end = matcher.end()
                if (end > start && (!options.wholeWord || isWholeWord(name, start, end))) {
                    return start until end
                }
                if (matcher.start() == matcher.end() && matcher.end() >= name.length) break
            }
            return null
        }
        val haystack = if (options.caseSensitive) name else name.lowercase(Locale.ROOT)
        val needle = if (options.caseSensitive) query else query.lowercase(Locale.ROOT)
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            val end = index + needle.length
            if (!options.wholeWord || isWholeWord(name, index, end)) {
                return index until end
            }
            index = haystack.indexOf(needle, index + 1)
        }
        return null
    }

    fun contentMatch(
        content: String,
        query: String,
        options: SearchFilterOptions,
        snippetRadius: Int = 48,
    ): ContentMatch? {
        if (content.isEmpty() || query.isEmpty()) return null
        val range =
            if (options.regex) {
                val pattern = compileRegex(query, options.caseSensitive) ?: return null
                val matcher = pattern.matcher(content)
                var found: IntRange? = null
                while (matcher.find()) {
                    if (matcher.end() > matcher.start() &&
                        (!options.wholeWord || isWholeWord(content, matcher.start(), matcher.end()))
                    ) {
                        found = matcher.start() until matcher.end()
                        break
                    }
                    if (matcher.start() == matcher.end() && matcher.end() >= content.length) break
                }
                found
            } else {
                nameMatch(content, query, options)
            }
        if (range == null) return null
        var start = (range.first - snippetRadius).coerceAtLeast(0)
        var end = (range.last + 1 + snippetRadius).coerceAtMost(content.length)
        // Trim to avoid cutting surrogate pairs.
        if (start > 0 && Character.isLowSurrogate(content[start])) start--
        if (end < content.length && Character.isLowSurrogate(content[end])) end++
        var snippet = content.substring(start, end).replace('\n', ' ').replace('\r', ' ')
        val prefix = if (range.first - start > 0) "…" else ""
        val suffix = if (end > range.last + 1) "…" else ""
        snippet = prefix + snippet + suffix
        val offset = prefix.length
        return ContentMatch(snippet, (range.first - start + offset) until (range.last - start + 1 + offset))
    }

    fun compileRegex(query: String, caseSensitive: Boolean): Pattern? {
        var flags = Pattern.UNICODE_CASE
        if (!caseSensitive) flags = flags or Pattern.CASE_INSENSITIVE
        return try {
            Pattern.compile(query, flags)
        } catch (e: PatternSyntaxException) {
            null
        }
    }

    fun isRegexValid(query: String): Boolean {
        if (query.isEmpty()) return true
        return try {
            Pattern.compile(query)
            true
        } catch (e: PatternSyntaxException) {
            false
        }
    }

    private fun isWholeWord(text: String, start: Int, end: Int): Boolean {
        val beforeOk = start <= 0 || !isWordChar(text[start - 1])
        val afterOk = end >= text.length || !isWordChar(text[end])
        return beforeOk && afterOk
    }

    private fun isWordChar(c: Char): Boolean = Character.isLetterOrDigit(c) || c == '_'
}
