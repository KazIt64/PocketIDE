package com.pocketcode.app.data.workspace.run.host

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.pocketcode.app.data.workspace.run.SqlColumnInfo
import com.pocketcode.app.data.workspace.run.SqlItem
import com.pocketcode.app.data.workspace.run.SqlLogic
import com.pocketcode.app.data.workspace.run.SqlMeta
import com.pocketcode.app.data.workspace.run.SqlMode
import com.pocketcode.app.data.workspace.run.SqlStatementResult
import com.pocketcode.app.data.workspace.run.SqlTableInfo
import java.io.File
import java.util.Locale

/**
 * Executes SQL scripts with the Android framework SQLite engine inside the
 * `:engine_sql` process. Supports sqlite3-style meta commands and emits both
 * console text and structured [SqlStatementResult] / schema events.
 */
class SqlRuntime : EngineRuntime {

    override fun execute(spec: RuntimeSpec, control: EngineControl): Int {
        var headers = parseBool(spec.options["headers"], default = true)
        var mode = SqlMode.fromKey(spec.options["mode"]) ?: SqlMode.TABLE
        val stopOnError = parseBool(spec.options["stopOnError"], default = false)

        val defaultDb = resolveDatabaseFile(spec, spec.options["databasePath"])
        var currentFile = defaultDb
        var db: SQLiteDatabase? = null

        fun open(file: File): SQLiteDatabase {
            if (file.path != ":memory:") file.parentFile?.mkdirs()
            return SQLiteDatabase.openOrCreateDatabase(file, null)
        }

        fun closeCurrent() {
            runCatching { db?.close() }
            db = null
        }

        fun ensureDb(): SQLiteDatabase {
            db?.let { if (it.isOpen) return it }
            val opened = open(currentFile)
            db = opened
            return opened
        }

        fun schemaSnapshot(): List<SqlTableInfo> {
            val database = db ?: return emptyList()
            if (!database.isOpen) return emptyList()
            val tables = ArrayList<SqlTableInfo>()
            runCatching {
                database.rawQuery(
                    "SELECT name, sql FROM sqlite_master WHERE type IN ('table','view') AND name NOT LIKE 'sqlite_%' ORDER BY name",
                    null,
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(0) ?: continue
                        val ddl = cursor.getString(1).orEmpty()
                        val columns = ArrayList<SqlColumnInfo>()
                        val quoted = name.replace("\"", "\"\"")
                        runCatching {
                            database.rawQuery("PRAGMA table_info(\"$quoted\")", null).use { colCursor ->
                                val nameIdx = colCursor.getColumnIndex("name")
                                val typeIdx = colCursor.getColumnIndex("type")
                                val notNullIdx = colCursor.getColumnIndex("notnull")
                                val pkIdx = colCursor.getColumnIndex("pk")
                                while (colCursor.moveToNext()) {
                                    columns.add(
                                        SqlColumnInfo(
                                            name = if (nameIdx >= 0) colCursor.getString(nameIdx).orEmpty() else "",
                                            type = if (typeIdx >= 0) colCursor.getString(typeIdx).orEmpty() else "",
                                            notNull = notNullIdx >= 0 && colCursor.getInt(notNullIdx) != 0,
                                            primaryKey = pkIdx >= 0 && colCursor.getInt(pkIdx) != 0,
                                        ),
                                    )
                                }
                            }
                        }
                        tables.add(SqlTableInfo(name = name, sql = ddl, columns = columns))
                    }
                }
            }
            return tables
        }

        var exitCode = 0
        var stopped = false

