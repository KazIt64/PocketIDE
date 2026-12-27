package com.pocketcode.app.editor

private data class CssTok(
    val text: String,
    val spaceBefore: Boolean,
    val newlinesBefore: Int,
    val isComment: Boolean = false,
)

/**
 * Conservative CSS formatter: normalises block indentation and declaration
 * spacing, keeps values/strings/comments intact and aborts on malformed input
 * (unterminated strings/comments/URLs, unbalanced braces).
 */
internal fun formatCss(text: String, opts: CodeFormatter.Options): String =
    CssFormatter(cssTokens(text), opts).format()

private class CssFormatter(
    private val tokens: List<CssTok>,
    private val opts: CodeFormatter.Options,
) {
    private val out = StringBuilder()
    private val contexts = ArrayList<Boolean>() // true = declaration block
    private var depth = 0
    private var parenDepth = 0
    private var prev: CssTok? = null

    fun format(): String {
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            if (!atLineStart() && tok.newlinesBefore > 0 && (tok.isComment || prev?.isComment == true)) {
                newline()
            }
            if (atLineStart() && tok.newlinesBefore >= 2 && out.isNotEmpty() && !out.endsWith("\n\n")) {
                out.append('\n')
            }
            when {
                tok.text == "{" -> {
                    trimSpaces()
                    if (!atLineStart()) space()
                    out.append('{')
                    depth++
                    contexts.add(startsDeclarationBlock(i))
                    newline()
                    prev = tok
                    parenDepth = 0
                }
                tok.text == "}" -> {
                    if (contexts.isEmpty()) throw FormatAbortException()
                    contexts.removeAt(contexts.size - 1)
                    depth--
                    newline()
                    ensureIndent()
                    out.append('}')
                    prev = tok
                    if (i + 1 < tokens.size && tokens[i + 1].text == ";") {
                        out.append(';')
                        i++
                    }
                    if (i + 1 < tokens.size) newline()
                }
                tok.text == ";" -> {
                    trimSpaces()
                    out.append(';')
                    prev = tok
                    if (i + 1 < tokens.size) newline()
                }
                tok.text == ":" -> {
                    trimSpaces()
                    out.append(':')
                    if (isDeclarationColon(i)) space()
                    prev = tok
                }
                tok.text == "," -> {
                    trimSpaces()
                    out.append(',')
                    if (parenDepth > 0 || (!currentIsDecls() || !segmentIsSelector(i))) {
                        if (i + 1 < tokens.size) space()
                    } else if (i + 1 < tokens.size) {
                        newline()
                    }
                    prev = tok
                }
                tok.text == "(" -> {
                    val before = previousBefore(i)
                    val keepSpace = tok.spaceBefore && prev != null && prev!!.text.let { pt ->
                        pt.startsWith("@") || (pt.lowercase() in MEDIA_WORDS && before?.text != ":")
                    }
                    if (atLineStart()) {
                        ensureIndent()
                    } else if (keepSpace) {
                        space()
                    } else {
                        trimSpaces()
                    }
                    out.append('(')
                    parenDepth++
                    prev = tok
                }
                tok.text == ")" -> {
                    if (parenDepth <= 0) throw FormatAbortException()
                    trimSpaces()
                    out.append(')')
                    parenDepth--
                    prev = tok
                }
                tok.text == "*" && !tok.spaceBefore && i + 1 < tokens.size && !tokens[i + 1].spaceBefore -> {
                    if (atLineStart()) ensureIndent() else trimSpaces()
                    out.append('*')
                    prev = tok
                }
                tok.text in SPACED_CSS_OPS -> {
                    if (atLineStart()) {
                        ensureIndent()
                    } else {
                        trimSpaces()
                        space()
                    }
                    out.append(tok.text)
                    if (i + 1 < tokens.size) space()
                    prev = tok
                }
                else -> {
                    if (atLineStart()) {
                        ensureIndent()
                        out.append(tok.text)
                    } else {
                        val p = prev
                        val glue = p != null && (p.text == "(" || tok.text == ")" || p.text == ":")
                        if (tok.spaceBefore && !glue) space()
                        out.append(tok.text)
                    }
                    prev = tok
                }
            }
            i++
        }
        if (contexts.isNotEmpty() || parenDepth != 0) throw FormatAbortException()
        return out.toString().trimEnd()
    }

    private fun atLineStart(): Boolean = out.isEmpty() || out.last() == '\n'

    private fun ensureIndent() {
        if (atLineStart()) repeat(depth) { out.append(opts.indent) }
    }

    private fun space() {
        if (!atLineStart() && out.last() != ' ' && out.last() != '\n') out.append(' ')
    }

    private fun trimSpaces() {
        while (out.isNotEmpty() && (out.last() == ' ' || out.last() == '\t')) out.setLength(out.length - 1)
    }

    private fun newline() {
        trimSpaces()
        if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
    }

    private fun currentIsDecls(): Boolean = contexts.lastOrNull() ?: false

    private fun previousBefore(index: Int): CssTok? =
        if (index >= 2) tokens[index - 2] else null

    private fun segmentStart(index: Int): Int {
        var j = index - 1
        while (j >= 0) {
            val t = tokens[j].text
            if (t == "{" || t == "}" || t == ";") return j + 1
            j--
        }
        return 0
    }

    private fun startsDeclarationBlock(braceIndex: Int): Boolean {
        val start = segmentStart(braceIndex)
        val first = tokens.subList(start, braceIndex).firstOrNull { !it.isComment } ?: return true
        val parentIsDecls = currentIsDecls()
        if (!parentIsDecls) {
            val name = first.text.lowercase()
            val container = name.startsWith("@") &&
                (name in CONTAINER_AT_RULES || name.endsWith("keyframes"))
            return !container
        }
        return true
    }

    /**
     * In a declaration block, tokens before a nested `{` are a nested selector
     * list (CSS nesting); otherwise the colon separates property and value.
     */
    private fun segmentIsSelector(colonIndex: Int): Boolean {
        if (!currentIsDecls()) return true
        var parens = 0
        var j = colonIndex + 1
        while (j < tokens.size) {
            when (tokens[j].text) {
                "(" -> parens++
                ")" -> parens = (parens - 1).coerceAtLeast(0)
                "{" -> if (parens == 0) return true
                ";" -> if (parens == 0) return false
                "}" -> if (parens == 0) return false
            }
            j++
        }
        return false
    }

    private fun isDeclarationColon(index: Int): Boolean {
        if (parenDepth > 0) return isFeatureColon(index)
        if (!currentIsDecls()) return false
        return !segmentIsSelector(index)
    }

    /** `(min-width: 600px)` in an at-rule prelude, but not `selector(a:hover)`. */
    private fun isFeatureColon(index: Int): Boolean {
        var depth = 0
        var open = -1
        var j = index - 1
        while (j >= 0) {
            when (tokens[j].text) {
                ")" -> depth++
                "(" -> if (depth == 0) {
                    open = j
                    j = -1
                    continue
                } else {
                    depth--
                }
            }
            j--
        }
        if (open <= 0) return false
        val before = tokens[open - 1].text.lowercase()
        if (!before.startsWith("@") && before !in MEDIA_WORDS) return false
        var featureTokens = 0
        for (k in open + 1 until index) {
            if (!tokens[k].isComment) featureTokens++
        }
        return featureTokens == 1
    }

    private companion object {
        val MEDIA_WORDS = setOf("and", "or", "not", "only")
        val SPACED_CSS_OPS = setOf(">", "<", ">=", "<=", "+", "~", "*", "/", "=")
        val CONTAINER_AT_RULES = setOf(
            "@media", "@supports", "@layer", "@container", "@document", "@scope",
            "@starting-style", "@keyframes", "@-webkit-keyframes", "@-moz-keyframes",
        )
    }
}

