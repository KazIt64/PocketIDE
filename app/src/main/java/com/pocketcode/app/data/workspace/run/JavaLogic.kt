package com.pocketcode.app.data.workspace.run

import com.pocketcode.app.data.workspace.LintSeverity
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

/**
 * Pure Java-engine helpers: source discovery, main-class detection and ECJ
 * XML diagnostics parsing. Kept free of Android APIs for JVM unit tests.
 */
object JavaLogic {
    val BUILD_FILES = setOf("pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts")

    private val IGNORED_DIRS = setOf("build", ".git", ".gradle", ".idea", "target", "out", "node_modules")

    fun isIgnoredPath(path: String): Boolean {
        val normalized = path.replace('\\', '/').trimStart('/')
        val parts = normalized.split('/')
        return parts.dropLast(1).any { it in IGNORED_DIRS }
    }

    /**
     * Selects the project's `.java` sources, excluding build/tooling folders and
     * test sources when the project uses a Maven/Gradle layout.
     */
    fun discoverSources(projectFiles: List<String>): List<String> {
        val normalized = projectFiles
            .map { it.replace('\\', '/').trimStart('/') }
            .filter { it.endsWith(".java") && !isIgnoredPath(it) }
            .distinct()
            .sorted()
        if (normalized.isEmpty()) return emptyList()
        val hasBuildFile = projectFiles.any { it.replace('\\', '/').trimStart('/') in BUILD_FILES }
        if (!hasBuildFile) return normalized
        val filtered = normalized.filterNot {
            it.startsWith("src/test/") || it.startsWith("src/androidTest/") || it.startsWith("test/") || it.startsWith("androidTest/")
        }
        return filtered.ifEmpty { normalized }
    }

