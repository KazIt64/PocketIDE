package com.pocketcode.app.data.workspace.terminal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A single terminal session: a PTY process with input/output streams.
 *
 * Sessions are independent: each has its own working directory, environment,
 * and process. Multiple sessions can run simultaneously (terminal tabs).
 */
data class TerminalSession(
    val id: String,
    val name: String,
    val workingDir: String,
    val shell: String = "/system/bin/sh",
) {

    /** Output lines emitted by this session. */
    val output: MutableSharedFlow<TerminalLine> = MutableSharedFlow(
        extraBufferCapacity = 256,
        replay = 100,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.SUSPEND,
    )

    private val _running = MutableStateFlow(false)

    /** Observable running state for the terminal UI. */
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** Whether the session's process is running. */
    var isRunning: Boolean
        get() = _running.value
        private set(value) { _running.value = value }

    /** The PTY process, or null if not started. */
    var pty: Pty? = null
        private set

    /** Reader job that pumps PTY output into [output]. */
    var readerJob: Job? = null
        private set

    /** Start the shell process and begin streaming output. */
    fun start(scope: CoroutineScope): Boolean {
        if (isRunning) return true
        val pty = Pty(listOf(shell), workingDir)
        if (!pty.launch()) return false
        this.pty = pty
        isRunning = true
        readerJob = scope.launch(Dispatchers.IO) {
            try {
                while (isRunning) {
                    val line = pty.readLine() ?: break
                    output.tryEmit(TerminalLine(TerminalStream.STDOUT, line))
                }
            } catch (_: java.io.IOException) {
                // Stream closed while stopping.
            } finally {
                val wasRunning = isRunning
                isRunning = false
                if (wasRunning) {
                    output.tryEmit(TerminalLine(TerminalStream.SYSTEM, "[shell exited]"))
                }
            }
        }
        return true
    }

    /** Send text to the shell's stdin. */
    fun send(text: String) {
        pty?.writeln(text)
    }

    /** Stop the session. */
    fun stop() {
        isRunning = false
        readerJob?.cancel()
        readerJob = null
        pty?.destroyForcibly()
        pty = null
    }

    /** Clear the output buffer. */
    fun clearOutput() {
        // Replay buffer is cleared by emitting a clear marker
        output.tryEmit(TerminalLine(TerminalStream.SYSTEM, "[console cleared]"))
    }
}

/** A single line of terminal output. */
data class TerminalLine(
    val stream: TerminalStream,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

enum class TerminalStream { STDOUT, STDERR, SYSTEM }

/**
 * Manages multiple terminal sessions (tabs).
 */
class TerminalRepository {

    private val sessions = mutableMapOf<String, TerminalSession>()
    private var nextId = 1

    /** All sessions. */
    val all: List<TerminalSession> get() = sessions.values.toList()

    /** Find a session by id. */
    fun get(id: String): TerminalSession? = sessions[id]

    /** Find the most recently created session. */
    fun mostRecent(): TerminalSession? = sessions.values.lastOrNull()

    /** Create and start a new session, or null if the shell process failed to launch. */
    fun create(scope: CoroutineScope, name: String, workingDir: String, shell: String = "/system/bin/sh"): TerminalSession? {
        val id = "term-$nextId"
        nextId++
        val session = TerminalSession(id, name, workingDir, shell)
        if (!session.start(scope)) return null
        sessions[id] = session
        return session
    }

    /** Remove a session. */
    fun remove(id: String) {
        sessions[id]?.stop()
        sessions.remove(id)
    }

    /** Stop all sessions. */
    fun stopAll() {
        sessions.values.forEach { it.stop() }
        sessions.clear()
    }
}
