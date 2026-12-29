package com.pocketcode.app.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewCoreTest {

    @Test
    fun mimeTypesCoverWebAndBinaryAssets() {
        assertEquals("text/html; charset=utf-8", MimeTypes.forPath("index.html"))
        assertEquals("text/css; charset=utf-8", MimeTypes.forPath("/styles/main.CSS?v=2"))
        assertEquals("application/javascript; charset=utf-8", MimeTypes.forPath("app.mjs"))
        assertEquals("application/json; charset=utf-8", MimeTypes.forPath("app.js.map"))
        assertEquals("image/svg+xml; charset=utf-8", MimeTypes.forPath("logo.svg"))
        assertEquals("image/webp", MimeTypes.forPath("hero.webp"))
        assertEquals("font/woff2", MimeTypes.forPath("font.woff2"))
        assertEquals("application/wasm", MimeTypes.forPath("mod.wasm"))
        assertEquals(MimeTypes.FALLBACK, MimeTypes.forPath("archive.unknownext"))
        assertTrue(MimeTypes.isHtml("sub/page.HTM"))
        assertFalse(MimeTypes.isHtml("app.js"))
    }

    @Test
    fun rangeParserHandlesValidSuffixMultiAndInvalid() {
        assertEquals(RangeResult.None, RangeParser.parse(null, 100))
        assertEquals(RangeResult.Single(0, 9), RangeParser.parse("bytes=0-9", 100))
        assertEquals(RangeResult.Single(50, 99), RangeParser.parse("bytes=50-", 100))
        assertEquals(RangeResult.Single(80, 99), RangeParser.parse("bytes=-20", 100))
        assertEquals(RangeResult.Single(0, 99), RangeParser.parse("bytes=0-999", 100))
        assertEquals(RangeResult.MultiRange, RangeParser.parse("bytes=0-5, 10-15", 100))
        assertEquals(RangeResult.Unsatisfiable, RangeParser.parse("bytes=100-110", 100))
        assertEquals(RangeResult.Unsatisfiable, RangeParser.parse("bytes=20-10", 100))
        assertEquals(RangeResult.Unsatisfiable, RangeParser.parse("bytes=-0", 100))
        assertEquals(RangeResult.Unsatisfiable, RangeParser.parse("bytes=0-1", 0))
    }

    @Test
    fun clientScriptInjectorPlacesTagInHeadOrBeforeClosingBodyAndIsIdempotent() {
        val withHead = "<html><head><title>App</title><script src=\"app.js\"></script></head><body><h1>Hi</h1></body></html>"
        val injectedHead = ClientScriptInjector.inject(withHead)
        assertTrue(injectedHead.contains("<head>${ClientScriptInjector.SCRIPT_TAG}<title>"))
        assertEquals(injectedHead, ClientScriptInjector.inject(injectedHead))

        val html = "<html><body><h1>Hi</h1></BODY></html>"
        val injected = ClientScriptInjector.inject(html)
        assertTrue(injected.contains("${ClientScriptInjector.SCRIPT_TAG}</BODY>"))
        assertEquals(injected, ClientScriptInjector.inject(injected))

        val fragment = "<div>no body tag</div>"
        assertTrue(ClientScriptInjector.inject(fragment).endsWith(ClientScriptInjector.SCRIPT_TAG))
    }

    @Test
    fun fileChangeClassifierDistinguishesCssHotSwapReloadAndIgnored() {
        val sheets = setOf("/styles/main.css")
        val cssMatch = FileChangeClassifier.classify("styles/main.css", sheets)
        assertTrue(cssMatch is ReloadAction.CssHotSwap)
        assertEquals("/styles/main.css", (cssMatch as ReloadAction.CssHotSwap).href)
        assertEquals(FileChangeClassifier.DEBOUNCE_CSS_MS, FileChangeClassifier.debounceMsFor(cssMatch))

        val unlinkedCss = FileChangeClassifier.classify("styles/other.css", sheets)
        assertTrue(unlinkedCss is ReloadAction.FullReload)

        val jsEdit = FileChangeClassifier.classify("src/app.js", sheets)
        assertEquals(ReloadAction.FullReload("src/app.js", "js"), jsEdit)
        assertEquals(FileChangeClassifier.DEBOUNCE_RELOAD_MS, FileChangeClassifier.debounceMsFor(jsEdit))

        assertEquals(ReloadAction.None, FileChangeClassifier.classify(".git/HEAD", sheets))
        assertEquals(ReloadAction.None, FileChangeClassifier.classify("Main.java", sheets))
        assertEquals(ReloadAction.None, FileChangeClassifier.classify("script.py", sheets))
    }

    @Test
    fun protocolDecodesClientMessagesAndExtractsProjectPaths() {
        val console = PreviewProtocol.decodeClient("""{"type":"console","level":"warn","args":["hello","42"],"ts":123}""")
        assertTrue(console is ClientMessage.Console)
        assertEquals(ConsoleLevel.WARN, (console as ClientMessage.Console).level)
        assertEquals(listOf("hello", "42"), console.args)

        val err = PreviewProtocol.decodeClient("""{"type":"error","message":"Boom","source":"http://localhost:8080/js/app.js?v=1","line":14,"col":3}""")
        assertTrue(err is ClientMessage.RuntimeError)
        assertEquals("js/app.js", PreviewProtocol.extractProjectPath((err as ClientMessage.RuntimeError).source))
        assertEquals(14, err.line)

        val net = PreviewProtocol.decodeClient("""{"type":"network","method":"POST","url":"/api/save","status":500}""")
        assertTrue(net is ClientMessage.NetworkFailure)
        assertEquals(500, (net as ClientMessage.NetworkFailure).status)

        val evalRes = PreviewProtocol.decodeClient("""{"type":"evalResult","id":7,"ok":true,"value":"4"}""")
        assertTrue(evalRes is ClientMessage.EvalResult)
        assertEquals("4", (evalRes as ClientMessage.EvalResult).value)

        assertNull(PreviewProtocol.extractProjectPath("http://localhost:8080/__preview/client.js"))
        assertTrue(PreviewProtocol.encodeReload("app.js", "js").contains("\"type\":\"reload\""))
    }

    @Test
    fun qrCodeGeneratorMatchesIsoFormatBitsAndFinderPatterns() {
        // ISO/IEC 18004 standard format string for ECC-L (01), mask 0 (000) is 111011111000100 (0x77C4).
        assertEquals(0x77C4, QrCodeGenerator.formatBitsForEccL(0))

        val url = "http://192.168.1.42:8080/index.html"
        val qr = QrCodeGenerator.generate(url)
        assertEquals(29, qr.size) // 33 bytes -> Version 3 (29x29)
        // Top-left, top-right, bottom-left finder centers are dark.
        assertTrue(qr.get(3, 3))
        assertTrue(qr.get(qr.size - 4, 3))
        assertTrue(qr.get(3, qr.size - 4))
        // Mandatory dark module at (8, size - 8).
        assertTrue(qr.get(8, qr.size - 8))
        // Timing pattern alternating on row 6.
        assertTrue(qr.get(8, 6))
        assertFalse(qr.get(9, 6))

        // Reed-Solomon check: dividing (data || remainder) by generator yields zero remainder.
        val gen = QrCodeGenerator.rsGeneratorPoly(10)
        val payload = byteArrayOf(0x40, 0x12, 0x34, 0x56, 0x78)
        val rem = QrCodeGenerator.rsComputeRemainder(payload, gen)
        val combined = payload + rem
        val check = QrCodeGenerator.rsComputeRemainder(combined, gen)
        assertTrue(check.all { it == 0.toByte() })

        assertNotNull(QrCodeGenerator.generate("http://10.0.0.1:8080/"))
    }

    @Test
    fun webSocketAcceptMatchesRfc6455Vector() {
        assertEquals(
            "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
            PreviewServer.computeWebSocketAccept("dGhlIHNhbXBsZSBub25jZQ=="),
        )
    }
}
