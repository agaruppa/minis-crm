package io.github.agaruppa.miniscrm.sync

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class RemoteStateDescriptor(
    val fileId: String,
    val name: String,
    val deviceId: String,
    val updatedAt: String,
    val size: Long,
)

data class RemoteFileDescriptor(
    val fileId: String,
    val path: String,
    val size: Long,
    val updatedAt: String,
)

data class RemoteListing(
    val folderName: String,
    val states: List<RemoteStateDescriptor>,
    val files: List<RemoteFileDescriptor>,
)

interface DriveSyncTransport {
    suspend fun ping(scriptUrl: String, token: String): String
    suspend fun list(scriptUrl: String, token: String): RemoteListing
    suspend fun getState(scriptUrl: String, token: String, fileId: String): String
    suspend fun putState(scriptUrl: String, token: String, deviceId: String, content: String)
    suspend fun uploadFile(scriptUrl: String, token: String, relativePath: String, mimeType: String, bytes: ByteArray)
    suspend fun downloadFile(scriptUrl: String, token: String, fileId: String): ByteArray
}

class DriveSyncClient : DriveSyncTransport {

    override suspend fun ping(scriptUrl: String, token: String): String = withContext(Dispatchers.IO) {
        val resp = postJson(
            scriptUrl,
            JSONObject()
                .put("token", token)
                .put("action", "ping"),
        )
        resp.optString("folder_name", "Google Drive")
    }

    override suspend fun list(scriptUrl: String, token: String): RemoteListing = withContext(Dispatchers.IO) {
        val resp = postJson(
            scriptUrl,
            JSONObject()
                .put("token", token)
                .put("action", "list"),
        )
        val states = ArrayList<RemoteStateDescriptor>()
        resp.optJSONArray("states")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                states += RemoteStateDescriptor(
                    fileId = o.optString("file_id", ""),
                    name = o.optString("name", ""),
                    deviceId = o.optString("device_id", ""),
                    updatedAt = o.optString("updated_at", ""),
                    size = o.optLong("size", 0L),
                )
            }
        }
        val files = ArrayList<RemoteFileDescriptor>()
        resp.optJSONArray("files")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                files += RemoteFileDescriptor(
                    fileId = o.optString("file_id", ""),
                    path = o.optString("path", "").trimStart('/'),
                    size = o.optLong("size", 0L),
                    updatedAt = o.optString("updated_at", ""),
                )
            }
        }
        RemoteListing(
            folderName = resp.optString("folder_name", ""),
            states = states,
            files = files,
        )
    }

    override suspend fun getState(scriptUrl: String, token: String, fileId: String): String =
        withContext(Dispatchers.IO) {
            val resp = postJson(
                scriptUrl,
                JSONObject()
                    .put("token", token)
                    .put("action", "get_state")
                    .put("file_id", fileId),
            )
            resp.optString("content", "")
        }

    override suspend fun putState(scriptUrl: String, token: String, deviceId: String, content: String) {
        withContext(Dispatchers.IO) {
            postJson(
                scriptUrl,
                JSONObject()
                    .put("token", token)
                    .put("action", "put_state")
                    .put("device_id", deviceId)
                    .put("content", content),
            )
        }
    }

    override suspend fun uploadFile(
        scriptUrl: String,
        token: String,
        relativePath: String,
        mimeType: String,
        bytes: ByteArray,
    ) {
        withContext(Dispatchers.IO) {
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            postJson(
                scriptUrl,
                JSONObject()
                    .put("token", token)
                    .put("action", "upload_file")
                    .put("path", relativePath)
                    .put("mime_type", mimeType.ifBlank { "application/octet-stream" })
                    .put("content_base64", b64),
            )
        }
    }

    override suspend fun downloadFile(scriptUrl: String, token: String, fileId: String): ByteArray =
        withContext(Dispatchers.IO) {
            val resp = postJson(
                scriptUrl,
                JSONObject()
                    .put("token", token)
                    .put("action", "download_file")
                    .put("file_id", fileId),
            )
            val b64 = resp.optString("content_base64", "")
            require(b64.isNotEmpty()) { "Пустой файл от Google Drive" }
            Base64.decode(b64, Base64.DEFAULT)
        }

    /**
     * Выполняет POST к Google Apps Script Web App и корректно следует за 302-редиректом
     * (script.google.com -> script.googleusercontent.com GET echo).
     */
    private fun postJson(urlStr: String, body: JSONObject): JSONObject {
        val cleanUrl = urlStr.trim()
        require(cleanUrl.startsWith("https://") || cleanUrl.startsWith("http://")) {
            "Некорректный URL скрипта Google Drive"
        }
        val payloadBytes = body.toString().toByteArray(Charsets.UTF_8)

        val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 45_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("User-Agent", "MinisCRM/1.0")
            setFixedLengthStreamingMode(payloadBytes.size)
        }

        val responseText = try {
            conn.outputStream.use { it.write(payloadBytes) }
            val code = conn.responseCode
            if (code in 301..303 || code == 307 || code == 308) {
                val location = conn.getHeaderField("Location")
                    ?: error("HTTP $code без заголовка Location")
                conn.disconnect()
                fetchRedirectGet(location)
            } else {
                val text = readStream(conn, code)
                if (code !in 200..299) {
                    error("HTTP $code: ${text.take(200)}")
                }
                text
            }
        } finally {
            conn.disconnect()
        }

        val trimmed = responseText.trim()
        if (!trimmed.startsWith("{")) {
            error("Скрипт вернул не JSON (проверьте доступ «Все / Anyone» при деплое Web App)")
        }
        val json = JSONObject(trimmed)
        if (!json.optBoolean("ok", false)) {
            error(json.optString("error", "Ошибка Google Drive sync"))
        }
        return json
    }

    private fun fetchRedirectGet(urlStr: String, depth: Int = 0): String {
        require(depth < 5) { "Слишком много редиректов при обращении к Google Drive" }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 20_000
            readTimeout = 45_000
            setRequestProperty("User-Agent", "MinisCRM/1.0")
        }
        return try {
            val code = conn.responseCode
            if (code in 301..303 || code == 307 || code == 308) {
                val next = conn.getHeaderField("Location") ?: error("HTTP $code без Location")
                conn.disconnect()
                fetchRedirectGet(next, depth + 1)
            } else {
                val text = readStream(conn, code)
                if (code !in 200..299) error("HTTP $code: ${text.take(200)}")
                text
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun readStream(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val out = ByteArrayOutputStream()
        BufferedInputStream(stream).use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
