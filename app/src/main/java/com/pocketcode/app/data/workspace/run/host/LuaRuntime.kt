package com.pocketcode.app.data.workspace.run.host

import java.io.InputStream
import java.io.OutputStream
import java.io.PrintStream
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.Varargs
import org.luaj.vm2.lib.VarArgFunction
import org.luaj.vm2.lib.jse.JsePlatform

/** Runs Lua 5.2 scripts with LuaJ (stdout/stderr/stdin bridged to EngineControl). */
class LuaRuntime : EngineRuntime {

    override fun execute(spec: RuntimeSpec, control: EngineControl): Int {
        val stdout = PrintStream(
            ControlOutputStream { b, off, len -> control.writeStdoutBytes(b, off, len) },
            true,
            "UTF-8",
        )
        val stderr = PrintStream(
            ControlOutputStream { b, off, len -> control.writeStderrBytes(b, off, len) },
            true,
            "UTF-8",
        )
        return try {
            val globals: Globals = JsePlatform.debugGlobals()
            globals.STDOUT = stdout
            globals.STDERR = stderr
            globals.STDIN = ControlInputStream(control)
            installArg(globals, spec)
            installExit(globals)
            installPackagePath(globals, spec)
            val chunk = globals.load(spec.content, "@${spec.path}")
            chunk.call()
            if (control.isStopRequested) 130 else 0
        } catch (e: LuaExitException) {
            e.code
        } catch (e: LuaError) {
            val message = e.message ?: e.toString()
            control.writeStderr(if (message.endsWith("\n")) message else message + "\n")
            1
        } catch (t: Throwable) {
            control.writeStderr(t.stackTraceText())
            1
        } finally {
            runCatching { stdout.flush() }
            runCatching { stderr.flush() }
            runCatching { stdout.close() }
            runCatching { stderr.close() }
        }
    }

    private fun installExit(globals: Globals) {
        val os = globals.get("os") as? LuaTable ?: return
        os.set(
            "exit",
            object : VarArgFunction() {
                override fun invoke(args: Varargs): Varargs {
                    val code = if (args.narg() >= 1) args.arg1().optint(0) else 0
                    throw LuaExitException(code)
                }
            },
        )
    }

    private fun installArg(globals: Globals, spec: RuntimeSpec) {
        val arg = LuaTable()
        arg.set(0, LuaValue.valueOf(spec.path))
        spec.args.forEachIndexed { index, value -> arg.set(index + 1, LuaValue.valueOf(value)) }
        globals.set("arg", arg)
    }

    private fun installPackagePath(globals: Globals, spec: RuntimeSpec) {
        val pkg = globals.get("package") as? LuaTable ?: return
        val current = pkg.get("path")
        val base = if (current.isstring()) current.tojstring() else "./?.lua"
        val workspace = spec.workspaceDir.trimEnd('/')
        val path = if (workspace.isEmpty()) base else "$base;$workspace/?.lua;$workspace/?/init.lua"
        pkg.set("path", LuaValue.valueOf(path))
    }

    private class LuaExitException(val code: Int) : RuntimeException(null, null, false, false)

    private class ControlOutputStream(
        private val write: (ByteArray, Int, Int) -> Unit,
    ) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray) = write(b, 0, b.size)
        override fun write(b: ByteArray, off: Int, len: Int) = write.invoke(b, off, len)
        override fun flush() = Unit
        override fun close() = Unit
    }

    private class ControlInputStream(private val control: EngineControl) : InputStream() {
        private var buffer: ByteArray = ByteArray(0)
        private var position = 0

        private fun refill(): Boolean {
            if (position < buffer.size) return true
            val line = control.readLine() ?: return false
            buffer = (line + "\n").toByteArray(Charsets.UTF_8)
            position = 0
            return buffer.isNotEmpty() || refill()
        }

        override fun read(): Int {
            if (!refill()) return -1
            return buffer[position++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!refill()) return -1
            var count = 0
            while (count < len && position < buffer.size) {
                b[off + count] = buffer[position++]
                count++
            }
            return count
        }

        override fun available(): Int = (buffer.size - position).coerceAtLeast(0)
    }
}
