package com.pocketcode.app.data.workspace

/** Pure naming/MIME helpers for the FileProvider share flow. */
object SharePlanner {

    private val MIME_BY_EXTENSION = mapOf(
        "html" to "text/html",
        "htm" to "text/html",
        "css" to "text/css",
        "js" to "text/javascript",
        "mjs" to "text/javascript",
        "json" to "application/json",
        "md" to "text/markdown",
        "markdown" to "text/markdown",
        "txt" to "text/plain",
        "xml" to "application/xml",
        "yaml" to "application/x-yaml",
        "yml" to "application/x-yaml",
        "csv" to "text/csv",
        "svg" to "image/svg+xml",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "pdf" to "application/pdf",
        "zip" to "application/zip",
        "java" to "text/x-java-source",
        "kt" to "text/x-kotlin",
        "kts" to "text/x-kotlin",
        "py" to "text/x-python",
        "c" to "text/x-c",
        "h" to "text/x-c",
        "cpp" to "text/x-c++",
        "cc" to "text/x-c++",
        "cs" to "text/plain",
        "rs" to "text/x-rust",
        "go" to "text/x-go",
        "php" to "text/x-php",
        "sql" to "application/sql",
        "sh" to "application/x-sh",
    )

    fun safeFileName(raw: String): String {
        val clean = FileOpsPlanner.safeDisplayName(raw)
        return if (clean.length > 120) clean.take(120) else clean
    }

    fun mimeTypeFor(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return MIME_BY_EXTENSION[ext] ?: "application/octet-stream"
    }

    /** File name used when a folder is shared as a ZIP through the cache. */
    fun zipShareName(folderName: String): String {
        if (folderName.isBlank()) return "project.zip"
        val base = safeFileName(folderName).removeSuffix(".zip")
        return "${base.ifEmpty { "project" }}.zip"
    }
}
