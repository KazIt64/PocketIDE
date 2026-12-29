package com.pocketcode.app.data.workspace.run.host

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.pocketcode.app.data.workspace.run.EngineId
import com.pocketcode.app.data.workspace.run.LinuxLogic
import com.pocketcode.app.data.workspace.run.OnlineLogic
import com.pocketcode.app.data.workspace.run.RunEngine
import com.pocketcode.app.data.workspace.run.RunEvent
import com.pocketcode.app.data.workspace.run.RunRequest
import com.pocketcode.app.data.workspace.run.RunSession
import com.pocketcode.app.data.workspace.run.RunState
import com.pocketcode.app.data.workspace.run.RunStatus
import com.pocketcode.app.data.workspace.run.SourceFile
import com.pocketcode.app.data.workspace.run.SqlStatementResult
import com.pocketcode.app.data.workspace.run.SqlTableInfo
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString

/**
 * Client side of one run hosted in an isolated engine process.
 *
 * Binds the engine service, sends MSG_START, streams events from the service
 * messenger into [events], and handles binder death/stop as a signal-9 exit.
 */
class HostedRunSession internal constructor(
    private val appContext: Context,
    private val serviceClass: Class<out EngineHostService>,
    private val engineId: EngineId,
    internal val runId: String,
) : RunSession {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val channel = Channel<RunEvent>(Channel.UNLIMITED)
    override val events: Flow<RunEvent> = channel.receiveAsFlow()

    private val _state = MutableStateFlow(RunState(RunStatus.STARTING))
    override val state: StateFlow<RunState> = _state.asStateFlow()

    private val finished = CompletableDeferred<Unit>()
    private val stoppingFlag = AtomicBoolean(false)

    @Volatile
    private var serviceMessenger: Messenger? = null

    @Volatile
    private var bound = false

    @Volatile
    private var finalized = false

    private var unbound = false
    private var deathRecipient: IBinder.DeathRecipient? = null
    private val ready = CompletableDeferred<Messenger?>()

    private val incoming = Messenger(Handler(Looper.getMainLooper()) { msg ->
        handleMessage(msg)
        true
    })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service == null) {
                if (!ready.isCompleted) ready.complete(null)
                return
            }
            val messenger = Messenger(service)
            try {
                val recipient = IBinder.DeathRecipient { mainHandler.post { onBinderDied() } }
                deathRecipient = recipient
                service.linkToDeath(recipient, 0)
            } catch (_: RemoteException) {
                if (!ready.isCompleted) ready.complete(null)
                return
            }
            serviceMessenger = messenger
            if (!ready.isCompleted) ready.complete(messenger)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            mainHandler.post { onBinderDied() }
        }

        override fun onBindingDied(name: ComponentName?) {
            mainHandler.post { onBinderDied() }
        }

        override fun onNullBinding(name: ComponentName?) {
            if (!ready.isCompleted) ready.complete(null)
        }
    }

    /** Binds the engine process and sends the start request. Returns true if the run was accepted. */
    internal suspend fun start(spec: RuntimeSpec): Boolean {
        val intent = Intent().setClassName(appContext.packageName, serviceClass.name)
        val didBind = withContext(Dispatchers.Main.immediate) {
            try {
                bound = appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                bound
            } catch (_: Exception) {
                false
            }
        }
        if (!didBind) {
            failStart("Could not start the ${engineId.displayName} engine process.")
            return false
        }
        val messenger = withTimeoutOrNull(5000) { ready.await() }
        if (messenger == null) {
            failStart("The ${engineId.displayName} engine process did not start.")
            return false
        }
        val message = Message.obtain(null, MSG_START).apply {
            data = spec.toBundle()
            replyTo = incoming
        }
        return try {
            withContext(Dispatchers.Main.immediate) { messenger.send(message) }
            _state.value = RunState(RunStatus.RUNNING)
            true
        } catch (_: RemoteException) {
            failStart("Could not reach the ${engineId.displayName} engine process.")
            false
        }
    }

    private fun handleMessage(msg: Message) {
        if (finalized) return
        when (msg.what) {
            MSG_STDOUT -> {
                val bytes = msg.data.getByteArray("bytes") ?: return
                channel.trySend(RunEvent.Stdout(bytes))
            }
            MSG_STDERR -> {
                val bytes = msg.data.getByteArray("bytes") ?: return
                channel.trySend(RunEvent.Stderr(bytes))
            }
            MSG_DIAGNOSTICS -> {
                val json = msg.data.getString("json") ?: return
                val list = runCatching {
                    engineJson.decodeFromString<List<WireDiagnostic>>(json)
                }.getOrNull() ?: return
                channel.trySend(RunEvent.Diagnostics(list.map { it.toModel() }))
            }
            MSG_SQL_RESULT -> {
                val json = msg.data.getString("json") ?: return
                val result = runCatching { engineJson.decodeFromString<SqlStatementResult>(json) }.getOrNull() ?: return
                channel.trySend(RunEvent.SqlResult(result))
            }
            MSG_SQL_SCHEMA -> {
                val json = msg.data.getString("json") ?: return
                val schema = runCatching { engineJson.decodeFromString<List<SqlTableInfo>>(json) }.getOrNull() ?: return
                channel.trySend(RunEvent.SqlSchema(schema))
            }
            MSG_ERROR -> {
                val message = msg.data.getString("message") ?: "Engine error"
                finishFailure(message)
            }
            MSG_EXIT -> {
                val hasCode = msg.data.getBoolean("hasCode", false)
                val code = if (hasCode) msg.data.getInt("code") else null
                val signal = msg.data.getInt("signal", 0).takeIf { it != 0 }
                val stopped = msg.data.getBoolean("stopped", false) || stoppingFlag.get()
                finishExit(code, signal, stopped)
            }
        }
    }

    override suspend fun writeStdin(bytes: ByteArray) {
        if (finalized) return
        val messenger = serviceMessenger ?: return
        val msg = Message.obtain(null, MSG_STDIN).apply {
            data = Bundle().apply {
                putString("runId", runId)
                putByteArray("bytes", bytes)
            }
        }
        withContext(Dispatchers.Main.immediate) {
            runCatching { messenger.send(msg) }
        }
    }

    override suspend fun stop() {
        if (finalized) {
            finished.await()
            return
        }
        stoppingFlag.set(true)
        val messenger = serviceMessenger
        if (messenger != null) {
            val msg = Message.obtain(null, MSG_STOP).apply {
                data = Bundle().apply { putString("runId", runId) }
            }
            withContext(Dispatchers.Main.immediate) {
                runCatching { messenger.send(msg) }
            }
        }
        // The host kills its process after HOST_KILL_GRACE_MS if the worker is
        // still alive; wait a little longer for the binder-death callback.
        withTimeoutOrNull(HOST_KILL_GRACE_MS + 700) { finished.await() }
        if (!finalized) {
            // Binder death can be delayed on some devices; treat the run as
            // killed so Stop never returns while the UI still shows Running.
            finishExit(code = null, signal = 9, stopped = true)
        }
    }

    override suspend fun close() {
        if (!finalized) stop()
        channel.cancel()
    }

    private fun onBinderDied() {
        if (finalized) return
        if (stoppingFlag.get()) {
            finishExit(code = null, signal = 9, stopped = true)
        } else {
            finishFailure("The ${engineId.displayName} engine process stopped unexpectedly.", signal = 9)
        }
    }

    private fun finishExit(code: Int?, signal: Int?, stopped: Boolean) {
        if (finalized) return
        finalized = true
        val status = if (stopped) RunStatus.STOPPED else RunStatus.FINISHED
        _state.value = RunState(status = status, exitCode = code, signal = signal)
        channel.trySend(RunEvent.Exit(code, signal, stopped))
        channel.close()
        finished.complete(Unit)
        cleanup()
    }

    private fun finishFailure(message: String, signal: Int? = null) {
        if (finalized) return
        finalized = true
        _state.value = RunState(status = RunStatus.FAILED, signal = signal, error = message)
        channel.trySend(RunEvent.Failure(message))
        channel.trySend(RunEvent.Exit(code = null, signal = signal, stopped = false))
        channel.close()
        finished.complete(Unit)
        cleanup()
    }

    private fun failStart(message: String) {
        if (finalized) {
            ready.complete(null)
            unbindNow()
            return
        }
        finishFailure(message)
    }

    private fun cleanup() {
        val messenger = serviceMessenger
        val recipient = deathRecipient
        if (messenger != null && recipient != null) {
            runCatching { messenger.binder.unlinkToDeath(recipient, 0) }
        }
        deathRecipient = null
        serviceMessenger = null
        if (!ready.isCompleted) ready.complete(null)
        unbindNow()
    }

    private fun unbindNow() {
        if (unbound) return
        unbound = true
        if (!bound) return
        bound = false
        val doUnbind = { runCatching { appContext.unbindService(connection) }; Unit }
        if (Looper.myLooper() == Looper.getMainLooper()) doUnbind() else mainHandler.post(doUnbind)
    }
}

