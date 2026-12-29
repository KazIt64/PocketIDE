package com.pocketcode.app.data.workspace.run

import com.pocketcode.app.data.runtimes.LinuxInstallation
import com.pocketcode.app.data.runtimes.LinuxToolchain
import com.pocketcode.app.data.runtimes.LinuxToolchains
import java.io.File

enum class LinuxLanguageKind(
    val id: String,
    val label: String,
    val toolchainId: String? = null,
    val optionalCheck: List<String> = emptyList(),
    val optionalAll: List<String> = emptyList(),
) {
    C("c", "C", LinuxToolchains.cCpp.id),
    CPP("cpp", "C++", LinuxToolchains.cCpp.id),
    RUST("rust", "Rust", LinuxToolchains.rust.id),
    GO("go", "Go", LinuxToolchains.go.id),
    PHP("php", "PHP", LinuxToolchains.php.id),
    KOTLIN("kotlin", "Kotlin", LinuxToolchains.kotlin.id),
    PYTHON("python", "Python 3", optionalCheck = listOf("usr/bin/python3")),
    NODE("node", "Node.js", optionalCheck = listOf("usr/bin/node")),
    LUA("lua", "Lua", optionalCheck = listOf("usr/bin/lua", "usr/bin/lua5.4")),
    SQL("sql", "SQLite", optionalCheck = listOf("usr/bin/sqlite3")),
    JAVA("java", "Java", optionalAll = listOf("usr/bin/javac", "usr/bin/java")),
}

/**
 * Pure Linux-runtime (proot) mapping and guest command construction.
 * Everything here is unit-testable without Android or a rootfs.
 */
object LinuxLogic {
    val languageByExtension: Map<String, LinuxLanguageKind> = linkedMapOf(
        "c" to LinuxLanguageKind.C,
        "h" to LinuxLanguageKind.C,
        "cpp" to LinuxLanguageKind.CPP,
        "cc" to LinuxLanguageKind.CPP,
        "cxx" to LinuxLanguageKind.CPP,
        "hpp" to LinuxLanguageKind.CPP,
        "rs" to LinuxLanguageKind.RUST,
        "go" to LinuxLanguageKind.GO,
        "php" to LinuxLanguageKind.PHP,
        "kt" to LinuxLanguageKind.KOTLIN,
        "kts" to LinuxLanguageKind.KOTLIN,
        "py" to LinuxLanguageKind.PYTHON,
        "js" to LinuxLanguageKind.NODE,
        "mjs" to LinuxLanguageKind.NODE,
        "lua" to LinuxLanguageKind.LUA,
        "sql" to LinuxLanguageKind.SQL,
        "java" to LinuxLanguageKind.JAVA,
    )

    val supportedExtensions: Set<String> get() = languageByExtension.keys

    val tier3Extensions: Set<String> = setOf(
        "c", "h", "cpp", "cc", "cxx", "hpp", "rs", "go", "php", "kt", "kts",
    )

    fun kindFor(ext: String): LinuxLanguageKind? =
        languageByExtension[LanguageMapping.normalizeExt(ext)]

    fun toolchainFor(kind: LinuxLanguageKind): LinuxToolchain? =
        kind.toolchainId?.let { LinuxToolchains.byId(it) }

    fun toolchainForExtension(ext: String): LinuxToolchain? =
        kindFor(ext)?.let { toolchainFor(it) }

    /** Checks rootfs-local executables without following absolute guest symlinks on the host. */
    fun executablesPresent(rootfsDir: File, paths: List<String>): Boolean =
        paths.any { LinuxInstallation.isGuestFile(rootfsDir, it) }

    /** Returns true when the toolchain/optional interpreter needed by [kind] is present. */
    fun isKindAvailable(rootfsDir: File, kind: LinuxLanguageKind): Boolean {
        val toolchain = toolchainFor(kind)
        if (toolchain != null) return toolchain.isInstalledIn(rootfsDir)
        if (kind.optionalAll.any { !LinuxInstallation.isGuestFile(rootfsDir, it) }) return false
        return kind.optionalAll.isNotEmpty() || executablesPresent(rootfsDir, kind.optionalCheck)
    }

    fun missingKindMessage(kind: LinuxLanguageKind): String {
        val toolchain = toolchainFor(kind)
        if (toolchain != null) {
            if (!toolchain.installable && toolchain.installHint != null) {
                return "The ${toolchain.name} toolchain isn't installed in the Alpine runtime. ${toolchain.installHint}"
            }
            return "The ${toolchain.name} toolchain isn't installed in the Alpine runtime. " +
                "Open Runtimes to install it, or use online fallback for this file."
        }
        return "${kind.label} isn't installed in the Alpine runtime. " +
            "Install it inside the Linux runtime, or choose the built-in engine."
    }

