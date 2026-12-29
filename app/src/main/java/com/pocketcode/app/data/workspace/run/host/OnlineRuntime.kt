package com.pocketcode.app.data.workspace.run.host

import com.pocketcode.app.BuildConfig
import com.pocketcode.app.data.workspace.run.LanguageMapping
import com.pocketcode.app.data.workspace.run.OnlineLogic
import com.pocketcode.app.data.workspace.run.OnlineOutcome
import java.io.IOException
import java.io.Reader
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Opt-in online execution fallback for Judge0-compatible HTTPS servers.
 * Consent, TLS-only endpoints and explicit options are re-checked here so the
 * engine process never uploads unless the user enabled and consented to it.
 */
class OnlineRuntime : EngineRuntime {

    @Volatile
    private var connection: HttpsURLConnection? = null

    @Volatile
    private var stopRequested = false

    override fun requestStop() {
        stopRequested = true
        runCatching { connection?.disconnect() }
    }

    override fun execute(spec: RuntimeSpec, control: EngineControl): Int {
        val enabled = spec.options["onlineEnabled"] == "true"
        val consent = spec.options["onlineConsentVersion"]?.toIntOrNull() ?: 0
        if (!enabled || consent < OnlineLogic.CONSENT_VERSION) {
            control.writeStderr(
                OnlineLogic.errorMessage(
                    "online fallback is disabled or lacks consent. Enable it in Runtimes and confirm the consent prompt.",
                ) + "\n",
            )
            return 1
        }
        val endpointRaw = spec.options["onlineEndpoint"].orEmpty().ifBlank { OnlineLogic.DEFAULT_ENDPOINT }
        val endpointError = OnlineLogic.validateEndpoint(endpointRaw)
        if (endpointError != null) {
            control.writeStderr(OnlineLogic.errorMessage(endpointError) + "\n")
            return 1
        }
        val ext = LanguageMapping.normalizeExt(spec.path)
        val language = OnlineLogic.languageForExtension(ext)
        if (language == null) {
            control.writeStderr(OnlineLogic.errorMessage(".$ext isn't supported by the online runner.") + "\n")
            return 1
        }
        val body = OnlineLogic.buildRequestBody(
            source = spec.content,
            languageId = language.languageId,
            stdin = spec.options["stdin"].orEmpty(),
            args = spec.args,
        )
        val url = runCatching { OnlineLogic.submissionUrl(endpointRaw) }.getOrNull()
        if (url == null) {
            control.writeStderr(OnlineLogic.errorMessage("invalid HTTPS endpoint.") + "\n")
            return 1
        }
        val apiKey = spec.options["onlineApiKey"].orEmpty().trim()
        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as? HttpsURLConnection)
            if (conn == null) {
                control.writeStderr(OnlineLogic.errorMessage("endpoint must use HTTPS (TLS only).") + "\n")
                return 1
            }
            conn.instanceFollowRedirects = false
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "PocketIDE/${BuildConfig.VERSION_NAME}")
            if (apiKey.isNotEmpty()) conn.setRequestProperty("X-Auth-Token", apiKey)
            connection = conn
            if (stopRequested || control.isStopRequested) return 130
            conn.outputStream.use { out -> out.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (stopRequested || control.isStopRequested) return 130
            if (code !in 200..299) {
                val detail = runCatching {
                    conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { readLimited(it, 64 * 1024) }
                }.getOrNull().orEmpty()
                val reason = if (code in 300..399) {
                    "server redirected (HTTP $code); use the final endpoint URL"
                } else {
                    "server returned HTTP $code"
                }
                val line = detail.replace(Regex("\\s+"), " ").trim().take(300)
                val suffix = if (line.isEmpty()) "" else ": $line"
                control.writeStderr(OnlineLogic.errorMessage("$reason$suffix") + "\n")
                return 1
            }
            val response = conn.inputStream.bufferedReader(Charsets.UTF_8).use {
                readLimited(it, 4 * 1024 * 1024)
            }
            if (stopRequested || control.isStopRequested) return 130
            when (val outcome = OnlineLogic.parseResponse(response)) {
                is OnlineOutcome.Finished -> {
                    writeStderrBlock(control, outcome.compileOutput)
                    if (outcome.stdout.isNotEmpty()) control.writeStdout(outcome.stdout)
                    if (outcome.stderr.isNotEmpty()) control.writeStderr(outcome.stderr)
                    if (outcome.stderr.isNotEmpty() && !outcome.stderr.endsWith("\n")) {
                        control.writeStderr("\n")
                    }
                    outcome.exitCode
                }
                is OnlineOutcome.Failed -> {
                    writeStderrBlock(control, outcome.compileOutput)
                    if (outcome.stderr.isNotBlank() && outcome.stderr.trim() != outcome.message.trim()) {
                        writeStderrBlock(control, outcome.stderr)
                    }
                    control.writeStderr(outcome.message + "\n")
                    outcome.exitCode ?: 1
                }
            }
        } catch (e: IOException) {
            if (stopRequested || control.isStopRequested) {
                130
            } else {
                control.writeStderr(
                    OnlineLogic.errorMessage("network error: ${e.message ?: e.javaClass.simpleName}") + "\n",
                )
                1
            }
        } catch (e: Exception) {
            if (stopRequested || control.isStopRequested) {
                130
            } else {
                control.writeStderr(OnlineLogic.errorMessage(e.message ?: e.javaClass.simpleName) + "\n")
                1
            }
        } finally {
            connection = null
            runCatching { conn?.disconnect() }
        }
    }

    private fun readLimited(reader: Reader, limit: Int): String {
        val out = StringBuilder()
        val buf = CharArray(8192)
        while (true) {
            val n = reader.read(buf)
            if (n < 0) break
            if (out.length + n > limit) throw IOException("server response exceeded the size limit")
            out.append(buf, 0, n)
        }
        return out.toString()
    }

    private fun writeStderrBlock(control: EngineControl, text: String) {
        if (text.isEmpty()) return
        control.writeStderr(if (text.endsWith("\n")) text else "$text\n")
    }
}
