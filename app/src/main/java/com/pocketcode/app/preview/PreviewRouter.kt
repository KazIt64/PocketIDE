package com.pocketcode.app.preview

import java.io.File
import java.net.URLDecoder
import java.security.MessageDigest

/** Read-only workspace abstraction so [PreviewRouter] is 100% JVM unit-testable without Android. */
interface PreviewFileSource {
    /** Returns null if missing, or a directory entry, or file bytes. */
    fun resolve(relativePath: String): PreviewEntry?
}

sealed interface PreviewEntry {
    data class RegularFile(val bytes: ByteArray, val lastModifiedMs: Long = 0L) : PreviewEntry
    data class Directory(val children: List<DirChild>) : PreviewEntry
}

data class DirChild(val name: String, val isDirectory: Boolean, val sizeBytes: Long = 0L)

/** Live overlay of unsaved open editor buffers on top of the on-disk workspace mirror. */
class WorkspacePreviewFileSource(
    private val rootDir: File,
    private val openBuffersProvider: () -> Map<String, String>,
) : PreviewFileSource {
    private val canonicalRoot: File = runCatching { rootDir.canonicalFile }.getOrElse { rootDir }

    override fun resolve(relativePath: String): PreviewEntry? {
        val clean = relativePath.trimStart('/')
        val buffers = openBuffersProvider()
        if (clean.isNotEmpty()) {
            buffers[clean]?.let { content ->
                return PreviewEntry.RegularFile(content.toByteArray(Charsets.UTF_8), System.currentTimeMillis())
            }
        }
        val target = if (clean.isEmpty()) canonicalRoot else File(canonicalRoot, clean)
        val canonical = runCatching { target.canonicalFile }.getOrNull() ?: return null
        val rootPath = canonicalRoot.path
        val targetPath = canonical.path
        if (targetPath != rootPath && !targetPath.startsWith(rootPath + File.separator)) {
            return null
        }
        if (!canonical.exists()) return null
        if (canonical.isDirectory) {
            val diskEntries = canonical.listFiles().orEmpty()
                .filter { !it.name.startsWith(".") }
                .associate { it.name to DirChild(it.name, it.isDirectory, if (it.isFile) it.length() else 0L) }
                .toMutableMap()
            val prefix = if (clean.isEmpty()) "" else "$clean/"
            for (bufPath in buffers.keys) {
                if (!bufPath.startsWith(prefix)) continue
                val rest = bufPath.removePrefix(prefix)
                if (rest.isEmpty() || rest.startsWith(".")) continue
                val slash = rest.indexOf('/')
                if (slash < 0) {
                    diskEntries[rest] = DirChild(rest, false, buffers[bufPath]?.length?.toLong() ?: 0L)
                } else {
                    val dirName = rest.substring(0, slash)
                    diskEntries.putIfAbsent(dirName, DirChild(dirName, true, 0L))
                }
            }
            val sorted = diskEntries.values.sortedWith(
                compareByDescending<DirChild> { it.isDirectory }.thenBy { it.name.lowercase() },
            )
            return PreviewEntry.Directory(sorted)
        }
        if (!canonical.isFile) return null
        val bytes = runCatching { canonical.readBytes() }.getOrNull() ?: return null
        return PreviewEntry.RegularFile(bytes, canonical.lastModified())
    }
}