/** Common [RunEngine] implementation binding one dedicated Android service process. */
open class HostedEngine(
    context: Context,
    override val id: EngineId,
    private val serviceClass: Class<out EngineHostService>,
    override val extensions: Set<String>,
) : RunEngine {

    private val appContext = context.applicationContext

    override suspend fun start(file: SourceFile, args: List<String>, request: RunRequest): RunSession {
        val runId = UUID.randomUUID().toString()
        val session = HostedRunSession(appContext, serviceClass, id, runId)
        val spec = RuntimeSpec(
            runId = runId,
            engineKey = id.key,
            path = file.path,
            content = file.content,
            args = args,
            workspaceDir = request.workspaceDir.absolutePath,
            buildDir = request.buildDir.absolutePath,
            projectId = request.projectId,
            projectName = request.projectName,
            projectDir = request.workspaceDir.absolutePath,
            projectFiles = request.projectFiles,
            stdinEnabled = request.stdinEnabled,
            timeoutMs = request.timeoutMs ?: 0L,
            options = request.options,
        )
        session.start(spec)
        return session
    }
}

class PythonEngine(context: Context) : HostedEngine(
    context, EngineId.PYTHON, PythonHostService::class.java, setOf("py"),
)

class JsEngine(context: Context) : HostedEngine(
    context, EngineId.JS, JsHostService::class.java, setOf("js", "mjs"),
)

class LuaEngine(context: Context) : HostedEngine(
    context, EngineId.LUA, LuaHostService::class.java, setOf("lua"),
)

class SqlEngine(context: Context) : HostedEngine(
    context, EngineId.SQL, SqlHostService::class.java, setOf("sql", "db", "sqlite"),
)

class JavaEngine(context: Context) : HostedEngine(
    context, EngineId.JAVA, JavaHostService::class.java, setOf("java"),
)

class LinuxEngine(context: Context) : HostedEngine(
    context, EngineId.LINUX, LinuxHostService::class.java, LinuxLogic.supportedExtensions,
)

class OnlineEngine(context: Context) : HostedEngine(
    context, EngineId.ONLINE, OnlineHostService::class.java, OnlineLogic.supportedExtensions,
)
