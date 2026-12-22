package com.pocketcode.app.data.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownRendererTest {

    @Test
    fun emptyMarkdownReturnsEmpty() {
        assertEquals("", MarkdownRenderer.render(""))
        assertEquals("", MarkdownRenderer.render("   "))
    }

    @Test
    fun headingRenders() {
        val html = MarkdownRenderer.render("# Hello")
        assertTrue(html.contains("<h1>Hello</h1>"))
    }

    @Test
    fun boldAndItalic() {
        val html = MarkdownRenderer.render("**bold** and *italic*")
        assertTrue(html.contains("<strong>bold</strong>"))
        assertTrue(html.contains("<em>italic</em>"))
    }

    @Test
    fun codeSpanRenders() {
        val html = MarkdownRenderer.render("`inline code`")
        assertTrue(html.contains("<code>inline code</code>"))
    }

    @Test
    fun fencedCodeBlockRenders() {
        val html = MarkdownRenderer.render("```\ncode block\n```")
        assertTrue(html.contains("<pre>"))
        assertTrue(html.contains("<code"))
        assertTrue(html.contains("code block"))
    }

    @Test
    fun linkRenders() {
        val html = MarkdownRenderer.render("[Pocket Code](https://example.com)")
        assertTrue(html.contains("<a href=\"https://example.com\">Pocket Code</a>"))
    }

    @Test
    fun imageRendersWithAltText() {
        val html = MarkdownRenderer.render("![Logo](images/logo.png)")
        assertTrue(html.contains("<img src=\"images/logo.png\" alt=\"Logo\""))
        assertTrue(!html.contains("!&lt;"))
    }

    @Test
    fun strikethroughRenders() {
        val html = MarkdownRenderer.render("~~old~~")
        assertTrue(html.contains("<del>old</del>"))
    }

    @Test
    fun darkThemeUsesDarkBackground() {
        val html = MarkdownRenderer.render("# Title", darkTheme = true)
        assertTrue(html.contains("background: #1e1f22"))
        assertTrue(html.contains("color-scheme: dark"))
    }

    @Test
    fun unorderedListRenders() {
        val html = MarkdownRenderer.render("- item 1\n- item 2")
        assertTrue(html.contains("<ul>"))
        assertTrue(html.contains("<li>item 1</li>"))
        assertTrue(html.contains("<li>item 2</li>"))
    }

    @Test
    fun orderedListRenders() {
        val html = MarkdownRenderer.render("1. first\n2. second")
        assertTrue(html.contains("<ol>"))
        assertTrue(html.contains("<li>first</li>"))
    }

    @Test
    fun blockquoteRenders() {
        val html = MarkdownRenderer.render("> quoted text")
        assertTrue(html.contains("<blockquote>"))
        assertTrue(html.contains("quoted text"))
    }

    @Test
    fun tableRenders() {
        val html = MarkdownRenderer.render("| a | b |\n| - | - |\n| 1 | 2 |")
        assertTrue(html.contains("<table>"))
        assertTrue(html.contains("<th>a</th>"))
        assertTrue(html.contains("<td>1</td>"))
    }

    @Test
    fun hrRenders() {
        val html = MarkdownRenderer.render("---")
        assertTrue(html.contains("<hr>"))
    }

    @Test
    fun fullDocumentStructure() {
        val html = MarkdownRenderer.render("# Title")
        assertTrue(html.contains("<!DOCTYPE html>"))
        assertTrue(html.contains("<html>"))
        assertTrue(html.contains("<body>"))
        assertTrue(html.contains("</body>"))
    }
}
