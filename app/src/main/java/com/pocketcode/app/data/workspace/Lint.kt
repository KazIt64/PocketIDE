package com.pocketcode.app.data.workspace

/** A single lint diagnostic for a line range in a file. */
data class LintDiagnostic(
    /** 1-based line number. */
    val line: Int,
    /** 1-based start column (inclusive). */
    val col: Int,
    /** 1-based end column (exclusive). -1 means "to end of line". */
    val endCol: Int,
    val severity: LintSeverity,
    val message: String,
    /** Project-relative source path when known (compiler diagnostics, active lint file). */
    val path: String? = null,
)

enum class LintSeverity { ERROR, WARNING, INFO }

/**
 * Pure lint rules ported from the legacy `src/lint.mjs`.
 *
 * All functions are side-effect free and take only `(kind, text)`, so they
 * can be unit tested on the JVM without an EditorView or Android APIs.
 *
 * Diagnostics use 1-based line/column positions. `endCol` of -1 means the
 * diagnostic spans to the end of its line.
 */
object Lint {

    private val SELF_CLOSING_HTML = setOf(
        "br", "hr", "img", "input", "meta", "link", "area", "base", "col",
        "embed", "source", "track", "wbr",
    )

    private val KNOWN_CSS_PROPERTIES = setOf(
        "color", "background", "background-color", "border", "margin", "padding",
        "width", "height", "display", "position", "top", "left", "right", "bottom",
        "font-size", "font-weight", "font-family", "text-align", "line-height",
        "opacity", "transform", "transition", "flex", "grid", "gap",
        "justify-content", "align-items", "overflow", "z-index", "box-shadow",
        "border-radius", "cursor", "visibility", "white-space", "text-decoration",
    )

    /**
     * Lint a file's text for the given language kind.
     *
     * @param kind one of the legacy language ids (`js`, `py`, `html`, …)
     * @param text the full file text
     * @return diagnostics sorted by line then column
     */
    fun lint(kind: String, text: String): List<LintDiagnostic> {
        return when (kind) {
            "js", "ts", "jsx", "tsx" -> jsLint(text)
            "py" -> pythonLint(text)
            "java" -> javaLint(text)
            "cpp", "c", "h", "hpp" -> cppLint(text)
            "cs" -> csharpLint(text)
            "rs" -> rustLint(text)
            "go" -> goLint(text)
            "php" -> phpLint(text)
            "kt" -> kotlinLint(text)
            "html" -> htmlLint(text)
            "css" -> cssLint(text)
            "json" -> jsonLint(text)
            "sql" -> sqlLint(text)
            "md" -> markdownLint(text)
            "yaml" -> yamlLint(text)
            "xml" -> xmlLint(text)
            else -> emptyList()
        }.sortedWith(compareBy<LintDiagnostic> { it.line }.thenBy { it.col })
    }

    // ------------------------------------------------------------------
    // offset -> (line, col) helpers (1-based)
    // ------------------------------------------------------------------

    private data class LineInfo(val startOffset: Int, val text: String)

    private fun lineInfos(text: String): List<LineInfo> {
        val lines = mutableListOf<LineInfo>()
        var offset = 0
        for (line in text.split("\n")) {
            lines.add(LineInfo(offset, line))
            offset += line.length + 1 // +1 for the '\n' that split consumed
        }
        return lines
    }

    private fun offsetToLine(text: String, offset: Int): Int {
        val infos = lineInfos(text)
        var line = 1
        var clamped = offset.coerceAtLeast(0).coerceAtMost(text.length)
        for ((i, info) in infos.withIndex()) {
            val nextStart = if (i + 1 < infos.size) infos[i + 1].startOffset else text.length + 1
            if (clamped < nextStart) {
                line = i + 1
                break
            }
        }
        return line
    }

    private fun offsetToCol(text: String, offset: Int, line: Int): Int {
        val infos = lineInfos(text)
        val start = infos[line.coerceAtLeast(1).coerceAtMost(infos.size) - 1].startOffset
        return offset.coerceAtLeast(0).coerceAtMost(text.length) - start + 1
    }

    // ------------------------------------------------------------------
    // shared helpers (ported from lint.mjs line-level regex tests)
    // ------------------------------------------------------------------

    private fun needsSemicolon(trimmed: String, extraAllowedStarts: List<String>): Boolean {
        if (trimmed.isEmpty()) return false
        if (trimmed.first() in listOf('}', ']', '{', ';', ',')) return false
        if (trimmed.endsWith(";") || trimmed.endsWith("{") || trimmed.endsWith("}")) return false
        if (trimmed.startsWith("//")) return false
        if (trimmed.startsWith("*")) return false
        if (trimmed.startsWith("@")) return false
        return extraAllowedStarts.none { trimmed.startsWith(it) }
    }

