package com.pocketcode.app.data.runtimes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinuxInstallationTest {

    private class FakeFs {
        val kinds = HashMap<String, LinuxInstallation.GuestNode>()
        val links = HashMap<String, String>()

        fun dir(path: String) {
            kinds[path] = LinuxInstallation.GuestNode.DIRECTORY
        }

        fun file(path: String) {
            kinds[path] = LinuxInstallation.GuestNode.FILE
        }

        fun link(path: String, target: String) {
            kinds[path] = LinuxInstallation.GuestNode.SYMLINK
            links[path] = target
        }

        fun resolve(guestPath: String): LinuxInstallation.GuestNode? =
            LinuxInstallation.resolveGuestNode(
                guestPath = guestPath,
                kindOf = { kinds[it] },
                readLink = { links[it] },
            )
    }

    @Test
    fun resolvesRegularPathsAndRejectsBadInput() {
        val fs = FakeFs().apply {
            dir("usr")
            dir("usr/bin")
            file("usr/bin/gcc")
            dir("a")
            file("a/x")
            file("b")
        }
        assertEquals(LinuxInstallation.GuestNode.FILE, fs.resolve("usr/bin/gcc"))
        assertEquals(LinuxInstallation.GuestNode.FILE, fs.resolve("usr/./bin/../bin/gcc"))
        assertEquals(LinuxInstallation.GuestNode.FILE, fs.resolve("a/../b"))
        assertNull(fs.resolve("usr/bin/gcc/extra"))
        assertNull(fs.resolve("usr/bin/missing"))
        assertNull(fs.resolve("usr/bin"))
        assertNull(fs.resolve("a"))
        assertNull(fs.resolve(""))
        assertNull(fs.resolve("/usr/bin/gcc"))
        assertNull(fs.resolve("usr/bin/\u0000gcc"))
        assertNull(fs.resolve("../usr/bin/gcc"))
        assertNull(fs.resolve("usr/../../gcc"))
    }

    @Test
    fun resolvesAbsoluteGuestSymlinksInsideRootfs() {
        val fs = FakeFs().apply {
            dir("bin")
            file("bin/busybox")
            link("bin/sh", "/bin/busybox")
            dir("etc")
            link("etc/shadow", "/bin/sh")
        }
        assertEquals(LinuxInstallation.GuestNode.FILE, fs.resolve("bin/sh"))
        assertEquals(LinuxInstallation.GuestNode.FILE, fs.resolve("etc/shadow"))
        assertEquals(LinuxInstallation.GuestNode.FILE, fs.resolve("bin/busybox"))
    }

    @Test
    fun resolvesRelativeSymlinkChainsAcrossDirectories() {
        val fs = FakeFs().apply {
            dir("usr")
            dir("usr/bin")
            dir("usr/lib")
            file("usr/lib/tool")
            link("usr/bin/tool", "../lib/tool")
            dir("bin")
            link("bin/tool", "/usr/bin/tool")
        }
        assertEquals(LinuxInstallation.GuestNode.FILE, fs.resolve("usr/bin/tool"))
        assertEquals(LinuxInstallation.GuestNode.FILE, fs.resolve("bin/tool"))
    }

    @Test
    fun rejectsEscapingAndLoopingSymlinks() {
        val fs = FakeFs().apply {
            dir("usr")
            dir("usr/bin")
            file("outside")
            link("usr/bin/escape", "../../../outside")
            link("usr/bin/up", "../../outside")
            link("usr/bin/loop-a", "loop-b")
            link("usr/bin/loop-b", "loop-a")
            link("usr/bin/abs", "/usr/bin/x")
            link("usr/bin/x", "../../../etc/passwd")
            link("usr/bin/empty", "")
            link("usr/bin/dangling", "missing")
        }
        assertNull(fs.resolve("usr/bin/escape"))
        assertEquals(LinuxInstallation.GuestNode.FILE, fs.resolve("usr/bin/up"))
        assertNull(fs.resolve("usr/bin/loop-a"))
        assertNull(fs.resolve("usr/bin/abs"))
        assertNull(fs.resolve("usr/bin/empty"))
        assertNull(fs.resolve("usr/bin/dangling"))
    }

    @Test
    fun mapsAllFourAndroidAbisToAlpineArchitectures() {
        assertEquals(RootfsCatalog.ARCH_ARM64, RootfsCatalog.archForAbis(listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(RootfsCatalog.ARCH_ARMV7, RootfsCatalog.archForAbis(listOf("armeabi-v7a", "armeabi")))
        assertEquals(RootfsCatalog.ARCH_X86_64, RootfsCatalog.archForAbis(listOf("x86_64", "x86")))
        assertEquals(RootfsCatalog.ARCH_X86, RootfsCatalog.archForAbis(listOf("x86")))
        assertNull(RootfsCatalog.archForAbis(listOf("mips")))

        for (arch in listOf(
            RootfsCatalog.ARCH_ARM64,
            RootfsCatalog.ARCH_ARMV7,
            RootfsCatalog.ARCH_X86_64,
            RootfsCatalog.ARCH_X86,
        )) {
            assertEquals(true, RootfsCatalog.alpine.supportsArch(arch))
            assertEquals(64, RootfsCatalog.alpine.sha256For(arch)?.length)
        }
    }
}
