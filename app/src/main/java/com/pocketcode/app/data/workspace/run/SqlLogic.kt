package com.pocketcode.app.data.workspace.run

import java.util.Locale

/**
 * Pure SQL script splitting and output formatting (unit-testable on the JVM).
 *
 * The splitter mirrors the parts of the sqlite3 shell we need:
 * - semicolons inside strings, quoted identifiers and comments are ignored;
 * - `CREATE TRIGGER ... BEGIN ...; ...; END;` bodies stay one statement;
 * - dot commands at the start of a line become [SqlItem.Meta] items.
 */
object SqlLogic {

    fun splitStatements(script: String): List<SqlItem> {
        val items = ArrayList<SqlItem>()
        val buffer = StringBuilder()
        var hasSqlContent = false
        var lineStart = true
        var i = 0
        val n = script.length

        // Trigger tracking (keywords seen in the current statement, outside strings/comments).
        val words = ArrayList<String>()
        var triggerDepth = 0
        var word = StringBuilder()

        fun endWord() {
            if (word.isEmpty()) return
            val w = word.toString().lowercase(Locale.US)
            word = StringBuilder()
            if (words.size < 8) words.add(w)
            if (isTriggerPrefix(words)) {
                when (w) {
                    "begin" -> triggerDepth++
                    "case" -> if (triggerDepth > 0) triggerDepth++
                    "end" -> if (triggerDepth > 0) triggerDepth--
                }
            }
        }

        fun resetStatement() {
            endWord()
            buffer.setLength(0)
            hasSqlContent = false
            words.clear()
            triggerDepth = 0
        }

        fun flushStatement() {
            endWord()
            val text = buffer.toString().trim()
            if (hasSqlContent && text.isNotEmpty()) {
                items.add(SqlItem.Statement(text))
            }
            buffer.setLength(0)
            hasSqlContent = false
            words.clear()
            triggerDepth = 0
        }

        fun isIdentChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

        while (i < n) {
            val c = script[i]

            // Dot commands are only recognised at the beginning of a line before any SQL content.
            if (lineStart && !hasSqlContent && c == '.') {
                val end = script.indexOf('\n', i).let { if (it < 0) n else it }
                val raw = script.substring(i, end).trim()
                val meta = parseMeta(raw)
                buffer.setLength(0)
                word = StringBuilder()
                items.add(SqlItem.Meta(meta, raw))
                i = if (end < n) end + 1 else n
                lineStart = true
                continue
            }

            if (c == '\n') {
                buffer.append(c)
                i++
                lineStart = true
                endWord()
                continue
            }
            if (c == '\r') {
                buffer.append(c)
                i++
                endWord()
                continue
            }
            if (c == ' ' || c == '\t') {
                buffer.append(c)
                i++
                endWord()
                continue
            }
            // Any non-whitespace character ends the "line start" dot-command window.
            lineStart = false

            // Line comment.
            if (c == '-' && i + 1 < n && script[i + 1] == '-') {
                val end = script.indexOf('\n', i).let { if (it < 0) n else it }
                buffer.append(script, i, end)
                i = end
                continue
            }
            // Block comment.
            if (c == '/' && i + 1 < n && script[i + 1] == '*') {
                val end = script.indexOf("*/", i + 2)
                val stop = if (end < 0) n else end + 2
                buffer.append(script, i, stop)
                i = stop
                continue
            }

            val isWordChar = isIdentChar(c) || c == '$'
            if (!isWordChar && word.isNotEmpty()) endWord()

            when (c) {
                '\'' -> {
                    hasSqlContent = true
                    val start = i
                    i++
                    while (i < n) {
                        if (script[i] == '\'') {
                            if (i + 1 < n && script[i + 1] == '\'') {
                                i += 2
                            } else {
                                i++
                                break
                            }
                        } else {
                            i++
                        }
                    }
                    buffer.append(script, start, i)
                    lineStart = false
                    continue
                }
                '"' -> {
                    hasSqlContent = true
                    val start = i
                    i++
                    while (i < n) {
                        if (script[i] == '"') {
                            if (i + 1 < n && script[i + 1] == '"') {
                                i += 2
                            } else {
                                i++
                                break
                            }
                        } else {
                            i++
                        }
                    }
                    buffer.append(script, start, i)
                    lineStart = false
                    continue
                }
                '`' -> {
                    hasSqlContent = true
                    val start = i
                    i++
                    while (i < n) {
                        if (script[i] == '`') {
                            if (i + 1 < n && script[i + 1] == '`') {
                                i += 2
                            } else {
                                i++
                                break
                            }
                        } else {
                            i++
                        }
                    }
                    buffer.append(script, start, i)
                    lineStart = false
                    continue
                }
                '[' -> {
                    hasSqlContent = true
                    val start = i
                    i++
                    while (i < n && script[i] != ']') i++
                    if (i < n) i++
                    buffer.append(script, start, i)
                    lineStart = false
                    continue
                }
                ';' -> {
                    buffer.append(c)
                    i++
                    endWord()
                    if (isTriggerPrefix(words) && triggerDepth > 0) {
                        // Inside a trigger body: keep accumulating.
                        continue
                    }
                    if (hasSqlContent) {
                        flushStatement()
                    } else {
                        // Empty statement (e.g. trailing ";;"): drop it.
                        buffer.setLength(0)
                        words.clear()
                        triggerDepth = 0
                    }
                    continue
                }
            }

            if (isWordChar) {
                word.append(c)
            } else if (word.isNotEmpty()) {
                endWord()
            }
            if (!c.isWhitespace()) hasSqlContent = true
            buffer.append(c)
            i++
        }

        endWord()
        flushStatement()
        return items
    }

