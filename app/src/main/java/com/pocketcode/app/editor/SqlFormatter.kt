package com.pocketcode.app.editor

import java.util.Locale

private enum class SqlKind { WORD, STRING, QUOTED, NUMBER, OP, LINE_COMMENT, BLOCK_COMMENT }

private data class SqlTok(
    val kind: SqlKind,
    val text: String,
    val spaceBefore: Boolean,
    val newlinesBefore: Int,
) {
    val upper: String get() = if (kind == SqlKind.WORD) text.uppercase(Locale.ROOT) else ""
}

private enum class ParenKind { NORMAL, SUBQUERY, TABLE_COLUMNS }

/**
 * SQL formatter for the common DML/DDL dialect subset. It breaks major clauses
 * onto new lines, indents subqueries and CREATE TABLE column lists, normalises
 * keyword/operator spacing, and leaves strings, quoted identifiers, comments
 * and dollar-quoted bodies untouched. Dialect features it cannot reason about
 * safely (MySQL `#` comments, psql commands, ambiguous backslash escapes,
 * DELIMITER scripts) abort formatting rather than risk corrupting code.
 */
internal fun formatSql(text: String, opts: CodeFormatter.Options): String {
    val tokens = sqlTokens(text)
    return SqlFormatter(tokens, opts).format()
}

