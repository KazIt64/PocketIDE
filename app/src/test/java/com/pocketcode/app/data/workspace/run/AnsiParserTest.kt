package com.pocketcode.app.data.workspace.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnsiParserTest {

    private fun textOf(line: AnsiLine): String = line.spans.joinToString("") { it.text }

    @Test
    fun plainTextProducesOneLineWithDefaultStyle() {
        val lines = AnsiParser.parse("hello world")
        assertEquals(1, lines.size)
        assertEquals("hello world", textOf(lines[0]))
        assertEquals(AnsiStyle(), lines[0].spans.single().style)
    }

    @Test
    fun emptyInputProducesNoLines() {
        assertTrue(AnsiParser.parse("").isEmpty())
    }

    @Test
    fun newlineSplitsLinesAndTrailingNewlineDoesNotAddEmptyLine() {
        val lines = AnsiParser.parse("a\nb\n")
        assertEquals(2, lines.size)
        assertEquals("a", textOf(lines[0]))
        assertEquals("b", textOf(lines[1]))
    }

    @Test
    fun sgrColorsAndReset() {
        val lines = AnsiParser.parse("\u001b[31mred\u001b[0m plain")
        val spans = lines.single().spans
        assertEquals(2, spans.size)
        assertEquals("red", spans[0].text)
        assertEquals(0xFFCD3131.toInt(), spans[0].style.fg)
        assertEquals(" plain", spans[1].text)
        assertNull(spans[1].style.fg)
    }

    @Test
    fun sgrBoldAndBrightAndBackground() {
        val lines = AnsiParser.parse("\u001b[1;92;44mgo\u001b[22;39;49m")
        val style = lines.single().spans.first().style
        assertTrue(style.bold)
        assertEquals(0xFF23D18B.toInt(), style.fg)
        assertEquals(0xFF2472C8.toInt(), style.bg)
    }

    @Test
    fun sgr256ColorAndTrueColor() {
        val lines = AnsiParser.parse("\u001b[38;5;196mA\u001b[38;2;1;2;3mB\u001b[0m")
        val spans = lines.single().spans
        assertEquals(0xFFFF0000.toInt(), spans[0].style.fg)
        assertEquals(0xFF010203.toInt(), spans[1].style.fg)
    }

    @Test
    fun carriageReturnOverwritesCurrentLine() {
        val lines = AnsiParser.parse("10%\r50%")
        assertEquals(1, lines.size)
        assertEquals("50%", textOf(lines[0]))
    }

    @Test
    fun crlfIsTreatedAsNewline() {
        val lines = AnsiParser.parse("a\r\nb")
        assertEquals(2, lines.size)
        assertEquals("a", textOf(lines[0]))
        assertEquals("b", textOf(lines[1]))
    }

    @Test
    fun backspaceRemovesPreviousCharacter() {
        val lines = AnsiParser.parse("ab\bc")
        assertEquals("ac", textOf(lines.single()))
    }

    @Test
    fun tabsExpandToSpaces() {
        val lines = AnsiParser.parse("a\tb")
        assertEquals("a    b", textOf(lines.single()))
    }

    @Test
    fun stripsOscAndCsiCursorSequences() {
        val lines = AnsiParser.parse("\u001b]0;window title\u0007\u001b[2K\u001b[1;2Hhi")
        assertEquals("hi", textOf(lines.single()))
    }

    @Test
    fun maxLinesKeepsTail() {
        val raw = (1..10).joinToString("\n") { "line $it" }
        val lines = AnsiParser.parse(raw, maxLines = 3)
        assertEquals(3, lines.size)
        assertEquals("line 8", textOf(lines[0]))
        assertEquals("line 10", textOf(lines[2]))
    }
}
