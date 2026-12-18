/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.activities.texteditor

import android.text.Editable
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import java.util.Locale

enum class SyntaxLanguage {
    PLAIN,
    KOTLIN,
    JAVA,
    XML,
    JSON,
    JAVASCRIPT,
    PYTHON,
    MARKDOWN,
    SHELL,
    CSS,
    SQL,
    PROPERTIES,
}

enum class SyntaxTokenKind {
    KEYWORD,
    STRING,
    COMMENT,
    NUMBER,
    TAG,
}

data class SyntaxToken(val start: Int, val end: Int, val kind: SyntaxTokenKind)

data class SyntaxPalette(
    val keyword: Int,
    val string: Int,
    val comment: Int,
    val number: Int,
    val tag: Int,
) {
    fun colorFor(kind: SyntaxTokenKind): Int =
        when (kind) {
            SyntaxTokenKind.KEYWORD -> keyword
            SyntaxTokenKind.STRING -> string
            SyntaxTokenKind.COMMENT -> comment
            SyntaxTokenKind.NUMBER -> number
            SyntaxTokenKind.TAG -> tag
        }
}

/** Marker span so syntax colors can be cleared without touching search highlight spans. */
class SyntaxColorSpan(color: Int) : ForegroundColorSpan(color)

/** Lightweight regex based syntax highlighter for the built-in text editor. */
object SyntaxHighlighter {
    private const val MAX_LENGTH = 240_000
    private const val MAX_SPANS = 8000