    // ------------------------------------------------------------------
    // JavaScript / TypeScript / JSX / TSX
    // ------------------------------------------------------------------

    private fun jsLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val line = rawLine.removeSuffix("\r")
            val trimmed = line.trim()
            // Unused var: `(var|let|const) name =` or `name;`
            val unusedVar = Regex("\\b(var|let|const)\\s+(\\w+)\\s*[=;]").find(line)
            if (unusedVar != null) {
                val name = unusedVar.groupValues[2]
                val useRe = Regex("(^|[^A-Za-z0-9_$])" + name.replace("$", "\\$") + "(?![A-Za-z0-9_$])")
                val uses = useRe.findAll(text).count()
                if (uses <= 1) {
                    val nameStart = line.indexOf(name)
                    out.add(
                        LintDiagnostic(
                            i + 1, nameStart + 1, nameStart + name.length + 1,
                            LintSeverity.WARNING, "Unused variable: $name",
                        ),
                    )
                }
            }
            // Missing semicolon
            if (needsSemicolon(
                trimmed,
                listOf("if", "else", "for", "while", "do", "switch", "try", "catch", "finally", "synchronized"),
            )) {
                out.add(LintDiagnostic(i + 1, line.length, -1, LintSeverity.INFO, "Missing semicolon"))
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // Python
    // ------------------------------------------------------------------

    private fun pythonLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        var expectedIndent = 0
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            val indent = rawLine.length - rawLine.trimStart().length
            if (trimmed.endsWith(":")) {
                expectedIndent = indent + 4
            } else if (trimmed.isNotEmpty() && indent != expectedIndent && indent % 4 != 0) {
                out.add(
                    LintDiagnostic(
                        i + 1, 1, indent.coerceAtLeast(1) + 1,
                        LintSeverity.WARNING, "Inconsistent indentation (use 4 spaces)",
                    ),
                )
            }
            val missingColon = Regex("^(if|elif|else|for|while|def|class|try|except|finally|with|import|from)\\b").find(trimmed)
            if (missingColon != null && !trimmed.endsWith(":")) {
                out.add(LintDiagnostic(i + 1, 1, trimmed.length + 1, LintSeverity.ERROR, "Missing colon (:)"))
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // Java
    // ------------------------------------------------------------------

    private fun javaLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (needsSemicolon(
                trimmed,
                listOf("if", "else", "for", "while", "do", "switch", "try", "catch", "finally", "synchronized"),
            )) {
                out.add(LintDiagnostic(i + 1, rawLine.length, -1, LintSeverity.INFO, "Missing semicolon"))
            }
        }
        val braceCount = text.count { it == '{' } - text.count { it == '}' }
        if (braceCount != 0) {
            val dir = if (braceCount > 0) "missing" else "extra"
            out.add(
                LintDiagnostic(
                    1, 1, text.length.coerceAtLeast(1) + 1,
                    LintSeverity.ERROR, "Unbalanced braces: $dir ${Math.abs(braceCount)} }",
                ),
            )
        }
        return out
    }

    // ------------------------------------------------------------------
    // C / C++
    // ------------------------------------------------------------------

