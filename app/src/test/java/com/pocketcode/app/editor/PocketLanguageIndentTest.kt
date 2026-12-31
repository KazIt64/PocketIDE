package com.pocketcode.app.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketLanguageIndentTest {

    @Test
    fun braceLanguagesIndentAfterOpenersAndCaseLabels() {
        val kinds = listOf("js", "java", "kt", "cpp", "cs", "rs", "go", "php")
        for (kind in kinds) {
            assertEquals(kind, 4, AutoIndent.indentAdvance(kind, "if (ok) {", 4))
            assertEquals(kind, 2, AutoIndent.indentAdvance(kind, "val xs = [", 2))
            assertEquals(kind, 4, AutoIndent.indentAdvance(kind, "call(", 4))
            assertEquals(kind, 4, AutoIndent.indentAdvance(kind, "if (ok) { // comment", 4))
            assertEquals(kind, 4, AutoIndent.indentAdvance(kind, "case 1:", 4))
            assertEquals(kind, 4, AutoIndent.indentAdvance(kind, "default:", 4))
            assertEquals(kind, 0, AutoIndent.indentAdvance(kind, "val x = 1", 4))
            assertEquals(kind, 0, AutoIndent.indentAdvance(kind, "// if (ok) {", 4))
        }
        for (kind in listOf("css", "json", "form")) {
            assertEquals(kind, 2, AutoIndent.indentAdvance(kind, "  \"items\": [", 2))
            assertEquals(kind, 4, AutoIndent.indentAdvance(kind, ".card {", 4))
            assertEquals(kind, 0, AutoIndent.indentAdvance(kind, "  \"a\": 1,", 2))
        }
    }

    @Test
    fun pythonYamlSqlAndLuaIndentCorrectly() {
        assertEquals(4, AutoIndent.indentAdvance("py", "def greet(name):", 4))
        assertEquals(4, AutoIndent.indentAdvance("py", "if x > 0: # check", 4))
        assertEquals(4, AutoIndent.indentAdvance("py", "items = [", 4))
        assertEquals(0, AutoIndent.indentAdvance("py", "x = 'a:b'", 4))

        assertEquals(2, AutoIndent.indentAdvance("yaml", "services:", 2))
        assertEquals(2, AutoIndent.indentAdvance("yaml", "run: |", 2))
        assertEquals(2, AutoIndent.indentAdvance("yaml", "  -", 2))
        assertEquals(0, AutoIndent.indentAdvance("yaml", "name: pocket", 2))

        assertEquals(4, AutoIndent.indentAdvance("sql", "CREATE TABLE users (", 4))
        assertEquals(4, AutoIndent.indentAdvance("sql", "BEGIN -- start", 4))
        assertEquals(0, AutoIndent.indentAdvance("sql", "SELECT * FROM users;", 4))

        assertEquals(2, AutoIndent.indentAdvance("lua", "if ok then", 2))
        assertEquals(2, AutoIndent.indentAdvance("lua", "local function run()", 2))
        assertEquals(0, AutoIndent.indentAdvance("lua", "print('hi')", 2))
    }

    @Test
    fun htmlXmlAndJsxIndentOpeningTagsButSkipVoidAndSelfClosing() {
        assertEquals(2, AutoIndent.indentAdvance("html", "<div class=\"box\">", 2))
        assertEquals(0, AutoIndent.indentAdvance("html", "<br>", 2))
        assertEquals(0, AutoIndent.indentAdvance("html", "<img src=\"a.png\">", 2))
        assertEquals(0, AutoIndent.indentAdvance("html", "<input type=\"text\" />", 2))
        assertEquals(0, AutoIndent.indentAdvance("html", "</div>", 2))
        assertEquals(0, AutoIndent.indentAdvance("html", "<!-- comment -->", 2))

        assertEquals(4, AutoIndent.indentAdvance("xml", "<LinearLayout>", 4))
        assertEquals(0, AutoIndent.indentAdvance("xml", "<View />", 4))
        assertEquals(0, AutoIndent.indentAdvance("xml", "<?xml version=\"1.0\"?>", 4))

        assertEquals(2, AutoIndent.indentAdvance("js", "return <Card>", 2))
    }

    @Test
    fun plainTextAndMarkdownDoNotAddExtraIndent() {
        assertEquals(0, AutoIndent.indentAdvance("txt", "hello:", 4))
        assertEquals(0, AutoIndent.indentAdvance("md", "# heading {", 4))
    }

    @Test
    fun pairNewlineDetectionMatchesBracketsAndTags() {
        assertTrue(AutoIndent.isBetweenAutoIndentPair("kt", "fun main() {", "}"))
        assertTrue(AutoIndent.isBetweenAutoIndentPair("json", "  [", "]"))
        assertTrue(AutoIndent.isBetweenAutoIndentPair("py", "call(", ")"))
        assertTrue(AutoIndent.isBetweenAutoIndentPair("html", "<div>", "</div>"))
        assertTrue(AutoIndent.isBetweenAutoIndentPair("xml", "<item>", "</item>"))
        assertTrue(AutoIndent.isBetweenAutoIndentPair("js", "<App>", "</App>"))

        assertFalse(AutoIndent.isBetweenAutoIndentPair("html", "<div>", "</span>"))
        assertFalse(AutoIndent.isBetweenAutoIndentPair("txt", "{", "}"))
        assertFalse(AutoIndent.isBetweenAutoIndentPair("md", "(", ")"))
    }
}