    private fun isTriggerPrefix(words: List<String>): Boolean {
        var idx = 0
        if (idx < words.size && words[idx] == "create") idx++ else return false
        if (idx < words.size && words[idx] == "temp") idx++
        if (idx < words.size && words[idx] == "temporary") idx++
        return idx < words.size && words[idx] == "trigger"
    }

    /** Convenience used by tests and callers that only need statement text, including meta lines. */
    fun splitStatementsPure(script: String): List<String> = splitStatements(script).map {
        when (it) {
            is SqlItem.Statement -> it.sql
            is SqlItem.Meta -> it.raw
        }
    }

    fun parseMeta(line: String): SqlMeta {
        val trimmed = line.trim()
        if (!trimmed.startsWith(".")) return SqlMeta.Unknown(trimmed)
        val parts = trimmed.substring(1).trim().split(Regex("\\s+"), limit = 2)
        val cmd = parts.getOrNull(0).orEmpty().lowercase(Locale.US)
        val arg = parts.getOrNull(1)?.trim().orEmpty()
        return when (cmd) {
            "tables" -> SqlMeta.Tables
            "schema" -> SqlMeta.Schema(arg.ifEmpty { null }?.trim('"', '\'', '`', '[', ']'))
            "headers", "header" -> when (arg.lowercase(Locale.US)) {
                "on", "1", "true", "yes" -> SqlMeta.Headers(true)
                "off", "0", "false", "no" -> SqlMeta.Headers(false)
                else -> SqlMeta.Error("Usage: .headers on|off")
            }
            "mode" -> SqlMode.fromKey(arg)?.let { SqlMeta.Mode(it) }
                ?: SqlMeta.Error("Unknown mode \"$arg\". Use table, list, csv or json.")
            "open" -> {
                val path = arg.trim().trim('"', '\'')
                if (path.isEmpty()) SqlMeta.Error("Usage: .open <database-file>") else SqlMeta.Open(path)
            }
            "help", "?" -> SqlMeta.Help
            else -> SqlMeta.Unknown(trimmed)
        }
    }

    /** Formats a statement result for the Run console according to `.mode` / `.headers`. */
    fun formatResult(result: SqlStatementResult, mode: SqlMode, headers: Boolean): String {
        if (result.error != null) return "Error: ${result.error}"
        if (!result.isQuery) {
            return if (result.changes > 0) {
                "OK (${result.changes} ${if (result.changes == 1) "row" else "rows"} affected)"
            } else {
                "OK"
            }
        }
        return when (mode) {
            SqlMode.TABLE -> formatTable(result.columns, result.rows, headers)
            SqlMode.LIST -> formatList(result.columns, result.rows, headers)
            SqlMode.CSV -> formatCsv(result.columns, result.rows, headers)
            SqlMode.JSON -> formatJson(result.columns, result.rows)
        }
    }

    fun formatTable(columns: List<String>, rows: List<List<String?>>, headers: Boolean = true): String {
        val cellRows = rows.map { row -> columns.indices.map { idx -> cell(row.getOrNull(idx), "NULL") } }
        val widths = IntArray(columns.size) { idx ->
            var w = if (headers) columns[idx].length else 0
            for (r in cellRows) w = maxOf(w, r[idx].length)
            w.coerceAtLeast(1)
        }
        val border = "+" + widths.joinToString("+") { "-".repeat(it + 2) } + "+"
        val sb = StringBuilder()
        sb.append(border)
        if (headers) {
            sb.append('\n').append(formatRow(columns, widths)).append('\n').append(border)
        }
        for (r in cellRows) {
            sb.append('\n').append(formatRow(r, widths))
        }
        if (cellRows.isNotEmpty()) sb.append('\n').append(border)
        return sb.toString()
    }

    private fun formatRow(cells: List<String>, widths: IntArray): String =
        "| " + cells.mapIndexed { idx, s -> s.padEnd(widths[idx]) }.joinToString(" | ") + " |"

    private fun formatList(columns: List<String>, rows: List<List<String?>>, headers: Boolean): String {
        val sep = "|"
        val sb = StringBuilder()
        if (headers) sb.append(columns.joinToString(sep))
        for (row in rows) {
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(columns.indices.joinToString(sep) { cell(row.getOrNull(it), "") })
        }
        return sb.toString()
    }

    fun formatCsv(columns: List<String>, rows: List<List<String?>>, headers: Boolean = true): String {
        val sb = StringBuilder()
        if (headers) sb.append(columns.joinToString(",") { csvField(it) })
        for (row in rows) {
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(columns.indices.joinToString(",") { csvField(cell(row.getOrNull(it), "")) })
        }
        return sb.toString()
    }

    private fun csvField(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuote) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }

    fun formatJson(columns: List<String>, rows: List<List<String?>>): String {
        val items = rows.map { row ->
            val fields = columns.mapIndexed { idx, col ->
                val v = row.getOrNull(idx)
                "\"${jsonEscape(col)}\":" + if (v == null) "null" else "\"${jsonEscape(v)}\""
            }
            "{" + fields.joinToString(",") + "}"
        }
        return "[" + items.joinToString(",") + "]"
    }

    private fun jsonEscape(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch.code < 0x20) sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun cell(value: String?, nullText: String): String = value ?: nullText
}
