package com.pocketcode.app.data.workspace.run

import kotlinx.serialization.Serializable

/** A single statement result from the SQL engine (workspace grid + console output). */
@Serializable
data class SqlStatementResult(
    val sql: String,
    val action: String,
    val columns: List<String> = emptyList(),
    val rows: List<List<String?>> = emptyList(),
    val changes: Int = 0,
    val durationMs: Long = 0L,
    val error: String? = null,
) {
    val isQuery: Boolean get() = columns.isNotEmpty()
}

/** Column metadata in the SQL workspace schema tree. */
@Serializable
data class SqlColumnInfo(
    val name: String,
    val type: String = "",
    val notNull: Boolean = false,
    val primaryKey: Boolean = false,
)

/** Table metadata sent by the SQL engine's `.schema` meta command. */
@Serializable
data class SqlTableInfo(
    val name: String,
    val sql: String = "",
    val columns: List<SqlColumnInfo> = emptyList(),
)

/** Output formatting modes supported by the SQL engine and workspace. */
enum class SqlMode(val key: String) {
    TABLE("table"),
    LIST("list"),
    CSV("csv"),
    JSON("json");

    companion object {
        fun fromKey(key: String?): SqlMode? = when (key?.trim()?.lowercase()) {
            "table", "column", "box", "qbox" -> TABLE
            "list" -> LIST
            "csv" -> CSV
            "json" -> JSON
            else -> null
        }
    }
}

/** Meta (dot) commands understood by the SQL engine. */
sealed interface SqlMeta {
    data object Tables : SqlMeta
    data class Schema(val table: String?) : SqlMeta
    data class Headers(val on: Boolean) : SqlMeta
    data class Mode(val mode: SqlMode) : SqlMeta
    data class Open(val path: String) : SqlMeta
    data object Help : SqlMeta
    data class Unknown(val line: String) : SqlMeta
    data class Error(val message: String) : SqlMeta
}

sealed interface SqlItem {
    data class Statement(val sql: String) : SqlItem
    data class Meta(val meta: SqlMeta, val raw: String) : SqlItem
}