private class SqlFormatter(
    private val tokens: List<SqlTok>,
    private val opts: CodeFormatter.Options,
) {
    private val out = StringBuilder()
    private val parens = ArrayList<ParenKind>()
    private var prev: SqlTok? = null
    private var prevWasUnary = false
    private var createTableMode = false
    private var sawAs = false
    private var tableColumnsSeen = false

    fun format(): String {
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok.kind == SqlKind.LINE_COMMENT) {
                if (!atLineStart()) space()
                ensureIndentForMultilineComment()
                out.append(tok.text.trimEnd())
                hardNewline()
                prev = null
                prevWasUnary = false
                i++
                continue
            }
            if (tok.kind == SqlKind.BLOCK_COMMENT) {
                if (tok.text.contains('\n')) {
                    if (!atLineStart()) hardNewline()
                    ensureIndent()
                    out.append(tok.text)
                    hardNewline()
                    prev = null
                    prevWasUnary = false
                    } else {
                    if (atLineStart()) {
                        ensureIndent()
                    } else {
                        space()
                    }
                    out.append(tok.text)
                }
                i++
                continue
            }

            // Multi-word clauses / statement starters.
            val phrase = matchClause(i)
            if (phrase != null) {
                if (canBreakClause() && !atLineStart()) hardNewline()
                if (phrase.normalized.startsWith("CREATE ") && phrase.normalized.endsWith("TABLE")) {
                    createTableMode = true
                    sawAs = false
                    tableColumnsSeen = false
                }
                if (phrase.normalized == "CREATE") {
                    // A later TABLE keyword without the matched phrase does not start column mode.
                }
                for (k in 0 until phrase.count) {
                    val t = tokens[i + k]
                    if (atLineStart()) {
                        ensureIndent()
                        out.append(t.text)
                    } else {
                        space()
                        out.append(t.text)
                    }
                }
                prev = tokens[i + phrase.count - 1]
                prevWasUnary = false
                i += phrase.count
                continue
            }

            when {
                tok.kind == SqlKind.OP && tok.text == ";" -> {
                    trimSpaces()
                    out.append(';')
                    hardNewline()
                    parens.clear()
                    createTableMode = false
                    sawAs = false
                    tableColumnsSeen = false
                    prev = null
                    prevWasUnary = false
                }
                tok.kind == SqlKind.OP && tok.text == "(" -> {
                    val tableCols = createTableMode && !tableColumnsSeen && !sawAs && parens.isEmpty()
                    val nextWord = nextSignificantWord(i + 1)
                    val subquery = !tableCols && nextWord in SUBQUERY_STARTERS
                    if (tableCols) {
                        tableColumnsSeen = true
                        if (atLineStart()) ensureIndent() else space()
                        out.append('(')
                        hardNewline()
                        parens += ParenKind.TABLE_COLUMNS
                    } else if (subquery) {
                        if (atLineStart()) {
                            ensureIndent()
                        } else if (needsSpaceBefore(tok, prev, prevWasUnary)) {
                            space()
                        } else {
                            trimSpaces()
                        }
                        out.append('(')
                        hardNewline()
                        parens += ParenKind.SUBQUERY
                    } else {
                        val p = prev
                        val tight = p != null && (p.text == "(" || p.text == "." || p.text == "::" ||
                            (p.kind == SqlKind.WORD && p.upper !in PAREN_SPACE_KEYWORDS) ||
                            (p.kind == SqlKind.QUOTED && !tok.spaceBefore))
                        if (atLineStart()) {
                            ensureIndent()
                        } else if (!tight) {
                            space()
                        } else {
                            trimSpaces()
                        }
                        out.append('(')
                        parens += ParenKind.NORMAL
                    }
                    prev = tok
                    prevWasUnary = false
                }
                tok.kind == SqlKind.OP && tok.text == ")" -> {
                    if (parens.isEmpty()) throw FormatAbortException()
                    val kind = parens.removeAt(parens.size - 1)
                    if (kind == ParenKind.NORMAL) {
                        trimSpaces()
                        if (atLineStart()) ensureIndent()
                        out.append(')')
                    } else {
                        hardNewline()
                        ensureIndent()
                        out.append(')')
                    }
                    prev = tok
                    prevWasUnary = false
                }
                tok.kind == SqlKind.OP && tok.text == "," -> {
                    trimSpaces()
                    out.append(',')
                    if (parens.lastOrNull() == ParenKind.TABLE_COLUMNS) {
                        hardNewline()
                    } else {
                        space()
                    }
                    prev = tok
                    prevWasUnary = false
                }
                tok.kind == SqlKind.OP && tok.text == "." -> {
                    trimSpaces()
                    if (atLineStart()) ensureIndent()
                    out.append('.')
                    prev = tok
                    prevWasUnary = false
                }
                tok.kind == SqlKind.OP && tok.text == "::" -> {
                    trimSpaces()
                    if (atLineStart()) ensureIndent()
                    out.append("::")
                    prev = tok
                    prevWasUnary = false
                }
                else -> {
                    val text = tok.text
                    val curUpper = tok.upper
                    if (tok.kind == SqlKind.WORD && curUpper == "AS" && parens.isEmpty()) sawAs = true
                    if (tok.kind == SqlKind.OP && (text == "+" || text == "-" || text == "~")) {
                        val unary = isUnaryContext(prev, prevWasUnary)
                        if (unary) {
                            if (atLineStart()) ensureIndent() else if (needsSpaceBefore(tok, prev, prevWasUnary)) space() else trimSpaces()
                            out.append(text)
                            prevWasUnary = true
                            prev = tok
                        } else {
                            if (atLineStart()) ensureIndent() else space()
                            out.append(text)
                            prevWasUnary = false
                            prev = tok
                        }
                    } else if (tok.kind == SqlKind.OP && text == "*") {
                        val p = prev
                        if (atLineStart()) {
                            ensureIndent()
                            out.append('*')
                        } else if (p != null && (p.text == "(" || p.text == "." || p.text == ",")) {
                            trimSpaces()
                            out.append('*')
                        } else {
                            space()
                            out.append('*')
                        }
                        prev = tok
                        prevWasUnary = false
                    } else {
                        if (atLineStart()) {
                            ensureIndent()
                        } else if (needsSpaceBefore(tok, prev, prevWasUnary)) {
                            space()
                        } else {
                            trimSpaces()
                        }
                        out.append(text)
                        prevWasUnary = false
                        prev = tok
                    }
                }
            }
            i++
        }
        if (parens.isNotEmpty()) throw FormatAbortException()
        return out.toString().trimEnd()
    }

    private fun hardNewline() {
        trimSpaces()
        if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
    }

    private fun atLineStart(): Boolean = out.isEmpty() || out.last() == '\n'

    private fun space() {
        if (!atLineStart() && out.last() != ' ') out.append(' ')
    }

    private fun trimSpaces() {
        while (out.isNotEmpty() && (out.last() == ' ' || out.last() == '\t')) out.setLength(out.length - 1)
    }

    private fun indentLevel(): Int =
        parens.count { it == ParenKind.SUBQUERY } + parens.count { it == ParenKind.TABLE_COLUMNS }

    private fun ensureIndent() {
        if (atLineStart()) repeat(indentLevel()) { out.append(opts.indent) }
    }

    private fun ensureIndentForMultilineComment() = ensureIndent()

    private fun canBreakClause(): Boolean {
        val top = parens.lastOrNull()
        return top == null || top == ParenKind.SUBQUERY
    }

    private fun nextSignificantWord(from: Int): String {
        var j = from
        while (j < tokens.size) {
            val t = tokens[j]
            if (t.kind == SqlKind.LINE_COMMENT || t.kind == SqlKind.BLOCK_COMMENT) {
                j++
                continue
            }
            return t.upper
        }
        return ""
    }

    private fun isUnaryContext(p: SqlTok?, prevUnary: Boolean): Boolean {
        if (prevUnary) return false
        if (p == null) return true
        if (p.kind == SqlKind.OP) return p.text !in setOf(")", "]")
        if (p.kind == SqlKind.WORD) return p.upper in UNARY_AFTER_KEYWORDS
        return false
    }

    private fun needsSpaceBefore(tok: SqlTok, p: SqlTok?, prevUnary: Boolean): Boolean {
        if (p == null) return false
        val text = tok.text
        if (text == "," || text == ";" || text == ")" || text == "." || text == "::") return false
        if (p.text == "(" || p.text == "." || p.text == "::") return false
        if (prevUnary) {
            // Unary sign attaches to its operand, except before another operator.
            return tok.kind == SqlKind.OP && text in setOf("+", "-", "~")
        }
        if (p.kind == SqlKind.WORD && tok.kind == SqlKind.QUOTED && !tok.spaceBefore) return false
        if (p.kind == SqlKind.WORD && tok.kind == SqlKind.STRING && !tok.spaceBefore) return false
        return true
    }

    private data class Phrase(val count: Int, val normalized: String)

    private fun matchClause(index: Int): Phrase? {
        val first = tokens[index]
        if (first.kind != SqlKind.WORD) return null
        val upper = first.text.uppercase(Locale.ROOT)
        val candidates = CLAUSE_PHRASES_BY_FIRST[upper] ?: return null
        for (phrase in candidates) {
            val words = phrase.split(' ')
            if (index + words.size > tokens.size) continue
            var ok = true
            val parts = ArrayList<String>(words.size)
            for (k in words.indices) {
                val t = tokens[index + k]
                if (t.kind != SqlKind.WORD) {
                    ok = false
                    break
                }
                parts += t.text.uppercase(Locale.ROOT)
            }
            if (ok && parts == words) return Phrase(words.size, phrase)
        }
        return null
    }

    private companion object {
        val SUBQUERY_STARTERS = setOf("SELECT", "WITH", "VALUES")

        val PAREN_SPACE_KEYWORDS = setOf(
            "IN", "EXISTS", "NOT", "AND", "OR", "VALUES", "FROM", "JOIN", "WHERE",
            "ON", "HAVING", "WHEN", "THEN", "ELSE", "CASE", "AS", "SELECT", "UNION",
            "ALL", "ANY", "SOME", "TABLE", "WITH", "OVER", "PARTITION", "BY", "ORDER",
            "GROUP", "USING", "RETURNING", "SET", "INTO", "UPDATE", "DELETE", "INSERT",
            "LIMIT", "OFFSET", "CHECK", "PRIMARY", "FOREIGN", "REFERENCES", "CONSTRAINT",
            "UNIQUE", "DEFAULT", "INDEX", "KEY", "ON", "FILTER", "WITHIN", "LATERAL",
            "EXCEPT", "INTERSECT", "FOR", "BETWEEN", "LIKE", "ILIKE", "IS", "DISTINCT",
            "CAST", "TRY_CAST", "EXTRACT", "TRIM", "SUBSTRING", "POSITION", "OVERLAY",
            "CONFLICT",
        )

        val UNARY_AFTER_KEYWORDS = setOf(
            "SELECT", "WHERE", "AND", "OR", "NOT", "WHEN", "THEN", "ELSE", "CASE",
            "DEFAULT", "VALUES", "SET", "RETURNING", "BY", "ON", "HAVING", "LIMIT",
            "OFFSET", "IN", "IS", "BETWEEN", "LIKE", "ILIKE", "AS", "FROM", "JOIN",
            "DISTINCT", "ALL", "ANY", "SOME", "EXISTS", "THEN", "ELSE", "RETURN",
            "OVER", "PARTITION", "ORDER", "GROUP", "USING", "WHEN", "INTERVAL",
            "RETURN", "EXEC", "EXECUTE", "THROW", "RAISE",
        )

        val CLAUSE_PHRASES = listOf(
            "CREATE TEMPORARY TABLE", "CREATE TEMP TABLE", "CREATE UNLOGGED TABLE", "CREATE TABLE",
            "LEFT OUTER JOIN", "RIGHT OUTER JOIN", "FULL OUTER JOIN", "NATURAL LEFT JOIN",
            "NATURAL RIGHT JOIN", "NATURAL FULL JOIN", "LEFT JOIN", "RIGHT JOIN", "FULL JOIN",
            "INNER JOIN", "CROSS JOIN", "NATURAL JOIN", "STRAIGHT_JOIN", "JOIN",
            "GROUP BY", "ORDER BY", "UNION ALL", "INSERT INTO", "REPLACE INTO", "DELETE FROM",
            "ON CONFLICT", "DO UPDATE", "DO NOTHING", "FOR UPDATE", "FOR SHARE",
            "MERGE INTO", "SELECT", "FROM", "WHERE", "HAVING", "WINDOW", "QUALIFY",
            "LIMIT", "OFFSET", "FETCH", "RETURNING", "UNION", "INTERSECT", "EXCEPT",
            "VALUES", "SET", "WITH", "UPDATE", "DELETE", "INSERT", "CREATE", "ALTER",
            "DROP", "TRUNCATE", "GRANT", "REVOKE", "EXPLAIN", "ANALYZE", "BEGIN",
            "COMMIT", "ROLLBACK", "SAVEPOINT", "PRAGMA", "SHOW", "DESCRIBE", "USE",
        )

        val CLAUSE_PHRASES_BY_FIRST: Map<String, List<String>> = run {
            val map = HashMap<String, MutableList<String>>()
            for (p in CLAUSE_PHRASES) {
                val first = p.substringBefore(' ')
                map.getOrPut(first) { ArrayList() }.add(p)
            }
            for ((k, v) in map) v.sortByDescending { it.count { ch -> ch == ' ' } }
            map
        }
    }
}

