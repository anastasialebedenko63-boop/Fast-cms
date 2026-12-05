package ru.fastcms.app

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object ApiClient {

    data class ApiResult(
        val ok: Boolean,
        val code: Int,
        val json: JSONObject?,
        val rawBody: String,
        val errorMessage: String = "",
        val headers: Map<String, String> = emptyMap()
    )

    private fun buildConnection(urlString: String, method: String, session: SessionManager): HttpURLConnection {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 15000
            doInput = true
            useCaches = false
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("User-Agent", "FastCmsAndroidApp/1.0")
            setRequestProperty("X-Requested-With", "XMLHttpRequest")
            setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate")
            setRequestProperty("Pragma", "no-cache")

            val cookies = session.getCookiesHeader()
            if (cookies.isNotEmpty()) {
                setRequestProperty("Cookie", cookies)
            }

            val token = session.getAuthToken()
            if (token.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("X-Auth-Token", token)
            }
        }
        return conn
    }

    private fun readResponse(conn: HttpURLConnection): ApiResult {
        val code = conn.responseCode
        val respHeaders = mutableMapOf<String, String>()
        conn.headerFields?.forEach { (k, v) ->
            if (k != null && !v.isNullOrEmpty()) {
                respHeaders[k.lowercase()] = v.joinToString("; ")
            }
        }

        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = if (stream != null) {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } else {
            ""
        }

        val parsedJson = try {
            val trimmed = body.trim()
            if (trimmed.startsWith("{")) JSONObject(trimmed) else null
        } catch (_: Exception) {
            null
        }

        val ok = code in 200..299 && (parsedJson?.optBoolean("ok", true) ?: true)
        val err = parsedJson?.optString("error", parsedJson.optString("message", "")) ?: ""
        return ApiResult(
            ok = ok,
            code = code,
            json = parsedJson,
            rawBody = body,
            errorMessage = if (!ok && err.isBlank()) "HTTP $code" else err,
            headers = respHeaders
        )
    }

    fun get(urlString: String, session: SessionManager): ApiResult {
        return try {
            val conn = buildConnection(urlString, "GET", session)
            val result = readResponse(conn)
            conn.disconnect()
            result
        } catch (e: Exception) {
            ApiResult(false, -1, null, "", e.message ?: "Ошибка сети")
        }
    }

    fun postForm(urlString: String, params: Map<String, String>, session: SessionManager): ApiResult {
        return try {
            val conn = buildConnection(urlString, "POST", session).apply {
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            }
            val payload = params.entries.joinToString("&") { (k, v) ->
                URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload)
                writer.flush()
            }
            val result = readResponse(conn)
            conn.disconnect()
            result
        } catch (e: Exception) {
            ApiResult(false, -1, null, "", e.message ?: "Ошибка сети")
        }
    }
}
