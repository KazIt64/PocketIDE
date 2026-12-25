package com.pocketcode.app.data.workspace.run.host

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

/** Runs Python scripts inside the `:engine_py` process through Chaquopy's CPython. */
class PythonRuntime(private val context: Context) : EngineRuntime {
    override fun execute(spec: RuntimeSpec, control: EngineControl): Int {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context))
        }
        val module = Python.getInstance().getModule("pocket_runner")
        val absPath = java.io.File(spec.workspaceDir, spec.path).absolutePath
        val result: PyObject = try {
            module.callAttr(
                "run",
                control,
                absPath,
                spec.content,
                spec.args.toTypedArray(),
                spec.workspaceDir,
            )
        } catch (t: Throwable) {
            control.writeStderr("Python error: ${t.message ?: t.javaClass.simpleName}\n")
            return 1
        }
        val value = result.toJava(java.lang.Integer::class.java)
        return (value as? Number)?.toInt() ?: 0
    }

    override fun requestStop() {
        // Cooperative stop is handled via EngineControl.isStopRequested()/readLine();
        // the host process kills itself if a Python loop does not return in time.
    }
}
