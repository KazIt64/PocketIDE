package com.pocketcode.app.data.workspace.run

import com.pocketcode.app.data.workspace.LintDiagnostic
import com.pocketcode.app.data.workspace.LintSeverity
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Engine tiers from docs/NATIVE_MIGRATION.md §3.10. */
enum class EngineTier { EMBEDDED, JAVA, LINUX, ONLINE }

/** How well an engine supports a source file. */
enum class EngineSupport { FULL, FALLBACK, NONE }

/** All run engine ids. Only the embedded tiers are registered in Phase 3. */
enum class EngineId(
    val key: String,
    val displayName: String,
    val tier: EngineTier,
) {
    PYTHON("python", "Python", EngineTier.EMBEDDED),
    JS("js", "JavaScript", EngineTier.EMBEDDED),
    LUA("lua", "Lua", EngineTier.EMBEDDED),
    SQL("sql", "SQLite", EngineTier.EMBEDDED),
    JAVA("java", "Java", EngineTier.JAVA),
    LINUX("linux", "Linux (Tier 3)", EngineTier.LINUX),
    ONLINE("online", "Online (Tier 4)", EngineTier.ONLINE);

    companion object {
        private val aliases = mapOf(
            "py" to PYTHON,
            "python" to PYTHON,
            "python3" to PYTHON,
            "js" to JS,
            "javascript" to JS,
            "node" to JS,
            "lua" to LUA,
            "sql" to SQL,
            "sqlite" to SQL,
            "sqlite3" to SQL,
            "java" to JAVA,
            "linux" to LINUX,
            "online" to ONLINE,
        )

        fun fromKey(key: String?): EngineId? {
            if (key.isNullOrBlank()) return null
            val normalized = key.trim().lowercase()
            return aliases[normalized] ?: entries.firstOrNull { it.name.equals(key.trim(), ignoreCase = true) }
        }
    }
}

/** The active source file being run. [path] is relative to the project root. */
data class SourceFile(
    val path: String,
    val content: String,
    val languageKind: String = "",
) {
    val name: String get() = path.substringAfterLast('/')
    val extension: String get() = LanguageMapping.normalizeExt(path)
}

/** Minimal project metadata needed for engine selection and Java source discovery. */
data class ProjectInfo(
    val id: String,
    val name: String,
    val root: File,
    val files: List<String> = emptyList(),
)

/** Request passed to [RunEngine.start]. Build outputs live under [buildDir] outside the synced mirror. */
data class RunRequest(
    val projectId: String,
    val workspaceDir: File,
    val buildDir: File,
    val stdinEnabled: Boolean = true,
    val timeoutMs: Long? = null,
    val options: Map<String, String> = emptyMap(),
    val projectName: String = "",
    val projectFiles: List<String> = emptyList(),
)

/** A structured compiler diagnostic (Java). Paths are project-relative. */
data class CompilerDiagnostic(
    val path: String,
    val line: Int,
    val col: Int,
    val endCol: Int,
    val severity: LintSeverity,
    val message: String,
) {
    fun toLintDiagnostic(): LintDiagnostic = LintDiagnostic(
        line = line,
        col = col,
        endCol = endCol,
        severity = severity,
        message = message,
        path = path,
    )
}

/** Raw events emitted by a [RunSession]. */
sealed interface RunEvent {
    data class Stdout(val bytes: ByteArray) : RunEvent
    data class Stderr(val bytes: ByteArray) : RunEvent
    data class Diagnostics(val diagnostics: List<CompilerDiagnostic>) : RunEvent
    data class SqlResult(val result: SqlStatementResult) : RunEvent
    data class SqlSchema(val tables: List<SqlTableInfo>) : RunEvent
    data class Exit(val code: Int?, val signal: Int?, val stopped: Boolean = false) : RunEvent
    data class Failure(val message: String) : RunEvent
}

enum class RunStatus { IDLE, STARTING, RUNNING, FINISHED, FAILED, STOPPED }

data class RunState(
    val status: RunStatus = RunStatus.IDLE,
    val exitCode: Int? = null,
    val signal: Int? = null,
    val error: String? = null,
) {
    val isRunning: Boolean get() = status == RunStatus.STARTING || status == RunStatus.RUNNING
}

/** A running (or finished) engine execution. */
interface RunSession {
    /** Raw output/exit events in order. Collect before/while the session runs. */
    val events: Flow<RunEvent>
    val state: StateFlow<RunState>
    suspend fun writeStdin(bytes: ByteArray)
    /** Graceful signal, then hard kill; never returns while the run is still alive. */
    suspend fun stop()
    suspend fun close()
}

/** Common interface for every run engine (docs/NATIVE_MIGRATION.md §3.10). */
interface RunEngine {
    val id: EngineId
    val tier: EngineTier get() = id.tier
    val displayName: String get() = id.displayName
    val extensions: Set<String>

    fun support(file: SourceFile, project: ProjectInfo): EngineSupport =
        if (file.extension in extensions) EngineSupport.FULL else EngineSupport.NONE

    suspend fun start(file: SourceFile, args: List<String>, request: RunRequest): RunSession
}