private val SQL_MULTI_OPS = listOf(
    "!~~*", "!~~", "~~*", "!~*", "#>>", "->>", "<=>", "::", ":=", "=>", "->",
    "#>", "#-", "@>", "<@", "@@", "@?", "||", "&&", "<<", ">>", "<>", "!=",
    "<=", ">=", "~*", "!~", "?|", "?&", "**", "!!", "||/", "|/",
).sortedByDescending { it.length }

private fun sqlTokens(src: String): List<SqlTok> {
    val out = ArrayList<SqlTok>()
    var i = 0
    var lineHasToken = false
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
        val start = i
        val c = src[i]
        val spaceBefore = sp
        fun emit(kind: SqlKind, end: Int): SqlTok {
            val t = SqlTok(kind, src.substring(start, end), spaceBefore, nl)
            out += t
            return t
        }
        // Line comment.
        if (c == '-' && src.getOrNull(i + 1) == '-') {
            i += 2
            while (i < src.length && src[i] != '\n') i++
            emit(SqlKind.LINE_COMMENT, i)
            lineHasToken = false
            continue
        }
        // Block comment (supports nesting).
        if (c == '/' && src.getOrNull(i + 1) == '*') {
            var depth = 1
            i += 2
            while (i < src.length && depth > 0) {
                if (src[i] == '/' && src.getOrNull(i + 1) == '*') {
                    depth++
                    i += 2
                } else if (src[i] == '*' && src.getOrNull(i + 1) == '/') {
                    depth--
                    i += 2
                } else {
                    i++
                }
            }
            if (depth != 0) throw FormatAbortException()
            emit(SqlKind.BLOCK_COMMENT, i)
            lineHasToken = true
            continue
        }
        // Strings with SQL quote doubling.
        if (c == '\'') {
            i = scanSqlQuoted(src, i, '\'', allowBackslashCheck = true)
            emit(SqlKind.STRING, i)
            lineHasToken = true
            continue
        }
        if (c == '"') {
            i = scanSqlQuoted(src, i, '"', allowBackslashCheck = false)
            emit(SqlKind.QUOTED, i)
            lineHasToken = true
            continue
        }
        if (c == '`') {
            i = scanSqlQuoted(src, i, '`', allowBackslashCheck = false)
            emit(SqlKind.QUOTED, i)
            lineHasToken = true
            continue
        }
        if (c == '[') {
            var j = i + 1
            while (j < src.length) {
                if (src[j] == ']') {
                    if (src.getOrNull(j + 1) == ']') {
                        j += 2
                        continue
                    }
                    j++
                    break
                }
                j++
            }
            if (j > src.length || src[j - 1] != ']') throw FormatAbortException()
            i = j
            emit(SqlKind.QUOTED, i)
            lineHasToken = true
            continue
        }
        if (c == ']') throw FormatAbortException()
        // PostgreSQL dollar-quoted string / parameter.
        if (c == '$') {
            val end = scanDollarQuote(src, i)
            if (end > 0) {
                i = end
                emit(SqlKind.STRING, i)
                lineHasToken = true
                continue
            }
            // $1 parameters / identifiers containing $ are scanned as words.
        }
        // '?' numbered parameters.
        if (c == '?' && src.getOrNull(i + 1)?.isDigit() == true) {
            i++
            while (i < src.length && src[i].isDigit()) i++
            emit(SqlKind.WORD, i)
            lineHasToken = true
            continue
        }
        // Prefixed string literals: N'...', E'...', B'...', X'...', U&'...'.
        if (c in "nNeEbBxX" && src.getOrNull(i + 1) == '\'') {
            i = scanSqlQuoted(src, i + 1, '\'', allowBackslashCheck = true)
            emit(SqlKind.STRING, i)
            lineHasToken = true
            continue
        }
        if ((c == 'U' || c == 'u') && src.getOrNull(i + 1) == '&' && src.getOrNull(i + 2) == '\'') {
            i = scanSqlQuoted(src, i + 2, '\'', allowBackslashCheck = true)
            emit(SqlKind.STRING, i)
            lineHasToken = true
            continue
        }
        // :name bind parameter (but not ::).
        if (c == ':' && src.getOrNull(i + 1) != ':' && src.getOrNull(i + 1) != '=' &&
            src.getOrNull(i + 1)?.let { isSqlIdentPart(it) } == true &&
            (i == 0 || src[i - 1] != ':')
        ) {
            i++
            while (i < src.length && isSqlIdentPart(src[i])) i++
            emit(SqlKind.WORD, i)
            lineHasToken = true
            continue
        }
        // Words / keywords / @variables.
        if (isSqlIdentStart(c) || (c == '@' && src.getOrNull(i + 1)?.let { it == '@' || isSqlIdentStart(it) } == true)) {
            i++
            while (i < src.length && (isSqlIdentPart(src[i]) || src[i] == '@')) i++
            val word = src.substring(start, i)
            // Reject MySQL DELIMITER scripts: they depend on client-side line parsing.
            if (word.equals("DELIMITER", ignoreCase = true) && !lineHasToken) throw FormatAbortException()
            emit(SqlKind.WORD, i)
            lineHasToken = true
            continue
        }
        // Numbers.
        if (c.isDigit() || (c == '.' && src.getOrNull(i + 1)?.isDigit() == true)) {
            i++
            var seenDot = c == '.'
            while (i < src.length) {
                val ch = src[i]
                when {
                    ch.isDigit() || ch.isLetter() || ch == '_' -> i++
                    ch == '.' && !seenDot && src.getOrNull(i + 1) != '.' -> {
                        seenDot = true
                        i++
                    }
                    (ch == '+' || ch == '-') && i > start && src[i - 1] in "eE" -> i++
                    else -> break
                }
            }
            emit(SqlKind.NUMBER, i)
            lineHasToken = true
            continue
        }
        // Safe multi-char operators.
        val op = SQL_MULTI_OPS.firstOrNull { src.startsWith(it, i) }
        if (op != null) {
            i += op.length
            emit(SqlKind.OP, i)
            lineHasToken = true
            continue
        }
        if (c == '#' || c == '\\') throw FormatAbortException()
        if (c in "(),.;:+-*/%<>=!~^&|@?") {
            i++
            emit(SqlKind.OP, i)
            lineHasToken = true
            continue
        }
        throw FormatAbortException()
    }
    return out
}

