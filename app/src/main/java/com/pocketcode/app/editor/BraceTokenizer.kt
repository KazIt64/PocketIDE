package com.pocketcode.app.editor

internal enum class BTokKind { WORD, NUMBER, STRING, TEMPLATE, REGEX, LINE_COMMENT, BLOCK_COMMENT, OP, PREPROC }

internal data class BTok(
    val kind: BTokKind,
    val text: String,
    val newlinesBefore: Int,
    val spaceBefore: Boolean,
    val lineStart: Boolean,
)

/**
 * Tokenizer shared by the brace-language formatters. It understands comments,
 * strings/templates, regex literals, JSX regions, C preprocessor directives and
 * language-specific literals so formatting never rewrites their contents.
 */
internal class BraceTokenizer(private val src: String, private val lang: String) {
    private var i = 0
    private var lineHasToken = false
    private var prevSig: BTok? = null
    private val out = ArrayList<BTok>()

    private val isEcma get() = lang == "js" || lang == "ts" || lang == "jsx" || lang == "tsx"
    private val isJsx get() = lang == "jsx" || lang == "tsx"
    private val isCpp get() = lang == "c" || lang == "cpp"

    fun tokenize(): List<BTok> {
        checkPhpWrapper()
        var first = true
        while (i < src.length) {
            var nl = 0
            var sp = false
            while (i < src.length && src[i].isWhitespace()) {
                if (src[i] == '\n') {
                    nl++
                    lineHasToken = false
                } else {
                    sp = true
                }
                i++
            }
            if (i >= src.length) break
            if (first && i == 0 && lineHasToken.not() && src.startsWith("#!") && isEcma) {
                val end = src.indexOf('\n').let { if (it < 0) src.length else it }
                add(BTokKind.LINE_COMMENT, src.substring(i, end).trimEnd(), nl, sp, true)
                i = end
                first = false
                continue
            }
            first = false
            val lineStart = !lineHasToken
            val tok = nextToken(nl, sp, lineStart) ?: throw FormatAbortException()
            out += tok
            lineHasToken = true
            if (tok.kind != BTokKind.LINE_COMMENT && tok.kind != BTokKind.BLOCK_COMMENT) prevSig = tok
        }
        return out
    }

    private fun add(kind: BTokKind, text: String, nl: Int, sp: Boolean, lineStart: Boolean): BTok {
        val tok = BTok(kind, text, nl, sp, lineStart)
        out += tok
        lineHasToken = true
        if (kind != BTokKind.LINE_COMMENT && kind != BTokKind.BLOCK_COMMENT) prevSig = tok
        return tok
    }

    private fun checkPhpWrapper() {
        if (lang != "php") return
        val open = src.indexOf("<?")
        if (open < 0) return
        if (src.substring(0, open).isNotBlank()) throw FormatAbortException()
        val close = src.indexOf("?>")
        if (close >= 0 && src.substring(close + 2).isNotBlank()) throw FormatAbortException()
    }

