package com.pocketcode.app.editor

import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandleResult
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.SymbolPairMatch

/**
 * Sora [SimpleAnalyzeManager] that turns [LineTokenizer] output into spans.
 * Runs on Sora's background analyze thread; cancellation is checked every 64 lines.
 */
class SyntaxAnalyzeManager(private val kind: String) : SimpleAnalyzeManager<Void?>() {
    override fun analyze(text: StringBuilder, delegate: Delegate<Void?>): Styles {
        val builder = MappedSpans.Builder(64)
        val scanner = LineTokenizer(kind)
        val normalStyle = plainStyle()
        val length = text.length
        var lineStart = 0
        var lineIndex = 0
        while (true) {
            if (lineIndex and 63 == 0 && delegate.isCancelled) break
            var lineEnd = lineStart
            while (lineEnd < length && text[lineEnd] != '\n') lineEnd++
            var contentEnd = lineEnd
            if (contentEnd > lineStart && text[contentEnd - 1] == '\r') contentEnd--
            val line = text.substring(lineStart, contentEnd)
            val tokens = scanner.tokenizeLine(line)
            var cursor = 0
            for (token in tokens) {
                val start = token.start.coerceIn(0, line.length)
                val end = token.end.coerceIn(start, line.length)
                if (end <= start) continue
                if (start > cursor) {
                    builder.addIfNeeded(lineIndex, cursor, normalStyle)
                }
                builder.addIfNeeded(lineIndex, start, styleFor(token.type))
                cursor = end
            }
            if (cursor < line.length || cursor == 0) {
                builder.addIfNeeded(lineIndex, cursor, normalStyle)
            }
            lineIndex++
            if (lineEnd >= length) break
            lineStart = lineEnd + 1
        }
        if (lineIndex == 0) {
            builder.addIfNeeded(0, 0, normalStyle)
            builder.determine(0)
        } else {
            builder.determine(lineIndex - 1)
        }
        builder.addNormalIfNull()
        return Styles(builder.build())
    }

    companion object {
        fun plainStyle(): Long = TextStyle.makeStyle(TokenColorIds.TEXT_NORMAL)

        fun styleFor(type: TokenType): Long = when (type) {
            TokenType.PLAIN -> plainStyle()
            TokenType.KEYWORD -> TextStyle.makeStyle(TokenColorIds.KEYWORD) or TextStyle.BOLD_BIT
            TokenType.STRING -> TextStyle.makeStyle(TokenColorIds.STRING)
            TokenType.NUMBER -> TextStyle.makeStyle(TokenColorIds.NUMBER)
            TokenType.COMMENT -> TextStyle.makeStyle(TokenColorIds.COMMENT) or TextStyle.ITALICS_BIT
            TokenType.FUNCTION -> TextStyle.makeStyle(TokenColorIds.FUNCTION_NAME)
            TokenType.TYPE -> TextStyle.makeStyle(TokenColorIds.TYPE)
            TokenType.TAG -> TextStyle.makeStyle(TokenColorIds.HTML_TAG)
            TokenType.ATTRIBUTE -> TextStyle.makeStyle(TokenColorIds.ATTRIBUTE_NAME)
            TokenType.OPERATOR -> TextStyle.makeStyle(TokenColorIds.OPERATOR)
            TokenType.PROPERTY -> TextStyle.makeStyle(TokenColorIds.PROPERTY)
            TokenType.HEADING -> TextStyle.makeStyle(TokenColorIds.HEADING) or TextStyle.BOLD_BIT
            TokenType.LINK -> TextStyle.makeStyle(TokenColorIds.LINK)
            TokenType.META -> TextStyle.makeStyle(TokenColorIds.META)
            TokenType.ANNOTATION -> TextStyle.makeStyle(TokenColorIds.ANNOTATION)
        }
    }
}

