package com.pocketcode.app.editor

internal fun formatEcma(text: String, lang: String, opts: CodeFormatter.Options): String =
    BraceFormatter(BraceTokenizer(text, lang).tokenize(), lang, opts).format()

internal fun formatCLike(text: String, lang: String, opts: CodeFormatter.Options): String =
    BraceFormatter(BraceTokenizer(text, lang).tokenize(), lang, opts).format()

/**
 * Token-based formatter for brace languages. It normalises indentation and
 * spacing, expands brace blocks, and keeps source line breaks where they are
 * significant (Kotlin/Go statements, JS ASI). It aborts on unbalanced input.
 */
internal class BraceFormatter(
    private val tokens: List<BTok>,
    private val lang: String,
    private val opts: CodeFormatter.Options,
) {
    private val out = StringBuilder()
    private var indent = 0
    private var paren = 0
    private val braceFrames = ArrayList<BraceFrame>()
    private var prev: BTok? = null
    private var prevWasUnary = false
    private var prevWasPostfix = false
    private var ternary = 0
    private var forceSpace = false
    private var angleDepth = 0
    private var prevWasAngleOpen = false
    private var prevWasAngleClose = false
    private var afterBlockComment = false
    private var prevCloseWasInline = false

    private val newlineSensitive = lang == "kt" || lang == "go"

    private data class BraceFrame(
        val savedParen: Int,
        val inline: Boolean,
        val expandsCommas: Boolean,
    )

    fun format(): String {
        var idx = 0
        while (idx < tokens.size) {
            val tok = tokens[idx]
            val afterComment = afterBlockComment
            afterBlockComment = false
            when {
                tok.kind == BTokKind.PREPROC -> {
                    if (!atLineStart()) hardNewline()
                    out.append(tok.text)
                    hardNewline()
                    prev = null
                    prevWasUnary = false
                    prevWasPostfix = false
                    forceSpace = false
                    prevCloseWasInline = false
                    idx++
                }
                tok.kind == BTokKind.LINE_COMMENT -> {
                    if (!atLineStart() && (tok.newlinesBefore > 0 || tok.lineStart)) hardNewline()
                    if (atLineStart()) ensureIndent() else space()
                    out.append(tok.text)
                    hardNewline()
                    prevWasUnary = false
                    prevWasPostfix = false
                    forceSpace = false
                    prevCloseWasInline = false
                    idx++
                }
                tok.kind == BTokKind.BLOCK_COMMENT -> {
                    val multiline = tok.text.contains('\n')
                    if (multiline) {
                        if (!atLineStart()) hardNewline()
                        ensureIndent()
                        out.append(tok.text)
                        hardNewline()
                        forceSpace = false
                        prevWasUnary = false
                        prevWasPostfix = false
                    } else {
                        if (!atLineStart() && (tok.newlinesBefore > 0 || tok.lineStart)) hardNewline()
                        if (atLineStart()) ensureIndent() else space()
                        out.append(tok.text)
                        forceSpace = true
                        prevWasUnary = false
                        prevWasPostfix = false
                        afterBlockComment = true
                    }
                    prevCloseWasInline = false
                    idx++
                }
                tok.kind == BTokKind.OP && tok.text == "{" && lang != "go" -> {
                    if (!atLineStart() && prev?.text !in setOf("(", "[")) space()
                    if (idx + 1 < tokens.size && tokens[idx + 1].kind == BTokKind.OP && tokens[idx + 1].text == "}") {
                        if (atLineStart()) ensureIndent()
                        out.append("{}")
                        prev = tokens[idx + 1]
                        prevWasUnary = false
                        prevWasPostfix = false
                        forceSpace = false
                        prevCloseWasInline = false
                        idx += 2
                        continue
                    }
                    val savedParen = paren
                    val inline = lang in ECMA_LANGS && (
                        (savedParen == 0 && isImportExportBrace(idx)) ||
                            (savedParen > 0 && prev?.kind == BTokKind.OP &&
                                prev?.text in INLINE_BRACE_PREFIX_OPS)
                        )
                    val expands = lang in ECMA_LANGS && savedParen == 0 && !inline &&
                        prev?.let {
                            (it.kind == BTokKind.OP && it.text in OBJECT_LITERAL_OP_PREFIXES) ||
                                (it.kind == BTokKind.WORD && it.text in OBJECT_LITERAL_WORD_PREFIXES)
                        } == true
                    if (atLineStart()) ensureIndent()
                    out.append('{')
                    prevCloseWasInline = false
                    if (inline) {
                        out.append(' ')
                        braceFrames.add(BraceFrame(savedParen, inline = true, expandsCommas = false))
                    } else {
                        hardNewline()
                        indent++
                        braceFrames.add(BraceFrame(savedParen, inline = false, expandsCommas = expands))
                        paren = 0
                    }
                    prev = tok
                    prevWasUnary = false
                    prevWasPostfix = false
                    forceSpace = false
                    idx++
                }
                tok.kind == BTokKind.OP && tok.text == "}" && lang != "go" -> {
                    val frame = braceFrames.removeLastOrNull() ?: throw FormatAbortException()
                    if (frame.inline) {
                        if (!atLineStart() && out.isNotEmpty() && out.last() != ' ') out.append(' ')
                        out.append('}')
                        paren = frame.savedParen
                        prevCloseWasInline = true
                    } else {
                        if (indent <= 0) throw FormatAbortException()
                        indent--
                        paren = frame.savedParen
                        hardNewline()
                        ensureIndent()
                        out.append('}')
                        prevCloseWasInline = false
                    }
                    prev = tok
                    prevWasUnary = false
                    prevWasPostfix = false
                    forceSpace = false
                    idx++
                }
                else -> {
                    printToken(tok, afterComment, idx)
                    idx++
                }
            }
        }
        if (indent != 0 || paren != 0 || braceFrames.isNotEmpty()) throw FormatAbortException()
        return out.toString().trimEnd()
    }

    private fun atLineStart(): Boolean = out.isEmpty() || out.last() == '\n'

    private fun ensureIndent() {
        if (atLineStart()) repeat(indent) { out.append(opts.indent) }
    }

    private fun space() {
        if (!atLineStart() && out.last() != ' ') out.append(' ')
    }

    private fun trimLineEnd() {
        while (out.isNotEmpty() && (out.last() == ' ' || out.last() == '\t')) out.setLength(out.length - 1)
    }

    private fun hardNewline(blank: Boolean = false) {
        trimLineEnd()
        if (out.isEmpty()) return
        if (out.last() != '\n') out.append('\n')
        if (blank && !(out.length >= 2 && out[out.length - 2] == '\n')) out.append('\n')
    }

    private fun printToken(tok: BTok, afterBlockComment: Boolean = false, index: Int = 0) {
        val p = prev
        val fromInlineClose = prevCloseWasInline
        prevCloseWasInline = false
        if (atLineStart()) {
            // no break handling needed; indentation is written below
        } else if (tok.newlinesBefore > 0) {
            val joins = if (afterBlockComment) false else joinsPreviousLine(tok, p, fromInlineClose)
            if (!joins) hardNewline(blank = tok.newlinesBefore >= 2)
        } else if (p != null && p.kind == BTokKind.OP && p.text == "}" && !fromInlineClose &&
            tok.kind == BTokKind.WORD && tok.text !in CONTINUATIONS_AFTER_BRACE
        ) {
            hardNewline()
        }

        val cur = tok.text
        val curUnary = tok.kind == BTokKind.OP && isUnaryPrefix(cur, p)
        val curPostfix = tok.kind == BTokKind.OP &&
            ((cur == "++" || cur == "--") && canEndExpression(p) ||
                cur == "!" && lang in setOf("cs", "rs") && canEndExpression(p))
        val prefixUnary = curUnary || (cur == "@" || cur == "...")

        val angleLang = lang in ANGLE_LANGS
        val angleCandidate = angleLang && cur == "<" && p != null &&
            (p.kind == BTokKind.WORD || p.text == "::" || p.text == ">") &&
            looksLikeGenericAngle(index)
        val keywordAngleOpen = angleCandidate && p != null &&
            p.kind == BTokKind.WORD && p.text.lowercase() in GENERIC_BEFORE_ANGLE_KEYWORDS
        val tightAngleOpen = angleCandidate && !keywordAngleOpen
        val openAngle = keywordAngleOpen || tightAngleOpen
        val closeCount = if (angleLang && angleDepth > 0 && cur.isNotEmpty() && cur.all { it == '>' }) {
            cur.length
        } else {
            0
        }
        val closeAngle = closeCount > 0
        val ternaryBefore = ternary
        val angleTight = tightAngleOpen || closeAngle || (angleDepth > 0 && prevWasAngleOpen)
        val spaceBefore = if (angleTight) {
            false
        } else {
            spaceBefore(tok, p, curUnary, prefixUnary, curPostfix, ternaryBefore)
        }
        if (atLineStart()) {
            ensureIndent()
        } else if (spaceBefore || (forceSpace && cur !in TIGHT_BEFORE)) {
            space()
        }

        // Guard against accidentally merging two tokens into a comment or ++/--.
        if (!atLineStart() && !spaceBefore && !closeAngle && wouldMerge(out, cur)) {
            out.append(' ')
        }
        out.append(cur)
        forceSpace = false

        when (cur) {
            "(" -> paren++
            "[" -> paren++
            ")" -> paren = (paren - 1).coerceAtLeast(0)
            "]" -> paren = (paren - 1).coerceAtLeast(0)
            "?" -> if (lang != "kt" && curPostfix.not()) ternary++
            ":" -> if (ternaryBefore > 0) ternary--
        }
        if (openAngle) {
            angleDepth++
        } else if (closeAngle) {
            angleDepth = (angleDepth - closeCount).coerceAtLeast(0)
        }
        prevWasAngleOpen = openAngle
        prevWasAngleClose = closeAngle
        if (cur == ";" && paren == 0 && lang != "go") {
            hardNewline()
        } else if (cur == "," && paren == 0 && braceFrames.lastOrNull()?.expandsCommas == true &&
            angleDepth == 0
        ) {
            hardNewline()
        }
        prevWasUnary = (curUnary || prefixUnary) && !curPostfix
        prevWasPostfix = curPostfix
        prev = tok
    }

    private fun wouldMerge(sb: StringBuilder, cur: String): Boolean {
        if (sb.isEmpty() || cur.isEmpty()) return false
        val last = sb.last()
        val first = cur.first()
        if (last == '/' && (first == '/' || first == '*')) return true
        if (last == first && last in "+-&|<>=*") return true
        if (last == '!' && first == '=') return true
        return false
    }

    private fun joinsPreviousLine(tok: BTok, p: BTok?, fromInlineClose: Boolean = false): Boolean {
        if (fromInlineClose) return true
        if (paren > 0) return true
        val cur = tok.text
        if (tok.kind == BTokKind.OP && cur in TIGHT_BEFORE) return true
        if (p?.kind == BTokKind.OP && p.text == "}" &&
            (cur in CONTINUATIONS_AFTER_BRACE || cur in setOf(";", ",", ")", "]", ".", "?.", "::", "?->"))
        ) return true
        if (p != null && p.kind == BTokKind.OP && p.text !in CLOSERS_AND_POSTFIX && p.text != "{") return true
        if (!newlineSensitive && tok.kind == BTokKind.OP && p != null) return true
        return false
    }

    private fun spaceBefore(
        tok: BTok,
        p: BTok?,
        curUnary: Boolean,
        prefixUnary: Boolean,
        curPostfix: Boolean,
        ternaryBefore: Int,
    ): Boolean {
        if (p == null) return false
        val cur = tok.text
        val pt = p.text
        if (lang == "go") {
            if (cur == "}") return false
            if (pt == "{") return false
            if (cur == "{") {
                if (pt == "(" || pt == "[" || pt == "{") return false
                if (pt == ")" || pt in GO_BLOCK_KEYWORDS) return true
                return tok.spaceBefore
            }
            if (pt == "]" && tok.kind == BTokKind.WORD) return false
        }
        if (curUnary || prefixUnary) {
            if (cur == "@" && lang == "kt" && p.kind == BTokKind.WORD && tok.newlinesBefore == 0) {
                return false
            }
            return pt !in OPENERS
        }
        if (curPostfix) return false
        if (prevWasUnary) return false
        if (cur in TIGHT_BEFORE) return false
        if (pt in TIGHT_AFTER) return false
        if (pt == "!!") return false
        if (lang in setOf("c", "cpp", "php") && (cur == "->" || cur == "?->" || cur == ".*" || pt == "->" || pt == "?->" || pt == ".*")) {
            return false
        }
        if (!prevWasPostfix && (cur == "!" || cur == "?") && pt == "#") return false
        if (pt == "#" && cur == "[") return false
        if (prevWasPostfix && (cur == "(" || cur == "[")) return false
        if (lang in ANGLE_LANGS && prevWasAngleClose && (cur == "(" || cur == "[")) return false
        if (cur == "(") {
            if (p.kind == BTokKind.WORD) return pt in PAREN_SPACE_KEYWORDS
            if (pt == ")" || pt == "]") return false
            return true
        }
        if (cur == "[") {
            if (p.kind == BTokKind.WORD) return pt in KEYWORDS_BEFORE_EXPR
            if (pt == ")" || pt == "]") return false
            return true
        }
        if (cur == ":") {
            if (ternaryBefore > 0) return true
            if ((lang == "java" || lang == "cpp") && paren > 0) return true
            return false
        }
        if (cur == "?") return lang != "kt"
        if (cur == "?:") return lang == "kt"
        return true
    }

    private fun isImportExportBrace(index: Int): Boolean {
        var j = index - 1
        var steps = 0
        while (j >= 0 && steps < 16) {
            val t = tokens[j]
            when (t.kind) {
                BTokKind.WORD -> {
                    val w = t.text
                    if (w == "import" || w == "export") return true
                    if (w == "default" || w in IMPORT_BRACE_STOP_WORDS) return false
                }
                BTokKind.OP -> {
                    if (t.text in IMPORT_BRACE_ALLOWED_OPS) {
                        j--
                        steps++
                        continue
                    }
                    return false
                }
                BTokKind.LINE_COMMENT, BTokKind.BLOCK_COMMENT -> {
                    j--
                    steps++
                    continue
                }
                else -> return false
            }
            j--
            steps++
        }
        return false
    }

    private fun looksLikeGenericAngle(index: Int): Boolean {
        var depth = 1
        var parenDepth = 0
        var bracketDepth = 0
        var j = index + 1
        val limit = minOf(tokens.size, index + 240)
        while (j < limit) {
            val t = tokens[j]
            when (t.kind) {
                BTokKind.LINE_COMMENT, BTokKind.BLOCK_COMMENT -> {
                    j++
                    continue
                }
                BTokKind.WORD, BTokKind.NUMBER, BTokKind.STRING, BTokKind.TEMPLATE -> {}
                BTokKind.REGEX, BTokKind.PREPROC -> return false
                BTokKind.OP -> {
                    val x = t.text
                    when {
                        x == "<" -> depth++
                        x.isNotEmpty() && x.all { it == '>' } -> {
                            depth -= x.length
                            if (depth == 0) return parenDepth == 0 && bracketDepth == 0
                            if (depth < 0) return false
                        }
                        x == "(" -> parenDepth++
                        x == ")" -> {
                            if (parenDepth == 0) return false
                            parenDepth--
                        }
                        x == "[" -> bracketDepth++
                        x == "]" -> {
                            if (bracketDepth == 0) return false
                            bracketDepth--
                        }
                        x in GENERIC_ANGLE_ALLOWED_OPS -> {}
                        else -> return false
                    }
                }
            }
            j++
        }
        return false
    }

    private fun canEndExpression(p: BTok?): Boolean {
        if (p == null) return false
        return when (p.kind) {
            BTokKind.WORD -> p.text !in KEYWORDS_BEFORE_EXPR
            BTokKind.NUMBER, BTokKind.STRING, BTokKind.TEMPLATE, BTokKind.REGEX -> true
            else -> p.text in setOf(")", "]", "}", "++", "--", "!!")
        }
    }

    private fun isUnaryPrefix(cur: String, p: BTok?): Boolean {
        // Kotlin/Rust/C# type arguments and C++ templates use < > as brackets,
        // but treating them as operators is syntactically valid whitespace-wise
        // and much safer than guessing template boundaries.
        val atExpressionStart = p == null ||
            (p.kind == BTokKind.OP && p.text !in CLOSERS_AND_POSTFIX) ||
            (p.kind == BTokKind.WORD && p.text in KEYWORDS_BEFORE_EXPR) ||
            p.kind == BTokKind.PREPROC || p.text == "{"
        return when (cur) {
            "!", "~", "+", "-", "*", "&", "@" -> when (cur) {
                "@" -> true
                else -> if (cur == "!" && lang in setOf("cs", "rs") && canEndExpression(p)) false else atExpressionStart
            }
            "++", "--" -> atExpressionStart
            else -> false
        }
    }
}

