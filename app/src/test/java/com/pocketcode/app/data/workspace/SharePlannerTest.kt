package com.pocketcode.app.data.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

class SharePlannerTest {

    @Test
    fun mapsCommonExtensionsToMimeTypes() {
        assertEquals("text/html", SharePlanner.mimeTypeFor("index.html"))
        assertEquals("text/markdown", SharePlanner.mimeTypeFor("README.MD"))
        assertEquals("image/png", SharePlanner.mimeTypeFor("icon.png"))
        assertEquals("application/zip", SharePlanner.mimeTypeFor("project.zip"))
        assertEquals("application/octet-stream", SharePlanner.mimeTypeFor("data.unknown"))
    }

    @Test
    fun sanitizesShareNames() {
        assertEquals("a_b.txt", SharePlanner.safeFileName("a/b.txt"))
        assertEquals("untitled", SharePlanner.safeFileName(".."))
    }

    @Test
    fun zipShareNameAvoidsDoubleExtension() {
        assertEquals("project.zip", SharePlanner.zipShareName("project"))
        assertEquals("project.zip", SharePlanner.zipShareName("project.zip"))
        assertEquals("project.zip", SharePlanner.zipShareName(""))
    }
}
