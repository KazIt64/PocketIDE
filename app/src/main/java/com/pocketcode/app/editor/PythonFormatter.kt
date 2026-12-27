package com.pocketcode.app.editor

private enum class PyKind { WORD, NUMBER, STRING, OP, COMMENT }

private data class PyTok(
    val kind: PyKind,
    val text: String,
    val newlinesBefore: Int,
    val spaceBefore: Boolean,
    val atLineStart: Boolean,
    val lineIndentWidth: Int,
    val bracketDepth: Int,
    val closingBracket: Boolean,
    val explicitContinuation: Boolean,
    val continuationLine: Boolean,
)

internal fun formatPython(text: String, tabWidth: Int): String {
    val toks = pythonTokens(text)
    return PythonFormatter(toks, tabWidth.coerceIn(1, 8)).format()
}

private fun pythonTokens(src: String): List<PyTok> {
    val out = ArrayList<PyTok>()
    val brackets = ArrayList<Char>()
    var i = 0
    var pendingNl = 0
    var pendingSpace = false
    var atPhysicalStart = true
    var lineIndentWidth = 0
    var explicitCont = false
    while (i < src.length) {
        val c = src[i]
        when {
            c == '\n' -> {
                pendingNl++
                i++
                atPhysicalStart = true
                lineIndentWidth = 0
                pendingSpace = false
            }
            c == ' ' || c == '\t' || c == '\u000C' -> {
                if (atPhysicalStart) {
                    if (c == '\t') lineIndentWidth += 8 - (lineIndentWidth % 8) else if (c == ' ') lineIndentWidth++
                } else {
                    pendingSpace = true
                }
                i++
            }
            c == '\r' -> i++
            c == '\\' -> {
                if (i + 1 < src.length && src[i + 1] == '\n') {
                    i += 2
                    pendingNl++
                    atPhysicalStart = true
                    lineIndentWidth = 0
                    pendingSpace = false
                    explicitCont = true
                } else {
                    throw FormatAbortException()
                }
            }
            else -> {
                val atLineStart = atPhysicalStart
                val cont = atLineStart && (explicitCont || brackets.isNotEmpty())
                val depthBefore = brackets.size
                var closing = false
                var kind: PyKind
                val start = i
                if (c == '#') {
                    i++
                    while (i < src.length && src[i] != '\n') i++
                    kind = PyKind.COMMENT
                } else {
                    val prefix = pyStringPrefixAt(src, i)
                    if (prefix != null) {
                        i = scanPyString(src, i, prefix)
                        kind = PyKind.STRING
                    } else if (isPyIdentStart(c)) {
                        i++
                        while (i < src.length && isPyIdentPart(src[i])) i++
                        kind = PyKind.WORD
                    } else if (c.isDigit() || (c == '.' && src.getOrNull(i + 1)?.isDigit() == true)) {
                        i = scanPyNumber(src, i)
                        kind = PyKind.NUMBER
                    } else {
                        val op = PY_OPS.firstOrNull { src.startsWith(it, i) }
                        if (op == null) throw FormatAbortException()
                        when (op) {
                            "(", "[", "{" -> brackets.add(op[0])
                            ")", "]", "}" -> {
                                closing = true
                                val need = when (op) {
                                    ")" -> '('
                                    "]" -> '['
                                    else -> '{'
                                }
                                if (brackets.isEmpty() || brackets.removeAt(brackets.size - 1) != need) {
                                    throw FormatAbortException()
                                }
                            }
                        }
                        i += op.length
                        kind = PyKind.OP
                    }
                }
                out += PyTok(
                    kind = kind,
                    text = src.substring(start, i),
                    newlinesBefore = pendingNl,
                    spaceBefore = pendingSpace,
                    atLineStart = atLineStart,
                    lineIndentWidth = lineIndentWidth,
                    bracketDepth = depthBefore,
                    closingBracket = closing,
                    explicitContinuation = explicitCont,
                    continuationLine = cont,
                )
                pendingNl = 0
                pendingSpace = false
                atPhysicalStart = false
                explicitCont = false
            }
        }
    }
    if (brackets.isNotEmpty()) throw FormatAbortException()
    return out
}

