package com.pocketcode.app.preview

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

enum class ConsoleLevel(val label: String) {
    LOG("Log"),
    INFO("Info"),
    WARN("Warn"),
    ERROR("Error"),
    DEBUG("Debug"),
    RESULT("Eval"),
}

data class PreviewConsoleEntry(
    val id: Long,
    val level: ConsoleLevel,
    val message: String,
    val source: String? = null,
    val line: Int? = null,
    val col: Int? = null,
    val stack: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

/** Parsed inbound message from the injected browser live-reload / console client. */
sealed interface ClientMessage {
    data class Ready(val url: String, val stylesheets: List<String>) : ClientMessage
    data class Stylesheets(val stylesheets: List<String>) : ClientMessage
    data class Console(val level: ConsoleLevel, val args: List<String>, val ts: Long) : ClientMessage
    data class RuntimeError(
        val message: String,
        val source: String?,
        val line: Int?,
        val col: Int?,
        val stack: String?,
        val ts: Long,
    ) : ClientMessage
    data class UnhandledRejection(val reason: String, val stack: String?, val ts: Long) : ClientMessage
    data class NetworkFailure(
        val method: String,
        val url: String,
        val status: Int?,
        val error: String?,
        val ts: Long,
    ) : ClientMessage
    data class EvalResult(val id: Long, val ok: Boolean, val value: String, val ts: Long) : ClientMessage
}

@Serializable
private data class OutHello(val type: String = "hello", val session: String)

@Serializable
private data class OutReload(val type: String = "reload", val path: String, val reason: String)

@Serializable
private data class OutCss(val type: String = "css", val path: String, val href: String)

@Serializable
private data class OutEval(val type: String = "eval", val id: Long, val code: String)

@Serializable
private data class OutOverlayClear(val type: String = "overlay:clear")

/** Pure JSON codec for Live Preview server <-> browser WebSocket messages. */
object PreviewProtocol {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeHello(session: String): String = json.encodeToString(OutHello.serializer(), OutHello(session = session))
    fun encodeReload(path: String, reason: String): String = json.encodeToString(OutReload.serializer(), OutReload(path = path, reason = reason))
    fun encodeCss(path: String, href: String): String = json.encodeToString(OutCss.serializer(), OutCss(path = path, href = href))
    fun encodeEval(id: Long, code: String): String = json.encodeToString(OutEval.serializer(), OutEval(id = id, code = code))
    fun encodeOverlayClear(): String = json.encodeToString(OutOverlayClear.serializer(), OutOverlayClear())

    fun decodeClient(raw: String): ClientMessage? {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val type = obj.str("type") ?: return null
        val ts = obj.long("ts") ?: System.currentTimeMillis()
        return when (type) {
            "ready" -> ClientMessage.Ready(
                url = obj.str("url").orEmpty(),
                stylesheets = obj.strList("stylesheets"),
            )
            "stylesheets" -> ClientMessage.Stylesheets(obj.strList("stylesheets"))
            "console" -> {
                val level = when (obj.str("level")?.lowercase()) {
                    "info" -> ConsoleLevel.INFO
                    "warn", "warning" -> ConsoleLevel.WARN
                    "error" -> ConsoleLevel.ERROR
                    "debug" -> ConsoleLevel.DEBUG
                    else -> ConsoleLevel.LOG
                }
                ClientMessage.Console(level = level, args = obj.strList("args"), ts = ts)
            }
            "error" -> ClientMessage.RuntimeError(
                message = obj.str("message").orEmpty().ifBlank { "Script error" },
                source = obj.str("source")?.takeIf { it.isNotBlank() },
                line = obj.int("line")?.takeIf { it > 0 },
                col = obj.int("col")?.takeIf { it > 0 },
                stack = obj.str("stack")?.takeIf { it.isNotBlank() },
                ts = ts,
            )
            "rejection" -> ClientMessage.UnhandledRejection(
                reason = obj.str("reason").orEmpty().ifBlank { "Unhandled promise rejection" },
                stack = obj.str("stack")?.takeIf { it.isNotBlank() },
                ts = ts,
            )
            "network" -> ClientMessage.NetworkFailure(
                method = obj.str("method").orEmpty().ifBlank { "GET" },
                url = obj.str("url").orEmpty(),
                status = obj.int("status"),
                error = obj.str("error")?.takeIf { it.isNotBlank() },
                ts = ts,
            )
            "evalResult" -> ClientMessage.EvalResult(
                id = obj.long("id") ?: 0L,
                ok = obj.bool("ok") ?: false,
                value = obj.str("value").orEmpty(),
                ts = ts,
            )
            else -> null
        }
    }

    /** Extracts a project-relative path from a browser source URL like `http://localhost:8080/js/app.js?v=1`. */
    fun extractProjectPath(sourceUrl: String?): String? {
        val raw = sourceUrl?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val withoutScheme = when {
            raw.startsWith("http://", ignoreCase = true) -> raw.substringAfter("://").substringAfter('/', "")
            raw.startsWith("https://", ignoreCase = true) -> raw.substringAfter("://").substringAfter('/', "")
            else -> raw.trimStart('/')
        }
        val clean = withoutScheme.substringBefore('?').substringBefore('#').trimStart('/')
        if (clean.isEmpty() || clean.startsWith("__preview/")) return null
        return clean
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.strList(key: String): List<String> {
        val arr = this[key] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    }
}