    private fun nextToken(nl: Int, sp: Boolean, lineStart: Boolean): BTok? {
        val c = src[i]
        val start = i
        val prev = prevSig
        // PHP open/close tags behave like line-level markers.
        if (lang == "php") {
            if (src.startsWith("<?php", i, ignoreCase = true)) {
                i += 5
                return BTok(BTokKind.PREPROC, src.substring(start, i), nl, sp, lineStart)
            }
            if (src.startsWith("<?=", i)) {
                i += 3
                return BTok(BTokKind.PREPROC, "<?=", nl, sp, lineStart)
            }
            if (src.startsWith("?>", i)) {
                i += 2
                return BTok(BTokKind.PREPROC, "?>", nl, sp, lineStart)
            }
        }
        // C/C++/C# preprocessor directives (consume continuation lines).
        if ((isCpp || lang == "cs") && c == '#' && lineStart) {
            return preprocessorToken(nl, sp)
        }
        // Comments.
        if (c == '/' && i + 1 < src.length) {
            val n = src[i + 1]
            if (n == '/') {
                i += 2
                while (i < src.length && src[i] != '\n') i++
                return BTok(BTokKind.LINE_COMMENT, src.substring(start, i).trimEnd(), nl, sp, lineStart)
            }
            if (n == '*') {
                i += 2
                val end = src.indexOf("*/", i)
                if (end < 0) throw FormatAbortException()
                i = end + 2
                return BTok(BTokKind.BLOCK_COMMENT, src.substring(start, i), nl, sp, lineStart)
            }
        }
        if (lang == "php" && c == '#' && (i + 1 >= src.length || src[i + 1] != '[')) {
            i++
            while (i < src.length && src[i] != '\n') i++
            return BTok(BTokKind.LINE_COMMENT, src.substring(start, i).trimEnd(), nl, sp, lineStart)
        }
        // Rust lifetimes ('a, 'static) are identifiers, not quotes.
        if (lang == "rs" && c == '\'' && rustCharLiteralEnd(i) < 0) {
            val end = rustLifetimeEnd(i)
            if (end > i + 1) {
                i = end
                return BTok(BTokKind.WORD, src.substring(start, i), nl, sp, lineStart)
            }
        }
        // Strings and language-specific literal prefixes.
        val str = tryStringToken(c, prev)
        if (str != null) return BTok(str.first, str.second, nl, sp, lineStart)
        // JS/TS regex literal (only where an expression can start).
        if (isEcma && c == '/' && canStartExpression(prev)) {
            val regex = scanRegex()
            if (regex != null) return BTok(BTokKind.REGEX, regex, nl, sp, lineStart)
        }
        // JSX element or fragment treated as an opaque token.
        if (isJsx && c == '<' && canStartExpression(prev)) {
            val jsx = scanJsxElement()
                ?: throw FormatAbortException()
            return BTok(BTokKind.TEMPLATE, jsx, nl, sp, lineStart)
        }
        // Identifiers / keywords (plus PHP variables, Kotlin backticks, JS #private).
        if (isIdentStart(c) || (lang == "php" && c == '$') ||
            (isEcma && c == '#' && i + 1 < src.length && isIdentStart(src[i + 1])) ||
            (lang == "kt" && c == '`')
        ) {
            if (lang == "kt" && c == '`') {
                val end = src.indexOf('`', i + 1)
                if (end < 0) throw FormatAbortException()
                i = end + 1
                return BTok(BTokKind.WORD, src.substring(start, i), nl, sp, lineStart)
            }
            i++
            while (i < src.length && isIdentPart(src[i])) i++
            return BTok(BTokKind.WORD, src.substring(start, i), nl, sp, lineStart)
        }
        // Numbers.
        if (c.isDigit() || (c == '.' && i + 1 < src.length && src[i + 1].isDigit())) {
            return BTok(BTokKind.NUMBER, scanNumber(), nl, sp, lineStart)
        }
        // Multi-char and single-char operators.
        val op = matchOperator() ?: c.toString()
        i += op.length
        return BTok(BTokKind.OP, op, nl, sp, lineStart)
    }

    private fun preprocessorToken(nl: Int, sp: Boolean): BTok {
        val start = i
        while (i < src.length) {
            val lineEnd = src.indexOf('\n', i).let { if (it < 0) src.length else it }
            var j = lineEnd - 1
            while (j >= i && (src[j] == ' ' || src[j] == '\t' || src[j] == '\r')) j--
            val continued = j >= i && src[j] == '\\'
            i = if (lineEnd < src.length) lineEnd + 1 else src.length
            if (!continued) break
        }
        var end = i
        while (end > start && (src[end - 1] == '\n' || src[end - 1] == '\r')) end--
        return BTok(BTokKind.PREPROC, src.substring(start, end).trimEnd(), nl, sp, true)
    }

