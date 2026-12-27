package com.pocketcode.app.editor

// ---- Markdown ----

private val MD_FENCE_OPEN = Regex("^( {0,3})(`{3,}|~{3,})(.*)$")
private val MD_HEADING = Regex("^( {0,3})(#{1,6})(?:[ \\t]+(.*)|[ \\t]*)$")
private val MD_BULLET = Regex("^(\\s*)[-*+](?:[ \\t]+(.*)|[ \\t]*)$")
private val MD_ORDERED = Regex("^(\\s*)(\\d{1,9})([.)])(?:[ \\t]+(.*)|[ \\t]*)$")
private val MD_THEMATIC_BREAK = Regex("^ {0,3}([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$")
private val MD_HTML_RAW_OPEN = Regex(
    "^ {0,3}<(pre|script|style|textarea)(?:[ \\t>]|$)",
    RegexOption.IGNORE_CASE,
)
private val MD_HTML_BLOCK_OPEN = Regex(
    "^ {0,3}</?(?:address|article|aside|base|basefont|blockquote|body|caption|center|col|colgroup|" +
        "dd|details|dialog|dir|div|dl|dt|fieldset|figcaption|figure|footer|form|frame|frameset|" +
        "h[1-6]|head|header|hr|html|iframe|legend|li|link|main|menu|menuitem|nav|noframes|ol|" +
        "optgroup|option|p|param|search|section|summary|table|tbody|td|tfoot|th|thead|title|tr|" +
        "track|ul)(?:[ \\t>]|/>|$)",
    RegexOption.IGNORE_CASE,
)

internal fun formatMarkdown(text: String): String {
    val lines = text.split('\n')
    val out = ArrayList<String>()
    var fenceChar: Char? = null
    var fenceLen = 0
    var htmlClose: Regex? = null
    var htmlUntilBlank = false
    var inIndentedCode = false
    var prevBlank = false
    for (line in lines) {
        if (fenceChar != null) {
            out += line
            val closer = line.trimStart(' ')
            if (line.length - closer.length <= 3 &&
                closer.length >= fenceLen &&
                closer.all { it == fenceChar } && closer.isNotEmpty()
            ) {
                fenceChar = null
                fenceLen = 0
            }
            prevBlank = false
            continue
        }
        if (htmlClose != null) {
            out += line
            if (htmlClose!!.containsMatchIn(line)) htmlClose = null
            prevBlank = false
            continue
        }
        if (htmlUntilBlank) {
            if (line.isBlank()) {
                htmlUntilBlank = false
            } else {
                out += line
                prevBlank = false
                continue
            }
        }
        val fence = MD_FENCE_OPEN.matchEntire(line)
        if (fence != null) {
            val marker = fence.groupValues[2]
            val info = fence.groupValues[3]
            // Backtick fence info strings cannot contain backticks in CommonMark.
            if (marker[0] != '`' || '`' !in info) {
                fenceChar = marker[0]
                fenceLen = marker.length
                out += line.trimEnd(' ', '\t')
                prevBlank = false
                inIndentedCode = false
                continue
            }
        }
        if (inIndentedCode) {
            if (line.isBlank() || line.startsWith("    ") || line.startsWith("\t")) {
                out += line
                prevBlank = line.isBlank()
                continue
            }
            inIndentedCode = false
        }
        if (line.isBlank()) {
            if (out.isNotEmpty() && !prevBlank) {
                out += ""
                prevBlank = true
            }
            continue
        }
        if (line.startsWith("    ") || line.startsWith("\t")) {
            inIndentedCode = true
            out += line
            prevBlank = false
            continue
        }
        // Raw HTML blocks: <pre>/<script>/<style>/<textarea> run until their closing tag.
        val rawOpen = MD_HTML_RAW_OPEN.find(line)
        if (rawOpen != null) {
            out += line
            val tag = rawOpen.groupValues[1].lowercase()
            val rest = line.substring(rawOpen.range.last + 1)
            if (!Regex("</$tag[ \\t]*>", RegexOption.IGNORE_CASE).containsMatchIn(rest)) {
                htmlClose = Regex("</$tag[ \\t]*>", RegexOption.IGNORE_CASE)
            }
            prevBlank = false
            continue
        }
        // CommonMark comment/CDATA/processing-instruction/declaration blocks.
        val trimmedStart = line.trimStart(' ')
        if (line.length - trimmedStart.length <= 3 && trimmedStart.startsWith("<")) {
            val openTag = when {
                trimmedStart.startsWith("<!--") -> "-->"
                trimmedStart.startsWith("<![CDATA[") -> "]]>"
                trimmedStart.startsWith("<?") -> "?>"
                trimmedStart.startsWith("<![") || (trimmedStart.length > 2 && trimmedStart[1] == '!' &&
                    trimmedStart[2].isLetter()) -> ">"
                else -> null
            }
            if (openTag != null) {
                out += line
                if (!trimmedStart.substring(2).contains(openTag)) htmlClose = Regex(Regex.escape(openTag))
                prevBlank = false
                continue
            }
        }
        if (MD_HTML_BLOCK_OPEN.containsMatchIn(line) && MD_HTML_BLOCK_OPEN.matchAt(line, 0) != null) {
            out += line
            htmlUntilBlank = true
            prevBlank = false
            continue
        }
        // Thematic breaks / setext underlines must not be mistaken for list bullets.
        if (MD_THEMATIC_BREAK.matches(line)) {
            out += line.trimEnd(' ', '\t')
            prevBlank = false
            continue
        }
        prevBlank = false
        val hardBreak = line.endsWith("  ")
        var content = line.trimEnd(' ', '\t')
        val heading = MD_HEADING.matchEntire(content)
        if (heading != null) {
            val hashes = heading.groupValues[2]
            val title = heading.groupValues[3].trim()
            content = if (title.isEmpty()) hashes else "$hashes $title"
            out += content
            continue
        }
        val bullet = MD_BULLET.matchEntire(content)
        if (bullet != null) {
            val body = bullet.groupValues[2].trimStart()
            content = if (body.isEmpty()) "${bullet.groupValues[1]}-" else "${bullet.groupValues[1]}- $body"
        } else {
            val ordered = MD_ORDERED.matchEntire(content)
            if (ordered != null) {
                val body = ordered.groupValues[4].trimStart()
                val prefix = ordered.groupValues[1] + ordered.groupValues[2] + ordered.groupValues[3]
                content = if (body.isEmpty()) prefix else "$prefix $body"
            }
        }
        out += if (hardBreak) "$content  " else content
    }
    return out.joinToString("\n").trimEnd('\n')
}

