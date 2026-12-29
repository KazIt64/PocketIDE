package com.pocketcode.app.data.workspace.run

import android.content.Context
import com.pocketcode.app.data.workspace.run.host.JavaEngine
import com.pocketcode.app.data.workspace.run.host.JsEngine
import com.pocketcode.app.data.workspace.run.host.LinuxEngine
import com.pocketcode.app.data.workspace.run.host.LuaEngine
import com.pocketcode.app.data.workspace.run.host.OnlineEngine
import com.pocketcode.app.data.workspace.run.host.PythonEngine
import com.pocketcode.app.data.workspace.run.host.SqlEngine
import java.io.File
import java.util.UUID

/**
 * Owns the registered run engines (each running inside its own Android
 * process) and resolves engine selection for files/projects.
 */
class RunCoordinator(private val appContext: Context) {

    private val registry = EngineRegistry(
        listOf(
            PythonEngine(appContext),
            JsEngine(appContext),
            LuaEngine(appContext),
            SqlEngine(appContext),
            JavaEngine(appContext),
            LinuxEngine(appContext),
            OnlineEngine(appContext),
        ),
    )

    val availableIds: Set<EngineId> get() = registry.availableIds
    val engines: List<RunEngine> get() = registry.availableEngines

    fun engine(id: EngineId): RunEngine? = registry.engine(id)

    fun select(
        extension: String,
        project: ProjectInfo?,
        overrides: Map<String, String>,
        linuxAvailable: Boolean = false,
        onlineEnabled: Boolean = false,
        onlineConsented: Boolean = false,
        available: Set<EngineId> = availableIds,
    ): SelectionResult = EngineSelector.select(
        SelectionContext(
            extension = extension,
            projectId = project?.id,
            overrides = overrides,
            availableEngines = available,
            templateHint = project?.let { ProjectHints.templateHint(it, extension) },
            linuxAvailable = linuxAvailable,
            onlineEnabled = onlineEnabled,
            onlineConsented = onlineConsented,
        ),
    )

    /** Project-scoped build root under app storage (never inside the synced mirror). */
    fun buildDir(projectId: String): File {
        val safe = projectId.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "project" }
        return File(File(appContext.filesDir, "run-build"), safe).apply { mkdirs() }
    }

    suspend fun start(
        engine: RunEngine,
        project: ProjectInfo,
        file: SourceFile,
        args: List<String> = emptyList(),
        options: Map<String, String> = emptyMap(),
        stdinEnabled: Boolean = true,
        timeoutMs: Long? = null,
        runId: String = UUID.randomUUID().toString(),
    ): RunSession {
        val perRunBuild = File(buildDir(project.id), "run-$runId").apply { mkdirs() }
        // Keep the SQLite file stable per project; other engines get an isolated per-run dir.
        val build = if (engine.id == EngineId.SQL) buildDir(project.id) else perRunBuild
        val request = RunRequest(
            projectId = project.id,
            workspaceDir = project.root,
            buildDir = build,
            stdinEnabled = stdinEnabled,
            timeoutMs = timeoutMs,
            options = options,
            projectName = project.name,
            projectFiles = project.files,
        )
        return engine.start(file, args, request)
    }

    fun cleanBuildDir(projectId: String) {
        runCatching { buildDir(projectId).deleteRecursively() }
    }
}
