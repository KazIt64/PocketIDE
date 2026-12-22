package com.pocketcode.app.data.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileOpsPlannerTest {

    @Test
    fun sanitizesNames() {
        assertEquals("a_b_c", FileOpsPlanner.safeDisplayName("a/b\\c"))
        assertEquals("untitled", FileOpsPlanner.safeDisplayName(".."))
        assertEquals("untitled", FileOpsPlanner.safeDisplayName("   "))
    }

    @Test
    fun joinsAndSplitsPaths() {
        assertEquals("src/Main.kt", FileOpsPlanner.joinPath("src", "Main.kt"))
        assertEquals("Main.kt", FileOpsPlanner.joinPath("", "Main.kt"))
        assertEquals("src", FileOpsPlanner.parentOf("src/Main.kt"))
        assertEquals("", FileOpsPlanner.parentOf("Main.kt"))
        assertEquals("Main.kt", FileOpsPlanner.nameOf("src/Main.kt"))
    }

    @Test
    fun rejectsEscapingRelativePaths() {
        assertFalse(FileOpsPlanner.isSafeRelativePath("../secret"))
        assertFalse(FileOpsPlanner.isSafeRelativePath("/etc/passwd"))
        assertFalse(FileOpsPlanner.isSafeRelativePath("a//b"))
        assertTrue(FileOpsPlanner.isSafeRelativePath("a/b.txt"))
    }

    @Test
    fun uniquePathInsertsCounterBeforeExtension() {
        assertEquals("notes (1).md", FileOpsPlanner.uniquePath("notes.md", setOf("notes.md")))
        assertEquals(
            "notes (2).md",
            FileOpsPlanner.uniquePath("notes.md", setOf("notes.md", "notes (1).md")),
        )
        assertEquals("folder (1)", FileOpsPlanner.uniquePath("folder", setOf("folder")))
        assertEquals(".env (1)", FileOpsPlanner.uniquePath(".env", setOf(".env")))
    }

    @Test
    fun resolveImportHonoursChoice() {
        val existing = setOf("a.txt")
        assertEquals("a.txt", FileOpsPlanner.resolveImport("a.txt", existing, ImportConflictChoice.REPLACE))
        assertEquals("a (1).txt", FileOpsPlanner.resolveImport("a.txt", existing, ImportConflictChoice.KEEP_BOTH))
        assertNull(FileOpsPlanner.resolveImport("a.txt", existing, ImportConflictChoice.SKIP))
        assertEquals("b.txt", FileOpsPlanner.resolveImport("b.txt", existing, ImportConflictChoice.SKIP))
    }

    @Test
    fun movingFolderIntoItselfIsRejected() {
        assertNull(FileOpsPlanner.moveDestination("src", "src/lib", isDirectory = true))
        assertNull(FileOpsPlanner.moveDestination("src", "src", isDirectory = true))
        assertEquals("lib/src", FileOpsPlanner.moveDestination("src", "lib", isDirectory = true))
        assertEquals("src/lib/a.txt", FileOpsPlanner.moveDestination("src/a.txt", "src/lib", isDirectory = false))
    }

    @Test
    fun zipBaseNameUsesProjectRootOrFolderName() {
        assertEquals("my-site", FileOpsPlanner.zipBaseName("", "my-site"))
        assertEquals("src", FileOpsPlanner.zipBaseName("src", "my-site"))
        assertEquals("project", FileOpsPlanner.zipBaseName("", ""))
    }

    @Test
    fun minimalPathsDropsNestedSelectionsAndOrdersParentsFirst() {
        val result = FileOpsPlanner.minimalPaths(
            listOf("src/lib/a.kt", "src", "notes.md", "src/lib", "notes.md"),
        )
        assertEquals(listOf("src", "notes.md"), result)
    }
}
