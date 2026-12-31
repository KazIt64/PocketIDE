package com.pocketcode.app.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URL

class PreviewServerRouterTest {

    private class MemoryFileSource(
        private val files: Map<String, ByteArray>,
        private val dirs: Map<String, List<DirChild>> = emptyMap(),
    ) : PreviewFileSource {
        override fun resolve(relativePath: String): PreviewEntry? {
            val clean = relativePath.trimStart('/')
            files[clean]?.let { return PreviewEntry.RegularFile(it) }
            dirs[clean]?.let { return PreviewEntry.Directory(it) }
            return null
        }
    }

    private fun sampleRouter(
        spa: Boolean = false,
        beacons: MutableList<String> = mutableListOf(),
    ): PreviewRouter {
        val source = MemoryFileSource(
            files = mapOf(
                "index.html" to "<!doctype html><html><body><h1>Home</h1></body></html>".toByteArray(),
                "app.js" to "console.log('hi');".toByteArray(),
                "data.bin" to ByteArray(100) { it.toByte() },
            ),
            dirs = mapOf(
                "" to listOf(DirChild("index.html", false, 54), DirChild("sub", true)),
                "sub" to listOf(DirChild("<script>alert(1)</script>.txt", false, 5)),
            ),
        )
        return PreviewRouter(
            fileSource = source,
            spaFallbackProvider = { spa },
            portProvider = { 8080 },
            onConsoleBeacon = { beacons.add(it) },
        )
    }

    @Test
    fun servesHtmlWithInjectedScriptAndSupportsRawAndHead() {
        val router = sampleRouter()
        val res = router.route(HttpRequest("GET", "/"))
        assertEquals(200, res.statusCode)
        assertEquals("text/html; charset=utf-8", res.headers["Content-Type"])
        assertEquals("nosniff", res.headers["X-Content-Type-Options"])
        val body = res.body.toString(Charsets.UTF_8)
        assertTrue(body.contains(ClientScriptInjector.SCRIPT_TAG))

        val raw = router.route(HttpRequest("GET", "/index.html?raw=1"))
        assertEquals(200, raw.statusCode)
        assertFalse(raw.body.toString(Charsets.UTF_8).contains(ClientScriptInjector.SCRIPT_TAG))

        val head = router.route(HttpRequest("HEAD", "/index.html"))
        assertEquals(200, head.statusCode)
        assertEquals(0, head.body.size)
    }

    @Test
    fun blocksPathTraversalAndUnsupportedMethods() {
        val router = sampleRouter()
        assertNull(PreviewRouter.normalizeRelativePath("/../etc/passwd"))
        assertNull(PreviewRouter.normalizeRelativePath("/%2e%2e/secret"))
        assertNull(PreviewRouter.normalizeRelativePath("/a\\b"))
        assertNull(PreviewRouter.normalizeRelativePath("/bad\u0000path"))

        assertEquals(400, router.route(HttpRequest("GET", "/../secret")).statusCode)
        assertEquals(405, router.route(HttpRequest("DELETE", "/index.html")).statusCode)
    }

    @Test
    fun supportsEtag304AndByteRanges() {
        val router = sampleRouter()
        val first = router.route(HttpRequest("GET", "/data.bin"))
        val etag = first.headers["ETag"]!!
        val notMod = router.route(HttpRequest("GET", "/data.bin", mapOf("If-None-Match" to etag)))
        assertEquals(304, notMod.statusCode)
        assertEquals(0, notMod.body.size)

        val partial = router.route(HttpRequest("GET", "/data.bin", mapOf("Range" to "bytes=10-19")))
        assertEquals(206, partial.statusCode)
        assertEquals("bytes 10-19/100", partial.headers["Content-Range"])
        assertEquals(10, partial.body.size)
        assertEquals(10.toByte(), partial.body[0])

        val badRange = router.route(HttpRequest("GET", "/data.bin", mapOf("Range" to "bytes=200-300")))
        assertEquals(416, badRange.statusCode)
    }

    @Test
    fun escapesDirectoryListingRedirectsMissingSlashAndSupportsSpaFallback() {
        val router = sampleRouter(spa = false)
        val redirect = router.route(HttpRequest("GET", "/sub"))
        assertEquals(301, redirect.statusCode)
        assertEquals("/sub/", redirect.headers["Location"])

        val listing = router.route(HttpRequest("GET", "/sub/"))
        assertEquals(200, listing.statusCode)
        val html = listing.body.toString(Charsets.UTF_8)
        assertFalse(html.contains("<script>alert(1)</script>"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))

        val missing = router.route(HttpRequest("GET", "/dashboard/settings", mapOf("Accept" to "text/html")))
        assertEquals(404, missing.statusCode)

        val spaRouter = sampleRouter(spa = true)
        val spaHit = spaRouter.route(HttpRequest("GET", "/dashboard/settings", mapOf("Accept" to "text/html")))
        assertEquals(200, spaHit.statusCode)
        assertTrue(spaHit.body.toString(Charsets.UTF_8).contains("<h1>Home</h1>"))
        val spaAssetMiss = spaRouter.route(HttpRequest("GET", "/missing.js", mapOf("Accept" to "text/html")))
        assertEquals(404, spaAssetMiss.statusCode)
    }

    @Test
    fun servesReservedPreviewEndpointsAndConsoleBeacon() {
        val beacons = mutableListOf<String>()
        val router = sampleRouter(beacons = beacons)

        val clientJs = router.route(HttpRequest("GET", "/__preview/client.js"))
        assertEquals(200, clientJs.statusCode)
        assertTrue(clientJs.body.toString(Charsets.UTF_8).contains("WebSocket"))

        val health = router.route(HttpRequest("GET", "/__preview/health"))
        assertEquals(200, health.statusCode)
        assertTrue(health.body.toString(Charsets.UTF_8).contains("\"ok\":true"))

        val rawEndpoint = router.route(HttpRequest("GET", "/__preview/raw?path=index.html"))
        assertEquals(200, rawEndpoint.statusCode)
        assertFalse(rawEndpoint.body.toString(Charsets.UTF_8).contains(ClientScriptInjector.SCRIPT_TAG))

        val post = router.route(
            HttpRequest(
                method = "POST",
                rawTarget = "/__preview/console",
                body = """{"type":"console","level":"log","args":["beacon"]}""".toByteArray(),
            ),
        )
        assertEquals(204, post.statusCode)
        assertEquals(1, beacons.size)
    }

    @Test
    fun loopbackServerStartsServesHttpAndReleasesPortOnStop() {
        val router = sampleRouter()
        val server = PreviewServer(router = router, onClientMessage = {})
        val port = server.start(preferredPort = 18080, bindLan = false)
        assertTrue(port > 0)
        try {
            val conn = (URL("http://127.0.0.1:$port/index.html").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(200, conn.responseCode)
            val body = conn.inputStream.bufferedReader().readText()
            assertTrue(body.contains("<h1>Home</h1>"))
            assertTrue(body.contains(ClientScriptInjector.SCRIPT_TAG))
            conn.disconnect()
        } finally {
            server.stop()
        }

        // Confirm port is released promptly after stop() (allow brief OS socket teardown).
        var rebound = false
        var lastError: Exception? = null
        repeat(20) {
            if (rebound) return@repeat
            try {
                ServerSocket().use { check ->
                    check.reuseAddress = true
                    check.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
                    assertEquals(port, check.localPort)
                    rebound = true
                }
            } catch (e: java.net.BindException) {
                lastError = e
                Thread.sleep(25)
            }
        }
        assertTrue("Expected port $port to be released after stop(): $lastError", rebound)
    }
}
