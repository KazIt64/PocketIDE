package com.pocketcode.app.data.workspace.run.host

import android.os.Bundle
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.pocketcode.app.data.workspace.LintSeverity
import com.pocketcode.app.data.workspace.run.CompilerDiagnostic
import com.pocketcode.app.data.workspace.run.SqlStatementResult
import com.pocketcode.app.data.workspace.run.SqlTableInfo
import java.nio.charset.StandardCharsets
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Messages from the app process to an engine host service. */
internal const val MSG_START = 1
internal const val MSG_STDIN = 2
internal const val MSG_STOP = 3

/** Messages from an engine host service back to the app process. */
internal const val MSG_STDOUT = 11
internal const val MSG_STDERR = 12
internal const val MSG_DIAGNOSTICS = 13
internal const val MSG_SQL_RESULT = 14
internal const val MSG_SQL_SCHEMA = 15
internal const val MSG_EXIT = 16
internal const val MSG_ERROR = 17

/** How long the host waits for a worker to exit after stop/timeout before killing its own process. */
internal const val HOST_KILL_GRACE_MS = 500L

internal val engineJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** Everything an [EngineRuntime] needs for one run, packed across the Binder boundary. */
data class RuntimeSpec(
    val runId: String,
    val engineKey: String,
    val path: String,
    val content: String,
    val args: List<String>,
    val workspaceDir: String,
    val buildDir: String,
    val projectId: String,
    val projectName: String,
    val projectDir: String,
    val projectFiles: List<String>,
    val stdinEnabled: Boolean,
    val timeoutMs: Long,
    val options: Map<String, String>,
)

@Serializable
internal data class WireDiagnostic(
    val path: String,
    val line: Int,
    val col: Int,
    val endCol: Int,
    val severity: String,
    val message: String,
)

internal fun CompilerDiagnostic.toWire(): WireDiagnostic = WireDiagnostic(
    path = path,
    line = line,
    col = col,
    endCol = endCol,
    severity = severity.name,
    message = message,
)

internal fun WireDiagnostic.toModel(): CompilerDiagnostic = CompilerDiagnostic(
    path = path,
    line = line,
    col = col,
    endCol = endCol,
    severity = runCatching { LintSeverity.valueOf(severity) }.getOrDefault(LintSeverity.ERROR),
    message = message,
)

/** Runtime implementation living inside a dedicated engine process. */
interface EngineRuntime {
    /** Runs one script/file on the host worker thread and returns the process-style exit code. */
    fun execute(spec: RuntimeSpec, control: EngineControl): Int

    /** Called from the main thread when the client requests stop; may interrupt cooperative runtimes. */
    fun requestStop() {}
}

/**
 * Sends output/events back to the client [Messenger] and exposes stdin/stop state
 * to a runtime running on the host worker thread.
 */
