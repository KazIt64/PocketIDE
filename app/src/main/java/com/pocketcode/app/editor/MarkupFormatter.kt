package com.pocketcode.app.editor

import java.util.Locale

private enum class MTokKind { OPEN, CLOSE, TEXT, RAW, COMMENT, DECL }

private data class MTok(
    val kind: MTokKind,
    val text: String,
    val name: String = "",
    val selfClosing: Boolean = false,
    val voidTag: Boolean = false,
)

private sealed interface MNode
private class MElement(
    val name: String,
    val open: String,
    var close: String,
    val selfClosing: Boolean,
    val voidTag: Boolean,
    var rawBody: String? = null,
) : MNode {
    val children = ArrayList<MNode>()
    val lower: String = name.lowercase(Locale.ROOT)
}

private class MTextNode(val text: String) : MNode
private class MRawNode(val text: String) : MNode

internal fun formatMarkup(text: String, lang: String, opts: CodeFormatter.Options): String {
    val html = lang == "html"
    val tokens = markupTokens(text, html)
    val root = parseMarkup(tokens, html)
    val renderer = MarkupRenderer(html, opts)
    return renderer.renderRoot(root)
}

private fun markupTokens(src: String, html: Boolean): List<MTok> {
    val out = ArrayList<MTok>()
    var i = 0
    val textBuf = StringBuilder()

    fun flushText() {
        if (textBuf.isNotEmpty()) {
            out += MTok(MTokKind.TEXT, textBuf.toString())
            textBuf.setLength(0)
        }
    }

    while (i < src.length) {
        val c = src[i]
        if (c != '<') {
            textBuf.append(c)
            i++
            continue
        }
        // Decide whether this '<' starts markup or is plain text.
        val next = src.getOrNull(i + 1)
        if (next == null) {
            textBuf.append(c)
            i++
            continue
        }
        val startsMarkup = next == '!' || next == '?' || next == '/' || next.isLetter() || next == '_'
        if (!startsMarkup) {
            textBuf.append(c)
            i++
            continue
        }
        flushText()
        if (src.startsWith("<!--", i)) {
            val end = src.indexOf("-->", i + 4)
            if (end < 0) throw FormatAbortException()
            out += MTok(MTokKind.COMMENT, src.substring(i, end + 3))
            i = end + 3
            continue
        }
        if (src.startsWith("<![CDATA[", i)) {
            val end = src.indexOf("]]>", i + 9)
            if (end < 0) throw FormatAbortException()
            out += MTok(MTokKind.DECL, src.substring(i, end + 3))
            i = end + 3
            continue
        }
        if (src.startsWith("<!", i)) {
            val end = scanDeclaration(src, i)
            out += MTok(MTokKind.DECL, src.substring(i, end))
            i = end
            continue
        }
        if (src.startsWith("<?", i)) {
            val end = src.indexOf("?>", i + 2)
            if (end < 0) throw FormatAbortException()
            out += MTok(MTokKind.DECL, src.substring(i, end + 2))
            i = end + 2
            continue
        }
        if (src[i + 1] == '/') {
            var j = i + 2
            while (j < src.length && src[j].isWhitespace()) j++
            val nameStart = j
            while (j < src.length && isTagNameChar(src[j])) j++
            if (j == nameStart) throw FormatAbortException()
            val name = src.substring(nameStart, j)
            while (j < src.length && src[j].isWhitespace()) j++
            if (j >= src.length || src[j] != '>') throw FormatAbortException()
            out += MTok(MTokKind.CLOSE, src.substring(i, j + 1), name)
            i = j + 1
            continue
        }
        // Opening tag.
        var j = i + 1
        val nameStart = j
        if (j >= src.length || !isTagNameStart(src[j])) throw FormatAbortException()
        while (j < src.length && isTagNameChar(src[j])) j++
        val name = src.substring(nameStart, j)
        val attrs = ArrayList<String>()
        var selfClosing = false
        var closed = false
        while (j < src.length) {
            while (j < src.length && src[j].isWhitespace()) j++
            if (j >= src.length) break
            if (src[j] == '>') {
                j++
                closed = true
                break
            }
            if (src[j] == '/' && src.getOrNull(j + 1) == '>') {
                j += 2
                selfClosing = true
                closed = true
                break
            }
            val aStart = j
            while (j < src.length && !src[j].isWhitespace() && src[j] != '=' && src[j] != '>' && src[j] != '/') j++
            if (j == aStart) throw FormatAbortException()
            val attrName = src.substring(aStart, j)
            var k = j
            while (k < src.length && src[k].isWhitespace()) k++
            if (k < src.length && src[k] == '=') {
                k++
                while (k < src.length && src[k].isWhitespace()) k++
                if (k >= src.length) throw FormatAbortException()
                val q = src[k]
                if (q == '"' || q == '\'') {
                    val endQuote = src.indexOf(q, k + 1)
                    if (endQuote < 0) throw FormatAbortException()
                    attrs += attrName + "=" + src.substring(k, endQuote + 1)
                    j = endQuote + 1
                } else {
                    val vStart = k
                    while (k < src.length && !src[k].isWhitespace() && src[k] != '>') {
                        if (src[k] == '<' || src[k] == '"' || src[k] == '\'' || src[k] == '`') {
                            throw FormatAbortException()
                        }
                        k++
                    }
                    if (k == vStart) throw FormatAbortException()
                    attrs += attrName + "=" + src.substring(vStart, k)
                    j = k
                }
            } else {
                attrs += attrName
            }
        }
        if (!closed) throw FormatAbortException()
        val lower = name.lowercase(Locale.ROOT)
        val voidTag = html && lower in HTML_VOID_TAGS
        val openText = buildString {
            append('<').append(name)
            for (a in attrs) append(' ').append(a)
            if (selfClosing) append(" /")
            append('>')
        }
        out += MTok(MTokKind.OPEN, openText, name, selfClosing, voidTag)
        i = j
        if (html && !selfClosing && !voidTag && lower in HTML_RAW_TAGS) {
            val closeStart = findHtmlCloseTag(src, i, name)
            if (closeStart < 0) throw FormatAbortException()
            val body = src.substring(i, closeStart)
            out += MTok(MTokKind.RAW, body, name)
            var k = closeStart + 2
            while (k < src.length && src[k].isWhitespace()) k++
            val closeNameStart = k
            while (k < src.length && isTagNameChar(src[k])) k++
            val closeName = src.substring(closeNameStart, k)
            while (k < src.length && src[k].isWhitespace()) k++
            if (k >= src.length || src[k] != '>' || !closeName.equals(name, ignoreCase = true)) {
                throw FormatAbortException()
            }
            out += MTok(MTokKind.CLOSE, src.substring(closeStart, k + 1), closeName)
            i = k + 1
        }
    }
    flushText()
    return out
}

