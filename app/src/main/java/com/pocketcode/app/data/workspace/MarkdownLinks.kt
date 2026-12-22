package com.pocketcode.app.data.workspace

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/** Link/image resolution for the Markdown preview (pure, unit-testable). */
object MarkdownLinks {

    /** Custom scheme used inside the preview WebView so internal links route back to the app. */
    const val OPEN_SCHEME = "pocketcode-open:"

    private val HTML_URL_ATTR = Regex("\\b(href|src)=\"([^\"]*)\"")

    fun isExternal(href: String): Boolean {
        val clean = href.trim().lowercase()
        return clean.startsWith("http://") ||
            clean.startsWith("https://") ||
            clean.startsWith("mailto:") ||
            clean.startsWith("tel:") ||
            clean.startsWith("data:") ||
            clean.startsWith("//")
    }

    fun isAnchorOnly(href: String): Boolean = href.trim().startsWith("#")

    /**
     * Resolves a relative Markdown link against the document that contains it.
     * Returns a workspace-relative path, or null for external/anchor links and
     * paths that would escape the workspace root.
     */
    fun resolveWorkspacePath(baseDocPath: String, href: String): String? {
        val trimmed = href.trim()
        if (trimmed.isEmpty() || isExternal(trimmed) || isAnchorOnly(trimmed)) return null
        val withoutFragment = trimmed.substringBefore('#').substringBefore('?')
        if (withoutFragment.isEmpty()) return null
        val decoded = decode(withoutFragment)
        if (decoded.startsWith("/")) {
            return normalize(decoded.trimStart('/'))
        }
        val baseDir = FileOpsPlanner.parentOf(baseDocPath)
        return normalize(FileOpsPlanner.joinPath(baseDir, decoded))
    }

    /** `file://` base URL that lets WebView resolve relative images from the mirror. */
    fun mirrorBaseUrl(mirrorRoot: String, docPath: String): String {
        val dir = File(mirrorRoot, FileOpsPlanner.parentOf(docPath))
        val url = dir.toURI().toString()
        return if (url.endsWith("/")) url else "$url/"
    }

    fun hasMarkdownExtension(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext == "md" || ext == "markdown" || ext == "mdown" || ext == "mkd"
    }

    fun encodePath(path: String): String =
        URLEncoder.encode(path, "UTF-8").replace("+", "%20")

    fun decodeOpenUrl(url: String): String? {
        if (!url.startsWith(OPEN_SCHEME, ignoreCase = true)) return null
        val raw = url.substring(OPEN_SCHEME.length)
        if (raw.isEmpty()) return null
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrElse { raw }
    }

    /**
     * Rewrites rendered HTML so the preview WebView can display workspace images
     * safely and route workspace links back through the app:
     * - internal `<a href>` → `pocketcode-open:<encoded workspace path>`
     * - internal `<img src>` → absolute `file:` URL inside the project mirror
     * - external/anchor links and escaping paths are left safe (unsafe relative
     *   references are neutralized so the WebView never reads outside the mirror).
     */
    fun rewriteForPreview(html: String, docPath: String, mirrorRoot: String): String {
        if (html.isEmpty()) return html
        return HTML_URL_ATTR.replace(html) { match ->
            val attr = match.groupValues[1]
            val decoded = unescapeAttr(match.groupValues[2])
            val raw = if (decoded.startsWith("//")) "https:$decoded" else decoded
            val value = when (attr) {
                "href" -> when {
                    raw.isBlank() || isExternal(raw) || isAnchorOnly(raw) ||
                        raw.startsWith(OPEN_SCHEME, ignoreCase = true) -> raw
                    else -> resolveWorkspacePath(docPath, raw)?.let { OPEN_SCHEME + encodePath(it) } ?: "#"
                }
                "src" -> when {
                    raw.isBlank() || isExternal(raw) -> raw
                    else -> resolveWorkspacePath(docPath, raw)
                        ?.let { File(mirrorRoot, it).toURI().toString() }
                        ?: ""
                }
                else -> raw
            }
            "$attr=\"${escapeAttr(value)}\""
        }
    }

    private fun decode(raw: String): String = runCatching {
        // URLDecoder treats '+' as a space; keep literal plus signs in file names.
        URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(raw)

    private fun normalize(path: String): String? {
        val out = ArrayList<String>()
        for (segment in path.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (out.isEmpty()) return null else out.removeAt(out.lastIndex)
                else -> out.add(segment)
            }
        }
        return if (out.isEmpty()) null else out.joinToString("/")
    }

    private fun unescapeAttr(text: String): String = text
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")

    private fun escapeAttr(text: String): String = text
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
