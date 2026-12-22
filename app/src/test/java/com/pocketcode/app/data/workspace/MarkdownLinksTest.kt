package com.pocketcode.app.data.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownLinksTest {

    @Test
    fun classifiesExternalLinks() {
        assertTrue(MarkdownLinks.isExternal("https://example.com"))
        assertTrue(MarkdownLinks.isExternal("mailto:me@example.com"))
        assertTrue(MarkdownLinks.isExternal("//cdn.example.com/a.png"))
        assertFalse(MarkdownLinks.isExternal("images/a.png"))
    }

    @Test
    fun resolvesRelativeLinksAgainstDocumentFolder() {
        assertEquals("docs/images/a.png", MarkdownLinks.resolveWorkspacePath("docs/README.md", "images/a.png"))
        assertEquals("images/a.png", MarkdownLinks.resolveWorkspacePath("README.md", "images/a.png"))
        assertEquals("docs/other.md", MarkdownLinks.resolveWorkspacePath("docs/README.md", "./other.md"))
        assertEquals("other.md", MarkdownLinks.resolveWorkspacePath("docs/README.md", "../other.md"))
        assertEquals("top.md", MarkdownLinks.resolveWorkspacePath("docs/README.md", "/top.md"))
    }

    @Test
    fun stripsFragmentsAndDecodesSpaces() {
        assertEquals("docs/my file.md", MarkdownLinks.resolveWorkspacePath("docs/README.md", "my%20file.md#section"))
        assertNull(MarkdownLinks.resolveWorkspacePath("docs/README.md", "#section"))
    }

    @Test
    fun rejectsEscapingPaths() {
        assertNull(MarkdownLinks.resolveWorkspacePath("README.md", "../secret.txt"))
        assertNull(MarkdownLinks.resolveWorkspacePath("docs/README.md", "../../secret.txt"))
        assertNull(MarkdownLinks.resolveWorkspacePath("docs/README.md", "https://example.com/x"))
    }

    @Test
    fun detectsMarkdownFiles() {
        assertTrue(MarkdownLinks.hasMarkdownExtension("README.md"))
        assertTrue(MarkdownLinks.hasMarkdownExtension("docs/NOTES.MARKDOWN"))
        assertFalse(MarkdownLinks.hasMarkdownExtension("notes.txt"))
    }

    @Test
    fun mirrorBaseUrlEndsWithSlash() {
        val url = MarkdownLinks.mirrorBaseUrl("/tmp/mirror", "docs/README.md")
        assertTrue(url.startsWith("file:"))
        assertTrue(url.endsWith("/docs/"))
    }

    @Test
    fun rewritesInternalLinksAndImagesForPreview() {
        val html = """
            <p><a href="other.md">Other</a>
            <a href="https://example.com/?a=1&amp;b=2">External</a>
            <a href="#top">Top</a>
            <a href="../../outside.md">Outside</a>
            <img src="images/a b.png" alt="Logo">
            <img src="../../secret.png" alt="Bad"></p>
        """.trimIndent()
        val out = MarkdownLinks.rewriteForPreview(html, "docs/README.md", "/tmp/mirror")
        assertTrue(
            out.contains(
                "href=\"${MarkdownLinks.OPEN_SCHEME}${MarkdownLinks.encodePath("docs/other.md")}\"",
            ),
        )
        assertTrue(out.contains("href=\"https://example.com/?a=1&amp;b=2\""))
        assertTrue(out.contains("href=\"#top\""))
        assertTrue(out.contains("href=\"#\"") && !out.contains("../outside.md"))
        assertTrue(out.contains("/tmp/mirror/docs/images/a%20b.png"))
        assertTrue(out.contains("src=\"\"") && !out.contains("../../secret.png"))
        assertEquals("docs/other.md", MarkdownLinks.decodeOpenUrl("${MarkdownLinks.OPEN_SCHEME}docs%2Fother.md"))
        assertNull(MarkdownLinks.decodeOpenUrl("https://example.com"))
    }
}