    private fun cppLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (needsSemicolon(trimmed, emptyList()) && !trimmed.startsWith("#")) {
                out.add(LintDiagnostic(i + 1, rawLine.length, -1, LintSeverity.INFO, "Missing semicolon"))
            }
        }
        val braceCount = text.count { it == '{' } - text.count { it == '}' }
        if (braceCount != 0) {
            val dir = if (braceCount > 0) "missing" else "extra"
            out.add(
                LintDiagnostic(
                    1, 1, text.length.coerceAtLeast(1) + 1,
                    LintSeverity.ERROR, "Unbalanced braces: $dir ${Math.abs(braceCount)} }",
                ),
            )
        }
        return out
    }

    // ------------------------------------------------------------------
    // C#
    // ------------------------------------------------------------------

    private fun csharpLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (needsSemicolon(trimmed, emptyList())) {
                out.add(LintDiagnostic(i + 1, rawLine.length, -1, LintSeverity.INFO, "Missing semicolon"))
            }
        }
        val braceCount = text.count { it == '{' } - text.count { it == '}' }
        if (braceCount != 0) {
            val dir = if (braceCount > 0) "missing" else "extra"
            out.add(
                LintDiagnostic(
                    1, 1, text.length.coerceAtLeast(1) + 1,
                    LintSeverity.ERROR, "Unbalanced braces: $dir ${Math.abs(braceCount)} }",
                ),
            )
        }
        return out
    }

    // ------------------------------------------------------------------
    // Rust
    // ------------------------------------------------------------------

    private fun rustLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (needsSemicolon(trimmed, listOf("fn", "let", "const"))) {
                out.add(LintDiagnostic(i + 1, rawLine.length, -1, LintSeverity.INFO, "Missing semicolon"))
            }
        }
        val braceCount = text.count { it == '{' } - text.count { it == '}' }
        if (braceCount != 0) {
            val dir = if (braceCount > 0) "missing" else "extra"
            out.add(
                LintDiagnostic(
                    1, 1, text.length.coerceAtLeast(1) + 1,
                    LintSeverity.ERROR, "Unbalanced braces: $dir ${Math.abs(braceCount)} }",
                ),
            )
        }
        return out
    }

    // ------------------------------------------------------------------
    // Go
    // ------------------------------------------------------------------

    private fun goLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val braceCount = text.count { it == '{' } - text.count { it == '}' }
        if (braceCount != 0) {
            val dir = if (braceCount > 0) "missing" else "extra"
            out.add(
                LintDiagnostic(
                    1, 1, text.length.coerceAtLeast(1) + 1,
                    LintSeverity.ERROR, "Unbalanced braces: $dir ${Math.abs(braceCount)} }",
                ),
            )
        }
        return out
    }

    // ------------------------------------------------------------------
    // PHP
    // ------------------------------------------------------------------

    private fun phpLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (needsSemicolon(trimmed, emptyList()) && !trimmed.startsWith("?")) {
                out.add(LintDiagnostic(i + 1, rawLine.length, -1, LintSeverity.INFO, "Missing semicolon"))
            }
        }
        val braceCount = text.count { it == '{' } - text.count { it == '}' }
        if (braceCount != 0) {
            val dir = if (braceCount > 0) "missing" else "extra"
            out.add(
                LintDiagnostic(
                    1, 1, text.length.coerceAtLeast(1) + 1,
                    LintSeverity.ERROR, "Unbalanced braces: $dir ${Math.abs(braceCount)} }",
                ),
            )
        }
        return out
    }

    // ------------------------------------------------------------------
    // Kotlin
    // ------------------------------------------------------------------

    private fun kotlinLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (needsSemicolon(trimmed, listOf("@"))) {
                out.add(LintDiagnostic(i + 1, rawLine.length, -1, LintSeverity.INFO, "Consider adding semicolon"))
            }
        }
        val braceCount = text.count { it == '{' } - text.count { it == '}' }
        if (braceCount != 0) {
            val dir = if (braceCount > 0) "missing" else "extra"
            out.add(
                LintDiagnostic(
                    1, 1, text.length.coerceAtLeast(1) + 1,
                    LintSeverity.ERROR, "Unbalanced braces: $dir ${Math.abs(braceCount)} }",
                ),
            )
        }
        return out
    }

    // ------------------------------------------------------------------
    // HTML
    // ------------------------------------------------------------------

    private fun htmlLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val stack = ArrayDeque<String>()
        val tagRegex = Regex("<\\/?([a-z][a-z0-9]*)\\b[^>]*>")
        for (m in tagRegex.findAll(text)) {
            val tag = m.groupValues[1].lowercase()
            val isClosing = m.value.startsWith("</")
            val isSelfClosing = m.value.endsWith("/>") || tag in SELF_CLOSING_HTML
            val (line, col) = offsetToLineCol(text, m.range.first)
            if (isClosing) {
                if (stack.isEmpty() || stack.last() != tag) {
                    out.add(LintDiagnostic(line, col, -1, LintSeverity.ERROR, "Unexpected closing tag: </$tag>"))
                } else {
                    stack.removeLast()
                }
            } else if (!isSelfClosing) {
                stack.addLast(tag)
            }
        }
        for (tag in stack) {
            out.add(LintDiagnostic(lineOf(text, text.length), 1, -1, LintSeverity.ERROR, "Unclosed tag: <$tag>"))
        }
        // img alt
        val imgRegex = Regex("<img\\b[^>]*>")
        for (m in imgRegex.findAll(text)) {
            if (!m.value.contains("alt=")) {
                val (line, col) = offsetToLineCol(text, m.range.first)
                out.add(LintDiagnostic(line, col, -1, LintSeverity.WARNING, "Missing alt attribute on "))
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // CSS
    // ------------------------------------------------------------------

    private fun cssLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val propRegex = Regex("([a-z-]+)\\s*:")
        for (m in propRegex.findAll(text)) {
            val prop = m.groupValues[1].lowercase()
            if (prop !in KNOWN_CSS_PROPERTIES && !prop.startsWith("--") &&
                !prop.startsWith("-webkit-") && !prop.startsWith("-moz-")) {
                val (line, col) = offsetToLineCol(text, m.range.first)
                out.add(LintDiagnostic(line, col, -1, LintSeverity.WARNING, "Unknown CSS property: $prop"))
            }
        }
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (trimmed.endsWith("}") || trimmed.endsWith("{") || trimmed.startsWith("@") || trimmed.startsWith("/*")) {
                continue
            }
            if (trimmed.contains(":") && !trimmed.endsWith(";") && !trimmed.endsWith("{")) {
                out.add(LintDiagnostic(i + 1, rawLine.length, -1, LintSeverity.INFO, "Missing semicolon"))
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // JSON
    // ------------------------------------------------------------------

    private fun jsonLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        // Minimal structural sanity: brace/bracket balance (deterministic, no JSON parse dep).
        val stack = ArrayDeque<Char>()
        for (ch in text) {
            when (ch) {
                '{', '[', '(' -> stack.addLast(ch)
                '}' -> { if (stack.isEmpty() || stack.removeLast() != '{') return listOf(error(text, "Unexpected }")) }
                ']' -> { if (stack.isEmpty() || stack.removeLast() != '[') return listOf(error(text, "Unexpected ]")) }
                ')' -> { if (stack.isEmpty() || stack.removeLast() != '(') return listOf(error(text, "Unexpected )")) }
            }
        }
        for (ch in stack) {
            out.add(error(text, "Unclosed $ch"))
        }
        return out
    }

    private fun error(text: String, message: String): LintDiagnostic {
        val (line, col) = offsetToLineCol(text, text.length.coerceAtLeast(1) - 1)
        return LintDiagnostic(line, col, -1, LintSeverity.ERROR, message)
    }

    // ------------------------------------------------------------------
    // SQL
    // ------------------------------------------------------------------

    private fun sqlLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (trimmed.isNotEmpty() &&
                !trimmed.endsWith(";") &&
                !trimmed.startsWith("--") &&
                !trimmed.endsWith("{") &&
                !trimmed.endsWith(")") &&
                Regex("^(BEGIN|COMMIT|ROLLBACK|CREATE|DROP|ALTER|SELECT|INSERT|UPDATE|DELETE)\\b", RegexOption.IGNORE_CASE).find(trimmed) == null) {
                out.add(LintDiagnostic(i + 1, rawLine.length, -1, LintSeverity.INFO, "Consider ending with semicolon"))
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // Markdown
    // ------------------------------------------------------------------

    private fun markdownLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val linkRegex = Regex("\\[([^\\]]+)\\]\\(([^)]*)\\)")
        for (m in linkRegex.findAll(text)) {
            if (m.groupValues[2].trim().isEmpty()) {
                val (line, col) = offsetToLineCol(text, m.range.first)
                out.add(LintDiagnostic(line, col, -1, LintSeverity.WARNING, "Empty link destination"))
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // YAML
    // ------------------------------------------------------------------

    private fun yamlLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val lines = text.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (trimmed.isNotEmpty()) {
                val indent = rawLine.length - rawLine.trimStart().length
                if (indent % 2 != 0) {
                    out.add(
                        LintDiagnostic(
                            i + 1, 1, indent.coerceAtLeast(1) + 1,
                            LintSeverity.WARNING, "YAML indentation should be multiples of 2 spaces",
                        ),
                    )
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // XML
    // ------------------------------------------------------------------

    private fun xmlLint(text: String): List<LintDiagnostic> {
        val out = mutableListOf<LintDiagnostic>()
        val stack = ArrayDeque<String>()
        val tagRegex = Regex("<\\/?([a-zA-Z_:][\\w:\\-.]*)\\b[^>]*>")
        for (m in tagRegex.findAll(text)) {
            val tag = m.groupValues[1]
            val isClosing = m.value.startsWith("</")
            val isSelfClosing = m.value.endsWith("/>")
            val (line, col) = offsetToLineCol(text, m.range.first)
            if (isClosing) {
                if (stack.isEmpty() || stack.last() != tag) {
                    out.add(LintDiagnostic(line, col, -1, LintSeverity.ERROR, "Unexpected closing tag: </$tag>"))
                } else {
                    stack.removeLast()
                }
            } else if (!isSelfClosing) {
                stack.addLast(tag)
            }
        }
        for (tag in stack) {
            out.add(LintDiagnostic(lineOf(text, text.length), 1, -1, LintSeverity.ERROR, "Unclosed tag: <$tag>"))
        }
        return out
    }

    // ------------------------------------------------------------------
    // internal helpers
    // ------------------------------------------------------------------

    private fun offsetToLineCol(text: String, offset: Int): Pair<Int, Int> {
        return Pair(offsetToLine(text, offset), offsetToCol(text, offset, offsetToLine(text, offset)))
    }

    private fun lineOf(text: String, offset: Int): Int = offsetToLine(text, offset)
}