    private fun scanNumber(): String {
        val start = i
        var seenDot = false
        while (i < src.length) {
            val ch = src[i]
            when {
                ch.isLetterOrDigit() || ch == '_' -> i++
                ch == '.' && !seenDot && !(i + 1 < src.length && src[i + 1] == '.') -> {
                    seenDot = true
                    i++
                }
                (ch == '+' || ch == '-') && i > start && src[i - 1] in "eEpP" -> i++
                else -> break
            }
        }
        return src.substring(start, i)
    }

    private fun matchOperator(): String? {
        val ops = when (lang) {
            "kotlin", "kt" -> KOTLIN_OPS
            "js", "ts", "jsx", "tsx" -> JS_OPS
            "java" -> JAVA_OPS
            "cs" -> CS_OPS
            "rs" -> RUST_OPS
            "go" -> GO_OPS
            "php" -> PHP_OPS
            "c", "cpp" -> CPP_OPS
            else -> COMMON_OPS
        }
        val ordered = ops.sortedByDescending { it.length }
        for (op in ordered) {
            if (src.startsWith(op, i)) return op
        }
        return null
    }

    private fun isIdentStart(c: Char): Boolean = c.isLetter() || c == '_' || c == '$' || c.code >= 0x80
    private fun isIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$' || c.code >= 0x80

    private fun canStartExpression(prev: BTok?): Boolean {
        if (prev == null) return true
        return when (prev.kind) {
            BTokKind.OP -> prev.text !in setOf(")", "]", "}", "++", "--")
            BTokKind.WORD -> prev.text in KEYWORDS_BEFORE_EXPR
            BTokKind.PREPROC -> true
            else -> false
        }
    }

    private fun scanRegex(): String? {
        val start = i
        var j = i + 1
        var inClass = false
        while (j < src.length) {
            val ch = src[j]
            when {
                ch == '\n' || ch == '\r' -> return null
                ch == '\\' -> {
                    j += 2
                    continue
                }
                ch == '[' -> inClass = true
                ch == ']' -> inClass = false
                ch == '/' && !inClass -> {
                    j++
                    while (j < src.length && (src[j].isLetter() || src[j].isDigit())) j++
                    i = j
                    return src.substring(start, i)
                }
            }
            j++
        }
        return null
    }

    private fun tryStringToken(c: Char, prev: BTok?): Pair<BTokKind, String>? {
        val start = i
        when (lang) {
            "js", "ts", "jsx", "tsx" -> {
                if (c == '\'' || c == '"') return BTokKind.STRING to scanQuoted(c)
                if (c == '`') return BTokKind.TEMPLATE to scanJsTemplate()
            }
            "java" -> {
                if (c == '"' && src.startsWith("\"\"\"", i)) return BTokKind.STRING to scanTripleQuoted()
                if (c == '"' || c == '\'') return BTokKind.STRING to scanQuoted(c)
            }
            "kt" -> {
                if (c == '"' && src.startsWith("\"\"\"", i)) return BTokKind.STRING to scanKotlinRawString()
                if (c == '"') return BTokKind.STRING to scanKotlinString()
                if (c == '\'') return BTokKind.STRING to scanQuoted(c)
            }
            "cs" -> {
                val text = scanCSharpString() ?: return null
                return BTokKind.STRING to text
            }
            "c", "cpp" -> {
                val raw = tryCppRawString()
                if (raw != null) return BTokKind.STRING to raw
                if (c == '"' || c == '\'') return BTokKind.STRING to scanQuoted(c)
                val prefixQuote = cppStringPrefix()
                if (prefixQuote != null) {
                    val prefixText = src.substring(start, prefixQuote)
                    val quote = src[prefixQuote]
                    i = prefixQuote
                    val body = scanQuoted(quote)
                    return BTokKind.STRING to prefixText + body
                }
            }
            "rs" -> {
                val text = scanRustString(c)
                if (text != null) return BTokKind.STRING to text
            }
            "go" -> {
                if (c == '"' || c == '\'') return BTokKind.STRING to scanQuoted(c)
                if (c == '`') {
                    val end = src.indexOf('`', i + 1)
                    if (end < 0) throw FormatAbortException()
                    i = end + 1
                    return BTokKind.STRING to src.substring(start, i)
                }
            }
            "php" -> {
                if (c == '\'' || c == '"') return BTokKind.STRING to scanQuoted(c)
                if (c == '<' && src.startsWith("<<<", i)) return BTokKind.STRING to scanPhpHeredoc()
            }
        }
        return null
    }