/** Sora [EmptyLanguage] implementation backed by [SyntaxAnalyzeManager] and [AutoIndent]. */
class PocketLanguage(
    val highlightKind: String,
    @Volatile var tabSize: Int = 4,
) : EmptyLanguage() {
    private val manager = SyntaxAnalyzeManager(highlightKind)
    private val pairs: SymbolPairMatch by lazy { buildPairs(highlightKind) }
    private val enterHandlers: Array<NewlineHandler> by lazy {
        if (highlightKind == "txt" || highlightKind == "md") {
            emptyArray()
        } else {
            arrayOf(PairNewlineHandler(highlightKind))
        }
    }

    override fun getAnalyzeManager(): AnalyzeManager = manager

    override fun getSymbolPairs(): SymbolPairMatch = pairs

    override fun getIndentAdvance(content: ContentReference, line: Int, column: Int): Int {
        if (line < 0 || line >= content.lineCount) return 0
        val raw = content.getLine(line)
        val before = raw.substring(0, column.coerceIn(0, raw.length))
        return AutoIndent.indentAdvance(highlightKind, before, tabSize.coerceAtLeast(1))
    }

    override fun getNewlineHandlers(): Array<NewlineHandler> = enterHandlers

    override fun useTab(): Boolean = false

    override fun destroy() {
        manager.destroy()
    }

    private class PairNewlineHandler(private val kind: String) : NewlineHandler {
        override fun matchesRequirement(text: Content, position: CharPosition, style: Styles?): Boolean {
            val line = text.getLine(position.line)
            val col = position.column.coerceIn(0, line.length)
            return AutoIndent.isBetweenAutoIndentPair(kind, line.substring(0, col), line.substring(col))
        }

        override fun handleNewline(
            text: Content,
            position: CharPosition,
            style: Styles?,
            tabSize: Int,
        ): NewlineHandleResult {
            val line = text.getLine(position.line)
            val baseIndent = AutoIndent.leadingWhitespace(line)
            val innerIndent = baseIndent + " ".repeat(tabSize.coerceAtLeast(1))
            val insert = "\n$innerIndent\n$baseIndent"
            return NewlineHandleResult(insert, baseIndent.length + 1)
        }
    }

    companion object {
        fun buildPairs(kind: String): SymbolPairMatch {
            val match = SymbolPairMatch()
            if (kind == "txt" || kind == "md") return match
            match.putPair('(', SymbolPairMatch.SymbolPair("(", ")"))
            match.putPair('[', SymbolPairMatch.SymbolPair("[", "]"))
            match.putPair('{', SymbolPairMatch.SymbolPair("{", "}"))
            if (kind != "json" && kind != "form") {
                match.putPair('"', SymbolPairMatch.SymbolPair("\"", "\""))
                match.putPair('\'', SymbolPairMatch.SymbolPair("'", "'"))
            }
            if (kind == "html" || kind == "xml") {
                match.putPair('<', SymbolPairMatch.SymbolPair("<", ">"))
            }
            return match
        }
    }
}

/** Pure JVM-testable auto-indent rules covering every language in [Languages]. */
object AutoIndent {
    private val HTML_VOID_TAGS = setOf(
        "area", "base", "br", "col", "embed", "hr", "img",
        "input", "link", "meta", "param", "source", "track", "wbr",
    )
    private val OPEN_TAG_AT_END = Regex("""<([A-Za-z][A-Za-z0-9:._-]*)(?:\s[^<>]*)?>$""")
    private val CLOSE_TAG_AT_START = Regex("""^</([A-Za-z][A-Za-z0-9:._-]*)\s*>""")
    private val CASE_LABEL = Regex("""^(?:case\b.*|default)\s*:$""")
    private val SQL_BLOCK_END = Regex("""\b(?:BEGIN|THEN|ELSE|CASE)$""", RegexOption.IGNORE_CASE)
    private val LUA_BLOCK_END = Regex("""(?:\b(?:then|do|else|repeat)|function\s*[A-Za-z0-9_.:]*\s*\([^)]*\))$""")

    fun leadingWhitespace(line: CharSequence): String {
        var i = 0
        while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
        return line.subSequence(0, i).toString()
    }