// ---- YAML ----

private val YAML_BLOCK_HEADER = Regex(
    "^(?:.*:\\s*|\\s*-\\s+|\\s*)(?:[!&][^\\s]+\\s+)*[|>](?:[+-]?[1-9]?|[1-9]?[+-]?)\\s*(?:#.*)?$",
)

/**
 * YAML indentation and blank lines can be semantically significant (block and
 * multiline scalars), so the safe formatter only normalises line endings,
 * strips trailing whitespace outside block scalars, and trims outer blank
 * lines. Indentation, keys and quoting are left exactly as written.
 */
internal fun formatYaml(text: String): String {
    val lines = text.split('\n')
    val out = ArrayList<String>()
    var blockParentIndent = -1
    for (line in lines) {
        if (blockParentIndent >= 0) {
            if (line.isBlank()) {
                out += line
                continue
            }
            val leading = countLeadingSpaces(line)
            if (leading > blockParentIndent) {
                out += line
                continue
            }
            blockParentIndent = -1
        }
        if (line.isBlank()) {
            out += ""
            continue
        }
        val trimmed = line.trimEnd(' ', '\t')
        out += trimmed
        if (YAML_BLOCK_HEADER.matches(trimmed.trimStart()) && isYamlBlockScalarValue(trimmed)) {
            blockParentIndent = countLeadingSpaces(line)
        }
    }
    return out.joinToString("\n").trimEnd('\n')
}

private fun countLeadingSpaces(line: String): Int {
    var n = 0
    while (n < line.length && line[n] == ' ') n++
    return n
}

private fun isYamlBlockScalarValue(trimmedLine: String): Boolean {
    val line = trimmedLine.trimStart()
    if (line.startsWith("|") || line.startsWith(">")) return true
    val colon = line.indexOf(": ")
    if (colon >= 0) {
        val after = line.substring(colon + 2).trimStart()
        if (after.startsWith("|") || after.startsWith(">")) return true
        if (after.startsWith("!") || after.startsWith("&")) {
            val parts = after.split(Regex("\\s+"))
            return parts.any { it.startsWith("|") || it.startsWith(">") }
        }
    }
    return Regex("^-\\s+(?:[!&]\\S+\\s+)*[|>]").containsMatchIn(line)
}
