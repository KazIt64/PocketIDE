package com.pocketcode.app.data.workspace.run

import com.pocketcode.app.data.runtimes.LinuxToolchains
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxLogicTest {

    @Test
    fun guestWorkspacePathRejectsEscapesAndNormalizes() {
        assertEquals("/workspace/hello.c", LinuxLogic.guestWorkspacePath("hello.c"))
        assertEquals("/workspace/src/main.c", LinuxLogic.guestWorkspacePath("./src//main.c"))
        assertEquals("/workspace/src/main.c", LinuxLogic.guestWorkspacePath("src\\main.c"))
        assertNull(LinuxLogic.guestWorkspacePath("/etc/passwd"))
        assertNull(LinuxLogic.guestWorkspacePath("../secret.c"))
        assertNull(LinuxLogic.guestWorkspacePath("src/../../secret.c"))
        assertNull(LinuxLogic.guestWorkspacePath("src/\u0000bad.c"))
        assertNull(LinuxLogic.guestWorkspacePath(""))
        assertNull(LinuxLogic.guestWorkspacePath("./"))
    }

    @Test
    fun extensionMappingCoversTier3Languages() {
        assertEquals(LinuxLanguageKind.C, LinuxLogic.kindFor("h"))
        assertEquals(LinuxLanguageKind.CPP, LinuxLogic.kindFor("CPP"))
        assertEquals(LinuxLanguageKind.RUST, LinuxLogic.kindFor("rs"))
        assertEquals(LinuxLanguageKind.GO, LinuxLogic.kindFor("go"))
        assertEquals(LinuxLanguageKind.PHP, LinuxLogic.kindFor("php"))
        assertEquals(LinuxLanguageKind.KOTLIN, LinuxLogic.kindFor("kts"))
        assertNull(LinuxLogic.kindFor("rb"))
        assertTrue(LinuxLogic.supportedExtensions.containsAll(LinuxLogic.tier3Extensions))
        assertEquals(LinuxToolchains.cCpp, LinuxLogic.toolchainFor(LinuxLanguageKind.C))
        assertEquals(LinuxToolchains.kotlin, LinuxLogic.toolchainForExtension("kt"))
    }

    @Test
    fun buildGuestCommandCompilesIntoTmpBuildDir() {
        val c = LinuxLogic.buildGuestCommand(LinuxLanguageKind.C, "hello.c", "int main(){}", listOf("a b", "x'y"))
        assertEquals(
            "gcc -O2 -std=c11 -o /build/program '/workspace/hello.c' -lm && /build/program 'a b' 'x'\"'\"'y'",
            c,
        )
        val cpp = LinuxLogic.buildGuestCommand(LinuxLanguageKind.CPP, "src/main.cpp", "", emptyList())!!
        assertTrue(cpp.startsWith("g++ -O2 -std=c++17 -o /build/program '/workspace/src/main.cpp'"))
        assertFalse(cpp.contains("&& /build/program '"))
        val rust = LinuxLogic.buildGuestCommand(LinuxLanguageKind.RUST, "main.rs", "", emptyList())!!
        assertTrue(rust.contains("rustc --edition=2021 -O '/workspace/main.rs' -o /build/program"))
        val go = LinuxLogic.buildGuestCommand(LinuxLanguageKind.GO, "main.go", "", emptyList())!!
        assertTrue(go.contains("GOCACHE=/build/go-cache"))
        assertTrue(go.contains("GOTMPDIR=/build/go-tmp"))
        assertTrue(go.contains("D=\$(dirname '/workspace/main.go'); B=\$(basename '/workspace/main.go'); "))
        assertTrue(go.contains("(cd \"\$D\" && go build -o /build/program \"\$B\")"))
        val php = LinuxLogic.buildGuestCommand(LinuxLanguageKind.PHP, "index.php", "", emptyList())!!
        assertTrue(php.contains("command -v php || command -v php83"))
        assertTrue(php.contains("'/workspace/index.php'"))
    }

    @Test
    fun buildGuestCommandHandlesKotlinScriptsAndClasses() {
        val script = LinuxLogic.buildGuestCommand(LinuxLanguageKind.KOTLIN, "hello.kts", "", listOf("one"))!!
        assertTrue(script.contains("[ -x \"\$KOTLINC\" ] ||"))
        assertTrue(script.contains("\"\$KOTLINC\" -script '/workspace/hello.kts' -- 'one'"))
        val plain = LinuxLogic.buildGuestCommand(LinuxLanguageKind.KOTLIN, "Hello.kt", "", emptyList())!!
        assertTrue(plain.contains("-include-runtime -d /build/program.jar"))
        assertFalse(plain.contains(" -- '"))
    }

    @Test
    fun buildGuestCommandRejectsTraversalPaths() {
        assertNull(LinuxLogic.buildGuestCommand(LinuxLanguageKind.C, "../evil.c", ""))
        assertNull(LinuxLogic.buildGuestCommand(LinuxLanguageKind.C, "/abs/evil.c", ""))
    }

    @Test
    fun javaMainClassUsesPackageAndFilePathName() {
        assertEquals("Main", LinuxLogic.javaMainClass("src/Main.java", "class Main {}"))
        assertEquals("com.example.Hello", LinuxLogic.javaMainClass("Hello.java", "package com.example;\nclass Hello {}"))
        val java = LinuxLogic.buildGuestCommand(LinuxLanguageKind.JAVA, "Hello.java", "package com.example;", listOf("x"))!!
        assertTrue(java.contains("javac -d /build/java '/workspace/Hello.java'"))
        assertTrue(java.contains("java -cp /build/java 'com.example.Hello' 'x'"))
    }

    @Test
    fun missingToolchainMessagesGuideToRuntimeOrOnline() {
        val c = LinuxLogic.missingKindMessage(LinuxLanguageKind.C)
        assertTrue(c.contains("C / C++"))
        assertTrue(c.contains("Open Runtimes"))
        val kotlin = LinuxLogic.missingKindMessage(LinuxLanguageKind.KOTLIN)
        assertTrue(kotlin.contains("Kotlin"))
        assertTrue(kotlin.contains("online fallback"))
        assertNotNull(LinuxToolchains.byId("kotlin"))
        assertFalse(LinuxToolchains.kotlin.installable)
    }

    @Test
    fun shellQuoteEscapesSingleQuotes() {
        assertEquals("'plain'", LinuxLogic.shellQuote("plain"))
        assertEquals("'it'\"'\"'s'", LinuxLogic.shellQuote("it's"))
    }
}