/** Consumes a `<!...>` declaration, respecting quotes and internal subsets. */
private fun scanDeclaration(src: String, start: Int): Int {
    var i = start + 2
    var quote: Char? = null
    var bracketed = 0
    while (i < src.length) {
        val ch = src[i]
        when {
            quote != null && ch == quote -> {
                quote = null
                i++
            }
            quote != null -> i++
            ch == '"' || ch == '\'' -> {
                quote = ch
                i++
            }
            ch == '[' -> {
                bracketed++
                i++
            }
            ch == ']' -> {
                if (bracketed > 0) bracketed--
                i++
            }
            ch == '>' && bracketed == 0 -> return i + 1
            else -> i++
        }
    }
    throw FormatAbortException()
}

private fun isTagNameStart(c: Char): Boolean = c.isLetter() || c == '_' || c == ':'
private fun isTagNameChar(c: Char): Boolean = c.isLetterOrDigit() || c in "_-:."

private fun findHtmlCloseTag(src: String, from: Int, name: String): Int {
    val needle = "</" + name
    var i = from
    while (i < src.length) {
        val idx = src.indexOf(needle, i, ignoreCase = true)
        if (idx < 0) return -1
        val after = idx + needle.length
        if (after >= src.length) return -1
        val ch = src[after]
        if (ch.isWhitespace() || ch == '>') {
            // Ensure exact name boundary (e.g. </scriptx>).
            return idx
        }
        i = after
    }
    return -1
}

