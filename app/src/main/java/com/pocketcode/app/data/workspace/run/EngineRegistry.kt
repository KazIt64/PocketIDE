package com.pocketcode.app.data.workspace.run

/** Holds the registered run engines and resolves selection against them. */
class EngineRegistry(engines: List<RunEngine> = emptyList()) {
    private val enginesById = LinkedHashMap<EngineId, RunEngine>()

    init {
        engines.forEach { register(it) }
    }

    fun register(engine: RunEngine) {
        enginesById[engine.id] = engine
    }

    fun engine(id: EngineId): RunEngine? = enginesById[id]

    val availableEngines: List<RunEngine> get() = enginesById.values.toList()

    val availableIds: Set<EngineId> get() = enginesById.keys.toSet()

    fun select(context: SelectionContext): SelectionResult =
        EngineSelector.select(context.copy(availableEngines = availableIds))

    fun select(
        extension: String,
        projectId: String?,
        overrides: Map<String, String>,
        project: ProjectInfo? = null,
        linuxAvailable: Boolean = false,
        onlineEnabled: Boolean = false,
        onlineConsented: Boolean = false,
    ): SelectionResult = select(
        SelectionContext(
            extension = LanguageMapping.normalizeExt(extension),
            projectId = projectId,
            overrides = overrides,
            templateHint = project?.let { ProjectHints.templateHint(it, extension) },
            linuxAvailable = linuxAvailable,
            onlineEnabled = onlineEnabled,
            onlineConsented = onlineConsented,
        ),
    )
}
