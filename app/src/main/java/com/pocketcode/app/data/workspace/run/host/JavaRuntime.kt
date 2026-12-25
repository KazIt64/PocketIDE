package com.pocketcode.app.data.workspace.run.host

import android.content.Context
import com.android.tools.r8.CompilationMode
import com.android.tools.r8.D8
import com.android.tools.r8.D8Command
import com.android.tools.r8.OutputMode
import com.android.tools.r8.origin.Origin
import com.pocketcode.app.data.workspace.LintSeverity
import com.pocketcode.app.data.workspace.run.CompilerDiagnostic
import com.pocketcode.app.data.workspace.run.JavaLogic
import dalvik.system.DexClassLoader
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintStream
import java.io.PrintWriter
import java.io.StringWriter
import java.lang.reflect.InvocationTargetException
import org.eclipse.jdt.internal.compiler.batch.Main as EcjMain

/**
 * Compiles Java sources with ECJ, dexes with D8 and runs the main class with
 * [DexClassLoader] inside the `:engine_java` process.
 */
class JavaRuntime(private val context: Context) : EngineRuntime {

    override fun execute(spec: RuntimeSpec, control: EngineControl): Int {
        val buildDir = File(spec.buildDir)
        val javaDir = File(buildDir, "java")
        val srcDir = File(javaDir, "src")
        val classesDir = File(javaDir, "classes")
        val dexDir = File(javaDir, "dex")
        val optDir = File(javaDir, "opt")
        runCatching { if (javaDir.exists()) javaDir.deleteRecursively() }
        listOf(srcDir, classesDir, dexDir, optDir).forEach { it.mkdirs() }

        val stubs = ensureJavaStubs(context)
        if (stubs == null) {
            control.writeStderr("Java runtime is missing java-stubs.jar in app assets.\n")
            return 1
        }

        val projectRoot = File(spec.workspaceDir)
        val sourceList = JavaLogic.discoverSources(spec.projectFiles + spec.path).toMutableList()
        if (spec.path.isNotEmpty() && spec.path !in sourceList) sourceList.add(0, spec.path)

        val sourcesForMain = ArrayList<Pair<String, String>>()
        val filesToCompile = ArrayList<File>()
        for (relRaw in sourceList) {
            val rel = relRaw.replace('\\', '/').trimStart('/')
            if (rel.isEmpty() || rel.contains("..")) continue
            if (rel == spec.path) {
                val target = File(srcDir, rel)
                target.parentFile?.mkdirs()
                target.writeText(spec.content, Charsets.UTF_8)
                filesToCompile.add(target)
                sourcesForMain.add(rel to spec.content)
            } else {
                val projectFile = File(projectRoot, rel)
                if (!projectFile.isFile) continue
                val content = runCatching { projectFile.readText(Charsets.UTF_8) }.getOrNull() ?: continue
                val target = File(srcDir, rel)
                target.parentFile?.mkdirs()
                target.writeText(content, Charsets.UTF_8)
                filesToCompile.add(target)
                sourcesForMain.add(rel to content)
            }
        }
        if (filesToCompile.isEmpty()) {
            control.writeStderr("No Java source files to compile.\n")
            return 1
        }

        val problemsXml = File(javaDir, "problems.xml")
        val outWriter = StringWriter()
        val errWriter = StringWriter()
        val compiled = try {
            val args = ArrayList<String>()
            args += listOf(
                "-source", "1.8",
                "-target", "1.8",
                "-proc:none",
                "-encoding", "UTF-8",
                "-classpath", stubs.absolutePath,
                "-bootclasspath", stubs.absolutePath,
                "-d", classesDir.absolutePath,
                "-log", problemsXml.absolutePath,
            )
            filesToCompile.forEach { args.add(it.absolutePath) }
            val compiler = EcjMain(PrintWriter(outWriter), PrintWriter(errWriter), false)
            compiler.compile(args.toTypedArray())
        } catch (t: Throwable) {
            errWriter.write(t.stackTraceText())
            false
        }

        val xml = if (problemsXml.isFile) runCatching { problemsXml.readText(Charsets.UTF_8) }.getOrNull().orEmpty() else ""
        val diagnostics = if (xml.isNotBlank()) {
            runCatching {
                JavaLogic.parseEcjProblemsXml(
                    xml = xml,
                    sourceRoot = srcDir.absolutePath,
                    sourceTexts = sourcesForMain.toMap(),
                )
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        if (diagnostics.isNotEmpty()) {
            control.emitDiagnostics(diagnostics)
            val sb = StringBuilder()
            for (d in diagnostics) {
                val label = if (d.severity == LintSeverity.ERROR) "error" else "warning"
                sb.append(d.path).append(':').append(d.line).append(": ").append(label).append(": ")
                    .append(d.message).append('\n')
            }
            control.writeStderr(sb.toString())
        }
        if (!compiled) {
            if (diagnostics.isEmpty()) {
                val message = errWriter.toString().ifBlank { outWriter.toString() }
                if (message.isNotBlank()) control.writeStderr(message.ensureTrailingNewline()) else control.writeStderr("Java compilation failed.\n")
            }
            return 1
        }

        val classFiles = ArrayList<File>()
        classesDir.walkTopDown().filter { it.isFile && it.extension == "class" }.forEach { classFiles.add(it) }
        if (classFiles.isEmpty()) {
            control.writeStderr("Java compilation produced no classes.\n")
            return 1
        }

        try {
            val builder = D8Command.builder()
                .setMode(CompilationMode.DEBUG)
                .setMinApiLevel(24)
                .setOutput(dexDir.toPath(), OutputMode.DexIndexed)
            builder.addLibraryFiles(stubs.toPath())
            for (file in classFiles) {
                builder.addClassProgramData(file.readBytes(), Origin.unknown())
            }
            D8.run(builder.build())
        } catch (t: Throwable) {
            control.writeStderr("D8 dexing failed: ${t.message ?: t.javaClass.simpleName}\n")
            return 1
        }

        val candidates = JavaLogic.mainCandidates(
            activePath = spec.path,
            activeContent = spec.content,
            sources = sourcesForMain,
            hint = spec.options["mainClass"],
        )
        if (candidates.isEmpty()) {
            control.writeStderr("No main method found. Add: public static void main(String[] args)\n")
            return 1
        }

        val oldOut = System.out
        val oldErr = System.err
        val oldIn = System.`in`
        val outStream = PrintStream(
            object : OutputStream() {
                override fun write(b: Int) = control.writeStdoutBytes(byteArrayOf(b.toByte()), 0, 1)
                override fun write(b: ByteArray, off: Int, len: Int) = control.writeStdoutBytes(b, off, len)
            },
            true,
            "UTF-8",
        )
        val errStream = PrintStream(
            object : OutputStream() {
                override fun write(b: Int) = control.writeStderrBytes(byteArrayOf(b.toByte()), 0, 1)
                override fun write(b: ByteArray, off: Int, len: Int) = control.writeStderrBytes(b, off, len)
            },
            true,
            "UTF-8",
        )
        val inStream = ControlInputStream(control)

        return try {
            System.setOut(outStream)
            System.setErr(errStream)
            System.setIn(inStream)

            val dexFile = File(dexDir, "classes.dex")
            if (!dexFile.isFile || dexFile.length() == 0L) {
                errStream.println("D8 did not produce classes.dex")
                return 1
            }
            // Android 14+ refuses to load writable dex files (W^X).
            dexFile.setReadOnly()
            dexDir.setReadOnly()
            val loader = DexClassLoader(
                dexFile.absolutePath,
                optDir.absolutePath,
                null,
                JavaRuntime::class.java.classLoader,
            )
            val argArray = arrayOf<String>(*spec.args.toTypedArray())
            val mainParam = emptyArray<String>()::class.java
            var loaded = false
            var ran = false
            var exit = 0
            for (candidate in candidates) {
                val clazz = try {
                    loader.loadClass(candidate)
                } catch (_: ClassNotFoundException) {
                    continue
                } catch (_: NoClassDefFoundError) {
                    continue
                }
                loaded = true
                val mainMethod = try {
                    clazz.getMethod("main", mainParam)
                } catch (_: NoSuchMethodException) {
                    continue
                }
                ran = true
                try {
                    mainMethod.invoke(null, argArray)
                } catch (e: InvocationTargetException) {
                    val cause = e.cause ?: e
                    if (cause is ExceptionInInitializerError && cause.cause != null) {
                        cause.cause!!.printStackTrace(errStream)
                    } else {
                        cause.printStackTrace(errStream)
                    }
                    exit = 1
                } catch (t: Throwable) {
                    t.printStackTrace(errStream)
                    exit = 1
                }
                break
            }
            if (!ran) {
                if (!loaded) {
                    errStream.println("Error: Could not find or load main class ${candidates.first()}")
                } else {
                    errStream.println("Error: No public static void main(String[] args) in ${candidates.joinToString()}")
                }
                exit = 1
            }
            if (control.isStopRequested && exit == 0) 130 else exit
        } catch (t: Throwable) {
            control.writeStderr(t.stackTraceText())
            1
        } finally {
            runCatching { outStream.flush() }
            runCatching { errStream.flush() }
            runCatching { System.setOut(oldOut) }
            runCatching { System.setErr(oldErr) }
            runCatching { System.setIn(oldIn) }
            runCatching { outStream.close() }
            runCatching { errStream.close() }
        }
    }

    override fun requestStop() {
        // Non-cooperative Java code is stopped by the host process kill timer.
    }

    private class ControlInputStream(private val control: EngineControl) : InputStream() {
        private var buffer: ByteArray = ByteArray(0)
        private var position = 0

        private fun refill(): Boolean {
            if (position < buffer.size) return true
            val line = control.readLine() ?: return false
            buffer = (line + "\n").toByteArray(Charsets.UTF_8)
            position = 0
            return true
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

    companion object {
        private fun ensureJavaStubs(context: Context): File? {
            val target = File(context.filesDir, "java-stubs.jar")
            if (target.isFile && target.length() > 0) return target
            return try {
                target.parentFile?.mkdirs()
                context.assets.open("java-stubs.jar").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                if (target.length() > 0) target else null
            } catch (_: Throwable) {
                null
            }
        }

        private fun String.ensureTrailingNewline(): String = if (endsWith("\n")) this else this + "\n"
    }
}

@Suppress("unused")
private fun unusedDiagnostic(d: CompilerDiagnostic): LintSeverity = d.severity