private fun parseMarkup(tokens: List<MTok>, html: Boolean): MElement {
    val root = MElement("#root", "", "", false, false)
    val stack = ArrayList<MElement>()
    stack += root
    var i = 0
    while (i < tokens.size) {
        val tok = tokens[i]
        when (tok.kind) {
            MTokKind.TEXT -> {
                if (tok.text.isNotEmpty()) stack.last().children += MTextNode(tok.text)
            }
            MTokKind.COMMENT, MTokKind.DECL -> {
                stack.last().children += MRawNode(tok.text)
            }
            MTokKind.RAW -> throw FormatAbortException()
            MTokKind.OPEN -> {
                if (html) autoCloseHtmlOpen(stack, tok.name)
                val nameLower = tok.name.lowercase(Locale.ROOT)
                val rawElement = html && !tok.selfClosing && !tok.voidTag && nameLower in HTML_RAW_TAGS
                if (rawElement) {
                    if (i + 2 >= tokens.size) throw FormatAbortException()
                    val raw = tokens[i + 1]
                    val close = tokens[i + 2]
                    if (raw.kind != MTokKind.RAW || close.kind != MTokKind.CLOSE ||
                        !close.name.equals(tok.name, ignoreCase = true)
                    ) throw FormatAbortException()
                    val el = MElement(tok.name, tok.text, "</${close.name}>", false, false, raw.text)
                    stack.last().children += el
                    i += 3
                    continue
                }
                val el = MElement(tok.name, tok.text, "</${tok.name}>", tok.selfClosing, tok.voidTag)
                stack.last().children += el
                if (!tok.selfClosing && !tok.voidTag) stack += el
            }
            MTokKind.CLOSE -> {
                val target = tok.name.lowercase(Locale.ROOT)
                var match = -1
                for (idx in stack.size - 1 downTo 1) {
                    if (stack[idx].lower == target) {
                        match = idx
                        break
                    }
                }
                if (match < 0) throw FormatAbortException()
                if (match != stack.size - 1) {
                    if (!html) throw FormatAbortException()
                    // Tolerate HTML optional closing by popping intermediate auto-closable nodes.
                    for (idx in stack.size - 1 downTo match + 1) {
                        if (stack[idx].lower !in HTML_OPTIONAL_CLOSE) throw FormatAbortException()
                    }
                }
                stack[match].close = "</${tok.name}>"
                while (stack.size > match) stack.removeAt(stack.size - 1)
            }
        }
        i++
    }
    if (stack.size > 1) {
        if (!html) throw FormatAbortException()
        for (idx in 1 until stack.size) {
            if (stack[idx].lower !in HTML_OPTIONAL_CLOSE) throw FormatAbortException()
        }
    }
    return root
}

private fun autoCloseHtmlOpen(stack: ArrayList<MElement>, newName: String) {
    if (stack.size <= 1) return
    val lower = newName.lowercase(Locale.ROOT)
    var guard = 0
    while (stack.size > 1 && guard++ < 16) {
        val top = stack.last().lower
        val close = when {
            top == "p" && lower in HTML_P_CLOSERS -> true
            top == "li" && lower == "li" -> true
            (top == "dt" || top == "dd") && (lower == "dt" || lower == "dd") -> true
            (top == "td" || top == "th") && (lower == "td" || lower == "th" || lower == "tr") -> true
            top == "tr" && (lower == "tr" || lower == "thead" || lower == "tbody" || lower == "tfoot") -> true
            (top == "thead" || top == "tbody" || top == "tfoot") &&
                (lower == "thead" || lower == "tbody" || lower == "tfoot") -> true
            top == "option" && (lower == "option" || lower == "optgroup") -> true
            top == "optgroup" && lower == "optgroup" -> true
            else -> false
        }
        if (!close) break
        stack.removeAt(stack.size - 1)
    }
}

private class MarkupRenderer(private val html: Boolean, private val opts: CodeFormatter.Options) {
    private val sb = StringBuilder()

    fun renderRoot(root: MElement): String {
        val parts = ArrayList<String>()
        for (child in root.children) {
            when (child) {
                is MTextNode -> {
                    val t = child.text
                    if (!html) {
                        if (t.isNotBlank()) parts += t.trim()
                    } else {
                        val norm = normalizeHtmlText(t).trim()
                        if (norm.isNotEmpty()) parts += norm
                    }
                }
                is MRawNode -> parts += child.text
                is MElement -> parts += renderElement(child, 0)
            }
        }
        return parts.joinToString("\n")
    }

    private fun indent(level: Int): String = opts.indent.repeat(level)

    private fun normalizeHtmlText(text: String): String = text.replace(WHITESPACE_RUN, " ")