    private fun stripCommentsAndStrings(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        val n = source.length
        while (i < n) {
            val c = source[i]
            if (c == '/' && i + 1 < n && source[i + 1] == '/') {
                while (i < n && source[i] != '\n') i++
                continue
            }
            if (c == '/' && i + 1 < n && source[i + 1] == '*') {
                i += 2
                while (i + 1 < n && !(source[i] == '*' && source[i + 1] == '/')) i++
                i = (i + 2).coerceAtMost(n)
                out.append(' ')
                continue
            }
            if (c == '"' || c == '\'') {
                val quote = c
                i++
                while (i < n) {
                    if (source[i] == '\\') {
                        i += 2
                    } else if (source[i] == quote) {
                        i++
                        break
                    } else {
                        i++
                    }
                }
                out.append(' ')
                continue
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private val PACKAGE_RE = Regex("(?m)^\\s*package\\s+([A-Za-z_][\\w.]*)\\s*;")
    private val PUBLIC_CLASS_RE = Regex(
        "\\bpublic\\s+(?:(?:final|abstract|strictfp)\\s+)*(?:class|enum|interface)\\s+([A-Za-z_$][\\w$]*)",
    )
    private val ANY_CLASS_RE = Regex("\\b(?:class|enum|interface)\\s+([A-Za-z_$][\\w$]*)")
    private val MAIN_RE = Regex(
        "\\bpublic\\s+static\\s+void\\s+main\\s*\\(\\s*(?:final\\s+)?String\\s*(?:\\[\\s*\\]\\s*[A-Za-z_$][\\w$]*|[A-Za-z_$][\\w$]*\\s*\\[\\s*\\]|\\.\\.\\.\\s*[A-Za-z_$][\\w$]*)\\s*\\)" +
            "|\\bstatic\\s+public\\s+void\\s+main\\s*\\(\\s*(?:final\\s+)?String\\s*(?:\\[\\s*\\]\\s*[A-Za-z_$][\\w$]*|[A-Za-z_$][\\w$]*\\s*\\[\\s*\\]|\\.\\.\\.\\s*[A-Za-z_$][\\w$]*)\\s*\\)",
    )

    fun parsePackage(source: String): String {
        val stripped = stripCommentsAndStrings(source)
        return PACKAGE_RE.find(stripped)?.groupValues?.getOrNull(1).orEmpty()
    }

    fun parseClassNames(source: String): List<String> {
        val stripped = stripCommentsAndStrings(source)
        val names = LinkedHashSet<String>()
        PUBLIC_CLASS_RE.findAll(stripped).forEach { names.add(it.groupValues[1]) }
        ANY_CLASS_RE.findAll(stripped).forEach { names.add(it.groupValues[1]) }
        return names.toList()
    }

    fun hasMainMethod(source: String): Boolean = MAIN_RE.containsMatchIn(stripCommentsAndStrings(source))

    fun qualify(packageName: String, className: String): String =
        if (packageName.isEmpty()) className else "$packageName.$className"

    fun fileNameWithoutExtension(path: String): String =
        path.replace('\\', '/').substringAfterLast('/').substringBeforeLast('.')

    /** Best main-class guess for one source file, or null if it has no main method. */
    fun mainClassForSource(path: String, content: String): String? {
        if (!hasMainMethod(content)) return null
        val stripped = stripCommentsAndStrings(content)
        val className = PUBLIC_CLASS_RE.find(stripped)?.groupValues?.getOrNull(1)
            ?: fileNameWithoutExtension(path)
        val pkg = parsePackage(content)
        return qualify(pkg, className)
    }

    /**
     * Ordered main-class candidates: explicit hint, active file's main class,
     * then every other source with a main method.
     */
    fun mainCandidates(
        activePath: String?,
        activeContent: String?,
        sources: List<Pair<String, String>>,
        hint: String? = null,
    ): List<String> {
        val result = LinkedHashSet<String>()
        hint?.trim()?.takeIf { it.isNotEmpty() }?.let { result.add(it.trim().removeSuffix(".java").replace('/', '.')) }
        if (activePath != null && activeContent != null) {
            mainClassForSource(activePath, activeContent)?.let { result.add(it) }
        }
        // Prefer sources with public classes before falling back to non-public ones.
        for ((path, content) in sources) {
            if (!hasMainMethod(content)) continue
            mainClassForSource(path, content)?.let { result.add(it) }
        }
        // Fallback: active class itself if no source reported a main method
        if (result.isEmpty() && activePath != null && activeContent != null) {
            val stripped = stripCommentsAndStrings(activeContent)
            val cls = PUBLIC_CLASS_RE.find(stripped)?.groupValues?.getOrNull(1)
                ?: fileNameWithoutExtension(activePath)
            result.add(qualify(parsePackage(activeContent), cls))
        }
        return result.toList()
    }

    data class Problem(
        val path: String,
        val line: Int,
        val col: Int,
        val endCol: Int,
        val severity: LintSeverity,
        val message: String,
    )

    /**
     * Parses ECJ's `-log problems.xml` output into [CompilerDiagnostic]s.
     * [sourceRoot] (the directory ECJ compiled from) is stripped from reported
     * paths so diagnostics carry project-relative paths.
     */
    fun parseEcjProblemsXml(
        xml: String,
        sourceRoot: String? = null,
        sourceTexts: Map<String, String> = emptyMap(),
    ): List<CompilerDiagnostic> {
        if (xml.isBlank()) return emptyList()
        val document = runCatching {
            val factory = DocumentBuilderFactory.newInstance()
            runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        }.getOrNull() ?: return emptyList()

        val rootDir = sourceRoot?.let { canonicalPath(it).trimEnd('/') }
        val result = ArrayList<CompilerDiagnostic>()

        val sourceNodes = document.getElementsByTagName("source")
        for (s in 0 until sourceNodes.length) {
            val sourceEl = sourceNodes.item(s) as? Element ?: continue
            val sourcePathRaw = sourceEl.getAttribute("path")
            val relPath = toRelativePath(sourcePathRaw, rootDir, sourceRoot)
            val text = sourceTexts[relPath] ?: sourceTexts[sourcePathRaw]
            val lines = text?.split('\n')
            val problems = sourceEl.getElementsByTagName("problem")
            for (i in 0 until problems.length) {
                val problem = problems.item(i) as? Element ?: continue
                val sevAttr = problem.getAttribute("severity").uppercase()
                val severity = when (sevAttr) {
                    "ERROR" -> LintSeverity.ERROR
                    "WARNING" -> LintSeverity.WARNING
                    else -> continue
                }
                val line = problem.getAttribute("line").toIntOrNull()?.coerceAtLeast(1) ?: 1
                val message = childElement(problem, "message")?.getAttribute("value").orEmpty()
                val context = childElement(problem, "source_context")
                val charStart = problem.getAttribute("charStart").toIntOrNull()
                val charEnd = problem.getAttribute("charEnd").toIntOrNull()
                var col: Int
                var endCol: Int
                val ctxStart = context?.getAttribute("sourceStart")?.toIntOrNull()
                val ctxEnd = context?.getAttribute("sourceEnd")?.toIntOrNull()
                if (ctxStart != null && ctxEnd != null && ctxEnd > ctxStart) {
                    col = ctxStart + 1
                    endCol = ctxEnd + 1
                } else if (ctxStart != null && ctxStart >= 0) {
                    col = ctxStart + 1
                    endCol = if (charStart != null && charEnd != null && charEnd > charStart) col + (charEnd - charStart) else -1
                } else {
                    val computed = computeColumns(lines, line, charStart, charEnd)
                    col = computed.first
                    endCol = computed.second
                }
                if (col < 1) col = 1
                if (endCol != -1 && endCol <= col) endCol = -1
                result.add(
                    CompilerDiagnostic(
                        path = relPath,
                        line = line,
                        col = col,
                        endCol = endCol,
                        severity = severity,
                        message = if (message.isBlank()) "Compilation problem" else message,
                    ),
                )
            }
        }
        return result.distinct().sortedWith(compareBy<CompilerDiagnostic> { it.path }.thenBy { it.line }.thenBy { it.col })
    }

    private fun childElement(parent: Element, tag: String): Element? {
        var child: Node? = parent.firstChild
        while (child != null) {
            if (child is Element && child.tagName == tag) return child
            child = child.nextSibling
        }
        return null
    }

    private fun canonicalPath(path: String): String =
        runCatching { File(path).canonicalPath }
            .getOrElse { runCatching { File(path).absolutePath }.getOrDefault(path) }
            .replace('\\', '/')

    private fun toRelativePath(raw: String, rootDir: String?, sourceRoot: String?): String {
        val normalized = raw.replace('\\', '/')
        val abs = canonicalPath(raw)
        val roots = listOfNotNull(rootDir, sourceRoot?.let { canonicalPath(it).trimEnd('/') })
        for (root in roots) {
            if (root.isNotEmpty() && abs.startsWith("$root/")) return abs.removePrefix("$root/")
            if (root.isNotEmpty() && normalized.startsWith("$root/")) return normalized.removePrefix("$root/")
        }
        return normalized.trimStart('/')
    }

    private fun computeColumns(
        lines: List<String>?,
        line: Int,
        charStart: Int?,
        charEnd: Int?,
    ): Pair<Int, Int> {
        if (charStart == null) return 1 to -1
        if (lines == null || line < 1 || line > lines.size) return 1 to -1
        var offset = 0
        for (i in 0 until line - 1) {
            offset += lines[i].length + 1
        }
        val col = (charStart - offset + 1).coerceAtLeast(1)
        val endCol = if (charEnd != null && charEnd > charStart) {
            (charEnd - offset + 1).coerceAtLeast(col + 1)
        } else {
            -1
        }
        return col to endCol
    }
}