    // String scanners are implemented below in this file.
    private fun scanQuoted(quote: Char, verbatimDouble: Boolean = false): String {
        val start = i
        i++
        while (i < src.length) {
            val ch = src[i]
            when {
                ch == '\\' && !verbatimDouble -> i += 2
                ch == quote && verbatimDouble && i + 1 < src.length && src[i + 1] == quote -> i += 2
                ch == quote -> {
                    i++
                    return src.substring(start, i)
                }
                (ch == '\n' || ch == '\r') && !verbatimDouble -> throw FormatAbortException()
                else -> i++
            }
        }
        throw FormatAbortException()
    }

    private fun scanTripleQuoted(): String {
        val start = i
        i += 3
        while (i < src.length) {
            if (src.startsWith("\"\"\"", i)) {
                i += 3
                return src.substring(start, i)
            }
            if (src[i] == '\\') i += 2 else i++
        }
        throw FormatAbortException()
    }

    private fun scanKotlinRawString(): String {
        val start = i
        val end = src.indexOf("\"\"\"", i + 3)
        if (end < 0) throw FormatAbortException()
        i = end + 3
        return src.substring(start, i)
    }

    private fun scanKotlinString(): String {
        val start = i
        i++
        while (i < src.length) {
            val ch = src[i]
            when {
                ch == '\\' -> i += 2
                ch == '$' && i + 1 < src.length && src[i + 1] == '{' -> {
                    i++
                    skipBalancedBraces(template = true)
                }
                ch == '"' -> {
                    i++
                    return src.substring(start, i)
                }
                ch == '\n' || ch == '\r' -> throw FormatAbortException()
                else -> i++
            }
        }
        throw FormatAbortException()
    }

    private fun scanJsTemplate(): String {
        val start = i
        i++
        while (i < src.length) {
            val ch = src[i]
            when {
                ch == '\\' -> i += 2
                ch == '`' -> {
                    i++
                    return src.substring(start, i)
                }
                ch == '$' && i + 1 < src.length && src[i + 1] == '{' -> {
                    i++
                    skipBalancedBraces(template = true)
                }
                else -> i++
            }
        }
        throw FormatAbortException()
    }

    /** Skips a `{ ... }` expression starting at `{`; nested strings/comments are respected. */
    private fun skipBalancedBraces(template: Boolean) {
        if (i >= src.length || src[i] != '{') throw FormatAbortException()
        var depth = 0
        while (i < src.length) {
            val ch = src[i]
            when {
                ch == '{' -> {
                    depth++
                    i++
                }
                ch == '}' -> {
                    depth--
                    i++
                    if (depth == 0) return
                }
                ch == '\'' || ch == '"' -> scanNestedQuoted(ch)
                ch == '`' -> scanJsTemplate()
                ch == '/' && i + 1 < src.length && src[i + 1] == '/' -> {
                    i += 2
                    while (i < src.length && src[i] != '\n') i++
                }
                ch == '/' && i + 1 < src.length && src[i + 1] == '*' -> {
                    val end = src.indexOf("*/", i + 2)
                    if (end < 0) throw FormatAbortException()
                    i = end + 2
                }
                else -> i++
            }
        }
        throw FormatAbortException()
    }

    private fun scanNestedQuoted(quote: Char) {
        i++
        while (i < src.length) {
            val ch = src[i]
            when {
                ch == '\\' -> i += 2
                ch == quote -> {
                    i++
                    return
                }
                (ch == '\n' || ch == '\r') && !(lang == "go" || lang == "php" || lang == "cs") -> throw FormatAbortException()
                else -> i++
            }
        }
        throw FormatAbortException()
    }

