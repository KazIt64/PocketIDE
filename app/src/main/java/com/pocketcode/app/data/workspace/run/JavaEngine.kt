package com.pocketcode.app.data.workspace.run

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Java engine — compiles and runs Java source via `javac` and `java`.
 *
 * Compiles the .java file to a .class file in a temp directory, then runs it.
 * Requires `javac` and `java` to be available in PATH (e.g., via a JDK
 * installed on the device or Termux).
 */
class JavaEngine(private val context: Context) : AbstractRunEngine(EngineId.JAVA) {

    override val isAvailable: Boolean = isJavaAvailable()
    override val unavailableReason: String? = if (isAvailable) null else "javac/java not found in PATH"
    override val extensions: List<String> = listOf("java")

    private fun isJavaAvailable(): Boolean {
        return try {
            val pb = ProcessBuilder("javac", "--version")
            pb.redirectErrorStream(true)
            val p = pb.start()
            p.waitFor() == 0
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun run(path: String, code: String): RunSession {
        return withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            state.tryEmit(RunSessionState.RUNNING)
            clear()
            system("Java engine — compiling $path")
            system("=".repeat(40))

            var exitCode: Int
            val allLines = mutableListOf<RunLine>()
            try {
                // Write source to a temp .java file (path may already be a real file)
                val javaFile = java.io.File(path)
                if (!javaFile.exists()) {
                    javaFile.parentFile?.mkdirs()
                    javaFile.createNewFile()
                }
                java.io.FileWriter(javaFile).use { it.write(code) }

                // Compile
                val compileResult = runCommand(listOf("javac", path, "-d", javaFile.parent))
                compileResult.stdout.lines().forEach { line ->
                    out(line)
                    allLines.add(RunLine(RunStream.STDOUT, line))
                }
                compileResult.stderr.lines().forEach { line ->
                    err(line)
                    allLines.add(RunLine(RunStream.STDERR, line))
                }
                if (compileResult.exitCode != 0) {
                    val end = System.currentTimeMillis()
                    val session = RunSession(
                        id = "java-$start",
                        engineId = EngineId.JAVA,
                        path = path,
                        state = RunSessionState.ERROR,
                        lines = allLines,
                        exitCode = compileResult.exitCode ?: -1,
                        startedAtMs = start,
                        finishedAtMs = end,
                    )
                    state.tryEmit(session.state)
                    return@withContext session
                }

                // Run the compiled class
                val className = javaFile.name.removeSuffix(".java")
                val runResult = runCommand(
                    listOf("java", "-cp", javaFile.parent, className),
                )
                runResult.stdout.lines().forEach { line ->
                    out(line)
                    allLines.add(RunLine(RunStream.STDOUT, line))
                }
                runResult.stderr.lines().forEach { line ->
                    err(line)
                    allLines.add(RunLine(RunStream.STDERR, line))
                }
                exitCode = runResult.exitCode ?: -1

            } catch (e: Exception) {
                err("Java error: ${e.message}")
                exitCode = -1
            }

            system("=".repeat(40))
            val end = System.currentTimeMillis()
            val session = RunSession(
                id = "java-$start",
                engineId = EngineId.JAVA,
                path = path,
                state = if (exitCode == 0) RunSessionState.FINISHED else RunSessionState.ERROR,
                lines = allLines,
                exitCode = exitCode,
                startedAtMs = start,
                finishedAtMs = end,
            )
            state.tryEmit(session.state)
            session
        }
    }

    override suspend fun stdin(text: String) = Unit
    override suspend fun stop() = Unit
    override fun dispose() = Unit

    private fun runCommand(cmd: List<String>): com.pocketcode.app.data.workspace.terminal.PtyResult {
        return com.pocketcode.app.data.workspace.terminal.runCommand(cmd)
    }
}
