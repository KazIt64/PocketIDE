package com.pocketcode.app.data.runtimes

import java.io.File

/**
 * Optional toolchains installed into the Alpine rootfs with `apk`.
 * [checkAnyOf] contains guest paths relative to the rootfs root; one of them
 * must exist for the toolchain to count as installed. [checkAllOf] lists
 * additional guests paths that must all exist (e.g. Kotlin needs both the
 * compiler and a Java runtime).
 */
data class LinuxToolchain(
    val id: String,
    val name: String,
    val description: String,
    val packages: List<String>,
    val checkAnyOf: List<String>,
    val requiredFreeBytes: Long,
    val installable: Boolean = true,
    val installHint: String? = null,
    val checkAllOf: List<String> = emptyList(),
) {
    fun isInstalledIn(rootfsDir: File): Boolean =
        checkAnyOf.any { relativePath -> LinuxInstallation.isGuestFile(rootfsDir, relativePath) } &&
            checkAllOf.all { relativePath -> LinuxInstallation.isGuestFile(rootfsDir, relativePath) }
}

object LinuxToolchains {
    val cCpp = LinuxToolchain(
        id = "c_cpp",
        name = "C / C++",
        description = "gcc, g++ and make (Alpine build-base)",
        packages = listOf("build-base"),
        checkAnyOf = listOf("usr/bin/gcc"),
        requiredFreeBytes = 300L * 1024L * 1024L,
    )

    val rust = LinuxToolchain(
        id = "rust",
        name = "Rust",
        description = "rustc and Cargo (Alpine rust)",
        packages = listOf("rust"),
        checkAnyOf = listOf("usr/bin/rustc"),
        requiredFreeBytes = 1024L * 1024L * 1024L,
    )

    val go = LinuxToolchain(
        id = "go",
        name = "Go",
        description = "Go compiler and toolchain (Alpine go)",
        packages = listOf("go"),
        checkAnyOf = listOf("usr/bin/go"),
        requiredFreeBytes = 600L * 1024L * 1024L,
    )

    val php = LinuxToolchain(
        id = "php",
        name = "PHP",
        description = "PHP 8.3 CLI (Alpine php83)",
        packages = listOf("php83"),
        checkAnyOf = listOf("usr/bin/php", "usr/bin/php83"),
        requiredFreeBytes = 100L * 1024L * 1024L,
    )

    val kotlin = LinuxToolchain(
        id = "kotlin",
        name = "Kotlin",
        description = "Kotlin compiler (kotlinc + Java)",
        packages = emptyList(),
        checkAnyOf = listOf("opt/kotlinc/bin/kotlinc"),
        checkAllOf = listOf("usr/bin/java", "usr/bin/javac"),
        requiredFreeBytes = 0L,
        installable = false,
        installHint = "Alpine's package repositories don't include the Kotlin compiler. " +
            "Install a JDK plus kotlinc under /opt/kotlinc inside the runtime, or use online fallback.",
    )

    val installable: List<LinuxToolchain> = listOf(cCpp, rust, go, php)

    val all: List<LinuxToolchain> = listOf(cCpp, rust, go, php, kotlin)

    fun byId(id: String): LinuxToolchain? = all.firstOrNull { it.id == id }

    fun byPackage(pkg: String): LinuxToolchain? = all.firstOrNull { pkg in it.packages }
}