private fun cssTokens(src: String): List<CssTok> {
    val out = ArrayList<CssTok>()
    var i = 0
    while (i < src.length) {
        var nl = 0
        var sp = false
        val wsStart = i
        while (i < src.length && src[i].isWhitespace()) {
            if (src[i] == '\n') nl++ else sp = true
            i++
        }
        if (i >= src.length) break
        if (i > wsStart) sp = true
        val start = i
        val c = src[i]
        if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
            val end = src.indexOf("*/", i + 2)
            if (end < 0) throw FormatAbortException()
            i = end + 2
            out += CssTok(src.substring(start, i), sp, nl, isComment = true)
            continue
        }
        if (c == '\'' || c == '"') {
            i = scanCssString(src, i, c)
            out += CssTok(src.substring(start, i), sp, nl)
            continue
        }
        if (c == '[') {
            i = scanCssBracket(src, i)
            out += CssTok(src.substring(start, i), sp, nl)
            continue
        }
        // url(...) may contain unquoted slashes/hashes that must stay intact.
        if (src.regionMatches(i, "url(", 0, 4, ignoreCase = true)) {
            var j = i + 4
            var quote: Char? = null
            while (j < src.length) {
                val ch = src[j]
                when {
                    ch == '\\' -> j += 2
                    quote != null && ch == quote -> {
                        quote = null
                        j++
                    }
                    quote != null -> j++
                    ch == '\'' || ch == '"' -> {
                        quote = ch
                        j++
                    }
                    ch == ')' -> {
                        j++
                        i = j
                        break
                    }
                    ch == '/' && j + 1 < src.length && src[j + 1] == '*' -> throw FormatAbortException()
                    else -> j++
                }
            }
            if (j > src.length || j == src.length && (j == 0 || src[j - 1] != ')')) {
                throw FormatAbortException()
            }
            if (src.getOrNull(j - 1) != ')') throw FormatAbortException()
            i = j
            out += CssTok(src.substring(start, i), sp, nl)
            continue
        }
        if (i + 1 < src.length) {
            val two = src.substring(i, i + 2)
            if (two == ">=" || two == "<=") {
                i += 2
                out += CssTok(two, sp, nl)
                continue
            }
        }
        if (c in CSS_PUNCT) {
            i++
            out += CssTok(c.toString(), sp, nl)
            continue
        }
        // Word chunk: identifiers, numbers/units, class/id/hash/at tokens, escapes.
        var j = i
        while (j < src.length) {
            val ch = src[j]
            if (ch.isWhitespace() || ch in CSS_PUNCT || ch == '[' || ch == '\'' || ch == '"') break
            if (ch == '/' && j + 1 < src.length && src[j + 1] == '*') break
            if (ch == '\\' && j + 1 < src.length) {
                j += 2
                continue
            }
            j++
        }
        if (j == i) throw FormatAbortException()
        i = j
        out += CssTok(src.substring(start, i), sp, nl)
    }
    return out
}

private fun scanCssString(src: String, start: Int, quote: Char): Int {
    var i = start + 1
    while (i < src.length) {
        val ch = src[i]
        when {
            ch == '\\' -> {
                if (i + 1 >= src.length) throw FormatAbortException()
                i += 2
            }
            ch == quote -> return i + 1
            ch == '\n' || ch == '\r' -> throw FormatAbortException()
            else -> i++
        }
    }
    throw FormatAbortException()
}

private fun scanCssBracket(src: String, start: Int): Int {
    var i = start + 1
    var quote: Char? = null
    while (i < src.length) {
        val ch = src[i]
        when {
            ch == '\\' -> i += 2
            quote != null && ch == quote -> {
                quote = null
                i++
            }
            quote != null -> {
                if (ch == '\n' || ch == '\r') throw FormatAbortException()
                i++
            }
            ch == '\'' || ch == '"' -> {
                quote = ch
                i++
            }
            ch == ']' -> return i + 1
            else -> i++
        }
    }
    throw FormatAbortException()
}

private val CSS_PUNCT = setOf('{', '}', ':', ';', ',', '(', ')', '>', '<', '+', '~', '*', '/', '=')
