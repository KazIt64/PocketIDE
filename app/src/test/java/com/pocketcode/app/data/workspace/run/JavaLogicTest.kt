package com.pocketcode.app.data.workspace.run

import com.pocketcode.app.data.workspace.LintSeverity
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JavaLogicTest {

    @Test
    fun parsePackageAndClassesIgnoreCommentsAndStrings() {
        val source = """
            // package fake;
            package com.example.demo;

            /* class Hidden {} */
            public class Hello {
                String s = "public class Fake {}";
                public static void main(String[] args) {
                    System.out.println("Hello");
                }
            }
            class Helper {}
        """.trimIndent()
        assertEquals("com.example.demo", JavaLogic.parsePackage(source))
        val classes = JavaLogic.parseClassNames(source)
        assertTrue("Hello" in classes)
        assertTrue("Helper" in classes)
        assertFalse(classes.contains("Hidden"))
        assertFalse(classes.contains("Fake"))
        assertTrue(JavaLogic.hasMainMethod(source))
        assertEquals("com.example.demo.Hello", JavaLogic.mainClassForSource("src/Hello.java", source))
    }

    @Test
    fun mainMethodVariantsAreDetected() {
        val swaps = """
            class A {
                static public void main(String... argv) {}
            }
        """.trimIndent()
        assertTrue(JavaLogic.hasMainMethod(swaps))
        assertEquals("A", JavaLogic.mainClassForSource("A.java", swaps))

        val noMain = "public class B { void run() {} }"
        assertFalse(JavaLogic.hasMainMethod(noMain))
        assertNull(JavaLogic.mainClassForSource("B.java", noMain))

        val commentedMain = "public class C { /* public static void main(String[] a) {} */ }"
        assertFalse(JavaLogic.hasMainMethod(commentedMain))
    }

    @Test
    fun mainCandidatesPreferHintThenActiveThenOthers() {
        val active = """
            package app;
            public class Main {
                public static void main(String[] args) {}
            }
        """.trimIndent()
        val other = """
            public class Tool {
                public static void main(String[] args) {}
            }
        """.trimIndent()
        val candidates = JavaLogic.mainCandidates(
            activePath = "src/Main.java",
            activeContent = active,
            sources = listOf("src/Main.java" to active, "src/Tool.java" to other),
            hint = "app.CustomMain",
        )
        assertEquals(listOf("app.CustomMain", "app.Main", "Tool"), candidates)

        val withoutHint = JavaLogic.mainCandidates(
            activePath = "src/Main.java",
            activeContent = active,
            sources = listOf("src/Main.java" to active, "src/Tool.java" to other),
        )
        assertEquals(listOf("app.Main", "Tool"), withoutHint)
    }

    @Test
    fun mainCandidatesFallBackToActiveClassWithoutMain() {
        val active = """
            package lib;
            public class Util {}
        """.trimIndent()
        val candidates = JavaLogic.mainCandidates(
            activePath = "src/Util.java",
            activeContent = active,
            sources = listOf("src/Util.java" to active),
        )
        assertEquals(listOf("lib.Util"), candidates)
    }

    @Test
    fun discoverSourcesSkipsBuildFoldersAndTestsInBuildLayouts() {
        val files = listOf(
            "pom.xml",
            "src/main/java/App.java",
            "src/test/java/AppTest.java",
            "src/androidTest/java/AppAndroidTest.java",
            "test/Manual.java",
            "build/generated/Gen.java",
            "target/classes/Old.java",
            "src/main/java/App.java",
            "README.md",
        )
        assertEquals(
            listOf("src/main/java/App.java"),
            JavaLogic.discoverSources(files),
        )
    }

    @Test
    fun discoverSourcesKeepsTestsWithoutBuildFile() {
        val files = listOf(
            "src/Hello.java",
            "src/test/HelloTest.java",
            "scratch/Other.java",
        )
        assertEquals(
            listOf("scratch/Other.java", "src/Hello.java", "src/test/HelloTest.java"),
            JavaLogic.discoverSources(files),
        )
    }

    @Test
    fun isIgnoredPathMatchesDirectories() {
        assertTrue(JavaLogic.isIgnoredPath("build/classes/A.java"))
        assertTrue(JavaLogic.isIgnoredPath("foo/target/A.java"))
        assertFalse(JavaLogic.isIgnoredPath("src/main/java/A.java"))
        assertFalse(JavaLogic.isIgnoredPath("build.gradle"))
    }

    @Test
    fun parseEcjProblemsXmlMapsDiagnosticsToRelativePaths() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <problem_summary>
              <sources>
                <source path="/proj/src/main/java/Hello.java">
                  <problems>
                    <problem id="1" severity="error" line="2" charStart="16" charEnd="19">
                      <message value="Syntax error, insert &quot;;&quot; to complete Statement"/>
                      <source_context sourceStart="4" sourceEnd="7"/>
                    </problem>
                    <problem id="2" severity="warning" line="2" charStart="2" charEnd="5">
                      <message value="Unused local"/>
                    </problem>
                    <problem id="3" severity="info" line="3">
                      <message value="Ignored"/>
                    </problem>
                  </problems>
                </source>
                <source path="/proj/src/main/java/Other.java">
                  <problems>
                    <problem id="4" severity="error" line="1" col="1">
                      <message value=""/>
                    </problem>
                  </problems>
                </source>
              </sources>
            </problem_summary>
        """.trimIndent()
        val texts = mapOf(
            "src/main/java/Hello.java" to "class Hello {\n  int x = 1;\n}",
        )
        val diagnostics = JavaLogic.parseEcjProblemsXml(xml, sourceRoot = "/proj", sourceTexts = texts)
        assertEquals(3, diagnostics.size)

        val first = diagnostics.first { it.severity == LintSeverity.ERROR }
        assertEquals("src/main/java/Hello.java", first.path)
        assertEquals(2, first.line)
        assertEquals("Syntax error, insert \";\" to complete Statement", first.message)
        // source_context sourceStart/sourceEnd win when present.
        assertEquals(5, first.col)
        assertEquals(8, first.endCol)

        val warning = diagnostics.first { it.severity == LintSeverity.WARNING }
        // line 2 starts after "class Hello {\n" (14 chars) -> charStart 2 => col 1? (2-14+1=-11 -> clamped 1)
        assertEquals(1, warning.col)
        assertEquals(2, warning.endCol)
        assertEquals("Unused local", warning.message)

        val other = diagnostics.first { it.path == "src/main/java/Other.java" }
        assertEquals(1, other.line)
        assertEquals("Compilation problem", other.message)
        assertEquals(-1, other.endCol)
        assertEquals(LintSeverity.ERROR, other.severity)

        // Sorted by path then line then col.
        assertEquals(
            listOf("src/main/java/Hello.java", "src/main/java/Hello.java", "src/main/java/Other.java"),
            diagnostics.map { it.path },
        )
    }

    @Test
    fun parseEcjProblemsXmlResolvesCanonicalSourceRoot() {
        val base = Files.createTempDirectory("jlogic").toFile()
        try {
            val real = File(base, "real").apply { mkdirs() }
            val link = File(base, "link")
            Files.createSymbolicLink(link.toPath(), real.toPath())
            val xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <problem_summary><sources>
                  <source path="${real.absolutePath}/Bad.java">
                    <problems>
                      <problem id="1" severity="error" line="1" charStart="0" charEnd="1">
                        <message value="boom"/>
                      </problem>
                    </problems>
                  </source>
                </sources></problem_summary>
            """.trimIndent()
            val diagnostics = JavaLogic.parseEcjProblemsXml(
                xml = xml,
                sourceRoot = link.absolutePath,
                sourceTexts = mapOf("Bad.java" to "class Bad {}"),
            )
            assertEquals(1, diagnostics.size)
            assertEquals("Bad.java", diagnostics.single().path)
            assertEquals("boom", diagnostics.single().message)
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun parseEcjProblemsXmlReturnsEmptyForInvalidOrBlankInput() {
        assertTrue(JavaLogic.parseEcjProblemsXml("").isEmpty())
        assertTrue(JavaLogic.parseEcjProblemsXml("not xml").isEmpty())
    }

    @Test
    fun compilerDiagnosticConvertsToPathAwareLintDiagnostic() {
        val d = CompilerDiagnostic(
            path = "src/Main.java",
            line = 3,
            col = 4,
            endCol = 9,
            severity = LintSeverity.ERROR,
            message = "cannot find symbol",
        ).toLintDiagnostic()
        assertEquals("src/Main.java", d.path)
        assertEquals(3, d.line)
        assertEquals(4, d.col)
        assertEquals(9, d.endCol)
        assertEquals(LintSeverity.ERROR, d.severity)
        assertEquals("cannot find symbol", d.message)
    }
}
