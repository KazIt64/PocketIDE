package com.pocketcode.app.data.workspace.run

import android.content.Context
import com.pocketcode.app.data.workspace.terminal.TerminalEngine
import com.pocketcode.app.data.workspace.run.CSharpEngine
import com.pocketcode.app.data.workspace.run.CEngine
import com.pocketcode.app.data.workspace.run.CppEngine
import com.pocketcode.app.data.workspace.run.PerlEngine
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates run engines: registry, router, and the active session.
 *
 * Exposed to the ViewModel as a single object. UI observes [session] and
 * [output] StateFlows to display the Run/Output panel.
 */
class RunCoordinator(
    private val context: Context,
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {

    private val registry = EngineRegistry()
    private val router = EngineRouter(registry)
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            val current = _session.value
            if (current != null) {
                _session.value = current.copy(state = RunSessionState.ERROR)
            }
            _output.value = _output.value + RunLine(RunStream.STDERR, "Engine error: ${e.message}")
        },
    )

    private val _session = MutableStateFlow<RunSession?>(null)
    val session: StateFlow<RunSession?> = _session.asStateFlow()

    private val _output = MutableStateFlow<List<RunLine>>(emptyList())
    val output: StateFlow<List<RunLine>> = _output.asStateFlow()

    private val mirrorJobs = ArrayList<Job>()

    /** Register all available engines. */
    fun registerEngines() {
        registry.register(SqlEngine(context))
        registry.register(JsEngine(context))
        registry.register(PythonEngine(context))
        registry.register(LuaEngine(context))
        registry.register(JavaEngine(context))
        registry.register(TerminalEngine(context))
        registry.register(CppEngine(context))
        registry.register(CEngine(context))
        registry.register(CSharpEngine(context))
        registry.register(PerlEngine(context))
    }

    /** All registered engines. */
    val engines: List<RunEngine> get() = registry.all()

    /** Available engines. */
    val availableEngines: List<RunEngine> get() = registry.available()

    /** Router used to pick an engine for a path. */
    val engineRouter: EngineRouter get() = router

    private fun cancelMirrorJobs() {
        mirrorJobs.forEach { it.cancel() }
        mirrorJobs.clear()
    }

    /**
     * Run [path] with [code] using the best available engine.
     * Returns the [RunSession], or null if no engine supports the file.
     */
    suspend fun run(path: String, code: String): RunSession? {
        val engine = router.engineFor(path) ?: return null
        if (!engine.isAvailable) {
            engine.run(path, code) // emits the unavailable error
            return null
        }
        cancelMirrorJobs()
        _output.value = emptyList()
        val session = engine.run(path, code)
        _session.value = session
        _output.value = session.lines
        val finishedAt = System.currentTimeMillis()
        // Keep mirroring late emissions (async engines), but ignore the
        // SharedFlow replay of lines that are already in [session].
        mirrorJobs += scope.launch {
            engine.output.collect { line ->
                if (line.timestampMs > finishedAt) {
                    _output.value = _output.value + line
                }
            }
        }
        mirrorJobs += scope.launch {
            engine.state.collect { st ->
                val current = _session.value
                if (current != null && current.engineId == engine.id) {
                    _session.value = current.copy(state = st)
                }
            }
        }
        return session
    }

    /** Run the active tab's file. */
    suspend fun runActive(path: String, code: String): RunSession? = run(path, code)

    /** Send stdin to the current session's engine. */
    suspend fun stdin(text: String) {
        val engine = _session.value?.let { registry.get(it.engineId) } ?: return
        engine.stdin(text)
    }

    /** Stop the current session's engine. */
    suspend fun stop() {
        val engineId = _session.value?.engineId ?: return
        registry.get(engineId)?.stop()
        _session.value = _session.value?.copy(state = RunSessionState.STOPPED)
        cancelMirrorJobs()
    }

    /** Clear output and the current session. */
    fun clear() {
        cancelMirrorJobs()
        _output.value = emptyList()
        _session.value = null
    }

    /** Dispose all engines and cancel collector jobs. */
    fun dispose() {
        cancelMirrorJobs()
        scope.cancel()
        registry.disposeAll()
    }

    /** Called when output changes externally (e.g. engine writes directly). */
    fun onOutputLine(line: RunLine) {
        _output.value = _output.value + line
    }
}