    private fun cppStringPrefix(): Int? {
        // Returns index of the quote character when a C/C++ string prefix starts here.
        val rest = src.substring(i)
        val prefixes = listOf("u8\"", "u8'", "L\"", "L'", "u\"", "u'", "U\"", "U'")
        for (p in prefixes) {
            if (rest.startsWith(p)) return i + p.length - 1
        }
        return null
    }

    private fun tryCppRawString(): String? {
        val rest = src.substring(i)
        val prefixLen = when {
            rest.startsWith("u8R\"") -> 3
            rest.startsWith("LR\"") || rest.startsWith("uR\"") || rest.startsWith("UR\"") -> 2
            rest.startsWith("R\"") -> 1
            else -> return null
        }
        if (rest.length <= prefixLen) throw FormatAbortException()
        val openParen = rest.indexOf('(', prefixLen)
        if (openParen < 0 || openParen - prefixLen > 16) return null
        val delim = rest.substring(prefixLen, openParen)
        if (delim.any { it.isWhitespace() || it == '\\' || it == ')' }) return null
        val closer = ")" + delim + "\""
        val end = src.indexOf(closer, i + openParen + 1)
        if (end < 0) throw FormatAbortException()
        val finish = end + closer.length
        val text = src.substring(i, finish)
        i = finish
        return text
    }

    private fun scanCSharpString(): String? {
        val start = i
        if (src.startsWith("\"\"\"", i)) return scanTripleQuoted()
        if (src.startsWith("@$", i) || src.startsWith("$@", i)) {
            i += 2
            if (i >= src.length || src[i] != '"') throw FormatAbortException()
            scanInterpolated(verbatim = true)
            return src.substring(start, i)
        }
        if (src.startsWith("@\"", i)) {
            i += 1
            scanQuoted('"', verbatimDouble = true)
            return src.substring(start, i)
        }
        if (src.startsWith("$\"", i)) {
            i += 1
            scanInterpolated(verbatim = false)
            return src.substring(start, i)
        }
        if (src[i] == '"' || src[i] == '\'') return scanQuoted(src[i])
        return null
    }

    private fun scanInterpolated(verbatim: Boolean): String {
        val start = i
        if (i >= src.length || src[i] != '"') throw FormatAbortException()
        i++
        while (i < src.length) {
            val ch = src[i]
            when {
                ch == '"' && verbatim && i + 1 < src.length && src[i + 1] == '"' -> i += 2
                ch == '"' -> {
                    i++
                    return src.substring(start, i)
                }
                ch == '\\' && !verbatim -> i += 2
                ch == '{' && i + 1 < src.length && src[i + 1] == '{' -> i += 2
                ch == '{' -> skipBalancedBraces(template = true)
                ch == '\n' && !verbatim -> throw FormatAbortException()
                else -> i++
            }
        }
        throw FormatAbortException()
    }

    private fun scanRustString(c: Char): String? {
        val start = i
        val isRaw = c == 'r' && i + 1 < src.length && (src[i + 1] == '"' || src[i + 1] == '#')
        val isByteRaw = c == 'b' && src.startsWith("br", i) &&
            i + 2 < src.length && (src[i + 2] == '"' || src[i + 2] == '#')
        if (isRaw || isByteRaw) {
            var j = i + if (isByteRaw) 2 else 1
            var hashes = 0
            while (j < src.length && src[j] == '#') {
                hashes++
                j++
            }
            if (j >= src.length || src[j] != '"') return null
            j++
            val closer = "\"" + "#".repeat(hashes)
            val end = src.indexOf(closer, j)
            if (end < 0) throw FormatAbortException()
            i = end + closer.length
            return src.substring(start, i)
        }
        if (c == 'b' && i + 1 < src.length && src[i + 1] == '"') {
            i++
            scanQuoted('"')
            return src.substring(start, i)
        }
        if (c == 'b' && i + 1 < src.length && src[i + 1] == '\'') {
            val close = rustCharLiteralEnd(i + 1)
            if (close > 0) {
                i = close
                return src.substring(start, i)
            }
        }
        if (c == '\'') {
            // Char literal vs lifetime: only treat as char when a closing quote follows a single char/escape.
            val close = rustCharLiteralEnd(i)
            if (close > 0) {
                i = close
                return src.substring(start, i)
            }
            return null
        }
        if (c == '"') return scanQuoted('"')
        return null
    }

