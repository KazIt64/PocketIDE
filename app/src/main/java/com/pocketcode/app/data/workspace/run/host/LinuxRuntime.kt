package com.pocketcode.app.data.workspace.run.host

import android.content.Context
import android.system.Os
import android.system.OsConstants
import com.pocketcode.app.data.runtimes.LinuxInstallation
import com.pocketcode.app.data.workspace.run.LanguageMapping
import com.pocketcode.app.data.workspace.run.LinuxLogic
import java.io.File
import java.io.InputStream

/**
 * Runs C/C++/Rust/Go/PHP/Kotlin (and other mapped languages) inside the
 * optional Alpine rootfs through proot in the `:engine_linux` process.
 */
class LinuxRuntime(private val context: Context) : EngineRuntime {

    @Volatile
    private var process: Process? = null

    @Volatile
    private var pidFile: File? = null

    @Volatile
    private var stopRequested = false

    override fun requestStop() {
        stopRequested = true
        val proc = process ?: return
        val pid = readPid(pidFile) ?: waitForPid(pidFile)
        if (pid != null) killTree(pid)
        runCatching { proc.destroyForcibly() }
    }

    override fun execute(spec: RuntimeSpec, control: EngineControl): Int {
        val ext = LanguageMapping.normalizeExt(spec.path)
        val kind = LinuxLogic.kindFor(ext)
        if (kind == null) {
            control.writeStderr("The Linux runtime has no run mapping for .$ext files. Change the run mapping to another engine.\n")
            return 1
        }
        if (!LinuxInstallation.isInstalled(context)) {
            control.writeStderr(
                "The Alpine Linux runtime isn't installed. Open Runtimes to install it, " +
                    "or enable online fallback for this file.\n",
            )
            return 127
        }
        val rootfs = LinuxInstallation.rootfsDir(context)
        if (!LinuxLogic.isKindAvailable(rootfs, kind)) {
            control.writeStderr(LinuxLogic.missingKindMessage(kind) + "\n")
            return 127
        }
        val guestCommand = LinuxLogic.buildGuestCommand(kind, spec.path, spec.content, spec.args)
        if (guestCommand == null) {
            control.writeStderr("Invalid source path for the Linux runtime: ${spec.path}\n")
            return 1
        }

        val workspace = File(spec.workspaceDir)
        val buildDir = File(spec.buildDir).apply { mkdirs() }
        val guestSource = LinuxLogic.guestWorkspacePath(spec.path) ?: return 1
        val sourceFile = File(workspace, guestSource.removePrefix("/workspace/"))
        try {
            sourceFile.parentFile?.mkdirs()
            // Keep the mirror in sync with the active editor buffer before compiling.
            sourceFile.writeText(spec.content, Charsets.UTF_8)
        } catch (e: Exception) {
            control.writeStderr("Could not write ${spec.path} to the workspace mirror: ${e.message ?: e.javaClass.simpleName}\n")
            return 1
        }

        val pidFile = File(buildDir, "proot.pid").also { runCatching { it.delete() } }
        this.pidFile = pidFile
        val prootArgs = LinuxInstallation.prootCommand(
            context = context,
            rootfs = rootfs,
            guestArgs = listOf("/bin/sh", "-c", "mkdir -p /build && $guestCommand"),
            binds = listOf(workspace.absolutePath to "/workspace", buildDir.absolutePath to "/build"),
            workDir = "/workspace",
        )
        // The shell records the final proot PID (same PID after exec) so Stop can kill the whole tree.
        val command = listOf(
            "/system/bin/sh",
            "-c",
            "echo $$ > \"$0\"; exec \"$@\"",
            pidFile.absolutePath,
        ) + prootArgs
        val pb = ProcessBuilder(command).directory(workspace)
        LinuxInstallation.applyProotEnvironment(pb, context)
        val proc = try {
            pb.start()
        } catch (e: Exception) {
            pidFile.delete()
            control.writeStderr("Could not start proot: ${e.message ?: e.javaClass.simpleName}\n")
            return 1
        }
        process = proc
        if (stopRequested || control.isStopRequested) {
            killTree(readPid(pidFile) ?: -1)
            runCatching { proc.destroyForcibly() }
        }

        val stdinThread = Thread({
            try {
                if (control.isStdinEnabled()) {
                    proc.outputStream.use { out ->
                        while (true) {
                            val line = control.readLine() ?: break
                            out.write((line + "\n").toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }
                } else {
                    runCatching { proc.outputStream.close() }
                }
            } catch (_: Exception) {
                // Process exited or profile stopped; nothing else to feed.
            }
        }, "engine-linux-stdin").apply { isDaemon = true }
        stdinThread.start()

        val stdoutThread = pump(proc.inputStream, control, stdout = true)
        val stderrThread = pump(proc.errorStream, control, stdout = false)

        return try {
            proc.waitFor()
            stdoutThread.join(2000)
            stderrThread.join(2000)
            if (stopRequested || control.isStopRequested) 130 else proc.exitValue()
        } catch (_: InterruptedException) {
            killTree(readPid(pidFile) ?: -1)
            runCatching { proc.destroyForcibly() }
            130
        } finally {
            if (proc.isAlive) {
                killTree(readPid(pidFile) ?: -1)
                runCatching { proc.destroyForcibly() }
            }
            runCatching { proc.inputStream.close() }
            runCatching { proc.errorStream.close() }
            runCatching { proc.outputStream.close() }
            pidFile.delete()
            this.pidFile = null
            process = null
        }
    }

    private fun pump(input: InputStream, control: EngineControl, stdout: Boolean): Thread =
        Thread({
            val buf = ByteArray(8 * 1024)
            try {
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    if (stdout) control.writeStdoutBytes(buf, 0, n) else control.writeStderrBytes(buf, 0, n)
                }
            } catch (_: Exception) {
                // Stream closed during stop or process teardown.
            }
        }, if (stdout) "engine-linux-stdout" else "engine-linux-stderr").apply {
            isDaemon = true
            start()
        }

    private fun readPid(file: File?): Int? {
        val target = file ?: return null
        if (!target.isFile) return null
        return runCatching { target.readText().trim().toIntOrNull() }.getOrNull()
            ?.takeIf { it > 0 }
    }

    private fun waitForPid(file: File?): Int? {
        val target = file ?: return null
        repeat(10) {
            readPid(target)?.let { return it }
            try {
                Thread.sleep(10)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        }
        return readPid(target)
    }

    private fun killTree(pid: Int) {
        if (pid <= 0) return
        killTreeRec(pid, HashSet())
    }

    private fun killTreeRec(pid: Int, visited: MutableSet<Int>) {
        if (!visited.add(pid)) return
        for (child in childPids(pid)) killTreeRec(child, visited)
        runCatching { Os.kill(pid, OsConstants.SIGKILL) }
    }

    /** Direct children from each /proc task children file, with a /proc scan fallback. */
    private fun childPids(pid: Int): List<Int> {
        val children = LinkedHashSet<Int>()
        val tasks = File("/proc/$pid/task").listFiles()
        if (tasks != null) {
            for (task in tasks) {
                val text = runCatching { File(task, "children").readText() }.getOrNull() ?: continue
                for (token in text.split(' ', '\n', '\t')) {
                    token.toIntOrNull()?.takeIf { it > 0 }?.let { children.add(it) }
                }
            }
        }
        if (children.isEmpty()) {
            val procRoot = File("/proc")
            val entries = procRoot.listFiles() ?: return emptyList()
            for (entry in entries) {
                if (!entry.name.all { it.isDigit() }) continue
                val stat = runCatching { File(entry, "stat").readText() }.getOrNull() ?: continue
                val close = stat.lastIndexOf(')')
                if (close < 0) continue
                val fields = stat.substring(close + 2).split(' ')
                if (fields.size >= 2 && fields[1].toIntOrNull() == pid) {
                    entry.name.toIntOrNull()?.let { children.add(it) }
                }
            }
        }
        return children.toList()
    }
}
