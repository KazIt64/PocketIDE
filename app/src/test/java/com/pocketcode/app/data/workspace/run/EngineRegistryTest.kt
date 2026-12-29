package com.pocketcode.app.data.workspace.run

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineRegistryTest {

    private val allEngines = EngineId.entries.toSet()

    @Test
    fun defaultMappingsCoverEmbeddedEngines() {
        assertEquals(EngineId.PYTHON, LanguageMapping.defaultEngineFor("py"))
        assertEquals(EngineId.JS, LanguageMapping.defaultEngineFor("js"))
        assertEquals(EngineId.JS, LanguageMapping.defaultEngineFor("mjs"))
        assertEquals(EngineId.LUA, LanguageMapping.defaultEngineFor("lua"))
        assertEquals(EngineId.SQL, LanguageMapping.defaultEngineFor("sql"))
        assertEquals(EngineId.SQL, LanguageMapping.defaultEngineFor("db"))
        assertEquals(EngineId.SQL, LanguageMapping.defaultEngineFor("sqlite"))
        assertEquals(EngineId.JAVA, LanguageMapping.defaultEngineFor("java"))
        assertNull(LanguageMapping.defaultEngineFor("txt"))
        assertNull(LanguageMapping.defaultEngineFor("kt"))
        assertNull(LanguageMapping.defaultEngineFor(""))
    }

    @Test
    fun normalizeExtHandlesPathsAndCase() {
        assertEquals("py", LanguageMapping.normalizeExt("src/Main.PY"))
        assertEquals("js", LanguageMapping.normalizeExt(".js"))
        assertEquals("java", LanguageMapping.normalizeExt("Hello.java"))
        assertEquals("makefile", LanguageMapping.normalizeExt("Makefile"))
        assertEquals("", LanguageMapping.normalizeExt("   "))
    }

    @Test
    fun extensionsIncludeAllMapped() {
        val ext = LanguageMapping.extensions()
        assertTrue("js" in ext)
        assertTrue("py" in ext)
        assertTrue("sql" in ext)
        assertTrue("lua" in ext)
        assertTrue("java" in ext)
        assertTrue("db" in ext)
        assertTrue("kt" !in ext)
    }

    @Test
    fun defaultSelectionUsesDefaultWhenAvailable() {
        val result = EngineSelector.select(
            SelectionContext(
                extension = "py",
                availableEngines = allEngines,
            ),
        )
        assertEquals(
            SelectionResult.Selected(EngineId.PYTHON, SelectionSource.DEFAULT),
            result,
        )
    }

    @Test
    fun projectOverrideBeatsTemplateHintAndDefault() {
        val overrides = LanguageMapping.withOverride(
            overrides = emptyMap(),
            projectId = "p1",
            ext = "java",
            engine = EngineId.PYTHON,
        )
        val ctx = SelectionContext(
            extension = "java",
            projectId = "p1",
            overrides = overrides,
            templateHint = EngineId.JAVA,
            availableEngines = allEngines,
        )
        assertEquals(
            SelectionResult.Selected(EngineId.PYTHON, SelectionSource.PROJECT_OVERRIDE),
            EngineSelector.select(ctx),
        )
    }

    @Test
    fun overrideIsScopedToProjectAndHonoursLegacyKey() {
        val overrides = mapOf(
            "p1:js" to "lua",
            "p2:js" to "python",
            "mjs" to "python",
        )
        assertEquals(EngineId.LUA, LanguageMapping.overrideFor(overrides, "p1", "js"))
        assertEquals(EngineId.PYTHON, LanguageMapping.overrideFor(overrides, "p2", "js"))
        assertEquals(EngineId.PYTHON, LanguageMapping.overrideFor(overrides, "p1", "mjs"))
        assertNull(LanguageMapping.overrideFor(overrides, "p1", "py"))

        val cleared = LanguageMapping.withOverride(overrides, "p1", "js", null)
        assertNull(LanguageMapping.overrideFor(cleared, "p1", "js"))
        assertEquals(EngineId.PYTHON, LanguageMapping.overrideFor(cleared, "p2", "js"))
    }

    @Test
    fun unavailableOverrideFallsThroughToDefault() {
        val overrides = LanguageMapping.withOverride(emptyMap(), "p1", "js", EngineId.LINUX)
        val result = EngineSelector.select(
            SelectionContext(
                extension = "js",
                projectId = "p1",
                overrides = overrides,
                availableEngines = setOf(EngineId.JS, EngineId.PYTHON),
            ),
        )
        assertEquals(
            SelectionResult.Selected(EngineId.JS, SelectionSource.DEFAULT),
            result,
        )
    }

    @Test
    fun templateHintAppliesToJavaBuildProjects() {
        val project = ProjectInfo(
            id = "p1",
            name = "Demo",
            root = File("/tmp/demo"),
            files = listOf("pom.xml", "src/main/java/Hello.java"),
        )
        assertEquals(EngineId.JAVA, ProjectHints.templateHint(project, "java"))
        assertNull(ProjectHints.templateHint(project, "py"))

        val noBuild = project.copy(files = listOf("Hello.java"))
        assertNull(ProjectHints.templateHint(noBuild, "java"))

        val result = EngineSelector.select(
            SelectionContext(
                extension = "java",
                projectId = "p1",
                templateHint = ProjectHints.templateHint(project, "java"),
                availableEngines = setOf(EngineId.JAVA),
            ),
        )
        assertEquals(
            SelectionResult.Selected(EngineId.JAVA, SelectionSource.TEMPLATE_HINT),
            result,
        )
    }

    @Test
    fun fallbackOrderIsLinuxThenOnline() {
        val base = SelectionContext(
            extension = "c",
            availableEngines = setOf(EngineId.LINUX, EngineId.ONLINE),
            linuxAvailable = true,
            onlineEnabled = true,
            onlineConsented = true,
        )
        assertEquals(
            SelectionResult.Selected(EngineId.LINUX, SelectionSource.FALLBACK_LINUX),
            EngineSelector.select(base),
        )
        assertEquals(
            SelectionResult.Selected(EngineId.ONLINE, SelectionSource.FALLBACK_ONLINE),
            EngineSelector.select(base.copy(linuxAvailable = false)),
        )
    }

    @Test
    fun onlineFallbackRequiresEnableAndConsent() {
        val base = SelectionContext(
            extension = "c",
            availableEngines = setOf(EngineId.ONLINE),
        )
        val unconsented = EngineSelector.select(base.copy(onlineEnabled = true, onlineConsented = false))
        assertTrue(unconsented is SelectionResult.Unsupported)
        assertTrue((unconsented as SelectionResult.Unsupported).canEnableOnline)

        val disabled = EngineSelector.select(base.copy(onlineEnabled = false, onlineConsented = true))
        assertTrue(disabled is SelectionResult.Unsupported)

        val enabled = EngineSelector.select(base.copy(onlineEnabled = true, onlineConsented = true))
        assertEquals(
            SelectionResult.Selected(EngineId.ONLINE, SelectionSource.FALLBACK_ONLINE),
            enabled,
        )
    }

    @Test
    fun linuxAndOnlineAreNotUsableForUnsupportedExtensions() {
        val result = EngineSelector.select(
            SelectionContext(
                extension = "rb",
                availableEngines = allEngines,
                linuxAvailable = true,
                onlineEnabled = true,
                onlineConsented = true,
            ),
        )
        assertTrue(result is SelectionResult.Unsupported)
        val unsupported = result as SelectionResult.Unsupported
        assertFalse(unsupported.canEnableOnline)
        assertTrue(unsupported.message.contains(".rb"))
    }

    @Test
    fun overridesToUnavailableLinuxOrOnlineFallThrough() {
        val base = SelectionContext(
            extension = "py",
            projectId = "p1",
            availableEngines = allEngines,
        )
        val linuxOverride = LanguageMapping.withOverride(emptyMap(), "p1", "py", EngineId.LINUX)
        assertEquals(
            SelectionResult.Selected(EngineId.PYTHON, SelectionSource.DEFAULT),
            EngineSelector.select(base.copy(overrides = linuxOverride, linuxAvailable = false)),
        )
        val onlineOverride = LanguageMapping.withOverride(emptyMap(), "p1", "py", EngineId.ONLINE)
        assertEquals(
            SelectionResult.Selected(EngineId.PYTHON, SelectionSource.DEFAULT),
            EngineSelector.select(base.copy(overrides = onlineOverride, onlineEnabled = true, onlineConsented = false)),
        )
        assertEquals(
            SelectionResult.Selected(EngineId.ONLINE, SelectionSource.PROJECT_OVERRIDE),
            EngineSelector.select(base.copy(overrides = onlineOverride, onlineEnabled = true, onlineConsented = true)),
        )
    }

    @Test
    fun compiledLanguageWithoutLinuxFallsBackToOnlineOnlyWhenUsable() {
        val ctx = SelectionContext(
            extension = "c",
            availableEngines = allEngines,
            linuxAvailable = false,
            onlineEnabled = true,
            onlineConsented = true,
        )
        assertEquals(
            SelectionResult.Selected(EngineId.ONLINE, SelectionSource.FALLBACK_ONLINE),
            EngineSelector.select(ctx),
        )
        val gated = EngineSelector.select(ctx.copy(onlineEnabled = false))
        assertTrue(gated is SelectionResult.Unsupported)
        assertTrue((gated as SelectionResult.Unsupported).canEnableOnline)
        assertTrue(gated.message.contains(".c"))
    }

    @Test
    fun guidanceForKnownEngineMissingFromBuild() {
        val result = EngineSelector.select(
            SelectionContext(
                extension = "py",
                availableEngines = emptySet(),
            ),
        )
        assertTrue(result is SelectionResult.Unsupported)
        val unsupported = result as SelectionResult.Unsupported
        assertEquals("py", unsupported.extension)
        assertTrue(unsupported.message.contains("Python"))
        assertTrue(unsupported.canEnableOnline)
    }

    @Test
    fun unknownExtensionIsUnsupportedGuidance() {
        val result = EngineSelector.select(
            SelectionContext(
                extension = "xyz",
                availableEngines = allEngines,
            ),
        )
        assertTrue(result is SelectionResult.Unsupported)
        val unsupported = result as SelectionResult.Unsupported
        assertEquals("xyz", unsupported.extension)
        assertTrue(unsupported.message.contains(".xyz"))
        assertTrue(unsupported.message.contains("mapping"))
    }

    @Test
    fun emptyExtensionIsUnmapped() {
        val result = EngineSelector.select(SelectionContext(extension = ""))
        assertTrue(result is SelectionResult.Unmapped)
    }

    @Test
    fun registryRegistersEnginesAndResolvesSelection() {
        val fake = FakeEngine(EngineId.LUA)
        val registry = EngineRegistry(listOf(fake))
        assertEquals(setOf(EngineId.LUA), registry.availableIds)
        assertEquals(fake, registry.engine(EngineId.LUA))
        assertNull(registry.engine(EngineId.JS))

        val selected = registry.select(
            extension = "lua",
            projectId = "p1",
            overrides = emptyMap(),
        )
        assertEquals(
            SelectionResult.Selected(EngineId.LUA, SelectionSource.DEFAULT),
            selected,
        )

        val missing = registry.select(
            extension = "py",
            projectId = "p1",
            overrides = emptyMap(),
        )
        assertTrue(missing is SelectionResult.Unsupported)
    }

    private class FakeEngine(override val id: EngineId) : RunEngine {
        override val extensions: Set<String> = setOf("lua")

        override suspend fun start(file: SourceFile, args: List<String>, request: RunRequest): RunSession =
            throw UnsupportedOperationException("not used in unit tests")
    }
}