private fun isSqlIdentStart(c: Char): Boolean = c.isLetter() || c == '_' || c == '$' || c.code >= 0x80
private fun isSqlIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$' || c.code >= 0x80

private fun scanSqlQuoted(src: String, start: Int, quote: Char, allowBackslashCheck: Boolean): Int {
    var i = start + 1
    while (i < src.length) {
        val ch = src[i]
        if (ch == quote) {
            if (src.getOrNull(i + 1) == quote) {
                i += 2
                continue
            }
            return i + 1
        }
        if (allowBackslashCheck && ch == '\\') {
            val next = src.getOrNull(i + 1)
            if (next == quote) {
                // Dialect-dependent escape; refuse to guess.
                throw FormatAbortException()
            }
            if (next == '\\') {
                i += 2
                continue
            }
        }
        i++
    }
    throw FormatAbortException()
}

/** Returns the end offset of a PostgreSQL dollar-quoted string, or -1 if `$` is not one. */
private fun scanDollarQuote(src: String, start: Int): Int {
    var j = start + 1
    while (j < src.length && (src[j].isLetterOrDigit() || src[j] == '_')) j++
    if (j >= src.length || src[j] != '$') return -1
    val tagInner = src.substring(start + 1, j)
    if (tagInner.isNotEmpty() && !isSqlIdentStart(tagInner[0])) return -1
    val delim = src.substring(start, j + 1)
    val close = src.indexOf(delim, j + 1)
    if (close < 0) throw FormatAbortException()
    return close + delim.length
}
