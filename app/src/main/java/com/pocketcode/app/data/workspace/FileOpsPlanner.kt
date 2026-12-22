package com.pocketcode.app.data.workspace

/** User choice when an imported file collides with a file already in the workspace. */
enum class ImportConflictChoice { REPLACE, KEEP_BOTH, SKIP }

/**
 * Pure path/naming helpers for file-tree operations and batch import.
 * No Android or filesystem dependencies so they are unit-testable on the JVM.
 */
object FileOpsPlanner {

    /** Sanitizes a display name supplied by SAF / the user into one path segment. */
    fun safeDisplayName(raw: String): String {
        val cleaned = raw
            .replace('/', '_')
            .replace('\\', '_')
            .replace('\u0000', '_')
            .trim()
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") "untitled" else cleaned
    }

    fun joinPath(dir: String, name: String): String {
        val cleanDir = dir.trim('/')
        val cleanName = name.trim('/')
        return when {
            cleanDir.isEmpty() -> cleanName
            cleanName.isEmpty() -> cleanDir
            else -> "$cleanDir/$cleanName"
        }
    }

    fun parentOf(path: String): String = path.substringBeforeLast('/', "")

    fun nameOf(path: String): String = path.substringAfterLast('/')

    /** A relative path that cannot escape the workspace root or contain separators on Windows. */
    fun isSafeRelativePath(path: String): Boolean {
        if (path.isBlank()) return false
        if (path.startsWith("/") || path.contains('\\')) return false
        return path.split('/').all { it.isNotEmpty() && it != "." && it != ".." }
    }

    /**
     * Appends ` (1)`, ` (2)`, … before the extension until the path is unused.
     * Matches the legacy `suggestNewName` naming (`name (1).ext`).
     */
    fun uniquePath(path: String, existing: Set<String>): String {
        if (path !in existing) return path
        val dir = parentOf(path)
        val base = nameOf(path)
        val dot = base.lastIndexOf('.')
        val stem: String
        val ext: String
        if (dot > 0) {
            stem = base.substring(0, dot)
            ext = base.substring(dot)
        } else {
            stem = base
            ext = ""
        }
        var index = 1
        while (index < 10_000) {
            val candidate = joinPath(dir, "$stem ($index)$ext")
            if (candidate !in existing) return candidate
            index++
        }
        return joinPath(dir, "$stem (copy)$ext")
    }

    /** Resolves an import collision. Returns null when the item should be skipped. */
    fun resolveImport(
        targetPath: String,
        existing: Set<String>,
        choice: ImportConflictChoice,
    ): String? {
        if (targetPath !in existing) return targetPath
        return when (choice) {
            ImportConflictChoice.REPLACE -> targetPath
            ImportConflictChoice.KEEP_BOTH -> uniquePath(targetPath, existing)
            ImportConflictChoice.SKIP -> null
        }
    }

    /**
     * Drops paths that are already covered by a selected ancestor and sorts the
     * rest so parent folders are processed before their children.
     */
    fun minimalPaths(paths: Collection<String>): List<String> {
        val sorted = paths
            .asSequence()
            .map { it.trim('/') }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedWith(compareBy({ it.length }, { it }))
            .toList()
        val out = ArrayList<String>()
        for (path in sorted) {
            if (out.none { isUnder(path, it) }) out.add(path)
        }
        return out
    }

    /** True when [path] is [prefix] itself or lives inside it. */
    fun isUnder(path: String, prefix: String): Boolean {
        if (prefix.isEmpty()) return true
        return path == prefix || path.startsWith("$prefix/")
    }

    /**
     * Destination for moving/copying [source] into [destinationDir].
     * Returns null when the move would place a folder inside itself.
     */
    fun moveDestination(source: String, destinationDir: String, isDirectory: Boolean): String? {
        if (isDirectory && isUnder(destinationDir, source)) return null
        return joinPath(destinationDir, nameOf(source))
    }

    /** Ensures all parent directories of [path] are present in [existing]. */
    fun addWithParents(path: String, existing: MutableSet<String>) {
        var parent = parentOf(path)
        while (parent.isNotEmpty()) {
            existing.add(parent)
            parent = parentOf(parent)
        }
        existing.add(path)
    }

    /** Name used for a ZIP export of [sourcePath] (empty means the project root). */
    fun zipBaseName(sourcePath: String, projectName: String): String {
        val raw = if (sourcePath.isEmpty()) projectName else nameOf(sourcePath)
        if (raw.isBlank() || raw == "." || raw == "..") return "project"
        val clean = safeDisplayName(raw).removeSuffix(".zip")
        return if (clean.isEmpty()) "project" else clean
    }
}
