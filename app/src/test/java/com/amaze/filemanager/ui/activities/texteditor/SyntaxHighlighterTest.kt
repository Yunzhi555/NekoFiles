package com.amaze.filemanager.ui.activities.texteditor

import android.graphics.Color
import android.text.SpannableStringBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class SyntaxHighlighterTest {
    private val palette =
        SyntaxPalette(
            keyword = Color.BLUE,
            string = Color.GREEN,
            comment = Color.GRAY,
            number = Color.RED,
            tag = Color.MAGENTA,
        )

    @Test
    fun detectsLanguageByExtension() {
        assertEquals(SyntaxLanguage.KOTLIN, SyntaxHighlighter.detect("Main.kt"))
        assertEquals(SyntaxLanguage.JAVA, SyntaxHighlighter.detect("App.java"))
        assertEquals(SyntaxLanguage.XML, SyntaxHighlighter.detect("layout.xml"))
        assertEquals(SyntaxLanguage.JSON, SyntaxHighlighter.detect("data.json"))
        assertEquals(SyntaxLanguage.MARKDOWN, SyntaxHighlighter.detect("README.md"))
        assertEquals(SyntaxLanguage.PLAIN, SyntaxHighlighter.detect("notes.unknown"))
    }

    @Test
    fun highlightsKotlinKeywordsStringsCommentsAndNumbers() {
        val code = "fun main() {\n  val s = \"hello // not comment\" // real\n  return 42\n}"
        val tokens = SyntaxHighlighter.tokens(code, SyntaxLanguage.KOTLIN)
        val keywordTexts = tokens.filter { it.kind == SyntaxTokenKind.KEYWORD }.map { code.substring(it.start, it.end) }
        assertTrue(keywordTexts.containsAll(listOf("fun", "val", "return")))
        val strings = tokens.filter { it.kind == SyntaxTokenKind.STRING }.map { code.substring(it.start, it.end) }
        assertEquals(listOf("\"hello // not comment\""), strings)
        val comments = tokens.filter { it.kind == SyntaxTokenKind.COMMENT }.map { code.substring(it.start, it.end) }
        assertEquals(listOf("// real"), comments)
        val numbers = tokens.filter { it.kind == SyntaxTokenKind.NUMBER }.map { code.substring(it.start, it.end) }
        assertEquals(listOf("42"), numbers)
    }

    @Test
    fun highlightsXmlTagsAttributesAndStrings() {
        val xml = "<LinearLayout android:id=\"@+id/root\">\n<TextView text=\"hi\" />\n</LinearLayout>"
        val tokens = SyntaxHighlighter.tokens(xml, SyntaxLanguage.XML)
        val tags = tokens.filter { it.kind == SyntaxTokenKind.TAG }.map { xml.substring(it.start, it.end) }
        assertTrue(tags.contains("LinearLayout"))
        assertTrue(tags.contains("TextView"))
        val attrs = tokens.filter { it.kind == SyntaxTokenKind.KEYWORD }.map { xml.substring(it.start, it.end) }
        assertTrue(attrs.contains("android:id"))
        val strings = tokens.filter { it.kind == SyntaxTokenKind.STRING }.map { xml.substring(it.start, it.end) }
        assertTrue(strings.contains("\"@+id/root\""))
    }

    @Test
    fun highlightsMarkdownHeadingsAndCode() {
        val md = "# Title\nSome `code` here\n- item"
        val tokens = SyntaxHighlighter.tokens(md, SyntaxLanguage.MARKDOWN)
        val tags = tokens.filter { it.kind == SyntaxTokenKind.TAG }.map { md.substring(it.start, it.end) }
        assertTrue(tags.contains("# Title"))
        val strings = tokens.filter { it.kind == SyntaxTokenKind.STRING }.map { md.substring(it.start, it.end) }
        assertTrue(strings.contains("`code`"))
    }

    @Test
    fun applyAddsColorSpansAndCanReplaceThem() {
        val editable = SpannableStringBuilder("val x = 1")
        val applied = SyntaxHighlighter.apply(editable, SyntaxLanguage.KOTLIN, palette)
        assertEquals(2, applied)
        val spans = editable.getSpans(0, editable.length, SyntaxColorSpan::class.java)
        assertEquals(2, spans.size)
        // Re-applying replaces old spans instead of accumulating them.
        SyntaxHighlighter.apply(editable, SyntaxLanguage.KOTLIN, palette)
        assertEquals(2, editable.getSpans(0, editable.length, SyntaxColorSpan::class.java).size)
    }
}
