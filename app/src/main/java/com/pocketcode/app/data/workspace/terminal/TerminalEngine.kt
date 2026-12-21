package com.pocketcode.app.data.workspace.terminal

import android.content.Context
import com.pocketcode.app.data.workspace.run.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Terminal engine — provides shell terminal sessions for interactive command execution.
 *
 * Unlike other run engines that execute a single file and exit, terminals
 * keep a shell process alive for interactive use (cd, ls, cat, git, etc.).
 *
 * The fallback uses a ProcessBuilder-backed stream pair, which works for
 * non-interactive shell commands but not full-screen terminal apps.
 */
class TerminalEngine(private val context: Context) : RunEngine {

    override val id: EngineId = EngineId.TERMINAL
    override val isAvailable: Boolean = true
    override val unavailableReason: String? = null
    override val extensions: List<String> = emptyList()

    private val _output = MutableSharedFlow<RunLine>(extraBufferCapacity = 64, replay = 50)
    override val output: SharedFlow<RunLine> = _output
    private val _state = MutableSharedFlow<RunSessionState>(extraBufferCapacity = 8, replay = 1)
    override val state: SharedFlow<RunSessionState> = _state

    private val repository = TerminalRepository()

    /** All terminal sessions. */
    val sessions: List<TerminalSession> get() = repository.all

    /** Create and start a new terminal session, or null if the shell failed to launch. */
    fun createSession(
        scope: CoroutineScope,
        name: String,
        workingDir: String,
        shell: String = "/system/bin/sh",
    ): TerminalSession? {
        return repository.create(scope, name, workingDir, shell)
    }

    /** Get a session by id. */
    fun getSession(id: String): TerminalSession? = repository.get(id)

    /** Most recent session. */
    fun mostRecentSession(): TerminalSession? = repository.mostRecent()

    /** Remove a session. */
    fun removeSession(id: String) {
        repository.remove(id)
    }

    /** Stop all sessions. */
    fun stopAllSessions() {
        repository.stopAll()
    }

    override suspend fun run(path: String, code: String): RunSession {
        val message = "Terminal is interactive — create a terminal session instead of running a file"
        _output.tryEmit(RunLine(RunStream.STDERR, message))
        return RunSession(
            id = "terminal-${System.currentTimeMillis()}",
            engineId = EngineId.TERMINAL,
            path = path,
            state = RunSessionState.ERROR,
            lines = listOf(RunLine(RunStream.STDERR, message)),
            exitCode = -1,
            startedAtMs = System.currentTimeMillis(),
            finishedAtMs = System.currentTimeMillis(),
        )
    }

    override suspend fun stdin(text: String) = Unit
    override suspend fun stop() = Unit

    override fun clear() {
        _output.tryEmit(RunLine(RunStream.SYSTEM, "[console cleared]"))
    }

    override fun dispose() {
        repository.stopAll()
    }
}
