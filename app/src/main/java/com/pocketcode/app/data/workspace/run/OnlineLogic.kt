package com.pocketcode.app.data.workspace.run

import java.net.URI
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** One supported online language and its Judge0 language id. */
data class OnlineLanguage(val extension: String, val languageId: Int, val name: String)

/** Result returned by a Judge0-compatible submission. */
sealed interface OnlineOutcome {
    /** The program ran (Judge0 status 3/4). Output has been decoded from base64. */
    data class Finished(
        val stdout: String,
        val stderr: String,
        val compileOutput: String,
        val statusId: Int,
        val statusDescription: String,
        val exitCode: Int,
    ) : OnlineOutcome

    /** Submission failed to compile/run or the response was unusable. */
    data class Failed(
        val message: String,
        val stderr: String = "",
        val compileOutput: String = "",
        val exitCode: Int? = null,
    ) : OnlineOutcome
}

/** Standard Base64 codec (java.util.Base64 is only available on API 26+). */
object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE = IntArray(128) { -1 }.also { table ->
        for (i in ALPHABET.indices) table[ALPHABET[i].code] = i
    }

    fun encode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val has1 = i + 1 < bytes.size
            val has2 = i + 2 < bytes.size
            val b1 = if (has1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) bytes[i + 2].toInt() and 0xFF else 0
            out.append(ALPHABET[b0 ushr 2])
            out.append(ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (has1) {
                out.append(ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            } else {
                out.append('=')
            }
            if (has2) {
                out.append(ALPHABET[b2 and 0x3F])
            } else {
                out.append('=')
            }
            i += 3
        }
        return out.toString()
    }

    fun encode(text: String): String = encode(text.toByteArray(Charsets.UTF_8))

    fun decode(text: String): ByteArray? {
        val cleaned = StringBuilder(text.length)
        for (ch in text) {
            if (ch.isWhitespace()) continue
            cleaned.append(ch)
        }
        if (cleaned.isEmpty()) return ByteArray(0)
        val len = cleaned.length
        if (len % 4 == 1) return null
        val out = java.io.ByteArrayOutputStream(len / 4 * 3)
        var i = 0
        while (i < len) {
            val c0 = cleaned[i]
            val c1 = if (i + 1 < len) cleaned[i + 1] else '='
            val c2 = if (i + 2 < len) cleaned[i + 2] else '='
            val c3 = if (i + 3 < len) cleaned[i + 3] else '='
            val v0 = valueOf(c0) ?: return null
            val v1 = valueOf(c1) ?: return null
            val v2 = if (c2 == '=') -2 else (valueOf(c2) ?: return null)
            val v3 = if (c3 == '=') -2 else (valueOf(c3) ?: return null)
            if (v0 < 0 || v1 < 0) return null
            if (v2 == -2 && v3 != -2) return null
            out.write((v0 shl 2) or (v1 ushr 4))
            if (v2 >= 0) {
                out.write(((v1 and 0x0F) shl 4) or (v2 ushr 2))
                if (v3 >= 0) out.write(((v2 and 0x03) shl 6) or v3)
            }
            i += 4
        }
        return out.toByteArray()
    }

    private fun valueOf(ch: Char): Int? = if (ch.code < 128) DECODE[ch.code].takeIf { it >= 0 } else null

    fun decodeToStringOrRaw(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        val bytes = decode(text) ?: return text
        return bytes.toString(Charsets.UTF_8)
    }
}

/** Pure online-fallback (Judge0-compatible) mapping, validation and payload helpers. */
object OnlineLogic {
    const val CONSENT_VERSION = 1
    const val DEFAULT_ENDPOINT = "https://ce.judge0.com"
    const val ERROR_PREFIX = "Online fallback:"

    fun errorMessage(detail: String): String = "$ERROR_PREFIX $detail"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val languages: Map<String, OnlineLanguage> = linkedMapOf(
        "c" to OnlineLanguage("c", 103, "C"),
        "cpp" to OnlineLanguage("cpp", 105, "C++"),
        "cc" to OnlineLanguage("cc", 105, "C++"),
        "cxx" to OnlineLanguage("cxx", 105, "C++"),
        "java" to OnlineLanguage("java", 91, "Java"),
        "js" to OnlineLanguage("js", 102, "JavaScript"),
        "mjs" to OnlineLanguage("mjs", 102, "JavaScript"),
        "kt" to OnlineLanguage("kt", 111, "Kotlin"),
        "kts" to OnlineLanguage("kts", 111, "Kotlin"),
        "lua" to OnlineLanguage("lua", 64, "Lua"),
        "php" to OnlineLanguage("php", 98, "PHP"),
        "py" to OnlineLanguage("py", 100, "Python"),
        "rs" to OnlineLanguage("rs", 108, "Rust"),
        "go" to OnlineLanguage("go", 107, "Go"),
        "sql" to OnlineLanguage("sql", 82, "SQL"),
        "cs" to OnlineLanguage("cs", 51, "C#"),
    )

    val supportedExtensions: Set<String> get() = languages.keys

    fun languageForExtension(ext: String): OnlineLanguage? =
        languages[LanguageMapping.normalizeExt(ext)]

    fun languageIdFor(ext: String): Int? = languageForExtension(ext)?.languageId

