package com.pocketcode.app.data.workspace.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SqlEngineTest {

    private fun statements(sql: String): List<String> = SqlLogic.splitStatementsPure(sql)

    @Test
    fun splitStatementsHandlesMultipleStatements() {
        val sql = "CREATE TABLE t (id INTEGER);\nINSERT INTO t VALUES (1);\nSELECT * FROM t;"
        val result = statements(sql)
        assertEquals(3, result.size)
        assertEquals("CREATE TABLE t (id INTEGER);", result[0])
        assertEquals("INSERT INTO t VALUES (1);", result[1])
        assertEquals("SELECT * FROM t;", result[2])
    }

    @Test
    fun splitStatementsHandlesSemicolonsInStrings() {
        val sql = "INSERT INTO t VALUES ('a;b;c');\nSELECT * FROM t;"
        val result = statements(sql)
        assertEquals(2, result.size)
        assertEquals("INSERT INTO t VALUES ('a;b;c');", result[0])
        assertEquals("SELECT * FROM t;", result[1])
    }

    @Test
    fun splitStatementsHandlesDoubleQuotedStringsAndIdentifiers() {
        val sql = "INSERT INTO t VALUES (\"a;b\");\nSELECT \"x;y\" FROM t;"
        val result = statements(sql)
        assertEquals(2, result.size)
        assertEquals("INSERT INTO t VALUES (\"a;b\");", result[0])
        assertEquals("SELECT \"x;y\" FROM t;", result[1])
    }

    @Test
    fun splitStatementsIgnoresTrailingSemicolon() {
        val result = statements("SELECT * FROM t;;")
        assertEquals(1, result.size)
        assertEquals("SELECT * FROM t;", result[0])
    }

    @Test
    fun splitStatementsEmptyInput() {
        assertEquals(0, statements("").size)
        assertEquals(0, statements("   \n  \n").size)
    }

    @Test
    fun splitStatementsIgnoresSemicolonsInComments() {
        val sql = "-- comment; still comment\nSELECT 1; /* block; comment */ SELECT 2;"
        val result = statements(sql)
        assertEquals(2, result.size)
        assertTrue(result[0].contains("SELECT 1"))
        assertTrue(result[1].contains("SELECT 2"))
    }

    @Test
    fun splitStatementsKeepsTriggerBodyTogether() {
        val sql = """
            CREATE TRIGGER trg AFTER INSERT ON t
            BEGIN
              UPDATE counts SET n = n + 1;
              INSERT INTO log VALUES (NEW.id);
            END;
            SELECT * FROM counts;
        """.trimIndent()
        val result = statements(sql)
        assertEquals(2, result.size)
        assertTrue(result[0].startsWith("CREATE TRIGGER"))
        assertTrue(result[0].contains("END;"))
        assertEquals("SELECT * FROM counts;", result[1])
    }

    @Test
    fun splitStatementsExtractsMetaCommands() {
        val items = SqlLogic.splitStatements(".tables\nSELECT 1;\n.headers off\n.mode json\nSELECT 2;")
        assertEquals(5, items.size)
        assertEquals(SqlItem.Meta(SqlMeta.Tables, ".tables"), items[0])
        assertEquals(SqlItem.Statement("SELECT 1;"), items[1])
        assertEquals(SqlItem.Meta(SqlMeta.Headers(false), ".headers off"), items[2])
        assertEquals(SqlItem.Meta(SqlMeta.Mode(SqlMode.JSON), ".mode json"), items[3])
        assertEquals(SqlItem.Statement("SELECT 2;"), items[4])
    }

    @Test
    fun leadingMetaAndSqlOnSameLineIsNotMeta() {
        val items = SqlLogic.splitStatements("SELECT '.tables';")
        assertEquals(1, items.size)
        assertTrue(items[0] is SqlItem.Statement)
    }

    @Test
    fun parseMetaCommands() {
        assertEquals(SqlMeta.Tables, SqlLogic.parseMeta(".tables"))
        assertEquals(SqlMeta.Schema(null), SqlLogic.parseMeta(".schema"))
        assertEquals(SqlMeta.Schema("users"), SqlLogic.parseMeta(".schema users"))
        assertEquals(SqlMeta.Schema("users"), SqlLogic.parseMeta(".schema \"users\""))
        assertEquals(SqlMeta.Headers(true), SqlLogic.parseMeta(".headers on"))
        assertEquals(SqlMeta.Headers(false), SqlLogic.parseMeta(".headers off"))
        assertEquals(SqlMeta.Mode(SqlMode.TABLE), SqlLogic.parseMeta(".mode table"))
        assertEquals(SqlMeta.Mode(SqlMode.LIST), SqlLogic.parseMeta(".mode list"))
        assertEquals(SqlMeta.Mode(SqlMode.CSV), SqlLogic.parseMeta(".mode csv"))
        assertEquals(SqlMeta.Mode(SqlMode.JSON), SqlLogic.parseMeta(".mode json"))
        assertEquals(SqlMeta.Open("/tmp/test.db"), SqlLogic.parseMeta(".open /tmp/test.db"))
        assertEquals(SqlMeta.Help, SqlLogic.parseMeta(".help"))
        assertTrue(SqlLogic.parseMeta(".mode bogus") is SqlMeta.Error)
        assertTrue(SqlLogic.parseMeta(".headers maybe") is SqlMeta.Error)
        assertTrue(SqlLogic.parseMeta(".open") is SqlMeta.Error)
        assertTrue(SqlLogic.parseMeta(".nope") is SqlMeta.Unknown)
    }

    @Test
    fun sqlModeFromKeyAcceptsAliases() {
        assertEquals(SqlMode.TABLE, SqlMode.fromKey("table"))
        assertEquals(SqlMode.TABLE, SqlMode.fromKey("column"))
        assertEquals(SqlMode.LIST, SqlMode.fromKey("LIST"))
        assertEquals(SqlMode.CSV, SqlMode.fromKey("csv"))
        assertEquals(SqlMode.JSON, SqlMode.fromKey(" json "))
        assertEquals(null, SqlMode.fromKey("bogus"))
        assertEquals(null, SqlMode.fromKey(null))
    }

    @Test
    fun formatTableAlignsColumnsAndNulls() {
        val rows = listOf(listOf("1", "Alice"), listOf("2", null))
        val formatted = SqlLogic.formatTable(listOf("id", "name"), rows, headers = true)
        val lines = formatted.lines()
        assertEquals("+----+-------+", lines[0])
        assertEquals("| id | name  |", lines[1])
        assertEquals("+----+-------+", lines[2])
        assertEquals("| 1  | Alice |", lines[3])
        assertEquals("| 2  | NULL  |", lines[4])
        assertEquals("+----+-------+", lines[5])
    }

    @Test
    fun formatTableWithoutHeaders() {
        val formatted = SqlLogic.formatTable(
            listOf("id", "name"),
            listOf(listOf("1", "Alice")),
            headers = false,
        )
        val lines = formatted.lines()
        assertEquals("+---+-------+", lines[0])
        assertEquals("| 1 | Alice |", lines[1])
        assertEquals("+---+-------+", lines[2])
    }

    @Test
    fun formatCsvQuotesAndNulls() {
        val rows = listOf(listOf("a,b", "say \"hi\""), listOf(null, "plain"))
        val csv = SqlLogic.formatCsv(listOf("x", "y"), rows, headers = true)
        assertEquals(
            "x,y\n\"a,b\",\"say \"\"hi\"\"\"\n,plain",
            csv,
        )
    }

    @Test
    fun formatJsonEscapesAndKeepsNulls() {
        val rows = listOf(listOf("a\"b", null), listOf("line\nbreak", "ok"))
        val json = SqlLogic.formatJson(listOf("x", "y"), rows)
        assertEquals(
            "[{\"x\":\"a\\\"b\",\"y\":null},{\"x\":\"line\\nbreak\",\"y\":\"ok\"}]",
            json,
        )
    }

    @Test
    fun formatListAndResultDispatch() {
        val rows = listOf(listOf("1", "Alice"), listOf("2", null))
        val list = SqlLogic.formatResult(
            SqlStatementResult(
                sql = "SELECT 1",
                action = "SELECT",
                columns = listOf("id", "name"),
                rows = rows,
                durationMs = 1,
            ),
            SqlMode.LIST,
            headers = true,
        )
        assertEquals("id|name\n1|Alice\n2|", list)
        val csv = SqlLogic.formatResult(
            SqlStatementResult(
                sql = "SELECT 1",
                action = "SELECT",
                columns = listOf("id", "name"),
                rows = rows,
            ),
            SqlMode.CSV,
            headers = false,
        )
        assertEquals("1,Alice\n2,", csv)

        val changes = SqlLogic.formatResult(
            SqlStatementResult(sql = "UPDATE t SET x=1", action = "UPDATE", changes = 2),
            SqlMode.TABLE,
            headers = true,
        )
        assertEquals("OK (2 rows affected)", changes)

        val oneChange = SqlLogic.formatResult(
            SqlStatementResult(sql = "DELETE FROM t WHERE id=1", action = "DELETE", changes = 1),
            SqlMode.TABLE,
            headers = true,
        )
        assertEquals("OK (1 row affected)", oneChange)

        val error = SqlLogic.formatResult(
            SqlStatementResult(sql = "SELECT bad", action = "SELECT", error = "no such column: bad"),
            SqlMode.TABLE,
            headers = true,
        )
        assertEquals("Error: no such column: bad", error)
    }
}