    private fun rustLifetimeEnd(at: Int): Int {
        var j = at + 1
        if (j >= src.length || !(src[j].isLetter() || src[j] == '_')) return at
        j++
        while (j < src.length && (src[j].isLetterOrDigit() || src[j] == '_')) j++
        return j
    }

    private fun rustCharLiteralEnd(at: Int): Int {
        var j = at + 1
        if (j >= src.length) return -1
        if (src[j] == '\\') {
            j += 2
            while (j < src.length && src[j] != '\'' && j - at < 12) j++
        } else if (src[j] == '\'') {
            return -1
        } else {
            j++
        }
        return if (j < src.length && src[j] == '\'') j + 1 else -1
    }

    private fun scanPhpHeredoc(): String {
        val start = i
        val headerEnd = src.indexOf('\n', i).let { if (it < 0) throw FormatAbortException() else it }
        val header = src.substring(i + 3, headerEnd).trim().trim('\'', '"')
        if (header.isEmpty() || !header.all { it.isLetterOrDigit() || it == '_' }) throw FormatAbortException()
        var j = headerEnd + 1
        while (j <= src.length) {
            val lineEnd = src.indexOf('\n', j).let { if (it < 0) src.length else it }
            val line = src.substring(j, lineEnd).trimEnd('\r')
            if (line == header || line.startsWith(header) && line.length > header.length && line[header.length] in ";,)]") {
                i = j + header.length
                return src.substring(start, i)
            }
            if (lineEnd >= src.length) break
            j = lineEnd + 1
        }
        throw FormatAbortException()
    }

    // ---- JSX (opaque token) ----

    private fun scanJsxElement(): String? {
        val start = i
        if (!consumeJsxElement()) return null
        return src.substring(start, i)
    }

    private fun consumeJsxElement(): Boolean {
        if (i >= src.length || src[i] != '<') return false
        i++
        if (i < src.length && src[i] == '>') {
            i++
            if (!consumeJsxChildren(null)) return false
            if (!src.startsWith("</>", i)) return false
            i += 3
            return true
        }
        val nameStart = i
        while (i < src.length && (src[i].isLetterOrDigit() || src[i] in "_$.-:")) i++
        if (i == nameStart) return false
        val name = src.substring(nameStart, i)
        var selfClosing = false
        var closed = false
        while (i < src.length) {
            val ch = src[i]
            when {
                ch.isWhitespace() -> i++
                ch == '/' && i + 1 < src.length && src[i + 1] == '>' -> {
                    i += 2
                    selfClosing = true
                    closed = true
                }
                ch == '>' -> {
                    i++
                    closed = true
                }
                ch == '"' || ch == '\'' -> skipJsxAttrQuoted(ch)
                ch == '{' -> skipJsxBraces()
                else -> i++
            }
            if (closed) break
        }
        if (!closed) return false
        if (selfClosing) return true
        return consumeJsxChildren(name)
    }

    private fun consumeJsxChildren(name: String?): Boolean {
        while (i < src.length) {
            val ch = src[i]
            when {
                ch == '<' && i + 1 < src.length && src[i + 1] == '/' -> {
                    i += 2
                    while (i < src.length && src[i].isWhitespace()) i++
                    if (name == null) {
                        if (i < src.length && src[i] == '>') {
                            i++
                            return true
                        }
                        return false
                    }
                    val startName = i
                    while (i < src.length && (src[i].isLetterOrDigit() || src[i] in "_$.-:")) i++
                    if (src.substring(startName, i) != name) return false
                    while (i < src.length && src[i].isWhitespace()) i++
                    if (i >= src.length || src[i] != '>') return false
                    i++
                    return true
                }
                ch == '<' -> if (!consumeJsxElement()) return false
                ch == '{' -> skipJsxBraces()
                else -> i++
            }
        }
        return false
    }

