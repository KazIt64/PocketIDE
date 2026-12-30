package com.pocketcode.app.data.runtimes

import java.util.Locale

/**
 * Pinned, HTTPS-only root filesystem images for the optional Linux runtime.
 *
 * Both the download URL and the SHA-256 digest are fixed per architecture so a
 * mirror compromise or truncated download cannot install an unexpected image.
 */
data class RootfsImage(
    val id: String,
    val distro: String,
    val version: String,
    val release: String,
    val urls: Map<String, String>,
    val sha256: Map<String, String>,
    val sizes: Map<String, Long>,
) {
    fun supportsArch(arch: String): Boolean =
        urls.containsKey(arch) && sha256.containsKey(arch) && sizes.containsKey(arch)

    fun sha256For(arch: String): String? = sha256[arch]

    fun sizeFor(arch: String): Long? = sizes[arch]

    fun archiveUrlFor(arch: String): String? = urls[arch]
}

object RootfsCatalog {
    const val ARCH_X86_64 = "x86_64"
    const val ARCH_ARM64 = "aarch64"
    const val ARCH_ARMV7 = "armv7"
    const val ARCH_X86 = "x86"

    private const val ALPINE_BASE = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases"

    val alpine: RootfsImage = RootfsImage(
        id = "alpine",
        distro = "Alpine Linux",
        version = "3.25.1",
        release = "v3.25",
        urls = mapOf(
            ARCH_X86_64 to "$ALPINE_BASE/x86_64/alpine-minirootfs-3.25.1-x86_64.tar.gz",
            ARCH_ARM64 to "$ALPINE_BASE/aarch64/alpine-minirootfs-3.25.1-aarch64.tar.gz",
            ARCH_ARMV7 to "$ALPINE_BASE/armv7/alpine-minirootfs-3.25.1-armv7.tar.gz",
            ARCH_X86 to "$ALPINE_BASE/x86/alpine-minirootfs-3.25.1-x86.tar.gz",
        ),
        sha256 = mapOf(
            ARCH_X86_64 to "b1382140c8e6c1b83d2aa7a1e2f1ea96d049110e9e75f79ea64af63ec0fa5a53",
            ARCH_ARM64 to "ec3045bc27d4fdb0a6f4405f7f8a71058477832225c03f853f062e949d442964",
            ARCH_ARMV7 to "8613f913a130001b88e2477f6c032da5c170eb7854aff9a5f3e25c6225235469",
            ARCH_X86 to "791a9ba30055c227a16aa05a0a21fc8c5c25c148861b0ce238c6082ca892d17e",
        ),
        sizes = mapOf(
            ARCH_X86_64 to 3_722_961L,
            ARCH_ARM64 to 4_048_131L,
            ARCH_ARMV7 to 3_198_979L,
            ARCH_X86 to 3_564_403L,
        ),
    )

    val primary: RootfsImage = alpine

    /** Maps the ordered Android ABI list to the matching Alpine rootfs architecture. */
    fun archForAbis(abis: List<String>): String? = abis.firstNotNullOfOrNull { abi ->
        when (abi) {
            "arm64-v8a" -> ARCH_ARM64
            "armeabi-v7a" -> ARCH_ARMV7
            "x86_64" -> ARCH_X86_64
            "x86" -> ARCH_X86
            else -> null
        }
    }

    fun requiredDiskBytes(imageSize: Long): Long =
        if (imageSize <= 0L) 0L else imageSize * 3L + 16L * 1024L * 1024L

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}
