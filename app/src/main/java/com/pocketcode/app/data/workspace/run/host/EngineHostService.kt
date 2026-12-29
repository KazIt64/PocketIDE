package com.pocketcode.app.data.workspace.run.host

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process

/**
 * Base class for per-engine host processes (`:engine_py`, `:engine_js`, ...).
 *
 * The service receives [MSG_START]/[MSG_STDIN]/[MSG_STOP] over a [Messenger] and
 * streams output/events back to the client. If a stopped or timed-out worker is
 * still alive after [HOST_KILL_GRACE_MS], the host kills its own process so an
 * infinite loop can never outlive Stop.
 */
abstract class EngineHostService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val incoming = Messenger(Handler(Looper.getMainLooper()) { msg ->
        handleMessage(msg)
        true
    })

    @Volatile
    private var control: EngineControl? = null

    @Volatile
    private var runtime: EngineRuntime? = null

    @Volatile
    private var worker: Thread? = null
    private var killRunnable: Runnable? = null
    private var timeoutRunnable: Runnable? = null

    protected abstract fun createRuntime(context: Context): EngineRuntime

    override fun onBind(intent: Intent?): IBinder = incoming.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    private fun handleMessage(msg: Message) {
        when (msg.what) {
            MSG_START -> handleStart(msg)
            MSG_STDIN -> {
                val bytes = msg.data.getByteArray("bytes") ?: return
                control?.offerStdin(bytes)
            }
            MSG_STOP -> {
                val active = control ?: return
                active.requestStop()
                runtime?.requestStop()
                scheduleSelfKill(HOST_KILL_GRACE_MS)
            }
        }
    }

    private fun handleStart(msg: Message) {
        val spec = msg.data.toRuntimeSpec()
        val replyTo = msg.replyTo
        if (spec == null) {
            replyTo?.let { messenger ->
                runCatching {
                    messenger.send(Message.obtain(null, MSG_ERROR).apply {
                        data = android.os.Bundle().apply { putString("message", "Invalid engine start request") }
                    })
                }
            }
            return
        }
        val existing = worker
        if (existing != null && existing.isAlive) {
            // One run per host process instance at a time. The client stops the
            // previous session before launching a new one; reject if it raced.
            val busy = EngineControl(spec.runId, replyTo, spec.stdinEnabled)
            busy.sendError("Engine process is already running a job")
            return
        }

        cancelSelfKill()
        cancelTimeout()
        val ctrl = EngineControl(spec.runId, replyTo, spec.stdinEnabled)
        control = ctrl
        runtime = null

        if (spec.timeoutMs > 0) {
            val runnable = Runnable {
                if (!ctrl.isFinished) {
                    ctrl.requestStop()
                    runtime?.requestStop()
                    scheduleSelfKill(HOST_KILL_GRACE_MS)
                }
            }
            timeoutRunnable = runnable
            mainHandler.postDelayed(runnable, spec.timeoutMs)
        }

        val thread = Thread({
            var code = 0
            try {
                val created = createRuntime(applicationContext)
                runtime = created
                if (ctrl.isStopRequested) created.requestStop()
                code = created.execute(spec, ctrl)
            } catch (_: InterruptedException) {
                code = 130
            } catch (t: Throwable) {
                runCatching { ctrl.writeStderr(t.stackTraceText()) }
                code = 1
            } finally {
                if (!ctrl.isFinished) {
                    val stopped = ctrl.isStopRequested
                    ctrl.sendExit(if (stopped) null else code, null, stopped)
                    ctrl.markFinished()
                    mainHandler.post { onWorkerFinished(ctrl) }
                }
            }
        }, "engine-${spec.engineKey}-worker").apply {
            isDaemon = true
        }
        worker = thread
        thread.start()
    }

    private fun onWorkerFinished(finished: EngineControl) {
        if (control !== finished) return
        cancelTimeout()
        // The worker has already delivered its exit event. If a stop was in
        // flight, cancel the pending process kill; the client will unbind and
        // the service stops itself.
        cancelSelfKill()
        stopSelf()
    }

    private fun scheduleSelfKill(delayMs: Long) {
        cancelSelfKill()
        val runnable = Runnable {
            val active = control
            if (active != null && !active.isFinished) {
                Process.killProcess(Process.myPid())
            }
        }
        killRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelSelfKill() {
        killRunnable?.let { mainHandler.removeCallbacks(it) }
        killRunnable = null
    }

    private fun cancelTimeout() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
    }

    override fun onDestroy() {
        cancelSelfKill()
        cancelTimeout()
        control?.requestStop()
        runtime?.requestStop()
        super.onDestroy()
    }

}

class PythonHostService : EngineHostService() {
    override fun createRuntime(context: Context): EngineRuntime = PythonRuntime(context)
}

class JsHostService : EngineHostService() {
    override fun createRuntime(context: Context): EngineRuntime = JsRuntime()
}

class LuaHostService : EngineHostService() {
    override fun createRuntime(context: Context): EngineRuntime = LuaRuntime()
}

class SqlHostService : EngineHostService() {
    override fun createRuntime(context: Context): EngineRuntime = SqlRuntime()
}

class JavaHostService : EngineHostService() {
    override fun createRuntime(context: Context): EngineRuntime = JavaRuntime(context)
}

class LinuxHostService : EngineHostService() {
    override fun createRuntime(context: Context): EngineRuntime = LinuxRuntime(context)
}

class OnlineHostService : EngineHostService() {
    override fun createRuntime(context: Context): EngineRuntime = OnlineRuntime()
}
