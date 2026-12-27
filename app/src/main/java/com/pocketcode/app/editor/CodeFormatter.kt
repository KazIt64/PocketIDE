package com.pocketcode.app.editor

import kotlinx.serialization.json.Json

/** Thrown internally when input cannot be formatted safely; callers get null instead. */
internal class FormatAbortException : RuntimeException()

/**
 * Native, dependency-free code formatter behind the "Format document" action.
 *
 * The behaviour is intentionally opinionated (Prettier-style): normalised
 * indentation, spacing and line breaks while preserving tokens, strings and
 * comments. If the input is malformed or uses syntax a formatter does not
 * fully understand, formatting aborts (returns null) instead of corrupting code.
 */
object CodeFormatter {
    data class Options(val tabWidth: Int = 2, val printWidth: Int = 100) {
        val indent: String get() = " ".repeat(tabWidth)
    }

    fun format(
        text: String,
        languageId: String,
        tabWidth: Int = 2,
        printWidth: Int = 100,
    ): String? {
        if (text.isBlank()) return text
        if (!Languages.hasFormat(languageId)) return null
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val opts = Options(tabWidth.coerceIn(1, 8), printWidth.coerceIn(40, 200))
        return try {
            val out = when (languageId) {
                "json" -> formatJson(normalized, opts)
                "js", "ts", "jsx", "tsx" -> formatEcma(normalized, languageId, opts)
                "java", "kt", "c", "cpp", "cs", "rs", "go", "php" -> formatCLike(normalized, languageId, opts)
                "css" -> formatCss(normalized, opts)
                "html", "xml" -> formatMarkup(normalized, languageId, opts)
                "sql" -> formatSql(normalized, opts)
                "py" -> formatPython(normalized, opts.tabWidth)
                "md" -> formatMarkdown(normalized)
                "yaml" -> formatYaml(normalized)
                else -> null
            }
            out?.let(::ensureFinalNewline)
        } catch (_: FormatAbortException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun ensureFinalNewline(text: String): String {
        val trimmed = text.trimEnd('\n', ' ', '\t')
        return if (trimmed.isEmpty()) "" else trimmed + "\n"
    }
}

// ---- JSON ----

internal fun formatJson(text: String, opts: CodeFormatter.Options): String {
    val input = text.removePrefix("\uFEFF")
    try {
        Json.parseToJsonElement(input)
    } catch (_: Exception) {
        throw FormatAbortException()
    }
    val tokens = jsonTokens(input)
    val out = StringBuilder()
    val indent = opts.indent
    var depth = 0

    fun newline() {
        out.append('\n')
        repeat(depth) { out.append(indent) }
    }

    var i = 0
    while (i < tokens.size) {
        val tok = tokens[i]
        when (tok) {
            "{", "[" -> {
                out.append(tok)
                val close = if (tok == "{") "}" else "]"
                if (i + 1 < tokens.size && tokens[i + 1] == close) {
                    out.append(close)
                    i += 2
                    continue
                }
                depth++
                newline()
            }
            "}", "]" -> {
                depth = (depth - 1).coerceAtLeast(0)
                newline()
                out.append(tok)
            }
            "," -> {
                out.append(',')
                newline()
            }
            ":" -> out.append(": ")
            else -> out.append(tok)
        }
        i++
    }
    return out.toString()
}

private fun jsonTokens(text: String): List<String> {
    val out = ArrayList<String>()
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            c.isWhitespace() -> i++
            c == '"' -> {
                val start = i
                i++
                while (i < text.length) {
                    val ch = text[i]
                    if (ch == '\\') {
                        i += 2
                    } else if (ch == '"') {
                        i++
                        break
                    } else if (ch == '\n') {
                        throw FormatAbortException()
                    } else {
                        i++
                    }
                }
                if (i > text.length || text[i - 1] != '"') throw FormatAbortException()
                out += text.substring(start, i)
            }
            c in "{}[]:," -> {
                out += c.toString()
                i++
            }
            else -> {
                val start = i
                while (i < text.length && !text[i].isWhitespace() && text[i] !in "{}[]:,\"") i++
                if (i == start) throw FormatAbortException()
                out += text.substring(start, i)
            }
        }
    }
    return out
}
