package com.pocketcode.app.preview

/**
 * Pure extension-to-MIME lookup for the embedded Live Preview HTTP server.
 * Appends `charset=utf-8` for text and script formats.
 */
object MimeTypes {
    private val map: Map<String, String> = mapOf(
        "html" to "text/html; charset=utf-8",
        "htm" to "text/html; charset=utf-8",
        "css" to "text/css; charset=utf-8",
        "js" to "application/javascript; charset=utf-8",
        "mjs" to "application/javascript; charset=utf-8",
        "cjs" to "application/javascript; charset=utf-8",
        "jsx" to "application/javascript; charset=utf-8",
        "ts" to "text/plain; charset=utf-8",
        "tsx" to "text/plain; charset=utf-8",
        "json" to "application/json; charset=utf-8",
        "map" to "application/json; charset=utf-8",
        "webmanifest" to "application/manifest+json; charset=utf-8",
        "xml" to "application/xml; charset=utf-8",
        "svg" to "image/svg+xml; charset=utf-8",
        "txt" to "text/plain; charset=utf-8",
        "md" to "text/markdown; charset=utf-8",
        "csv" to "text/csv; charset=utf-8",
        "yaml" to "text/yaml; charset=utf-8",
        "yml" to "text/yaml; charset=utf-8",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "avif" to "image/avif",
        "ico" to "image/x-icon",
        "bmp" to "image/bmp",
        "woff" to "font/woff",
        "woff2" to "font/woff2",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "eot" to "application/vnd.ms-fontobject",
        "wasm" to "application/wasm",
        "mp3" to "audio/mpeg",
        "wav" to "audio/wav",
        "ogg" to "audio/ogg",
        "m4a" to "audio/mp4",
        "mp4" to "video/mp4",
        "webm" to "video/webm",
        "pdf" to "application/pdf",
        "zip" to "application/zip",
    )

    const val FALLBACK = "application/octet-stream"

    fun extensionOf(path: String): String {
        val clean = path.substringBefore('?').substringBefore('#')
        val name = clean.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.lastIndex) return ""
        return name.substring(dot + 1).lowercase()
    }

    fun forPath(path: String): String = map[extensionOf(path)] ?: FALLBACK

    fun isHtml(path: String): Boolean {
        val ext = extensionOf(path)
        return ext == "html" || ext == "htm"
    }

    fun isCss(path: String): Boolean = extensionOf(path) == "css"
}
