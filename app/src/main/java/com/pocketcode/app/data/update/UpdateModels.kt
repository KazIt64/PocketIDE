package com.pocketcode.app.data.update

import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class GithubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GithubAssetDto> = emptyList(),
)

@Serializable
internal data class GithubAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
    val digest: String? = null,
)

/** A GitHub release that can be installed over the running app. */
@Serializable
data class UpdateRelease(
    val version: String,
    val tagName: String,
    val notes: String,
    val htmlUrl: String,
    val assetName: String,
    val downloadUrl: String,
    val assetSize: Long,
    val sha256: String?,
) {
    val displayVersion: String
        get() = if (tagName.startsWith("v", ignoreCase = true)) tagName else "v$version"
}

sealed interface ParsedRelease {
    data class Available(val release: UpdateRelease) : ParsedRelease
    data class UpToDate(val latestVersion: String, val htmlUrl: String) : ParsedRelease
}

enum class UpdatePhase {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    VERIFYING,
    READY,
    NEEDS_PERMISSION,
    INSTALLING,
    MANUAL_REQUIRED,
    FAILED,
}

data class UpdateUiState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val currentVersion: String = "",
    val currentVersionCode: Long = 0L,
    val release: UpdateRelease? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val lastCheckedAt: Long = 0L,
    val message: String? = null,
    val checkError: String? = null,
    val bannerDismissed: Boolean = false,
) {
    val progress: Float?
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null

    val percent: Int
        get() = ((progress ?: 0f) * 100f).roundToInt().coerceIn(0, 100)
}

object UpdateVersion {
    /** Parses numeric dot-separated versions, ignoring a leading `v` and build suffixes. */
    fun parse(raw: String): List<Int>? {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        if (cleaned.isEmpty()) return null
        val core = cleaned.substringBefore('-').substringBefore('+')
        val parts = core.split('.')
        if (parts.isEmpty() || parts.size > 4) return null
        val numbers = ArrayList<Int>(parts.size)
        for (part in parts) {
            if (part.isEmpty() || part.length > 6 || part.any { it !in '0'..'9' }) return null
            numbers.add(part.toIntOrNull() ?: return null)
        }
        return numbers
    }

    /** Converts a stable release tag (`v1.7.0`) to the APK's `versionName` (`1.7.0`). */
    fun versionNameFromTag(tagName: String): String? {
        val cleaned = tagName.trim().removePrefix("v").removePrefix("V")
        if (cleaned.isEmpty() || cleaned.any { (it !in '0'..'9') && it != '.' }) return null
        return parse(cleaned)?.joinToString(".")
    }

    fun compare(a: String, b: String): Int {
        val pa = parse(a) ?: return 0
        val pb = parse(b) ?: return 0
        return compareParsed(pa, pb)
    }

    fun isNewer(candidate: String, current: String): Boolean {
        val pc = parse(candidate) ?: return false
        val pi = parse(current) ?: return false
        return compareParsed(pc, pi) > 0
    }

    fun isSame(a: String, b: String): Boolean {
        val pa = parse(a) ?: return false
        val pb = parse(b) ?: return false
        return compareParsed(pa, pb) == 0
    }

    private fun compareParsed(a: List<Int>, b: List<Int>): Int {
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }
}

object UpdateReleaseParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** Parses `/releases/latest` JSON and chooses the installable APK asset. */
    fun parse(jsonText: String, currentVersion: String): ParsedRelease {
        val dto = runCatching { json.decodeFromString<GithubReleaseDto>(jsonText) }
            .getOrElse { throw IllegalArgumentException("GitHub returned an unreadable release response.") }
        if (dto.draft || dto.prerelease) {
            throw IllegalArgumentException("The latest GitHub release is not a stable release.")
        }
        val version = UpdateVersion.versionNameFromTag(dto.tagName)
            ?: throw IllegalArgumentException("The latest release has an invalid version tag.")
        val latestVersion = version
        if (!UpdateVersion.isNewer(latestVersion, currentVersion)) {
            return ParsedRelease.UpToDate(latestVersion, dto.htmlUrl.takeIf { it.startsWith("https://") }.orEmpty())
        }

        val apkAssets = dto.assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) &&
                it.browserDownloadUrl.startsWith("https://")
        }
        val preferredName = "pocket-code-${dto.tagName.trim()}.apk"
        val asset = apkAssets.firstOrNull { it.name.equals(preferredName, ignoreCase = true) }
            ?: apkAssets.firstOrNull()
            ?: throw IllegalArgumentException("The latest release has no APK asset to download.")
        if (asset.size <= 0L) {
            throw IllegalArgumentException("The latest release APK has an invalid size.")
        }
        val rawDigest = asset.digest?.trim().orEmpty()
        val sha256 = if (rawDigest.isEmpty()) {
            null
        } else {
            val hex = rawDigest
                .takeIf { it.startsWith("sha256:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.lowercase()
            if (hex == null || hex.length != 64 || hex.any { it !in '0'..'9' && it !in 'a'..'f' }) {
                throw IllegalArgumentException("The latest release APK has an invalid SHA-256 digest.")
            }
            hex
        }
        val release = UpdateRelease(
            version = latestVersion,
            tagName = dto.tagName.trim(),
            notes = UpdateText.cleanNotes(dto.body),
            htmlUrl = dto.htmlUrl.takeIf { it.startsWith("https://") } ?: "https://github.com/KazIt64/PocketIDE/releases",
            assetName = asset.name,
            downloadUrl = asset.browserDownloadUrl.trim(),
            assetSize = asset.size,
            sha256 = sha256,
        )
        return ParsedRelease.Available(release)
    }
}

object UpdateText {
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) {
            return if (kb < 10.0) String.format(Locale.US, "%.1f KB", kb) else "${kb.roundToInt()} KB"
        }
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    /** Strips release-note markdown and drops install instructions/comparison links. */
    fun cleanNotes(raw: String, maxChars: Int = 900): String {
        val lines = ArrayList<String>()
        for (rawLine in raw.lines()) {
            val trimmed = rawLine.trim()
            val plain = trimmed.replace("**", "").replace("__", "").trim()
            if (plain.startsWith("### Install") ||
                plain.startsWith("Full changelog") ||
                plain.startsWith("Compare")
            ) {
                break
            }
            if (plain.isEmpty()) continue
            if (plain.startsWith("Pocket Code v") || plain.startsWith("PocketIDE v")) continue
            val heading = trimmed.startsWith("#")
            val bullet = trimmed.startsWith("- ") || trimmed.startsWith("* ")
            var text = trimmed.removePrefix("- ").removePrefix("* ").trimStart('#').trim()
            text = text.replace("**", "").replace("__", "").replace("`", "").trim()
            if (text.isEmpty()) continue
            if (heading) {
                if (text.equals("What's New", ignoreCase = true)) continue
                lines.add(text)
            } else {
                lines.add(if (bullet) "• $text" else text)
            }
        }
        val text = lines.joinToString("\n").trim()
        if (text.length <= maxChars) return text
        val head = text.take(maxChars)
        val cut = head.substringBeforeLast('\n', head).trimEnd()
        return "$cut…"
    }
}