        try {
            ensureDb()
            val items = SqlLogic.splitStatements(spec.content)
            for (item in items) {
                if (control.isStopRequested) {
                    stopped = true
                    exitCode = 130
                    break
                }
                when (item) {
                    is SqlItem.Meta -> {
                        when (val meta = item.meta) {
                            is SqlMeta.Tables -> {
                                val started = System.nanoTime()
                                val result = try {
                                    queryResult(
                                        ensureDb(),
                                        item.raw,
                                        "TABLES",
                                        "SELECT name FROM sqlite_master WHERE type IN ('table','view') AND name NOT LIKE 'sqlite_%' ORDER BY name",
                                        started,
                                    )
                                } catch (e: Exception) {
                                    errorResult(item.raw, "TABLES", e, started)
                                }
                                emitResult(control, result, mode, headers)
                                if (result.error != null) {
                                    exitCode = 1
                                    if (stopOnError) break
                                }
                            }
                            is SqlMeta.Schema -> {
                                val started = System.nanoTime()
                                val result = try {
                                    val database = ensureDb()
                                    val filter = meta.table
                                    val sql: String
                                    val args: Array<String>?
                                    if (filter.isNullOrBlank()) {
                                        sql = "SELECT sql FROM sqlite_master WHERE sql IS NOT NULL AND type IN ('table','view','index','trigger') ORDER BY type, name"
                                        args = null
                                    } else {
                                        sql = "SELECT sql FROM sqlite_master WHERE sql IS NOT NULL AND name = ?"
                                        args = arrayOf(filter)
                                    }
                                    val cursor = if (args == null) database.rawQuery(sql, null) else database.rawQuery(sql, args)
                                    val rows = ArrayList<List<String?>>()
                                    cursor.use {
                                        while (it.moveToNext()) rows.add(listOf(it.getString(0)))
                                    }
                                    SqlStatementResult(
                                        sql = item.raw,
                                        action = "SCHEMA",
                                        columns = listOf("sql"),
                                        rows = rows,
                                        durationMs = elapsedMs(started),
                                    )
                                } catch (e: Exception) {
                                    errorResult(item.raw, "SCHEMA", e, started)
                                }
                                if (result.error == null) {
                                    val text = result.rows.mapNotNull { it.firstOrNull() }.joinToString("\n")
                                    if (text.isNotEmpty()) control.writeStdout(text + "\n")
                                } else {
                                    control.writeStderr("Error: ${result.error}\n")
                                    exitCode = 1
                                    if (stopOnError) break
                                }
                                control.emitSqlResult(result)
                            }
                            is SqlMeta.Headers -> {
                                headers = meta.on
                            }
                            is SqlMeta.Mode -> {
                                mode = meta.mode
                            }
                            is SqlMeta.Open -> {
                                val resolved = resolveOpenPath(meta.path, spec)
                                val opened = runCatching {
                                    closeCurrent()
                                    val newDb = open(resolved)
                                    // Force-open/validate so a bad path fails right away.
                                    newDb.rawQuery("SELECT count(*) FROM sqlite_master", null).use { it.moveToFirst() }
                                    currentFile = resolved
                                    db = newDb
                                }
                                if (opened.isFailure) {
                                    val message = opened.exceptionOrNull()?.message ?: "Could not open database"
                                    control.writeStderr("Error: $message\n")
                                    exitCode = 1
                                    if (stopOnError) break
                                }
                            }
                            is SqlMeta.Help -> {
                                control.writeStdout(HELP_TEXT + "\n")
                            }
                            is SqlMeta.Unknown -> {
                                control.writeStderr("Error: unknown command or invalid arguments: \"${meta.line}\". Enter \".help\" for help\n")
                                exitCode = 1
                                if (stopOnError) break
                            }
                            is SqlMeta.Error -> {
                                control.writeStderr("Error: ${meta.message}\n")
                                exitCode = 1
                                if (stopOnError) break
                            }
                        }
                    }
                    is SqlItem.Statement -> {
                        val started = System.nanoTime()
                        val result = try {
                            executeStatement(ensureDb(), item.sql, started)
                        } catch (e: Exception) {
                            errorResult(item.sql, firstKeyword(item.sql) ?: "SQL", e, started)
                        }
                        emitResult(control, result, mode, headers)
                        if (result.error != null) {
                            exitCode = 1
                            if (stopOnError) break
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            control.writeStderr("SQL error: ${t.message ?: t.javaClass.simpleName}\n")
            exitCode = 1
        } finally {
            val schema = runCatching { schemaSnapshot() }.getOrDefault(emptyList())
            if (schema.isNotEmpty()) control.emitSqlSchema(schema)
            closeCurrent()
        }
        return if (stopped) 130 else exitCode
    }

    private fun emitResult(
        control: EngineControl,
        result: SqlStatementResult,
        mode: SqlMode,
        headers: Boolean,
    ) {
        if (result.error != null) {
            control.writeStderr("Error: ${result.error}\n")
        } else {
            val text = SqlLogic.formatResult(result, mode, headers)
            control.writeStdout(text + "\n")
        }
        control.emitSqlResult(result)
    }

    private fun executeStatement(db: SQLiteDatabase, sql: String, started: Long): SqlStatementResult {
        val action = firstKeyword(sql) ?: "SQL"
        return if (isQueryStatement(sql)) {
            queryResult(db, sql, action, sql, started)
        } else {
            db.execSQL(sql)
            val changes = queryChanges(db)
            SqlStatementResult(
                sql = sql,
                action = action,
                changes = changes,
                durationMs = elapsedMs(started),
            )
        }
    }

    private fun queryResult(
        db: SQLiteDatabase,
        originalSql: String,
        action: String,
        query: String,
        started: Long,
    ): SqlStatementResult {
        val rows = ArrayList<List<String?>>()
        val columns: List<String>
        db.rawQuery(query, null).use { cursor ->
            columns = cursor.columnNames.toList()
            while (cursor.moveToNext()) {
                val row = ArrayList<String?>(columns.size)
                for (i in columns.indices) {
                    row.add(readCell(cursor, i))
                }
                rows.add(row)
            }
        }
        return SqlStatementResult(
            sql = originalSql,
            action = action,
            columns = columns,
            rows = rows,
            durationMs = elapsedMs(started),
        )
    }

    private fun readCell(cursor: Cursor, index: Int): String? {
        return when (cursor.getType(index)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_BLOB -> {
                val bytes = cursor.getBlob(index) ?: return null
                "0x" + bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
            }
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index).toString()
            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index).toString()
            else -> cursor.getString(index)
        }
    }

    private fun queryChanges(db: SQLiteDatabase): Int {
        return runCatching {
            db.rawQuery("SELECT changes()", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
        }.getOrDefault(0)
    }

    private fun errorResult(sql: String, action: String, e: Exception, started: Long): SqlStatementResult =
        SqlStatementResult(
            sql = sql,
            action = action,
            error = e.message ?: e.javaClass.simpleName,
            durationMs = elapsedMs(started),
        )

    private fun elapsedMs(started: Long): Long = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0L)

    private fun resolveDatabaseFile(spec: RuntimeSpec, option: String?): File {
        if (!option.isNullOrBlank()) {
            val file = File(option)
            return if (file.isAbsolute) file else File(spec.workspaceDir, option)
        }
        val normalized = spec.path.replace('\\', '/').trimStart('/')
        val fileName = normalized.substringAfterLast('/')
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        val base = fileName.substringBeforeLast('.').ifBlank { "run" }
        return if (ext == "db" || ext == "sqlite") {
            File(spec.workspaceDir, normalized)
        } else {
            File(File(spec.buildDir, "sql"), "$base.db")
        }
    }

    private fun resolveOpenPath(path: String, spec: RuntimeSpec): File {
        val file = File(path)
        return if (file.isAbsolute) file else File(spec.workspaceDir, path)
    }

    private fun parseBool(value: String?, default: Boolean): Boolean {
        if (value == null) return default
        return when (value.trim().lowercase(Locale.US)) {
            "on", "1", "true", "yes" -> true
            "off", "0", "false", "no" -> false
            else -> default
        }
    }

    companion object {
        private val HELP_TEXT = listOf(
            ".tables                 List tables and views",
            ".schema [table]         Show CREATE statements",
            ".headers on|off         Toggle column headers in query output",
            ".mode table|list|csv|json  Set output formatting mode",
            ".open <path>            Open another database file",
            ".help                   Show this help",
        ).joinToString("\n")

        private val QUERY_KEYWORDS = setOf("SELECT", "VALUES", "EXPLAIN")

        internal fun firstKeyword(sql: String): String? {
            var i = 0
            val n = sql.length
            while (i < n) {
                val c = sql[i]
                if (c.isWhitespace()) {
                    i++
                    continue
                }
                if (c == '-' && i + 1 < n && sql[i + 1] == '-') {
                    val end = sql.indexOf('\n', i + 2)
                    i = if (end < 0) n else end + 1
                    continue
                }
                if (c == '/' && i + 1 < n && sql[i + 1] == '*') {
                    val end = sql.indexOf("*/", i + 2)
                    i = if (end < 0) n else end + 2
                    continue
                }
                break
            }
            if (i >= n) return null
            val start = i
            while (i < n && (sql[i].isLetter() || sql[i] == '_')) i++
            return if (i > start) sql.substring(start, i).uppercase(Locale.US) else null
        }

        private val DML_RE = Regex("(?i)\\b(insert|update|delete|replace)\\b")

        internal fun isQueryStatement(sql: String): Boolean {
            val keyword = firstKeyword(sql) ?: return false
            return when (keyword) {
                in QUERY_KEYWORDS -> true
                "WITH" -> !DML_RE.containsMatchIn(stripComments(sql))
                "PRAGMA" -> !stripComments(sql).contains('=')
                else -> false
            }
        }

        private fun stripComments(sql: String): String {
            val withoutBlock = sql.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
            return withoutBlock.replace(Regex("--[^\\n]*"), " ")
        }
    }
}