    /**
     * Normalizes a project-relative path to a guest path under /workspace.
     * Returns null for absolute paths, NUL bytes, or paths that would escape /workspace.
     */
    fun guestWorkspacePath(relativePath: String): String? {
        val raw = relativePath.replace('\\', '/')
        if (raw.isEmpty() || raw.startsWith("/") || raw.contains('\u0000')) return null
        val out = ArrayList<String>()
        for (part in raw.split('/')) {
            if (part.isEmpty() || part == ".") continue
            if (part == "..") return null
            out.add(part)
        }
        if (out.isEmpty()) return null
        return "/workspace/" + out.joinToString("/")
    }

    fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

    private fun argsSuffix(args: List<String>): String =
        if (args.isEmpty()) "" else " " + args.joinToString(" ") { shellQuote(it) }

    /** Extracts `package foo.bar;` and the top-level class name for Java fallback runs. */
    fun javaMainClass(relativePath: String, content: String): String {
        val fileClass = relativePath.substringAfterLast('/').substringBeforeLast('.')
        val packageName = Regex("(?m)^\\s*package\\s+([A-Za-z_][A-Za-z0-9_.]*)\\s*;")
            .find(content)?.groupValues?.getOrNull(1)
        return if (packageName.isNullOrBlank()) fileClass else "$packageName.$fileClass"
    }

    /**
     * Builds the guest shell command for one run. [sourcePath] is a project-relative
     * path; [args] are passed to the executed program. Outputs go to /build so the
     * project mirror at /workspace stays clean.
     */
    fun buildGuestCommand(
        kind: LinuxLanguageKind,
        sourcePath: String,
        content: String,
        args: List<String> = emptyList(),
    ): String? {
        val src = guestWorkspacePath(sourcePath) ?: return null
        val qSrc = shellQuote(src)
        val suffix = argsSuffix(args)
        val program = "/build/program"
        val javaMain = javaMainClass(sourcePath, content)
        return when (kind) {
            LinuxLanguageKind.C ->
                "gcc -O2 -std=c11 -o $program $qSrc -lm && $program$suffix"
            LinuxLanguageKind.CPP ->
                "g++ -O2 -std=c++17 -o $program $qSrc -lm && $program$suffix"
            LinuxLanguageKind.RUST ->
                "rustc --edition=2021 -O $qSrc -o $program && $program$suffix"
            LinuxLanguageKind.GO ->
                "D=\$(dirname $qSrc); B=\$(basename $qSrc); " +
                    "mkdir -p /build/go-cache /build/go /build/go-tmp && " +
                    "export GOCACHE=/build/go-cache GOPATH=/build/go GOTMPDIR=/build/go-tmp GO111MODULE=off && " +
                    "(cd \"\$D\" && go build -o $program \"\$B\") && $program$suffix"
            LinuxLanguageKind.PHP ->
                "PHP_BIN=\$(command -v php || command -v php83) || " +
                    "{ echo 'PHP is not installed in the Alpine runtime.' >&2; exit 127; }; " +
                    "\"\$PHP_BIN\" $qSrc$suffix"
            LinuxLanguageKind.KOTLIN -> {
                val kotlinc = "KOTLINC=\$(command -v kotlinc || echo /opt/kotlinc/bin/kotlinc); " +
                    "[ -x \"\$KOTLINC\" ] || { echo 'Kotlin compiler (kotlinc) is not installed in the Alpine runtime.' >&2; exit 127; }; "
                val isScript = sourcePath.lowercase().endsWith(".kts")
                if (isScript) {
                    val argPart = if (args.isEmpty()) {
                        ""
                    } else {
                        " -- " + args.joinToString(" ") { shellQuote(it) }
                    }
                    kotlinc + "\"\$KOTLINC\" -script $qSrc$argPart"
                } else {
                    kotlinc + "\"\$KOTLINC\" $qSrc -include-runtime -d /build/program.jar && " +
                        "java -jar /build/program.jar$suffix"
                }
            }
            LinuxLanguageKind.PYTHON -> "python3 $qSrc$suffix"
            LinuxLanguageKind.NODE -> "node $qSrc$suffix"
            LinuxLanguageKind.LUA ->
                "LUA_BIN=\$(command -v lua || command -v lua5.4) || " +
                    "{ echo 'Lua is not installed in the Alpine runtime.' >&2; exit 127; }; " +
                    "\"\$LUA_BIN\" $qSrc$suffix"
            LinuxLanguageKind.SQL ->
                "mkdir -p /build && sqlite3 /build/pocket.sqlite < $qSrc"
            LinuxLanguageKind.JAVA ->
                "mkdir -p /build/java && javac -d /build/java $qSrc && " +
                    "java -cp /build/java ${shellQuote(javaMain)}$suffix"
        }
    }

    fun fileExtension(path: String): String = LanguageMapping.normalizeExt(path)
}
