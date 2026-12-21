package com.pocketcode.app.ui.files

import com.pocketcode.app.data.projects.ProjectFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileTreeRowsTest {

    private fun file(path: String, size: Long = 10L) =
        ProjectFile(path = path, name = path.substringAfterLast('/'), size = size)

    @Test
    fun hidesDotFilesAndDotDirectoriesByDefault() {
        val files = listOf(
            file("visible.txt"),
            file(".env"),
            file(".git/config"),
        )
        val paths = buildVisibleTreeRows(files, expanded = setOf(".git")).map { it.file.path }
        assertEquals(listOf("visible.txt"), paths)
    }

    @Test
    fun showsHiddenEntriesWhenRequested() {
        val files = listOf(
            file("visible.txt"),
            file(".env"),
            file(".git/config"),
        )
        val paths = buildVisibleTreeRows(files, expanded = setOf(".git"), showHidden = true).map { it.file.path }
        assertTrue(".env" in paths)
        assertTrue(".git" in paths)
        assertTrue(".git/config" in paths)
        assertTrue("visible.txt" in paths)
    }

    @Test
    fun collapsesUnexpandedFoldersAndExpandsRequestedOnes() {
        val files = listOf(
            file("src/Main.kt"),
            file("src/ui/App.kt"),
            file("README.md"),
        )
        val collapsed = buildVisibleTreeRows(files, expanded = emptySet())
        val collapsedPaths = collapsed.map { it.file.path }
        assertTrue("src" in collapsedPaths)
        assertTrue("README.md" in collapsedPaths)
        assertFalse("src/Main.kt" in collapsedPaths)

        val expanded = buildVisibleTreeRows(files, expanded = setOf("src"))
        val expandedPaths = expanded.map { it.file.path }
        assertTrue("src/Main.kt" in expandedPaths)
        assertFalse("src/ui/App.kt" in expandedPaths)

        val nested = buildVisibleTreeRows(files, expanded = setOf("src", "src/ui"))
        assertTrue("src/ui/App.kt" in nested.map { it.file.path })
        val appRow = nested.first { it.file.path == "src/ui/App.kt" }
        assertEquals(2, appRow.depth)
    }

    @Test
    fun sortsFoldersBeforeFilesAndAlphabetically() {
        val files = listOf(
            file("b.txt"),
            file("a.txt"),
            file("zeta/x.txt"),
            file("alpha/y.txt"),
        )
        val rows = buildVisibleTreeRows(files, expanded = emptySet())
        assertEquals(listOf("alpha", "zeta", "a.txt", "b.txt"), rows.map { it.file.path })
        assertTrue(rows.first { it.file.path == "alpha" }.isDir)
        assertFalse(rows.first { it.file.path == "a.txt" }.isDir)
    }

    @Test
    fun synthesizesMissingParentDirectories() {
        val files = listOf(file("deep/nested/file.txt"))
        val rows = buildVisibleTreeRows(files, expanded = setOf("deep", "deep/nested"))
        val paths = rows.map { it.file.path }
        assertEquals(listOf("deep", "deep/nested", "deep/nested/file.txt"), paths)
        assertEquals(listOf(0, 1, 2), rows.map { it.depth })
    }
}