data class HttpRequest(
    val method: String,
    val rawTarget: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
) {
    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

data class HttpResponse(
    val statusCode: Int,
    val reason: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
)

/**
 * Pure HTTP router for Live Preview:
 * - Strict path normalization & traversal defense
 * - MIME types, Range (206 / 416), ETag / If-None-Match (304), dev no-store headers
 * - Directory index (`index.html`) or HTML-escaped directory listing, custom 404
 * - Optional SPA fallback to root `index.html`
 * - Reserved `/__preview/` endpoints (`client.js`, `health`, `raw`, `console`)
 */
class PreviewRouter(
    private val fileSource: PreviewFileSource,
    private val spaFallbackProvider: () -> Boolean = { false },
    private val portProvider: () -> Int = { 8080 },
    private val onConsoleBeacon: (String) -> Unit = {},
) {
    fun route(request: HttpRequest): HttpResponse {
        val method = request.method.uppercase()
        val rawTarget = request.rawTarget
        val qIdx = rawTarget.indexOf('?')
        val rawPath = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
        val query = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""
        val queryParams = parseQuery(query)

        if (rawPath == "/__preview/console" && method == "POST") {
            val payload = request.body.toString(Charsets.UTF_8)
            if (payload.isNotBlank()) onConsoleBeacon(payload)
            return HttpResponse(204, "No Content", baseHeaders())
        }

        if (method != "GET" && method != "HEAD") {
            return textResponse(405, "Method Not Allowed", "Method $method not allowed", mapOf("Allow" to "GET, HEAD"))
        }

        // Reserved internal routes always take precedence over user files.
        when (rawPath) {
            "/__preview/client.js" -> {
                val bytes = ClientScriptInjector.CLIENT_JS.toByteArray(Charsets.UTF_8)
                return bytesResponse(
                    method = method,
                    bytes = bytes,
                    contentType = "application/javascript; charset=utf-8",
                    request = request,
                )
            }
            "/__preview/health" -> {
                val payload = """{"ok":true,"port":${portProvider()}}""".toByteArray(Charsets.UTF_8)
                return bytesResponse(
                    method = method,
                    bytes = payload,
                    contentType = "application/json; charset=utf-8",
                    request = request,
                )
            }
            "/__preview/raw" -> {
                val targetPath = queryParams["path"].orEmpty()
                val normalized = normalizeRelativePath(targetPath)
                    ?: return notFoundResponse(method, targetPath)
                val entry = fileSource.resolve(normalized)
                if (entry is PreviewEntry.RegularFile) {
                    return bytesResponse(
                        method = method,
                        bytes = entry.bytes,
                        contentType = "text/plain; charset=utf-8",
                        request = request,
                    )
                }
                return notFoundResponse(method, normalized)
            }
        }

        val normalized = normalizeRelativePath(rawPath)
            ?: return textResponse(400, "Bad Request", "Invalid path")

        val isRaw = queryParams["raw"] == "1" || request.header("X-Preview-Raw") == "1"
        val entry = fileSource.resolve(normalized)
        return when (entry) {
            is PreviewEntry.RegularFile -> serveFile(method, normalized, entry.bytes, isRaw, request)
            is PreviewEntry.Directory -> {
                if (normalized.isNotEmpty() && !rawPath.endsWith("/")) {
                    val loc = "/$normalized/" + if (query.isNotEmpty()) "?$query" else ""
                    val headers = LinkedHashMap<String, String>(baseHeaders())
                    headers["Location"] = loc
                    headers["Content-Length"] = "0"
                    HttpResponse(301, "Moved Permanently", headers)
                } else {
                    serveDirectory(method, normalized, entry.children, isRaw, request)
                }
            }
            null -> {
                val accept = request.header("Accept").orEmpty()
                val hasExtension = MimeTypes.extensionOf(normalized).isNotEmpty()
                if (spaFallbackProvider() && !hasExtension && accept.contains("text/html", ignoreCase = true)) {
                    val rootIndex = fileSource.resolve("index.html")
                    if (rootIndex is PreviewEntry.RegularFile) {
                        return serveFile(method, "index.html", rootIndex.bytes, isRaw, request)
                    }
                }
                notFoundResponse(method, "/$normalized")
            }
        }
    }

    private fun serveDirectory(
        method: String,
        relativeDir: String,
        children: List<DirChild>,
        isRaw: Boolean,
        request: HttpRequest,
    ): HttpResponse {
        val indexPath = if (relativeDir.isEmpty()) "index.html" else "$relativeDir/index.html"
        val indexEntry = fileSource.resolve(indexPath)
        if (indexEntry is PreviewEntry.RegularFile) {
            return serveFile(method, indexPath, indexEntry.bytes, isRaw, request)
        }
        val html = renderDirectoryListing(relativeDir, children)
        val served = if (isRaw) html else ClientScriptInjector.inject(html)
        return bytesResponse(method, served.toByteArray(Charsets.UTF_8), "text/html; charset=utf-8", request)
    }

    private fun serveFile(
        method: String,
        relativePath: String,
        rawBytes: ByteArray,
        isRaw: Boolean,
        request: HttpRequest,
    ): HttpResponse {
        val contentType = MimeTypes.forPath(relativePath)
        val bytes = if (!isRaw && method == "GET" && MimeTypes.isHtml(relativePath)) {
            ClientScriptInjector.inject(rawBytes.toString(Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
        } else {
            rawBytes
        }
        return bytesResponse(method, bytes, contentType, request)
    }

    private fun bytesResponse(
        method: String,
        bytes: ByteArray,
        contentType: String,
        request: HttpRequest,
    ): HttpResponse {
        val etag = computeEtag(bytes)
        val headers = LinkedHashMap<String, String>(baseHeaders())
        headers["Content-Type"] = contentType
        headers["ETag"] = etag
        headers["Accept-Ranges"] = "bytes"

        val ifNoneMatch = request.header("If-None-Match")?.trim()
        if (ifNoneMatch != null && (ifNoneMatch == etag || ifNoneMatch == "*")) {
            return HttpResponse(304, "Not Modified", headers)
        }

        val total = bytes.size.toLong()
        return when (val range = RangeParser.parse(request.header("Range"), total)) {
            is RangeResult.Single -> {
                val slice = bytes.copyOfRange(range.start.toInt(), range.endInclusive.toInt() + 1)
                headers["Content-Range"] = range.contentRangeHeader(total)
                headers["Content-Length"] = slice.size.toString()
                HttpResponse(
                    statusCode = 206,
                    reason = "Partial Content",
                    headers = headers,
                    body = if (method == "HEAD") ByteArray(0) else slice,
                )
            }
            RangeResult.Unsatisfiable -> {
                headers["Content-Range"] = "bytes */$total"
                headers["Content-Length"] = "0"
                HttpResponse(416, "Range Not Satisfiable", headers)
            }
            RangeResult.None, RangeResult.MultiRange -> {
                headers["Content-Length"] = bytes.size.toString()
                HttpResponse(
                    statusCode = 200,
                    reason = "OK",
                    headers = headers,
                    body = if (method == "HEAD") ByteArray(0) else bytes,
                )
            }
        }
    }

    private fun notFoundResponse(method: String, displayPath: String): HttpResponse {
        val esc = escapeHtml(displayPath)
        val html = """
<!doctype html>
<html><head><meta charset="utf-8"><title>404 Not Found</title>
<style>body{font-family:system-ui,sans-serif;background:#171920;color:#eef0f4;padding:32px;margin:0}a{color:#6c9cff}</style>
</head><body><h2>404 — Not Found</h2><p><code>$esc</code> does not exist in this project.</p><p><a href="/">Back to project root</a></p></body></html>
        """.trimIndent()
        val bytes = html.toByteArray(Charsets.UTF_8)
        val headers = LinkedHashMap<String, String>(baseHeaders())
        headers["Content-Type"] = "text/html; charset=utf-8"
        headers["Content-Length"] = bytes.size.toString()
        return HttpResponse(404, "Not Found", headers, if (method == "HEAD") ByteArray(0) else bytes)
    }

    private fun textResponse(
        code: Int,
        reason: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpResponse {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = LinkedHashMap<String, String>(baseHeaders())
        headers.putAll(extraHeaders)
        headers["Content-Type"] = "text/plain; charset=utf-8"
        headers["Content-Length"] = bytes.size.toString()
        return HttpResponse(code, reason, headers, bytes)
    }

    private fun baseHeaders(): Map<String, String> = mapOf(
        "Cache-Control" to "no-store, must-revalidate",
        "Pragma" to "no-cache",
        "Expires" to "0",
        "X-Content-Type-Options" to "nosniff",
        "X-Frame-Options" to "SAMEORIGIN",
    )

    companion object {
        /**
         * URL-decodes and normalizes a request path into a safe workspace-relative path (`""` for root).
         * Returns `null` on traversal (`..`), null bytes, or malformed encoding.
         */
        fun normalizeRelativePath(rawPath: String): String? {
            if (rawPath.contains('\u0000')) return null
            val decoded = runCatching {
                URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8")
            }.getOrNull() ?: return null
            if (decoded.contains('\u0000') || decoded.contains('\\')) return null
            val parts = ArrayList<String>()
            for (seg in decoded.split('/')) {
                when {
                    seg.isEmpty() || seg == "." -> Unit
                    seg == ".." -> return null
                    else -> parts.add(seg)
                }
            }
            return parts.joinToString("/")
        }

        fun parseQuery(query: String): Map<String, String> {
            if (query.isBlank()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (pair in query.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val k = runCatching { URLDecoder.decode(if (eq >= 0) pair.substring(0, eq) else pair, "UTF-8") }.getOrNull()
                    ?: continue
                val v = runCatching { URLDecoder.decode(if (eq >= 0) pair.substring(eq + 1) else "", "UTF-8") }.getOrNull()
                    ?: ""
                out[k] = v
            }
            return out
        }

        fun computeEtag(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = StringBuilder(16)
            for (i in 0 until 8) {
                hex.append(String.format("%02x", digest[i]))
            }
            return "\"${hex}-${bytes.size}\""
        }

        fun escapeHtml(text: String): String = buildString(text.length) {
            for (ch in text) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }

        fun renderDirectoryListing(relativeDir: String, children: List<DirChild>): String {
            val displayDir = if (relativeDir.isEmpty()) "/" else "/$relativeDir/"
            val rows = buildString {
                if (relativeDir.isNotEmpty()) {
                    val parent = relativeDir.substringBeforeLast('/', "")
                    val parentHref = if (parent.isEmpty()) "/" else "/$parent/"
                    append("""<li><a href="${escapeHtml(parentHref)}">../</a></li>""")
                }
                for (child in children) {
                    val href = buildString {
                        append('/')
                        if (relativeDir.isNotEmpty()) append(relativeDir).append('/')
                        append(child.name)
                        if (child.isDirectory) append('/')
                    }
                    val label = if (child.isDirectory) "${child.name}/" else child.name
                    val meta = if (child.isDirectory) "dir" else "${child.sizeBytes} B"
                    append("""<li><a href="${escapeHtml(href)}">${escapeHtml(label)}</a> <span class="m">$meta</span></li>""")
                }
            }
            return """
<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Index of ${escapeHtml(displayDir)}</title>
<style>
body{font-family:system-ui,sans-serif;background:#171920;color:#eef0f4;padding:24px;margin:0}
h2{margin-top:0;font-size:18px}ul{list-style:none;padding:0;margin:0}
li{padding:6px 0;border-bottom:1px solid #262934;display:flex;justify-content:space-between}
a{color:#6c9cff;text-decoration:none}a:hover{text-decoration:underline}.m{color:#8b92a5;font-size:12px}
</style></head><body><h2>Index of ${escapeHtml(displayDir)}</h2><ul>$rows</ul></body></html>
            """.trimIndent()
        }
    }
}