    private fun skipJsxAttrQuoted(quote: Char) {
        i++
        while (i < src.length && src[i] != quote) i++
        if (i >= src.length) throw FormatAbortException()
        i++
    }

    private fun skipJsxBraces() {
        if (i >= src.length || src[i] != '{') throw FormatAbortException()
        var depth = 0
        while (i < src.length) {
            val ch = src[i]
            when {
                ch == '{' -> {
                    depth++
                    i++
                }
                ch == '}' -> {
                    depth--
                    i++
                    if (depth == 0) return
                }
                ch == '\'' || ch == '"' -> scanNestedQuoted(ch)
                ch == '`' -> scanJsTemplate()
                ch == '/' && i + 1 < src.length && src[i + 1] == '/' -> {
                    i += 2
                    while (i < src.length && src[i] != '\n') i++
                }
                ch == '/' && i + 1 < src.length && src[i + 1] == '*' -> {
                    val end = src.indexOf("*/", i + 2)
                    if (end < 0) throw FormatAbortException()
                    i = end + 2
                }
                else -> i++
            }
        }
        throw FormatAbortException()
    }
}

internal val KEYWORDS_BEFORE_EXPR = setOf(
    "return", "throw", "case", "delete", "void", "typeof", "instanceof", "in", "of",
    "new", "yield", "await", "else", "do", "default",
)

private val JS_OPS = listOf(
    ">>>=", "===", "!==", "**=", "&&=", "||=", "??=", "...", ">>>", "<<=", ">>=",
    "==", "!=", "<=", ">=", "&&", "||", "??", "?.", "++", "--", "+=", "-=", "*=", "/=",
    "%=", "&=", "|=", "^=", "**", "<<", ">>", "=>",
)
private val KOTLIN_OPS = listOf(
    "===", "!==", ">>>", "...", "..<", "==", "!=", "<=", ">=", "&&", "||", "++", "--",
    "+=", "-=", "*=", "/=", "%=", "::", "?.", "?:", "!!", "->", "..",
)
private val JAVA_OPS = listOf(
    ">>>=", "<<=", ">>=", ">>>", "==", "!=", "<=", ">=", "&&", "||", "++", "--", "+=",
    "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<", ">>", "->", "::",
)
private val CS_OPS = listOf(
    ">>>=", ">>>", "<<=", ">>=", "??=", "==", "!=", "<=", ">=", "&&", "||", "??", "?.",
    "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<", ">>", "=>", "->",
    "::",
)
private val CPP_OPS = listOf(
    "<=>", "<<=", ">>=", "->*", "==", "!=", "<=", ">=", "&&", "||", "++", "--", "+=",
    "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<", ">>", "->", "::", ".*", "..",
)
private val RUST_OPS = listOf(
    "..=", "...", "..", "::", "->", "=>", "==", "!=", "<=", ">=", "&&", "||", "+=",
    "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=", "<<", ">>",
)
private val GO_OPS = listOf(
    "...", ":=", "<-", "==", "!=", "<=", ">=", "&&", "||", "++", "--", "+=", "-=", "*=",
    "/=", "%=", "&=", "|=", "^=", "<<=", ">>=", "<<", ">>", "&^=", "&^",
)
private val PHP_OPS = listOf(
    "===", "!==", "<=>", "??=", "**=", "<<=", ">>=", "?->", "...", "==", "!=", "<>",
    "<=", ">=", "&&", "||", "??", "++", "--", "+=", "-=", "*=", "/=", "%=", ".=", "&=",
    "|=", "^=", "<<", ">>", "**", "->", "::", "=>",
)
private val COMMON_OPS = listOf(
    "==", "!=", "<=", ">=", "&&", "||", "++", "--", "+=", "-=", "*=", "/=", "%=",
    "<<", ">>", "=>", "->", "::", "?.", "??", "..",
)
