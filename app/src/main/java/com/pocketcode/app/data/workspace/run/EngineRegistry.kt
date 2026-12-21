package com.pocketcode.app.data.workspace.run

/**
 * Registry of available run engines.
 *
 * Engines are registered by [EngineId]. [EngineRouter] uses this to route a
 * file path to the right engine based on extension.
 */
class EngineRegistry {

    private val engines = mutableMapOf<EngineId, RunEngine>()

    /** Register an engine. Replaces any existing engine with the same id. */
    fun register(engine: RunEngine) {
        engines[engine.id] = engine
    }

    /** Get an engine by id, or null if not registered. */
    fun get(id: EngineId): RunEngine? = engines[id]

    /** All registered engines. */
    fun all(): List<RunEngine> = engines.values.toList()

    /** All available engines. */
    fun available(): List<RunEngine> = engines.values.filter { it.isAvailable }.toList()

    /** Whether any engine can run a file with the given extension. */
    fun supports(extension: String): Boolean =
        engines.values.any { it.isAvailable && extension in it.extensions }

    /** Dispose all engines. */
    fun disposeAll() {
        engines.values.forEach { it.dispose() }
        engines.clear()
    }
}

/**
 * Routes a file path to a run engine based on its extension.
 *
 * Extension → EngineId mapping comes from [LanguageMapping]; per-project
 * overrides can be stored in settings (runMappingOverrides) and consulted here
 * in a later phase.
 */
class EngineRouter(
    private val registry: EngineRegistry,
    private val mapping: LanguageMapping = LanguageMapping,
) {

    /** Pick the best available engine for [path], or null if none supports it. */
    fun route(path: String): EngineId? {
        val ext = path.substringAfterLast('.').ifEmpty { return null }
        val id = mapping.engineFor(ext) ?: return null
        val engine = registry.get(id)
        if (engine != null && engine.isAvailable) return id
        // Fallback: any available engine whose extensions contain ext.
        return registry.available().firstOrNull { ext in it.extensions }?.id
    }

    /** Get the engine for a path, or null. */
    fun engineFor(path: String): RunEngine? {
        val id = route(path) ?: return null
        return registry.get(id)
    }

    /** Set a per-extension override (e.g. from per-project run mapping). */
    fun overrideMapping(extension: String, engineId: EngineId) {
        // Stored in a mutable copy; in a later phase this persists to DataStore.
        mapping.setOverride(extension, engineId)
    }

    /** Clear a per-extension override. */
    fun clearOverride(extension: String) {
        mapping.clearOverride(extension)
    }
}

/** Maps file extensions to engine ids. */
object LanguageMapping {
    private val defaultMap = mapOf(
        "js" to EngineId.JS,
        "mjs" to EngineId.JS,
        "cjs" to EngineId.JS,
        "ts" to EngineId.JS,   // best-effort; TS not natively runnable without tsc
        "jsx" to EngineId.JS,
        "tsx" to EngineId.JS,
        "py" to EngineId.PY,
        "sql" to EngineId.SQL,
        "db" to EngineId.SQL,
        "sqlite" to EngineId.SQL,
        "lua" to EngineId.LUA,
        "java" to EngineId.JAVA,
        "c" to EngineId.C,
        "cpp" to EngineId.CPP,
        "cc" to EngineId.CPP,
        "cxx" to EngineId.CPP,
        "c++" to EngineId.CPP,
        "cs" to EngineId.CSHARP,
        "csx" to EngineId.CSHARP,
        "pl" to EngineId.PERL,
        "pm" to EngineId.PERL,
    )

    private val overrides = mutableMapOf<String, EngineId>()

    /** Engine id for an extension, or null if unknown. */
    fun engineFor(ext: String): EngineId? = overrides[ext] ?: defaultMap[ext]

    /** Set a per-extension override. */
    fun setOverride(ext: String, engineId: EngineId) {
        overrides[ext] = engineId
    }

    /** Clear a per-extension override. */
    fun clearOverride(ext: String) {
        overrides.remove(ext)
    }

    /** All known extensions. */
    fun extensions(): Set<String> = defaultMap.keys + overrides.keys
}
