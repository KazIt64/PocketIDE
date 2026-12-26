package com.pocketcode.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UpdateModelsTest {

    private val digest = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

    @Test
    fun versionComparisonHandlesPrefixesAndWidths() {
        assertTrue(UpdateVersion.isNewer("1.7.0", "1.6.2"))
        assertTrue(UpdateVersion.isNewer("v1.7.0", "1.6.2"))
        assertTrue(UpdateVersion.isNewer("1.10.0", "1.9.9"))
        assertTrue(UpdateVersion.isNewer("2.0", "1.9.9"))
        assertTrue(UpdateVersion.isNewer("1.6.2.1", "1.6.2"))
        assertFalse(UpdateVersion.isNewer("1.6.2", "1.6.2"))
        assertFalse(UpdateVersion.isNewer("1.6.2", "1.6.2.1"))
        assertFalse(UpdateVersion.isNewer("1.5.9", "1.6.2"))
        assertFalse(UpdateVersion.isNewer("nightly", "1.6.2"))
        assertTrue(UpdateVersion.isSame("1.7", "1.7.0"))
        assertEquals(0, UpdateVersion.compare("v1.7.0", "1.7"))
        assertTrue(UpdateVersion.compare("1.8.0", "1.7.9") > 0)
        assertTrue(UpdateVersion.compare("1.7.9", "1.8.0") < 0)
    }

    @Test
    fun versionParsingRejectsMalformedInput() {
        assertEquals(listOf(1, 6, 2), UpdateVersion.parse("v1.6.2"))
        assertEquals(listOf(1, 6, 2), UpdateVersion.parse("1.6.2-rc1"))
        assertEquals(listOf(1, 6, 2), UpdateVersion.parse("1.6.2+build7"))
        assertNull(UpdateVersion.parse(""))
        assertNull(UpdateVersion.parse("v"))
        assertNull(UpdateVersion.parse("1..2"))
        assertNull(UpdateVersion.parse("1.2.3.4.5"))
        assertNull(UpdateVersion.parse("1.two"))
        assertNull(UpdateVersion.parse("1.1234567"))
        assertEquals("1.7.0", UpdateVersion.versionNameFromTag("v1.7.0"))
        assertEquals("1.7", UpdateVersion.versionNameFromTag(" 1.7 "))
        assertNull(UpdateVersion.versionNameFromTag("v1.7.0-beta"))
        assertNull(UpdateVersion.versionNameFromTag("release-1.7.0"))
    }

    @Test
    fun parserSelectsPreferredGithubApkAsset() {
        val body = """
            **Pocket Code v1.7.0** (versionCode 23) · Android 7.0+ · APK 55.3 MB

            ### What's New

            #### In-app updates
            - Added an **auto-updater** with `SHA-256` checks
            - Shows download progress

            ### Install

            1. Download the APK.
        """.trimIndent()
        val json = """
            {
              "tag_name": "v1.7.0",
              "name": "Pocket Code v1.7.0",
              "html_url": "https://github.com/KazIt64/PocketIDE/releases/tag/v1.7.0",
              "draft": false,
              "prerelease": false,
              "body": ${quote(body)},
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://github.com/KazIt64/PocketIDE/releases/download/v1.7.0/checksums.txt",
                  "size": 120
                },
                {
                  "name": "pocket-code-v1.7.0.apk",
                  "browser_download_url": "https://github.com/KazIt64/PocketIDE/releases/download/v1.7.0/pocket-code-v1.7.0.apk",
                  "size": 57979672,
                  "digest": "sha256:$digest"
                }
              ]
            }
        """.trimIndent()
        val parsed = UpdateReleaseParser.parse(json, "1.6.2") as ParsedRelease.Available
        val release = parsed.release
        assertEquals("1.7.0", release.version)
        assertEquals("v1.7.0", release.tagName)
        assertEquals("v1.7.0", release.displayVersion)
        assertEquals("pocket-code-v1.7.0.apk", release.assetName)
        assertEquals(57979672L, release.assetSize)
        assertEquals(digest, release.sha256)
        assertEquals(
            "https://github.com/KazIt64/PocketIDE/releases/download/v1.7.0/pocket-code-v1.7.0.apk",
            release.downloadUrl,
        )
        assertEquals("https://github.com/KazIt64/PocketIDE/releases/tag/v1.7.0", release.htmlUrl)
        assertEquals(
            "In-app updates\n• Added an auto-updater with SHA-256 checks\n• Shows download progress",
            release.notes,
        )
    }

    @Test
    fun parserFallsBackToFirstHttpsApk() {
        val json = """
            {
              "tag_name": "v2.0.0",
              "html_url": "http://insecure.example/release",
              "assets": [
                {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt", "size": 3},
                {"name": "other.apk", "browser_download_url": "http://example.com/other.apk", "size": 10},
                {"name": "build.apk", "browser_download_url": "https://example.com/build.apk", "size": 12345,
                 "digest": "SHA256:${digest.uppercase()}"}
              ]
            }
        """.trimIndent()
        val release = (UpdateReleaseParser.parse(json, "1.6.2") as ParsedRelease.Available).release
        assertEquals("build.apk", release.assetName)
        assertEquals(digest, release.sha256)
        assertEquals("https://github.com/KazIt64/PocketIDE/releases", release.htmlUrl)
    }

    @Test
    fun parserReportsUpToDateWithoutRequiringAsset() {
        val json = """{"tag_name":"v1.6.2","html_url":"https://github.com/KazIt64/PocketIDE/releases/tag/v1.6.2","assets":[]}"""
        val parsed = UpdateReleaseParser.parse(json, "1.6.2")
        assertTrue(parsed is ParsedRelease.UpToDate)
        assertEquals("1.6.2", (parsed as ParsedRelease.UpToDate).latestVersion)

        val older = """{"tag_name":"v1.6.1","assets":[]}"""
        assertTrue(UpdateReleaseParser.parse(older, "1.6.2") is ParsedRelease.UpToDate)
    }

    @Test
    fun parserRejectsUnsafeOrIncompleteReleases() {
        fun assertRejected(json: String) {
            try {
                UpdateReleaseParser.parse(json, "1.6.2")
                fail("Expected rejection for $json")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!.isNotBlank())
            }
        }
        assertRejected("not json")
        assertRejected("""{"tag_name":"v1.7.0","draft":true,"assets":[]}""")
        assertRejected("""{"tag_name":"v1.7.0","prerelease":true,"assets":[]}""")
        assertRejected("""{"tag_name":"nightly","assets":[]}""")
        assertRejected("""{"tag_name":"v1.7.0","assets":[]}""")
        assertRejected(
            """{"tag_name":"v1.7.0","assets":[{"name":"a.apk","browser_download_url":"http://example.com/a.apk","size":10}]}""",
        )
        assertRejected(
            """{"tag_name":"v1.7.0","assets":[{"name":"a.apk","browser_download_url":"https://example.com/a.apk","size":0}]}""",
        )
    }

    @Test
    fun parserRequiresAbsentOrValidSha256Digest() {
        val missing = """
            {"tag_name":"v1.7.0","assets":[
              {"name":"a.apk","browser_download_url":"https://example.com/a.apk","size":10}
            ]}
        """.trimIndent()
        assertNull((UpdateReleaseParser.parse(missing, "1.6.2") as ParsedRelease.Available).release.sha256)

        val upper = """
            {"tag_name":"v1.7.0","assets":[
              {"name":"a.apk","browser_download_url":"https://example.com/a.apk","size":10,
               "digest":"SHA256:${digest.uppercase()}"}
            ]}
        """.trimIndent()
        assertEquals(
            digest,
            (UpdateReleaseParser.parse(upper, "1.6.2") as ParsedRelease.Available).release.sha256,
        )

        for (bad in listOf("md5:abc", "sha256:abcd", "sha256:" + "z".repeat(64), "sha256")) {
            val json = """
                {"tag_name":"v1.7.0","assets":[
                  {"name":"a.apk","browser_download_url":"https://example.com/a.apk","size":10,"digest":"$bad"}
                ]}
            """.trimIndent()
            try {
                UpdateReleaseParser.parse(json, "1.6.2")
                fail("Expected invalid digest to be rejected: $bad")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!.contains("SHA-256"))
            }
        }
    }

    @Test
    fun progressAndPercentAreClamped() {
        val downloading = UpdateUiState(downloadedBytes = 25, totalBytes = 100)
        assertEquals(0.25f, downloading.progress)
        assertEquals(25, downloading.percent)
        assertEquals(1f, downloading.copy(downloadedBytes = 250).progress)
        assertEquals(100, downloading.copy(downloadedBytes = 250).percent)
        assertEquals(0f, downloading.copy(downloadedBytes = -5, totalBytes = 100).progress)
        assertNull(downloading.copy(totalBytes = 0).progress)
        assertEquals(0, downloading.copy(totalBytes = 0).percent)
    }

    @Test
    fun notesAndByteFormattingAreHumanReadable() {
        assertEquals("0 B", UpdateText.formatBytes(0))
        assertEquals("512 B", UpdateText.formatBytes(512))
        assertEquals("1.5 KB", UpdateText.formatBytes(1536))
        assertEquals("55.3 MB", UpdateText.formatBytes(57_979_672))
        assertEquals("1.50 GB", UpdateText.formatBytes(1536L * 1024L * 1024L))

        val notes = UpdateText.cleanNotes(
            """
            PocketIDE v1.7.0

            # Highlights
            - **Auto-updater** added
            * Fixed `sync` bug

            **Full changelog:** https://example.com
            """.trimIndent(),
        )
        assertEquals("Highlights\n• Auto-updater added\n• Fixed sync bug", notes)
        assertEquals("", UpdateText.cleanNotes("   \n"))
        val long = UpdateText.cleanNotes("word ".repeat(300), maxChars = 40)
        assertTrue(long.length <= 41)
        assertTrue(long.endsWith("…"))
    }

    private fun quote(text: String): String =
        "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
}
