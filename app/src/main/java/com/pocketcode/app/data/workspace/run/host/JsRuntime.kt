package com.pocketcode.app.data.workspace.run.host

import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.RhinoException
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject

/** Runs JavaScript (ES6 subset) with Rhino in interpreted mode, interruptible via instruction observer. */
class JsRuntime : EngineRuntime {

    @Volatile
    private var activeControl: EngineControl? = null

    override fun execute(spec: RuntimeSpec, control: EngineControl): Int {
        activeControl = control
        val factory = InterruptibleContextFactory(control)
        return try {
            factory.call { cx ->
                try {
                    cx.setOptimizationLevel(-1)
                    cx.setLanguageVersion(Context.VERSION_ES6)
                    cx.setInstructionObserverThreshold(5000)
                    val scope = cx.initStandardObjects(null, false)
                    installGlobals(cx, scope, control)
                    val script = cx.compileString(spec.content, spec.path, 1, null)
                    script.exec(cx, scope)
                    0
                } catch (e: StopScript) {
                    130
                } catch (e: ExitScript) {
                    e.code
                } catch (e: RhinoException) {
                    control.writeStderr(formatError(e))
                    1
                } catch (e: StackOverflowError) {
                    control.writeStderr("RangeError: Maximum call stack size exceeded\n")
                    1
                } catch (t: Throwable) {
                    control.writeStderr(t.stackTraceText())
                    1
                }
            }
        } catch (e: StopScript) {
            130
        } catch (t: Throwable) {
            control.writeStderr(t.stackTraceText())
            1
        } finally {
            activeControl = null
        }
    }

    override fun requestStop() {
        // The instruction observer reads EngineControl.isStopRequested; nothing extra needed.
    }

    private fun formatError(e: RhinoException): String {
        val sb = StringBuilder()
        val details = runCatching { e.details() }.getOrNull()
        if (!details.isNullOrBlank()) {
            sb.append(details)
            if (!details.endsWith("\n")) sb.append('\n')
        } else {
            val message = e.message ?: e.toString()
            sb.append("Uncaught ").append(message)
            if (!message.endsWith("\n")) sb.append('\n')
        }
        val stack = runCatching { e.scriptStackTrace }.getOrNull()
        if (!stack.isNullOrBlank()) {
            sb.append(stack)
            if (!stack.endsWith("\n")) sb.append('\n')
        }
        return sb.toString()
    }

    private fun installGlobals(cx: Context, scope: Scriptable, control: EngineControl) {
        ScriptableObject.putProperty(scope, "print", function("print") { cx, scope, _, args ->
            control.writeStdout(args.joinToString(" ") { stringify(cx, scope, it) } + "\n")
            Context.getUndefinedValue()
        })
        ScriptableObject.putProperty(scope, "printErr", function("printErr") { cx, scope, _, args ->
            control.writeStderr(args.joinToString(" ") { stringify(cx, scope, it) } + "\n")
            Context.getUndefinedValue()
        })
        val readFn = function("readline") { cx, scope, _, args ->
            if (args.isNotEmpty() && args[0] != null && args[0] !== Context.getUndefinedValue()) {
                control.writeStdout(stringify(cx, scope, args[0]))
            }
            control.readLine() ?: ""
        }
        ScriptableObject.putProperty(scope, "readline", readFn)
        ScriptableObject.putProperty(scope, "readLine", readFn)
        ScriptableObject.putProperty(scope, "prompt", readFn)
        val exitFn = function("exit") { _, _, _, args ->
            val code = (args.firstOrNull() as? Number)?.toInt() ?: 0
            throw ExitScript(code)
        }
        ScriptableObject.putProperty(scope, "exit", exitFn)
        ScriptableObject.putProperty(scope, "quit", exitFn)

        val console = cx.newObject(scope)
        val log = function("log") { cx, scope, _, args ->
            control.writeStdout(args.joinToString(" ") { stringify(cx, scope, it) } + "\n")
            Context.getUndefinedValue()
        }
        val info = function("info") { cx, scope, _, args ->
            control.writeStdout(args.joinToString(" ") { stringify(cx, scope, it) } + "\n")
            Context.getUndefinedValue()
        }
        val debug = function("debug") { cx, scope, _, args ->
            control.writeStdout(args.joinToString(" ") { stringify(cx, scope, it) } + "\n")
            Context.getUndefinedValue()
        }
        val warn = function("warn") { cx, scope, _, args ->
            control.writeStderr(args.joinToString(" ") { stringify(cx, scope, it) } + "\n")
            Context.getUndefinedValue()
        }
        val error = function("error") { cx, scope, _, args ->
            control.writeStderr(args.joinToString(" ") { stringify(cx, scope, it) } + "\n")
            Context.getUndefinedValue()
        }
        ScriptableObject.putProperty(console, "log", log)
        ScriptableObject.putProperty(console, "info", info)
        ScriptableObject.putProperty(console, "debug", debug)
        ScriptableObject.putProperty(console, "warn", warn)
        ScriptableObject.putProperty(console, "error", error)
        ScriptableObject.putProperty(scope, "console", console)
    }

    private fun function(
        name: String,
        body: (Context, Scriptable, Scriptable?, Array<out Any?>) -> Any?,
    ): BaseFunction = object : BaseFunction() {
        override fun getFunctionName(): String = name

        override fun call(
            cx: Context,
            scope: Scriptable,
            thisObj: Scriptable?,
            args: Array<out Any?>?,
        ): Any? = body(cx, scope, thisObj, args ?: emptyArray())
    }

    private fun stringify(cx: Context, scope: Scriptable, value: Any?): String {
        if (value == null) return "null"
        if (value is NativeObject || value is NativeArray) {
            val json = ScriptableObject.getProperty(scope, "JSON")
            if (json != null && json !== Scriptable.NOT_FOUND) {
                val encoded = runCatching {
                    ScriptableObject.callMethod(cx, json as Scriptable, "stringify", arrayOf(value))
                }.getOrNull()
                if (encoded is String) return encoded
            }
        }
        return try {
            Context.toString(value)
        } catch (_: Throwable) {
            value.toString()
        }
    }

    private class InterruptibleContextFactory(private val control: EngineControl) : ContextFactory() {
        override fun makeContext(): Context {
            val cx = super.makeContext()
            cx.setOptimizationLevel(-1)
            cx.setLanguageVersion(Context.VERSION_ES6)
            cx.setInstructionObserverThreshold(5000)
            return cx
        }

        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            if (control.isStopRequested) throw StopScript()
        }
    }

    private class StopScript : Error("Script stopped")
    private class ExitScript(val code: Int) : RuntimeException(null, null, false, false)
}