class EngineControl internal constructor(
    val runId: String,
    private val client: Messenger?,
    private val stdinEnabled: Boolean,
) {
    private val stdinQueue = LinkedBlockingQueue<String>()
    private val partialLine = StringBuilder()
    private val stopFlag = AtomicBoolean(false)
    private val finishedFlag = AtomicBoolean(false)

    val isStopRequested: Boolean get() = stopFlag.get()
    internal val isFinished: Boolean get() = finishedFlag.get()

    fun writeStdout(text: String) = sendBytes(MSG_STDOUT, text)
    fun writeStderr(text: String) = sendBytes(MSG_STDERR, text)

    /** Runtime shortcut used by JVM bridges (PrintStream/OutputStream callbacks). */
    fun writeStdoutBytes(bytes: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        val data = if (offset == 0 && length == bytes.size) bytes else bytes.copyOfRange(offset, offset + length)
        if (data.isEmpty()) return
        send(MSG_STDOUT) { it.putByteArray("bytes", data) }
    }

    fun writeStderrBytes(bytes: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        val data = if (offset == 0 && length == bytes.size) bytes else bytes.copyOfRange(offset, offset + length)
        if (data.isEmpty()) return
        send(MSG_STDERR) { it.putByteArray("bytes", data) }
    }

    /** Blocks until a stdin line is available or the run stops/has no stdin. Returns null on EOF/stop. */
    fun readLine(): String? {
        if (!stdinEnabled) return null
        while (!stopFlag.get()) {
            val line = try {
                stdinQueue.poll(50, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
            if (line != null) return line
        }
        return null
    }

    fun isStdinEnabled(): Boolean = stdinEnabled

    internal fun offerStdin(bytes: ByteArray) {
        if (!stdinEnabled || stopFlag.get()) return
        val text = String(bytes, StandardCharsets.UTF_8)
        synchronized(partialLine) {
            for (ch in text) {
                if (ch == '\n') {
                    val line = partialLine.toString().trimEnd('\r')
                    partialLine.setLength(0)
                    stdinQueue.offer(line)
                } else {
                    partialLine.append(ch)
                }
            }
            // Treat a chunk without a trailing newline as a complete line when it arrives alone:
            // the UI sends one line plus '\n', but raw stdin writers may omit it.
            if (partialLine.isNotEmpty() && !text.endsWith("\n")) {
                val line = partialLine.toString()
                partialLine.setLength(0)
                stdinQueue.offer(line)
            }
        }
    }

    fun emitDiagnostics(diagnostics: List<CompilerDiagnostic>) {
        if (diagnostics.isEmpty()) return
        val encoded = engineJson.encodeToString(diagnostics.map { it.toWire() })
        send(MSG_DIAGNOSTICS) { it.putString("json", encoded) }
    }

    fun emitSqlResult(result: SqlStatementResult) {
        val encoded = engineJson.encodeToString(result)
        send(MSG_SQL_RESULT) { it.putString("json", encoded) }
    }

    fun emitSqlSchema(tables: List<SqlTableInfo>) {
        val encoded = engineJson.encodeToString(tables)
        send(MSG_SQL_SCHEMA) { it.putString("json", encoded) }
    }

    internal fun requestStop() {
        stopFlag.set(true)
    }

    internal fun markFinished() {
        finishedFlag.set(true)
        stopFlag.set(true)
        stdinQueue.clear()
    }

    internal fun sendExit(code: Int?, signal: Int?, stopped: Boolean) {
        send(MSG_EXIT) {
            it.putBoolean("hasCode", code != null)
            if (code != null) it.putInt("code", code)
            it.putInt("signal", signal ?: 0)
            it.putBoolean("stopped", stopped)
        }
    }

    internal fun sendError(message: String) {
        send(MSG_ERROR) { it.putString("message", message) }
    }

    private fun sendBytes(what: Int, text: String) {
        if (text.isEmpty()) return
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        send(what) { it.putByteArray("bytes", bytes) }
    }

    private inline fun send(what: Int, fill: (Bundle) -> Unit) {
        val messenger = client ?: return
        val data = Bundle().apply {
            putString("runId", runId)
            fill(this)
        }
        val msg = Message.obtain(null, what).apply {
            this.data = data
        }
        try {
            messenger.send(msg)
        } catch (_: RemoteException) {
            // Client died; the run will be stopped by the host process teardown.
        } catch (_: Exception) {
            // Never let a transport failure crash the engine worker.
        }
    }
}

internal fun RuntimeSpec.toBundle(): Bundle = Bundle().apply {
    putString("runId", runId)
    putString("engineKey", engineKey)
    putString("path", path)
    putString("content", content)
    putStringArrayList("args", ArrayList(args))
    putString("workspaceDir", workspaceDir)
    putString("buildDir", buildDir)
    putString("projectId", projectId)
    putString("projectName", projectName)
    putString("projectDir", projectDir)
    putStringArrayList("projectFiles", ArrayList(projectFiles))
    putBoolean("stdinEnabled", stdinEnabled)
    putLong("timeoutMs", timeoutMs)
    putStringArrayList("optionKeys", ArrayList(options.keys))
    putStringArrayList("optionValues", ArrayList(options.values))
}

internal fun Bundle.toRuntimeSpec(): RuntimeSpec? {
    val runId = getString("runId") ?: return null
    val keys = getStringArrayList("optionKeys").orEmpty()
    val values = getStringArrayList("optionValues").orEmpty()
    val options = LinkedHashMap<String, String>()
    for (i in keys.indices) {
        if (i < values.size) options[keys[i]] = values[i]
    }
    return RuntimeSpec(
        runId = runId,
        engineKey = getString("engineKey").orEmpty(),
        path = getString("path").orEmpty(),
        content = getString("content").orEmpty(),
        args = getStringArrayList("args").orEmpty(),
        workspaceDir = getString("workspaceDir").orEmpty(),
        buildDir = getString("buildDir").orEmpty(),
        projectId = getString("projectId").orEmpty(),
        projectName = getString("projectName").orEmpty(),
        projectDir = getString("projectDir").orEmpty(),
        projectFiles = getStringArrayList("projectFiles").orEmpty(),
        stdinEnabled = getBoolean("stdinEnabled", true),
        timeoutMs = getLong("timeoutMs", 0L),
        options = options,
    )
}

internal fun Throwable.stackTraceText(): String {
    val sw = java.io.StringWriter()
    printStackTrace(java.io.PrintWriter(sw))
    return sw.toString()
}