    /** Returns null when [raw] is a valid HTTPS endpoint, otherwise a user-facing error. */
    fun validateEndpoint(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "Enter an HTTPS endpoint URL."
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) return "Endpoint can't contain spaces or control characters."
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return "Enter a valid HTTPS URL, e.g. https://ce.judge0.com."
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return "Online endpoint must use HTTPS (TLS only)."
        if (uri.host.isNullOrBlank()) return "Endpoint must include a host name."
        if (!uri.userInfo.isNullOrBlank()) return "Endpoint must not include credentials; use the API key field."
        if (uri.rawQuery != null || uri.rawFragment != null) return "Endpoint must not include a query string or fragment."
        val port = uri.port
        if (port != -1 && (port <= 0 || port > 65535)) return "Endpoint port is invalid."
        return null
    }

    /** Normalizes a valid endpoint (lower-case host, no trailing slash) or returns null. */
    fun normalizeEndpoint(raw: String): String? {
        if (validateEndpoint(raw) != null) return null
        val uri = URI(raw.trim())
        val host = uri.host.lowercase()
        val portPart = if (uri.port != -1 && uri.port != 443) ":${uri.port}" else ""
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return "https://$host$portPart$path"
    }

    /** Host+port authority used to detect when consent must be re-requested. */
    fun authorityOf(endpoint: String): String {
        val normalized = normalizeEndpoint(endpoint) ?: return ""
        return normalized.substringAfter("://").substringBefore("/").lowercase()
    }

    fun hostOf(endpoint: String): String {
        val normalized = normalizeEndpoint(endpoint) ?: return ""
        return runCatching { URI(normalized).host }.getOrNull()?.lowercase().orEmpty()
    }

    fun submissionUrl(endpoint: String): String {
        val normalized = normalizeEndpoint(endpoint) ?: throw IllegalArgumentException("Invalid HTTPS endpoint")
        return "$normalized/submissions?base64_encoded=true&wait=true"
    }

    fun joinArgs(args: List<String>): String = args.joinToString(" ") { arg ->
        if (arg.isNotEmpty() && arg.all { it.isLetterOrDigit() || it in "-_./=:@%+" }) {
            arg
        } else {
            "\"" + arg.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }
    }

    /**
     * Builds the Judge0 submission JSON body. Source, stdin and command-line
     * arguments are the only user data sent.
     */
    fun buildRequestBody(
        source: String,
        languageId: Int,
        stdin: String = "",
        args: List<String> = emptyList(),
    ): String {
        val body = buildJsonObject {
            put("source_code", Base64Codec.encode(source))
            put("language_id", languageId)
            put("stdin", Base64Codec.encode(stdin))
            if (args.isNotEmpty()) put("command_line_arguments", joinArgs(args))
        }
        return json.encodeToString(JsonObject.serializer(), body)
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val element = this[key] ?: return null
        if (element is JsonNull) return null
        return (element as? JsonPrimitive)?.content
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val element = this[key] ?: return null
        if (element is JsonNull) return null
        return (element as? JsonPrimitive)?.let { runCatching { it.content.toInt() }.getOrNull() ?: it.intOrNull }
    }

    /** Parses a Judge0 response payload and maps its status to an [OnlineOutcome]. */
    fun parseResponse(body: String): OnlineOutcome {
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (_: Exception) {
            return OnlineOutcome.Failed(errorMessage("invalid response from server"))
        }
        val status = root["status"] as? JsonObject
        val statusId = status?.intOrNull("id")
        val description = status?.stringOrNull("description").orEmpty()
        val stdout = Base64Codec.decodeToStringOrRaw(root.stringOrNull("stdout"))
        val stderr = Base64Codec.decodeToStringOrRaw(root.stringOrNull("stderr"))
        val compileOutput = Base64Codec.decodeToStringOrRaw(root.stringOrNull("compile_output"))
        val message = Base64Codec.decodeToStringOrRaw(root.stringOrNull("message"))
        val exitCode = root.intOrNull("exit_code")

        if (statusId == null) {
            return OnlineOutcome.Failed(
                message = errorMessage("server response did not include a status"),
                stderr = stderr,
                compileOutput = compileOutput,
            )
        }
        return when (statusId) {
            3, 4 -> OnlineOutcome.Finished(
                stdout = stdout,
                stderr = stderr,
                compileOutput = compileOutput,
                statusId = statusId,
                statusDescription = description,
                exitCode = exitCode ?: 0,
            )
            5 -> OnlineOutcome.Failed(
                message = errorMessage("time limit exceeded on the online runner"),
                stderr = stderr.ifBlank { message },
                compileOutput = compileOutput,
                exitCode = 124,
            )
            6 -> OnlineOutcome.Failed(
                message = errorMessage("compilation error"),
                stderr = stderr,
                compileOutput = compileOutput,
                exitCode = 1,
            )
            in 7..12 -> OnlineOutcome.Failed(
                message = errorMessage("runtime error on the online runner (${description.ifBlank { "status $statusId" }})"),
                stderr = stderr.ifBlank { message },
                compileOutput = compileOutput,
                exitCode = exitCode?.takeIf { it > 0 } ?: 1,
            )
            13 -> OnlineOutcome.Failed(
                message = errorMessage("execution server reported an internal error (status 13)"),
                stderr = stderr.ifBlank { message },
                compileOutput = compileOutput,
                exitCode = 1,
            )
            14 -> OnlineOutcome.Failed(
                message = errorMessage("executable format error (status 14)"),
                stderr = stderr.ifBlank { message },
                compileOutput = compileOutput,
                exitCode = 1,
            )
            1, 2 -> OnlineOutcome.Failed(
                message = errorMessage("submission did not finish (status $statusId ${description})".trim()),
                stderr = stderr,
                compileOutput = compileOutput,
                exitCode = 1,
            )
            else -> OnlineOutcome.Failed(
                message = errorMessage("unexpected execution status $statusId ${description}".trim()),
                stderr = stderr.ifBlank { message },
                compileOutput = compileOutput,
                exitCode = 1,
            )
        }
    }
}
