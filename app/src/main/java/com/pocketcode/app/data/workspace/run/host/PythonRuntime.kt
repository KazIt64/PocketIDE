package com.pocketcode.app.data.workspace.run.host

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File

/** Runs Python scripts inside the `:engine_py` process through Chaquopy's CPython. */
class PythonRuntime(private val context: Context) : EngineRuntime {
    override fun execute(spec: RuntimeSpec, control: EngineControl): Int {
        if (!Python.isStarted()) {
            val chaquopyDir = File(context.filesDir, "chaquopy")
            if (needsChaquopyReset(chaquopyDir)) {
                chaquopyDir.deleteRecursively()
                context.getSharedPreferences("chaquopy", Context.MODE_PRIVATE).edit().clear().commit()
            }
            Python.start(AndroidPlatform(context))
        }
        val module = Python.getInstance().getModule("pocket_runner")
        val absPath = File(spec.workspaceDir, spec.path).absolutePath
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

    companion object {
        /**
         * Detects truncated Chaquopy archives (e.g. process killed mid-extraction) or
         * leftover CPython 3.12 native bootstrap files after upgrading to Python 3.11.
         */
        internal fun needsChaquopyReset(chaquopyDir: File): Boolean {
            if (!chaquopyDir.isDirectory) return false
            val bootstrap = File(chaquopyDir, "bootstrap.imy")
            val stdlib = File(chaquopyDir, "stdlib-common.imy")
            if ((bootstrap.isFile && bootstrap.length() == 0L) ||
                (stdlib.isFile && stdlib.length() == 0L)
            ) {
                return true
            }
            val nativeDir = File(chaquopyDir, "bootstrap-native")
            if (nativeDir.isDirectory) {
                return nativeDir.walkTopDown().any { it.isFile && it.name.contains("cpython-312") }
            }
            return false
        }
    }
}