private val TIGHT_BEFORE = setOf(")", "]", ",", ";", ".", "?.", "::", "?->", "!!", "..", "..<", "..=")
private val TIGHT_AFTER = setOf("(", "[", ".", "?.", "::", "?->", "..", "..<", "..=", "@", "...")
private val OPENERS = setOf("(", "[", "{")
private val CLOSERS_AND_POSTFIX = setOf(")", "]", "}", "++", "--", "!!")
private val CONTINUATIONS_AFTER_BRACE = setOf("else", "catch", "finally", "while")
private val GO_BLOCK_KEYWORDS = setOf("else", "select", "struct", "interface", "func", "default")
private val ECMA_LANGS = setOf("js", "ts", "jsx", "tsx")
private val OBJECT_LITERAL_OP_PREFIXES = setOf("=", ":", "=>")
private val OBJECT_LITERAL_WORD_PREFIXES = setOf("return", "default", "yield", "await", "throw")
private val IMPORT_BRACE_STOP_WORDS = setOf(
    "class", "function", "interface", "enum", "namespace", "module", "const", "let", "var",
    "return", "if", "for", "while", "switch", "catch", "else", "do", "try", "finally", "new",
)
private val IMPORT_BRACE_ALLOWED_OPS = setOf(",", "as", "*")
private val INLINE_BRACE_PREFIX_OPS = setOf("(", ",", "=", ":", "?", "[")
private val ANGLE_LANGS = setOf("kt", "rs", "java", "cs", "cpp", "ts", "tsx")
private val GENERIC_BEFORE_ANGLE_KEYWORDS = setOf("fun", "function")
private val GENERIC_ANGLE_ALLOWED_OPS = setOf(
    ",", ".", "::", "?", "!", "&", "|", "*", ":", "...", "->", "=>", "!!",
)
private val PAREN_SPACE_KEYWORDS = setOf(
    "if", "for", "while", "switch", "catch", "with", "return", "throw", "case",
    "synchronized", "when", "typeof", "void", "delete", "await", "yield", "in", "of",
    "else", "do", "function", "using", "lock", "foreach", "match", "assert",
)
