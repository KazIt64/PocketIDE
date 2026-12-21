package com.pocketcode.app.data.workspace.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineRegistryTest {

    @Test
    fun defaultMappingsAreRegistered() {
        assertEquals(EngineId.JS, LanguageMapping.engineFor("js"))
        assertEquals(EngineId.JS, LanguageMapping.engineFor("mjs"))
        assertEquals(EngineId.JS, LanguageMapping.engineFor("ts"))
        assertEquals(EngineId.PY, LanguageMapping.engineFor("py"))
        assertEquals(EngineId.SQL, LanguageMapping.engineFor("sql"))
        assertEquals(EngineId.SQL, LanguageMapping.engineFor("db"))
        assertEquals(EngineId.SQL, LanguageMapping.engineFor("sqlite"))
        assertEquals(EngineId.LUA, LanguageMapping.engineFor("lua"))
        assertEquals(EngineId.JAVA, LanguageMapping.engineFor("java"))
        assertNull(LanguageMapping.engineFor("kt"))
    }

    @Test
    fun unknownKindReturnsNull() {
        assertNull(LanguageMapping.engineFor("txt"))
        assertNull(LanguageMapping.engineFor("xyz"))
        assertNull(LanguageMapping.engineFor(""))
    }

    @Test
    fun extensionsIncludeAllMapped() {
        val ext = LanguageMapping.extensions()
        assertTrue("js in ext", "js" in ext)
        assertTrue("py in ext", "py" in ext)
        assertTrue("sql in ext", "sql" in ext)
        assertTrue("lua in ext", "lua" in ext)
        assertTrue("java in ext", "java" in ext)
        assertTrue("kt not in ext", "kt" !in ext)
    }

    @Test
    fun overrideMappingChangesRouting() {
        val mapping = LanguageMapping
        // js defaults to JS
        assertEquals(EngineId.JS, mapping.engineFor("js"))
        // override js to SQL
        mapping.setOverride("js", EngineId.SQL)
        assertEquals(EngineId.SQL, mapping.engineFor("js"))
        // clear override
        mapping.clearOverride("js")
        assertEquals(EngineId.JS, mapping.engineFor("js"))
    }

    @Test
    fun routeReturnsNullForUnmappedExtension() {
        assertNull(LanguageMapping.engineFor("notes.txt"))
    }
}
