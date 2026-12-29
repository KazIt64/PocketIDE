package com.pocketcode.app.data.workspace.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineStdinLogicTest {

    @Test
    fun splitInputCommitsCompletedLinesAndPreservesDraft() {
        assertEquals(
            InlineStdinLogic.SplitResult(emptyList(), "Alice"),
            InlineStdinLogic.splitInput("Alice"),
        )
        assertEquals(
            InlineStdinLogic.SplitResult(listOf("Alice"), ""),
            InlineStdinLogic.splitInput("Alice\n"),
        )
        assertEquals(
            InlineStdinLogic.SplitResult(listOf("Alice", "21"), "next"),
            InlineStdinLogic.splitInput("Alice\r\n21\nnext"),
        )
        assertEquals(
            InlineStdinLogic.SplitResult(listOf(""), ""),
            InlineStdinLogic.splitInput("\n"),
        )
    }

    @Test
    fun formatEchoRendersInlineAfterPromptAndSanitizesEscapes() {
        val raw = "Enter name: " + InlineStdinLogic.formatEcho("Alice\n") + "Enter age: "
        val parsed = AnsiParser.parse(raw)
        assertEquals(2, parsed.size)
        assertEquals("Enter name: ", parsed[0].spans[0].text)
        assertEquals("Alice", parsed[0].spans[1].text)
        assertEquals("Enter age: ", parsed[1].spans[0].text)

        val emptyEnter = InlineStdinLogic.formatEcho("\n")
        assertEquals("\n", emptyEnter)

        val escaped = InlineStdinLogic.formatEcho("hi\u001B[31m!\n")
        assertFalse(escaped.contains("\u001B[31m"))
    }

    @Test
    fun canTypeInlineChecksTrailingNewlineAndPromptLength() {
        val shortPrompt = AnsiParser.parse("Enter your name: ")
        assertTrue(InlineStdinLogic.canTypeInlineBesidePrompt(shortPrompt, endsWithNewline = false, isWide = false))
        assertFalse(InlineStdinLogic.canTypeInlineBesidePrompt(shortPrompt, endsWithNewline = true, isWide = false))

        val longPrompt = AnsiParser.parse("A".repeat(50))
        assertFalse(InlineStdinLogic.canTypeInlineBesidePrompt(longPrompt, endsWithNewline = false, isWide = false))
        assertTrue(InlineStdinLogic.canTypeInlineBesidePrompt(longPrompt, endsWithNewline = false, isWide = true))
        assertFalse(InlineStdinLogic.canTypeInlineBesidePrompt(emptyList(), endsWithNewline = false, isWide = true))
    }
}