    /** Returns how many extra columns (spaces) to add after [lineBeforeCursor] on Enter. */
    fun indentAdvance(kind: String, lineBeforeCursor: String, tabSize: Int): Int {
        if (tabSize <= 0 || kind == "txt" || kind == "md") return 0
        val code = stripTrailingLineComment(kind, lineBeforeCursor).trim()
        if (code.isEmpty()) return 0
        val shouldIndent = when (kind) {
            "py" -> code.endsWith(":") || endsWithOpenBracket(code)
            "yaml" -> code.endsWith(":") || code == "-" || code.endsWith(" -") ||
                code.endsWith("|") || code.endsWith(">") ||
                code.endsWith("|-") || code.endsWith(">-") ||
                code.endsWith("|+") || code.endsWith(">+") ||
                endsWithOpenBracket(code)
            "html" -> endsWithOpeningTag(code, skipHtmlVoid = true) || endsWithOpenBracket(code)
            "xml" -> endsWithOpeningTag(code, skipHtmlVoid = false)
            "sql" -> code.endsWith("(") || SQL_BLOCK_END.containsMatchIn(code)
            "lua" -> code.endsWith("{") || code.endsWith("(") || LUA_BLOCK_END.containsMatchIn(code)
            "js" -> endsWithOpenBracket(code) || CASE_LABEL.matches(code) ||
                endsWithOpeningTag(code, skipHtmlVoid = true)
            "java", "kt", "cpp", "cs", "rs", "go", "php" ->
                endsWithOpenBracket(code) || CASE_LABEL.matches(code)
            "css", "json", "form" -> endsWithOpenBracket(code)
            else -> endsWithOpenBracket(code)
        }
        return if (shouldIndent) tabSize else 0
    }

    /** True when the cursor sits directly between `{|}`, `[|]`, `(|)`, or `<tag>|</tag>`. */
    fun isBetweenAutoIndentPair(kind: String, beforeCursor: String, afterCursor: String): Boolean {
        if (kind == "txt" || kind == "md") return false
        val before = beforeCursor.trimEnd()
        val after = afterCursor.trimStart()
        if (before.isEmpty() || after.isEmpty()) return false
        val last = before.last()
        val first = after.first()
        if ((last == '{' && first == '}') ||
            (last == '[' && first == ']') ||
            (last == '(' && first == ')')
        ) {
            return true
        }
        if (kind == "html" || kind == "xml" || kind == "js") {
            val openMatch = OPEN_TAG_AT_END.find(before) ?: return false
            val closeMatch = CLOSE_TAG_AT_START.find(after) ?: return false
            val openName = openMatch.groupValues[1]
            val closeName = closeMatch.groupValues[1]
            if (before.endsWith("/>")) return false
            return openName.equals(closeName, ignoreCase = kind == "html")
        }
        return false
    }

    private fun endsWithOpenBracket(code: String): Boolean {
        val last = code.last()
        return last == '{' || last == '[' || last == '('
    }

    private fun endsWithOpeningTag(code: String, skipHtmlVoid: Boolean): Boolean {
        if (code.endsWith("/>") || code.endsWith("-->") || code.endsWith("?>")) return false
        val match = OPEN_TAG_AT_END.find(code) ?: return false
        val tag = match.groupValues[1].lowercase()
        if (skipHtmlVoid && tag in HTML_VOID_TAGS) return false
        return true
    }

    private fun stripTrailingLineComment(kind: String, line: String): String {
        val marker = when (kind) {
            "py", "yaml" -> "#"
            "sql", "lua" -> "--"
            "js", "java", "kt", "cpp", "cs", "rs", "go", "php", "css" -> "//"
            else -> return line
        }
        var quote: Char? = null
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (quote != null) {
                if (ch == '\\' && i + 1 < line.length) {
                    i += 2
                    continue
                }
                if (ch == quote) quote = null
            } else {
                if (ch == '"' || ch == '\'' || (kind == "js" && ch == '`')) {
                    quote = ch
                } else if (line.startsWith(marker, i)) {
                    return line.substring(0, i)
                }
            }
            i++
        }
        return line
    }
}