private fun isPyIdentStart(c: Char): Boolean = c.isLetter() || c == '_' || c.code >= 0x80
private fun isPyIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c.code >= 0x80

private val PY_STRING_PREFIXES = setOf("r", "u", "b", "f", "br", "rb", "fr", "rf")

/** Returns the string-prefix length if a Python string literal starts at [i], else null. */
private fun pyStringPrefixAt(src: String, i: Int): Int? {
    val c = src[i]
    if (c == '\'' || c == '"') return 0
    if (!isPyIdentStart(c)) return null
    for (len in 2 downTo 1) {
        val q = i + len
        if (q < src.length && (src[q] == '\'' || src[q] == '"')) {
            if (src.substring(i, q).lowercase() in PY_STRING_PREFIXES) return len
        }
    }
    return null
}

private fun scanPyString(src: String, start: Int, prefixLen: Int): Int {
    val qStart = start + prefixLen
    val quote = src[qStart]
    val triple = src.getOrNull(qStart + 1) == quote && src.getOrNull(qStart + 2) == quote
    val qLen = if (triple) 3 else 1
    val prefix = src.substring(start, qStart).lowercase()
    val closer = quote.toString().repeat(qLen)
    var i = qStart + qLen
    if ('f' !in prefix) {
        while (i < src.length) {
            val ch = src[i]
            if (ch == '\\') {
                if (i + 1 >= src.length) throw FormatAbortException()
                i += 2
                continue
            }
            if (src.startsWith(closer, i)) return i + qLen
            if (!triple && (ch == '\n' || ch == '\r')) throw FormatAbortException()
            i++
        }
        throw FormatAbortException()
    }
    var exprDepth = 0
    while (i < src.length) {
        val ch = src[i]
        if (exprDepth == 0) {
            if (ch == '\\') {
                if (i + 1 >= src.length) throw FormatAbortException()
                i += 2
                continue
            }
            if (src.startsWith(closer, i)) return i + qLen
            if (!triple && (ch == '\n' || ch == '\r')) throw FormatAbortException()
            when {
                ch == '{' && src.getOrNull(i + 1) == '{' -> i += 2
                ch == '}' && src.getOrNull(i + 1) == '}' -> i += 2
                ch == '{' -> {
                    exprDepth = 1
                    i++
                }
                ch == '}' -> throw FormatAbortException()
                else -> i++
            }
        } else {
            val nested = pyStringPrefixAt(src, i)
            if (nested != null) {
                i = scanPyString(src, i, nested)
                continue
            }
            when (ch) {
                '{' -> {
                    exprDepth++
                    i++
                }
                '}' -> {
                    exprDepth--
                    i++
                }
                '\\' -> {
                    if (i + 1 >= src.length) throw FormatAbortException()
                    i += 2
                }
                else -> i++
            }
        }
    }
    throw FormatAbortException()
}

private fun scanPyNumber(src: String, start: Int): Int {
    var i = start
    if (src[i] == '.') {
        i++
        while (i < src.length && (src[i].isDigit() || src[i] == '_')) i++
    } else {
        if (src[i] == '0' && src.getOrNull(i + 1).let { it == 'x' || it == 'X' || it == 'b' || it == 'B' || it == 'o' || it == 'O' }) {
            i += 2
            while (i < src.length && (src[i].isLetterOrDigit() || src[i] == '_')) i++
            if (src.getOrNull(i) == 'j' || src.getOrNull(i) == 'J') i++
            return i
        }
        while (i < src.length && (src[i].isDigit() || src[i] == '_')) i++
        if (i < src.length && src[i] == '.' && src.getOrNull(i + 1) != '.') {
            i++
            while (i < src.length && (src[i].isDigit() || src[i] == '_')) i++
        }
        if (i < src.length && (src[i] == 'e' || src[i] == 'E')) {
            var j = i + 1
            if (j < src.length && (src[j] == '+' || src[j] == '-')) j++
            if (j < src.length && src[j].isDigit()) {
                j++
                while (j < src.length && (src[j].isDigit() || src[j] == '_')) j++
                i = j
            }
        }
    }
    if (i < src.length && (src[i] == 'j' || src[i] == 'J')) i++
    return i
}

