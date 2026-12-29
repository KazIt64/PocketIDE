package com.pocketcode.app.data.workspace.run

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineLogicTest {

    @Test
    fun base64CodecMatchesJvmCodec() {
        val samples = listOf("", "a", "ab", "abc", "abcd", "hello\nworld", "π≈3.14 ✓", "\u0000\u00ff")
        for (sample in samples) {
            val bytes = sample.toByteArray(Charsets.UTF_8)
            val expected = Base64.getEncoder().encodeToString(bytes)
            assertEquals(expected, Base64Codec.encode(bytes))
            assertEquals(expected, Base64Codec.encode(sample))
            assertTrue(Base64Codec.decode(expected)!!.contentEquals(bytes))
            assertEquals(sample, Base64Codec.decodeToStringOrRaw(expected))
        }
        val long = ByteArray(256) { it.toByte() }
        assertEquals(Base64.getEncoder().encodeToString(long), Base64Codec.encode(long))
        assertTrue(Base64Codec.decode(Base64Codec.encode(long))!!.contentEquals(long))
        assertEquals("", Base64Codec.encode(ByteArray(0)))
        assertTrue(Base64Codec.decode("  ")!!.isEmpty())
        assertEquals("aGVsbG8=", Base64Codec.encode("hello"))
    }

    @Test
    fun base64DecodeRejectsMalformedInput() {
        assertNull(Base64Codec.decode("A"))
        assertNull(Base64Codec.decode("!!!!"))
        assertNull(Base64Codec.decode("YQ==="))
        assertNull(Base64Codec.decode("===="))
        assertNull(Base64Codec.decode("Y==="))
        // Unpadded base64 is accepted.
        assertTrue(Base64Codec.decode("YQ")!!.contentEquals("a".toByteArray()))
        assertTrue(Base64Codec.decode("YWI")!!.contentEquals("ab".toByteArray()))
    }

    @Test
    fun requestBodyEncodesSourceStdinLanguageAndArgs() {
        val source = "print(\"hi ✓\")\n"
        val stdin = "first\nsecond\n"
        val body = OnlineLogic.buildRequestBody(
            source = source,
            languageId = 100,
            stdin = stdin,
            args = listOf("one", "two words", "a\"b", ""),
        )
        val obj = Json.parseToJsonElement(body).jsonObject
        assertEquals(100, obj["language_id"]!!.jsonPrimitive.content.toInt())
        assertEquals(Base64Codec.encode(source), obj["source_code"]!!.jsonPrimitive.content)
        assertEquals(Base64Codec.encode(stdin), obj["stdin"]!!.jsonPrimitive.content)
        assertEquals(
            "one \"two words\" \"a\\\"b\" \"\"",
            obj["command_line_arguments"]!!.jsonPrimitive.content,
        )
        assertEquals(source, Base64Codec.decodeToStringOrRaw(obj["source_code"]!!.jsonPrimitive.content))

        val withoutArgs = Json.parseToJsonElement(
            OnlineLogic.buildRequestBody("x", 71),
        ).jsonObject
        assertFalse("command_line_arguments" in withoutArgs)
        assertEquals("", Base64Codec.decodeToStringOrRaw(withoutArgs["stdin"]!!.jsonPrimitive.content))
    }

    @Test
    fun endpointValidationEnforcesHttpsAndShape() {
        assertNull(OnlineLogic.validateEndpoint("https://ce.judge0.com"))
        assertNull(OnlineLogic.validateEndpoint("  https://example.com:8443/api/  "))
        assertNotNull(OnlineLogic.validateEndpoint(""))
        assertNotNull(OnlineLogic.validateEndpoint("http://ce.judge0.com"))
        assertNotNull(OnlineLogic.validateEndpoint("ftp://example.com"))
        assertNotNull(OnlineLogic.validateEndpoint("https://"))
        assertNotNull(OnlineLogic.validateEndpoint("https://user:pass@example.com"))
        assertNotNull(OnlineLogic.validateEndpoint("https://example.com?x=1"))
        assertNotNull(OnlineLogic.validateEndpoint("https://example.com/#frag"))
        assertNotNull(OnlineLogic.validateEndpoint("https://example.com/a b"))
        assertNotNull(OnlineLogic.validateEndpoint("https://example.com:99999"))
        assertNotNull(OnlineLogic.validateEndpoint("not a url"))
    }

    @Test
    fun endpointNormalizationAndUrls() {
        assertEquals(
            "https://ce.judge0.com",
            OnlineLogic.normalizeEndpoint("HTTPS://CE.Judge0.com:443/"),
        )
        assertEquals(
            "https://example.com:8443/api",
            OnlineLogic.normalizeEndpoint("https://example.com:8443/api/"),
        )
        assertNull(OnlineLogic.normalizeEndpoint("http://example.com"))
        assertEquals("example.com:8443", OnlineLogic.authorityOf("https://example.com:8443/api"))
        assertEquals("ce.judge0.com", OnlineLogic.hostOf("https://ce.judge0.com/"))
        assertEquals("", OnlineLogic.hostOf("http://ce.judge0.com"))
        assertEquals(
            "https://ce.judge0.com/submissions?base64_encoded=true&wait=true",
            OnlineLogic.submissionUrl("https://ce.judge0.com/"),
        )
    }

    @Test
    fun extensionMappingNormalizesCase() {
        assertEquals(103, OnlineLogic.languageIdFor("C"))
        assertEquals(105, OnlineLogic.languageIdFor("src/main.cpp"))
        assertEquals(111, OnlineLogic.languageForExtension("kts")?.languageId)
        assertNull(OnlineLogic.languageIdFor("rb"))
        assertTrue("c" in OnlineLogic.supportedExtensions)
        assertFalse("rb" in OnlineLogic.supportedExtensions)
    }

    @Test
    fun parseResponseAcceptedWithBase64Output() {
        val body = """
            {
              "stdout": "${Base64Codec.encode("hello\n")}",
              "stderr": "${Base64Codec.encode("warn\n")}",
              "compile_output": "${Base64Codec.encode("warning: unused")}",
              "status": {"id": 3, "description": "Accepted"},
              "exit_code": 0
            }
        """.trimIndent()
        val outcome = OnlineLogic.parseResponse(body) as OnlineOutcome.Finished
        assertEquals("hello\n", outcome.stdout)
        assertEquals("warn\n", outcome.stderr)
        assertEquals("warning: unused", outcome.compileOutput)
        assertEquals(3, outcome.statusId)
        assertEquals(0, outcome.exitCode)

        val minimal = OnlineLogic.parseResponse(
            """{"status":{"id":4,"description":"Wrong Answer"}}""",
        ) as OnlineOutcome.Finished
        assertEquals("", minimal.stdout)
        assertEquals(0, minimal.exitCode)
    }

    @Test
    fun parseResponseMapsFailures() {
        fun payload(status: Int, description: String, extra: String = ""): String =
            """{"status":{"id":$status,"description":"$description"},"stdout":null,"stderr":"${
                Base64Codec.encode("boom")
            }","compile_output":null,"message":null,"exit_code":null$extra}"""

        val compile = OnlineLogic.parseResponse(payload(6, "Compilation Error")) as OnlineOutcome.Failed
        assertEquals("boom", compile.stderr)
        assertTrue(compile.message.contains("compilation error"))
        assertTrue(compile.message.startsWith(OnlineLogic.ERROR_PREFIX))
        assertEquals(1, compile.exitCode)

        val time = OnlineLogic.parseResponse(payload(5, "Time Limit Exceeded")) as OnlineOutcome.Failed
        assertEquals(124, time.exitCode)
        assertTrue(time.message.contains("time limit"))

        val runtime = OnlineLogic.parseResponse(payload(11, "Runtime Error (NZEC)")) as OnlineOutcome.Failed
        assertTrue(runtime.message.contains("runtime error"))
        assertEquals(1, runtime.exitCode)

        val internal = OnlineLogic.parseResponse(payload(13, "Internal Error")) as OnlineOutcome.Failed
        assertTrue(internal.message.contains("internal error"))

        val unfinished = OnlineLogic.parseResponse(payload(2, "Processing")) as OnlineOutcome.Failed
        assertTrue(unfinished.message.contains("did not finish"))

        val noStatus = OnlineLogic.parseResponse("""{"stdout":"aGk="}""") as OnlineOutcome.Failed
        assertTrue(noStatus.message.contains("did not include a status"))

        val malformed = OnlineLogic.parseResponse("<html>bad gateway</html>") as OnlineOutcome.Failed
        assertTrue(malformed.message.contains("invalid response"))
    }
}
