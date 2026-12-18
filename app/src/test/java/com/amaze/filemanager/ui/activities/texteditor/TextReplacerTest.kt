package com.amaze.filemanager.ui.activities.texteditor

import org.junit.Assert.assertEquals
import org.junit.Test

class TextReplacerTest {
    @Test
    fun findAllReturnsNonOverlappingRanges() {
        assertEquals(listOf(0..1, 2..3), TextReplacer.findAll("aaaa", "aa"))
        assertEquals(listOf(2..3, 4..5), TextReplacer.findAll("xxabab", "ab"))
        assertEquals(emptyList<IntRange>(), TextReplacer.findAll("abc", ""))
    }

    @Test
    fun replaceAllReplacesEveryOccurrence() {
        val (text, count) = TextReplacer.replaceAll("foo bar foo baz foo", "foo", "qux")
        assertEquals("qux bar qux baz qux", text)
        assertEquals(3, count)
    }

    @Test
    fun replaceAllHandlesEmptyAndMissingQuery() {
        assertEquals("abc" to 0, TextReplacer.replaceAll("abc", "zzz", "x"))
        assertEquals("abc" to 0, TextReplacer.replaceAll("abc", "", "x"))
        val (text, count) = TextReplacer.replaceAll("aaa", "aa", "b")
        assertEquals("ba", text)
        assertEquals(1, count)
    }
}
