/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.activities.texteditor

/** Pure text replacement helpers used by the in-app editor's find & replace bar. */
object TextReplacer {
    /** Finds non-overlapping occurrences of [query] in [text]. */
    @JvmStatic
    fun findAll(text: CharSequence, query: String): List<IntRange> {
        if (query.isEmpty() || text.isEmpty()) return emptyList()
        val result = ArrayList<IntRange>()
        var from = 0
        while (from <= text.length - query.length) {
            val index = text.toString().indexOf(query, from)
            if (index < 0) break
            result.add(index until index + query.length)
            from = index + query.length
        }
        return result
    }

    /** Replaces every non-overlapping occurrence; returns the new text and replacement count. */
    @JvmStatic
    fun replaceAll(text: String, query: String, replacement: String): Pair<String, Int> {
        if (query.isEmpty() || text.isEmpty()) return text to 0
        var count = 0
        val builder = StringBuilder(text.length)
        var from = 0
        while (from <= text.length - query.length) {
            val index = text.indexOf(query, from)
            if (index < 0) break
            builder.append(text, from, index)
            builder.append(replacement)
            from = index + query.length
            count++
        }
        if (count == 0) return text to 0
        builder.append(text, from, text.length)
        return builder.toString() to count
    }
}