    @JvmStatic
    fun detect(fileName: String?): SyntaxLanguage {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT) ?: return SyntaxLanguage.PLAIN
        return when (ext) {
            "kt", "kts" -> SyntaxLanguage.KOTLIN
            "java" -> SyntaxLanguage.JAVA
            "xml", "html", "htm", "svg", "xhtml" -> SyntaxLanguage.XML
            "json" -> SyntaxLanguage.JSON
            "js", "mjs", "cjs", "ts", "tsx", "jsx" -> SyntaxLanguage.JAVASCRIPT
            "py", "pyw" -> SyntaxLanguage.PYTHON
            "md", "markdown" -> SyntaxLanguage.MARKDOWN
            "sh", "bash", "zsh", "ksh" -> SyntaxLanguage.SHELL
            "css", "scss", "less" -> SyntaxLanguage.CSS
            "sql" -> SyntaxLanguage.SQL
            "properties", "ini", "cfg", "conf", "env" -> SyntaxLanguage.PROPERTIES
            else -> SyntaxLanguage.PLAIN
        }
    }

    @JvmStatic
    fun apply(editable: Editable, language: SyntaxLanguage, palette: SyntaxPalette): Int {
        val existing = editable.getSpans(0, editable.length, SyntaxColorSpan::class.java)
        for (span in existing) editable.removeSpan(span)
        if (language == SyntaxLanguage.PLAIN || editable.length > MAX_LENGTH) return 0
        val text = editable.toString()
        val tokens = tokens(text, language)
        var applied = 0
        for (token in tokens) {
            if (applied >= MAX_SPANS) break
            if (token.start < 0 || token.end > editable.length || token.end <= token.start) continue
            editable.setSpan(
                SyntaxColorSpan(palette.colorFor(token.kind)),
                token.start,
                token.end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            applied++
        }
        return applied
    }

    @JvmStatic
    fun tokens(text: String, language: SyntaxLanguage): List<SyntaxToken> {
        if (text.isEmpty() || language == SyntaxLanguage.PLAIN) return emptyList()
        return when (language) {
            SyntaxLanguage.KOTLIN,
            SyntaxLanguage.JAVA,
            SyntaxLanguage.JAVASCRIPT,
            SyntaxLanguage.CSS,
            SyntaxLanguage.SQL -> cLikeTokens(text, language)
            SyntaxLanguage.PYTHON,
            SyntaxLanguage.SHELL -> hashCommentTokens(text, language)
            SyntaxLanguage.XML ->
                collect(
                    text,
                    XML_PATTERN,
                    listOf(
                        "comment" to SyntaxTokenKind.COMMENT,
                        "str" to SyntaxTokenKind.STRING,
                        "tag" to SyntaxTokenKind.TAG,
                        "attr" to SyntaxTokenKind.KEYWORD,
                        "num" to SyntaxTokenKind.NUMBER,
                    ),
                )
            SyntaxLanguage.JSON ->
                collect(
                    text,
                    JSON_PATTERN,
                    listOf(
                        "key" to SyntaxTokenKind.TAG,
                        "str" to SyntaxTokenKind.STRING,
                        "num" to SyntaxTokenKind.NUMBER,
                        "kw" to SyntaxTokenKind.KEYWORD,
                    ),
                )
            SyntaxLanguage.MARKDOWN ->
                collect(
                    text,
                    MARKDOWN_PATTERN,
                    listOf(
                        "str" to SyntaxTokenKind.STRING,
                        "tag" to SyntaxTokenKind.TAG,
                        "kw" to SyntaxTokenKind.KEYWORD,
                        "comment" to SyntaxTokenKind.COMMENT,
                    ),
                )
            SyntaxLanguage.PROPERTIES ->
                collect(
                    text,
                    PROPERTIES_PATTERN,
                    listOf(
                        "comment" to SyntaxTokenKind.COMMENT,
                        "key" to SyntaxTokenKind.TAG,
                        "num" to SyntaxTokenKind.NUMBER,
                    ),
                )
            SyntaxLanguage.PLAIN -> emptyList()
        }
    }

    private val KEYWORDS: Map<SyntaxLanguage, List<String>> =
        mapOf(
            SyntaxLanguage.KOTLIN to
                listOf(
                    "package", "import", "class", "interface", "object", "fun", "val", "var", "if",
                    "else", "when", "for", "while", "do", "return", "break", "continue", "try", "catch",
                    "finally", "throw", "is", "as", "in", "out", "null", "true", "false", "this", "super",
                    "override", "private", "public", "protected", "internal", "open", "sealed", "data",
                    "companion", "suspend", "lateinit", "const", "enum", "typealias", "constructor", "init",
                    "by", "where",
                ),
            SyntaxLanguage.JAVA to
                listOf(
                    "public", "private", "protected", "static", "final", "abstract", "synchronized",
                    "volatile", "transient", "native", "class", "interface", "enum", "extends", "implements",
                    "new", "return", "if", "else", "for", "while", "do", "switch", "case", "default",
                    "break", "continue", "try", "catch", "finally", "throw", "throws", "import", "package",
                    "void", "int", "long", "short", "byte", "double", "float", "boolean", "char", "true",
                    "false", "null", "this", "super", "instanceof", "assert",
                ),
            SyntaxLanguage.JAVASCRIPT to
                listOf(
                    "var", "let", "const", "function", "return", "if", "else", "for", "while", "do",
                    "switch", "case", "default", "break", "continue", "new", "typeof", "instanceof", "this",
                    "null", "undefined", "true", "false", "import", "export", "class", "extends", "async",
                    "await", "try", "catch", "finally", "throw", "delete", "in", "of", "yield",
                ),
            SyntaxLanguage.CSS to
                listOf("important", "media", "import", "keyframes", "font-face", "supports", "root"),
            SyntaxLanguage.SQL to
                listOf(
                    "select", "from", "where", "insert", "into", "values", "update", "set", "delete",
                    "create", "table", "drop", "alter", "index", "join", "left", "right", "inner", "outer",
                    "on", "and", "or", "not", "null", "order", "by", "group", "having", "limit", "offset",
                    "as", "distinct", "union", "primary", "key", "foreign", "references", "default", "if",
                    "exists", "like",
                ),
            SyntaxLanguage.PYTHON to
                listOf(
                    "def", "class", "import", "from", "as", "if", "elif", "else", "for", "while", "return",
                    "break", "continue", "try", "except", "finally", "raise", "with", "yield", "lambda",
                    "None", "True", "False", "and", "or", "not", "in", "is", "pass", "global", "nonlocal",
                    "assert", "async", "await", "del",
                ),
            SyntaxLanguage.SHELL to
                listOf(
                    "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "case", "esac",
                    "function", "echo", "export", "local", "return", "exit", "source", "read", "set",
                    "unset",
                ),
        )

    private fun keywordPattern(language: SyntaxLanguage): String =
        (KEYWORDS[language] ?: emptyList()).joinToString("|") { Regex.escape(it) }

    private fun cLikeTokens(text: String, language: SyntaxLanguage): List<SyntaxToken> {
        val comment =
            if (language == SyntaxLanguage.SQL) {
                "(?<comment>/\\*[\\s\\S]*?(?:\\*/|\\z)|--[^\\n]*)"
            } else {
                "(?<comment>/\\*[\\s\\S]*?(?:\\*/|\\z)|//[^\\n]*)"
            }
        val stringPattern =
            if (language == SyntaxLanguage.KOTLIN || language == SyntaxLanguage.JAVASCRIPT) {
                "\\x22\\x22\\x22[\\s\\S]*?(?:\\x22\\x22\\x22|\\z)|" +
                    "\\x22(?:\\\\.|[^\\x22\\\\\\n])*\\x22|" +
                    "\\x27(?:\\\\.|[^\\x27\\\\\\n])*\\x27"
            } else {
                "\\x22(?:\\\\.|[^\\x22\\\\\\n])*\\x22|" +
                    "\\x27(?:\\\\.|[^\\x27\\\\\\n])*\\x27"
            }
        val numberPattern =
            if (language == SyntaxLanguage.CSS) {
                "-?\\b\\d+(?:\\.\\d+)?(?:px|em|rem|%|vh|vw|s|ms|deg)?\\b|-?#[0-9a-fA-F]{3,8}\\b"
            } else {
                "\\b0[xX][0-9a-fA-F]+\\b|\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?[fFdDlL]?\\b"
            }
        val kw = keywordPattern(language)
        val patternText =
            comment +
                "|(?<str>" + stringPattern + ")" +
                "|(?<ann>@[A-Za-z_]\\w*)" +
                "|(?<num>" + numberPattern + ")" +
                "|(?<kw>\\b(?:" + kw + ")\\b)"
        val options =
            if (language == SyntaxLanguage.SQL) setOf(RegexOption.IGNORE_CASE) else emptySet()
        return collect(
            text,
            Regex(patternText, options),
            listOf(
                "comment" to SyntaxTokenKind.COMMENT,
                "str" to SyntaxTokenKind.STRING,
                "ann" to SyntaxTokenKind.TAG,
                "num" to SyntaxTokenKind.NUMBER,
                "kw" to SyntaxTokenKind.KEYWORD,
            ),
        )
    }

    private fun hashCommentTokens(text: String, language: SyntaxLanguage): List<SyntaxToken> {
        val triple =
            if (language == SyntaxLanguage.PYTHON) {
                "\\x22\\x22\\x22[\\s\\S]*?(?:\\x22\\x22\\x22|\\z)|\\x27\\x27\\x27[\\s\\S]*?(?:\\x27\\x27\\x27|\\z)|"
            } else {
                ""
            }
        val kw = keywordPattern(language)
        val patternText =
            "(?<comment>#[^\\n]*)" +
                "|(?<str>" + triple +
                "\\x22(?:\\\\.|[^\\x22\\\\\\n])*\\x22|\\x27(?:\\\\.|[^\\x27\\\\\\n])*\\x27)" +
                "|(?<num>\\b\\d+(?:\\.\\d+)?\\b)" +
                "|(?<kw>\\b(?:" + kw + ")\\b)"
        return collect(
            text,
            Regex(patternText),
            listOf(
                "comment" to SyntaxTokenKind.COMMENT,
                "str" to SyntaxTokenKind.STRING,
                "num" to SyntaxTokenKind.NUMBER,
                "kw" to SyntaxTokenKind.KEYWORD,
            ),
        )
    }

    private fun collect(
        text: String,
        pattern: Regex,
        rules: List<Pair<String, SyntaxTokenKind>>,
    ): List<SyntaxToken> {
        val result = ArrayList<SyntaxToken>()
        var matches = 0
        for (match in pattern.findAll(text)) {
            if (matches++ > MAX_SPANS) break
            val range = match.range
            if (range.isEmpty()) continue
            var kind: SyntaxTokenKind? = null
            for ((name, k) in rules) {
                val group = match.groups[name]
                if (group != null && group.range == range) {
                    kind = k
                    break
                }
            }
            if (kind != null) result.add(SyntaxToken(range.first, range.last + 1, kind))
        }
        return result
    }

    private val XML_PATTERN =
        Regex(
            "(?<comment><!--[\\s\\S]*?(?:-->|\\z))" +
                "|(?<str><!\\[CDATA\\[[\\s\\S]*?\\]\\]>|\\x22[^\\x22]*\\x22|\\x27[^\\x27]*\\x27)" +
                "|(?<tag>(?<=</)[A-Za-z_][\\w:.-]*|(?<=<)[A-Za-z_][\\w:.-]*(?=[\\s/>]))" +
                "|(?<attr>[A-Za-z_][\\w:.-]*(?=\\s*=))" +
                "|(?<num>\\b\\d+(?:\\.\\d+)?\\b)",
        )

    private val JSON_PATTERN =
        Regex(
            "(?<key>\\x22(?:\\\\.|[^\\x22\\\\\\n])*\\x22(?=\\s*:))" +
                "|(?<str>\\x22(?:\\\\.|[^\\x22\\\\\\n])*\\x22)" +
                "|(?<num>-?\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?\\b)" +
                "|(?<kw>\\b(?:true|false|null)\\b)",
        )

    private val MARKDOWN_PATTERN =
        Regex(
            "(?<str>```[\\s\\S]*?```|`[^`\\n]+`)" +
                "|(?<tag>^#{1,6}[^\\n]*|\\[[^\\]]*\\]\\([^)]*\\))" +
                "|(?<kw>^\\s*(?:[-*+]|\\d+\\.)\\s|\\*\\*[^*\\n]+\\*\\*)" +
                "|(?<comment>_[^_\\n]+_)",
            RegexOption.MULTILINE,
        )

    private val PROPERTIES_PATTERN =
        Regex(
            "(?<comment>^\\s*[#!][^\\n]*)" +
                "|(?<key>^\\s*[A-Za-z0-9_.\\-]+(?=\\s*[=:]))" +
                "|(?<num>\\b\\d+\\b)",
            RegexOption.MULTILINE,
        )
}