private val PY_OPS = listOf(
    "**=", "//=", ">>=", "<<=", "...", "**", "//", "<<", ">>", "<=", ">=", "==",
    "!=", ":=", "->", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "@=",
    "+", "-", "*", "/", "%", "@", "&", "|", "^", "~", "<", ">", "=", ":", ",",
    ";", ".", "(", ")", "[", "]", "{", "}",
)

private class PythonFormatter(
    private val tokens: List<PyTok>,
    private val tabWidth: Int,
) {
    private val out = StringBuilder()
    private val indentStack = ArrayList<Int>().apply { add(0) }
    private var currentLevel = 0
    private var prev: PyTok? = null
    private var prevWasUnary = false
    private var prevEqTight = false
    private var lineHasToken = false
    private var sawTopLevelCode = false

    fun format(): String {
        for (tok in tokens) {
            val continuation = tok.continuationLine
            val level = indentLevelFor(tok)
            if (tok.newlinesBefore > 0 && out.isNotEmpty()) {
                if (tok.explicitContinuation) {
                    trimTrailingSpaces()
                    if (out.isNotEmpty() && out.last() != '\n') out.append(' ')
                    out.append('\\')
                }
                val cap = if (level == 0 && !continuation) 3 else 2
                repeat(tok.newlinesBefore.coerceIn(1, cap)) { out.append('\n') }
                lineHasToken = false
                if (tok.atLineStart && (!continuation || tok.kind == PyKind.COMMENT)) {
                    prev = null
                    prevWasUnary = false
                    prevEqTight = false
                }
            } else if (out.isEmpty()) {
                lineHasToken = false
                prev = null
                prevWasUnary = false
                prevEqTight = false
            }

            if (tok.atLineStart) {
                val pad = level * tabWidth
                if (pad > 0 && (out.isEmpty() || out.last() == '\n')) {
                    repeat(pad) { out.append(' ') }
                }
            }

            val curPrefix = isPrefixUnary(tok, prev, prevWasUnary)
            val eqTight = tok.kind == PyKind.OP && tok.text == "=" && tok.bracketDepth > 0

            if (tok.kind == PyKind.COMMENT) {
                if (lineHasToken) {
                    trimTrailingSpaces()
                    out.append("  ")
                }
                out.append(tok.text.trimEnd())
                prev = tok
                prevWasUnary = false
                prevEqTight = false
                lineHasToken = true
                continue
            }

            if (lineHasToken) {
                if (needsSpace(tok, prev, curPrefix, eqTight, prevWasUnary, prevEqTight)) {
                    if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                }
            }
            out.append(tok.text)
            prev = tok
            prevWasUnary = curPrefix
            prevEqTight = eqTight
            lineHasToken = true
        }
        return out.toString()
    }

    private fun indentLevelFor(tok: PyTok): Int {
        val w = tok.lineIndentWidth
        if (tok.atLineStart && !tok.continuationLine) {
            if (tok.kind == PyKind.COMMENT) {
                return indentStack.count { it < w }.coerceIn(0, indentStack.size)
            }
            if (!sawTopLevelCode) {
                sawTopLevelCode = true
                if (w > 0) throw FormatAbortException()
            }
            if (w > indentStack.last()) {
                indentStack.add(w)
            } else if (w < indentStack.last()) {
                while (indentStack.size > 1 && w < indentStack.last()) {
                    indentStack.removeAt(indentStack.size - 1)
                }
                if (w != indentStack.last()) throw FormatAbortException()
            }
            currentLevel = indentStack.size - 1
            return currentLevel
        }
        if (tok.atLineStart && tok.continuationLine) {
            if (tok.explicitContinuation && tok.bracketDepth == 0) return currentLevel + 1
            if (tok.bracketDepth > 0) {
                val d = if (tok.closingBracket) tok.bracketDepth - 1 else tok.bracketDepth
                return currentLevel + d.coerceAtLeast(if (tok.explicitContinuation) 1 else 0)
            }
            return currentLevel + 1
        }
        return currentLevel
    }

    private fun trimTrailingSpaces() {
        while (out.isNotEmpty() && (out.last() == ' ' || out.last() == '\t')) out.setLength(out.length - 1)
    }

    private fun isPrefixUnary(tok: PyTok, p: PyTok?, prevUnary: Boolean): Boolean {
        if (tok.kind != PyKind.OP) return false
        return when (tok.text) {
            "~" -> true
            "+", "-", "*", "**" -> isExprStart(p, prevUnary)
            "@" -> tok.atLineStart && !tok.continuationLine
            else -> false
        }
    }

    private fun isExprStart(p: PyTok?, prevUnary: Boolean): Boolean {
        if (p == null) return true
        if (prevUnary) return true
        return when (p.kind) {
            PyKind.OP -> p.text !in setOf(")", "]", "}", "...")
            PyKind.WORD -> p.text in PY_EXPR_KEYWORDS
            else -> false
        }
    }

    private fun needsSpace(
        tok: PyTok,
        p: PyTok?,
        curPrefix: Boolean,
        eqTight: Boolean,
        prevUnary: Boolean,
        prevEqTight: Boolean,
    ): Boolean {
        if (p == null) return false
        val cur = tok.text
        val pt = p.text
        if (tok.kind == PyKind.OP && cur == "." && p.kind == PyKind.NUMBER) return true
        if (tok.kind == PyKind.OP && cur in setOf(",", ":", ";", ")", "]", "}", ".")) return false
        if (prevUnary || prevEqTight) return false
        if (p.kind == PyKind.OP && pt in setOf("(", "[", "{", ".")) return false
        if (p.kind == PyKind.OP && (pt == "," || pt == ";")) return true
        if (p.kind == PyKind.OP && pt == ":") return true
        if (tok.kind == PyKind.OP) {
            if (cur == "=" && eqTight) return false
            if (cur == "...") return true
            if (cur == "(" || cur == "[" || cur == "{") {
                if (p.kind == PyKind.WORD) return pt in PY_KEYWORDS_BEFORE_PAREN
                if (p.kind == PyKind.NUMBER || p.kind == PyKind.STRING) return false
                if (p.kind == PyKind.OP) {
                    if (pt in setOf("(", "[", "{", ".", ")", "]", "}")) return false
                    return true
                }
                return true
            }
            if (curPrefix) return true
            return true
        }
        if (p.kind == PyKind.WORD || p.kind == PyKind.NUMBER || p.kind == PyKind.STRING) return true
        if (p.kind == PyKind.OP) {
            return when {
                pt in setOf("(", "[", "{", ".") -> false
                pt == "," || pt == ";" || pt == ":" -> true
                pt == "..." -> true
                pt in setOf(")", "]", "}") -> true
                else -> true
            }
        }
        return true
    }
}

private val PY_EXPR_KEYWORDS = setOf(
    "and", "as", "assert", "async", "await", "break", "class", "continue", "def",
    "del", "elif", "else", "except", "finally", "for", "from", "global", "if",
    "import", "in", "is", "lambda", "match", "case", "nonlocal", "not", "or",
    "pass", "raise", "return", "try", "while", "with", "yield",
)

private val PY_KEYWORDS_BEFORE_PAREN = setOf(
    "if", "elif", "while", "for", "with", "return", "yield", "assert", "del",
    "raise", "except", "not", "and", "or", "in", "is", "lambda", "await", "from",
    "import", "as", "else", "async", "match", "case",
)