    private fun renderElement(el: MElement, level: Int): String {
        val pad = indent(level)
        el.rawBody?.let { body ->
            return pad + el.open + body + el.close
        }
        if (el.selfClosing || el.voidTag) {
            return pad + el.open
        }
        val children = el.children
        if (html) {
            if (children.isEmpty()) return pad + el.open + el.close
            if (canInlineHtml(el)) {
                val content = inlineHtmlChildren(el).trim()
                return pad + el.open + content + el.close
            }
            return renderBlockHtml(el, level)
        }
        // XML
        val hasElementChild = children.any { it is MElement }
        if (!hasElementChild) {
            val inner = buildString {
                for (c in children) {
                    when (c) {
                        is MTextNode -> append(c.text)
                        is MRawNode -> append(c.text)
                        is MElement -> append(renderElement(c, 0))
                    }
                }
            }
            return pad + el.open + inner + el.close
        }
        val hasNonWsText = children.any { it is MTextNode && it.text.isNotBlank() }
        if (hasNonWsText) {
            // Mixed content: keep inline and preserve text nodes byte-for-byte.
            return pad + renderInlineXmlElement(el)
        }
        val innerParts = ArrayList<String>()
        for (c in children) {
            when (c) {
                is MTextNode -> if (c.text.isNotBlank()) innerParts += indent(level + 1) + c.text
                is MRawNode -> innerParts += indent(level + 1) + c.text
                is MElement -> innerParts += renderElement(c, level + 1)
            }
        }
        return pad + el.open + "\n" + innerParts.joinToString("\n") + "\n" + pad + el.close
    }

    private fun renderBlockHtml(el: MElement, level: Int): String {
        val pad = indent(level)
        val lines = ArrayList<String>()
        for (child in el.children) {
            when (child) {
                is MTextNode -> {
                    val t = normalizeHtmlText(child.text).trim()
                    if (t.isNotEmpty()) lines += indent(level + 1) + t
                }
                is MRawNode -> lines += indent(level + 1) + child.text
                is MElement -> lines += renderElement(child, level + 1)
            }
        }
        return if (lines.isEmpty()) {
            pad + el.open + el.close
        } else {
            pad + el.open + "\n" + lines.joinToString("\n") + "\n" + pad + el.close
        }
    }

    private fun canInlineHtml(el: MElement): Boolean {
        for (child in el.children) {
            when (child) {
                is MTextNode -> {}
                is MRawNode -> if (child.text.contains('\n')) return false
                is MElement -> {
                    if (child.rawBody != null) return false
                    if (child.lower !in HTML_INLINE_TAGS) return false
                    if (!child.selfClosing && !child.voidTag && !canInlineHtml(child)) return false
                }
            }
        }
        return true
    }

    private fun inlineHtmlChildren(el: MElement): String {
        val b = StringBuilder()
        for (child in el.children) {
            when (child) {
                is MTextNode -> b.append(normalizeHtmlText(child.text))
                is MRawNode -> b.append(child.text)
                is MElement -> {
                    b.append(child.open)
                    if (!child.selfClosing && !child.voidTag) {
                        b.append(inlineHtmlChildren(child))
                        b.append(child.close)
                    }
                }
            }
        }
        return b.toString()
    }

    private fun renderInlineXmlElement(el: MElement): String {
        val b = StringBuilder()
        b.append(el.open)
        for (child in el.children) {
            when (child) {
                is MTextNode -> b.append(child.text)
                is MRawNode -> b.append(child.text)
                is MElement -> b.append(renderInlineXmlElement(child))
            }
        }
        b.append(el.close)
        return b.toString()
    }

    private companion object {
        val WHITESPACE_RUN = Regex("\\s+")
    }
}

private val HTML_VOID_TAGS = setOf(
    "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta",
    "param", "source", "track", "wbr",
)

private val HTML_RAW_TAGS = setOf("script", "style", "pre", "textarea", "title")

private val HTML_OPTIONAL_CLOSE = setOf(
    "p", "li", "dt", "dd", "tr", "td", "th", "thead", "tbody", "tfoot",
    "option", "optgroup", "colgroup",
)

private val HTML_INLINE_TAGS = setOf(
    "a", "abbr", "area", "b", "bdi", "bdo", "big", "br", "button", "cite", "code",
    "data", "del", "dfn", "em", "font", "i", "img", "input", "ins", "kbd", "label",
    "map", "mark", "meter", "nobr", "option", "output", "picture", "progress", "q",
    "rp", "rt", "ruby", "s", "samp", "select", "small", "span", "strike", "strong",
    "sub", "sup", "time", "tt", "u", "var", "wbr",
)

private val HTML_P_CLOSERS = setOf(
    "address", "article", "aside", "blockquote", "details", "div", "dl", "fieldset",
    "figcaption", "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6",
    "header", "hgroup", "hr", "main", "menu", "nav", "ol", "p", "pre", "section",
    "table", "ul",
)
