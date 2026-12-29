package com.pocketcode.app.preview

/** Action to send to connected Live Preview browsers after a workspace edit. */
sealed interface ReloadAction {
    data object None : ReloadAction
    data class CssHotSwap(val path: String, val href: String) : ReloadAction
    data class FullReload(val path: String, val reason: String) : ReloadAction
}

/**
 * Classifies workspace file edits into CSS hot-swap, full reload, or ignore.
 * Keeps debounce timings in one place (80 ms CSS, 120 ms HTML/JS/other).
 */
object FileChangeClassifier {
    const val DEBOUNCE_CSS_MS = 80L
    const val DEBOUNCE_RELOAD_MS = 120L

    private val ignoredPrefixes = listOf(".git/", "node_modules/", ".gradle/", ".idea/", "build/", "__pycache__/")
    private val nonWebExtensions = setOf(
        "java", "kt", "kts", "py", "c", "h", "cpp", "cc", "cxx", "hpp",
        "rs", "go", "php", "cs", "lua", "sql", "db", "sqlite", "md", "form",
    )

    fun normalizePath(path: String): String =
        path.replace('\\', '/').trim().trimStart('/').replace(Regex("/+"), "/")

    fun classify(changedPath: String, loadedStylesheets: Set<String> = emptySet()): ReloadAction {
        val path = normalizePath(changedPath)
        if (path.isEmpty()) return ReloadAction.None
        if (ignoredPrefixes.any { path.startsWith(it, ignoreCase = true) }) return ReloadAction.None

        val ext = MimeTypes.extensionOf(path)
        if (ext in nonWebExtensions) return ReloadAction.None

        if (ext == "css") {
            val href = "/$path"
            if (loadedStylesheets.isEmpty()) {
                return ReloadAction.CssHotSwap(path = path, href = href)
            }
            val matched = loadedStylesheets.firstOrNull { sheet ->
                val norm = normalizePath(sheet.substringBefore('?').substringBefore('#'))
                norm == path || norm.endsWith("/$path")
            }
            return if (matched != null) {
                ReloadAction.CssHotSwap(path = path, href = "/${normalizePath(matched.substringBefore('?').substringBefore('#'))}")
            } else {
                // Might be @import'ed or dynamically injected; let client try hot-swap or reload.
                ReloadAction.FullReload(path = path, reason = "css")
            }
        }

        val reason = when (ext) {
            "html", "htm" -> "html"
            "js", "mjs", "cjs", "jsx", "ts", "tsx" -> "js"
            "json", "webmanifest" -> "json"
            else -> "asset"
        }
        return ReloadAction.FullReload(path = path, reason = reason)
    }

    fun debounceMsFor(action: ReloadAction): Long = when (action) {
        is ReloadAction.CssHotSwap -> DEBOUNCE_CSS_MS
        is ReloadAction.FullReload -> DEBOUNCE_RELOAD_MS
        ReloadAction.None -> 0L
    }
}
