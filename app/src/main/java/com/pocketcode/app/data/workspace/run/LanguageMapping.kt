package com.pocketcode.app.data.workspace.run

/**
 * Default extension → engine mapping and persisted per-project overrides
 * (`run.mappingOverrides` in docs/NATIVE_MIGRATION.md §3.10).
 */
object LanguageMapping {
    val defaults: Map<String, EngineId> = linkedMapOf(
        "py" to EngineId.PYTHON,
        "js" to EngineId.JS,
        "mjs" to EngineId.JS,
        "lua" to EngineId.LUA,
        "sql" to EngineId.SQL,
        "db" to EngineId.SQL,
        "sqlite" to EngineId.SQL,
        "java" to EngineId.JAVA,
    )

    /** Extensions shown in the mapping UI (defaults, Linux/online languages plus common text formats). */
    val selectableExtensions: List<String> = listOf(
        "py", "js", "mjs", "lua", "sql", "java",
        "c", "h", "cpp", "cc", "cxx", "hpp", "rs", "go", "php", "kt", "kts", "cs",
        "txt", "json", "xml", "yaml", "md",
    )

    fun normalizeExt(pathOrExt: String): String {
        val trimmed = pathOrExt.trim().lowercase()
        if (trimmed.isEmpty()) return ""
        val base = trimmed.substringAfterLast('/')
        return if ('.' in base) base.substringAfterLast('.') else base.trimStart('.')
    }

    fun defaultEngineFor(ext: String): EngineId? = defaults[normalizeExt(ext)]

    fun extensions(): Set<String> = defaults.keys

    /** Overrides are stored keyed by project id + extension, e.g. `abc123:js` → `lua`. */
    fun overrideKey(projectId: String, ext: String): String = "$projectId:${normalizeExt(ext)}"

    fun overrideFor(overrides: Map<String, String>, projectId: String?, ext: String): EngineId? {
        val normalized = normalizeExt(ext)
        if (normalized.isEmpty()) return null
        if (projectId != null) {
            EngineId.fromKey(overrides[overrideKey(projectId, normalized)])?.let { return it }
        }
        // Legacy/global keys (extension only) are honoured as a fallback.
        return EngineId.fromKey(overrides[normalized])
    }

    fun withOverride(
        overrides: Map<String, String>,
        projectId: String?,
        ext: String,
        engine: EngineId?,
    ): Map<String, String> {
        val normalized = normalizeExt(ext)
        if (normalized.isEmpty()) return overrides
        val key = if (projectId != null) overrideKey(projectId, normalized) else normalized
        return if (engine == null) overrides - key else overrides + (key to engine.key)
    }
}

/** Template hints (e.g. Maven/Gradle Java projects). */
object ProjectHints {
    private val buildFiles = setOf("pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts")

    fun templateHint(project: ProjectInfo, ext: String): EngineId? {
        val normalized = LanguageMapping.normalizeExt(ext)
        if (normalized != "java") return null
        val hasBuildFile = project.files.any { it.substringAfterLast('/') in buildFiles && '/' !in it }
        return if (hasBuildFile) EngineId.JAVA else null
    }
}

enum class SelectionSource { PROJECT_OVERRIDE, TEMPLATE_HINT, DEFAULT, FALLBACK_LINUX, FALLBACK_ONLINE }

sealed interface SelectionResult {
    data class Selected(val engineId: EngineId, val source: SelectionSource) : SelectionResult
    data class Unsupported(
        val extension: String,
        val message: String,
        val canEnableOnline: Boolean,
        val linuxAvailable: Boolean,
    ) : SelectionResult
    data class Unmapped(val extension: String, val message: String) : SelectionResult
}

data class SelectionContext(
    val extension: String,
    val projectId: String? = null,
    val overrides: Map<String, String> = emptyMap(),
    val availableEngines: Set<EngineId> = EngineId.entries.toSet(),
    val templateHint: EngineId? = null,
    val linuxAvailable: Boolean = false,
    val onlineEnabled: Boolean = false,
    val onlineConsented: Boolean = false,
) {
    val onlineUsable: Boolean get() = onlineEnabled && onlineConsented

    /** Available engines minus Linux/online when not usable or not mapped for this extension. */
    val usableEngines: Set<EngineId>
        get() {
            val ext = LanguageMapping.normalizeExt(extension)
            return availableEngines.filterTo(HashSet()) { id ->
                when (id) {
                    EngineId.LINUX -> linuxAvailable && ext in LinuxLogic.supportedExtensions
                    EngineId.ONLINE -> onlineUsable && ext in OnlineLogic.supportedExtensions
                    else -> true
                }
            }
        }
}

/**
 * Pure engine-selection algorithm:
 * project override → template hint → default mapping → fallback chain
 * (Linux if installed → Online if enabled AND consented) → guidance.
 */
object EngineSelector {
    fun select(ctx: SelectionContext): SelectionResult {
        val ext = LanguageMapping.normalizeExt(ctx.extension)
        if (ext.isEmpty()) {
            return SelectionResult.Unmapped(ext, "This file has no extension, so it can't be run.")
        }
        val usable = ctx.usableEngines
        val onlineSupported = ext in OnlineLogic.supportedExtensions

        val override = LanguageMapping.overrideFor(ctx.overrides, ctx.projectId, ext)
        if (override != null && override in usable) {
            return SelectionResult.Selected(override, SelectionSource.PROJECT_OVERRIDE)
        }

        val hint = ctx.templateHint
        if (hint != null && hint in usable) {
            return SelectionResult.Selected(hint, SelectionSource.TEMPLATE_HINT)
        }

        val default = LanguageMapping.defaultEngineFor(ext)
        if (default != null && default in usable) {
            return SelectionResult.Selected(default, SelectionSource.DEFAULT)
        }

        if (EngineId.LINUX in usable) {
            return SelectionResult.Selected(EngineId.LINUX, SelectionSource.FALLBACK_LINUX)
        }
        if (EngineId.ONLINE in usable) {
            return SelectionResult.Selected(EngineId.ONLINE, SelectionSource.FALLBACK_ONLINE)
        }

        if (default != null) {
            return SelectionResult.Unsupported(
                extension = ext,
                message = "The ${default.displayName} engine is not available in this build.",
                canEnableOnline = !ctx.onlineUsable && onlineSupported,
                linuxAvailable = ctx.linuxAvailable,
            )
        }
        val message = if (ext in LinuxLogic.supportedExtensions || onlineSupported) {
            "No built-in engine can run .$ext files. Install the matching Linux runtime toolchain, enable online fallback, or change the run mapping."
        } else {
            "No built-in engine can run .$ext files. Install a Linux runtime or enable online fallback in Settings, or change the run mapping."
        }
        return SelectionResult.Unsupported(
            extension = ext,
            message = message,
            canEnableOnline = !ctx.onlineUsable && onlineSupported,
            linuxAvailable = ctx.linuxAvailable,
        )
    }
}
