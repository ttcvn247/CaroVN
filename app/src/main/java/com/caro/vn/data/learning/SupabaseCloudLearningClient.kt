package com.caro.vn.data.learning

import com.caro.vn.domain.ai.InMemoryExperienceBook
import com.caro.vn.domain.model.Cell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Cấu hình kết nối Supabase PostgREST cho pipeline Tự học Toàn cầu (Global Learning).
 * Điền projectUrl (vd: "https://xxxx.supabase.co") và anonKey từ Supabase Dashboard -> Project Settings -> API.
 * Khi để trống, app tự động vận hành ở chế độ offline-only mà không lỗi.
 */
data class SupabaseLearningConfig(
    val projectUrl: String = "",
    val anonKey: String = "",
    val appVersion: String = "1.0"
) {
    val isConfigured: Boolean
        get() = projectUrl.isNotBlank() && anonKey.isNotBlank()
}

/**
 * Client thuần Kotlin (zero external SDK bloat) đồng bộ dữ liệu ván đấu & Global Verified Book với Supabase.
 * Luôn chạy nền trên [Dispatchers.IO].
 */
class SupabaseCloudLearningClient(
    private val config: SupabaseLearningConfig = SupabaseLearningConfig()
) {
    private val baseRestUrl: String
        get() = config.projectUrl.trimEnd('/').removeSuffix("/rest/v1") + "/rest/v1"

    suspend fun uploadPendingMatches(store: MatchTelemetryStore): Int = withContext(Dispatchers.IO) {
        if (!config.isConfigured) return@withContext 0
        val pendingLines = store.readPendingMatchLines()
        if (pendingLines.isEmpty()) return@withContext 0

        val payloadArray = JSONArray()
        for (line in pendingLines) {
            runCatching {
                val raw = JSONObject(line)
                val row = JSONObject().apply {
                    put("board_size", raw.getInt("size"))
                    put("block_two_ends_no_win", raw.getBoolean("vnRule"))
                    put("difficulty", raw.getString("diff"))
                    put("ai_player", raw.getString("ai"))
                    put("winner", raw.getString("winner"))
                    put("moves", raw.getJSONArray("moves"))
                    put("app_version", config.appVersion)
                }
                payloadArray.put(row)
            }
        }
        if (payloadArray.length() == 0) return@withContext 0

        val endpoint = "$baseRestUrl/match_telemetry"
        val uploaded = runCatching {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 8_000
                doOutput = true
                setRequestProperty("apikey", config.anonKey)
                if (config.anonKey.startsWith("eyJ")) {
                    setRequestProperty("Authorization", "Bearer ${config.anonKey}")
                }
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Prefer", "return=minimal")
            }
            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payloadArray.toString())
                }
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)

        if (uploaded) {
            store.clearPendingMatches()
            payloadArray.length()
        } else {
            0
        }
    }

    /**
     * Tải Global Verified Book mới nhất từ Supabase cho cấu hình bàn cờ hiện tại
     * và nạp trực tiếp vào [book] + lưu cache offline trên máy.
     */
    suspend fun syncGlobalBook(
        boardSize: Int,
        blockTwoEndsNoWin: Boolean,
        book: InMemoryExperienceBook,
        store: MatchTelemetryStore
    ): Int = withContext(Dispatchers.IO) {
        if (!config.isConfigured) return@withContext 0

        val endpoint = "$baseRestUrl/global_experience_book" +
            "?board_size=eq.$boardSize" +
            "&block_two_ends_no_win=eq.$blockTwoEndsNoWin" +
            "&select=zobrist_hash,best_row,best_col" +
            "&limit=2000"

        val responseText = runCatching {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("apikey", config.anonKey)
                if (config.anonKey.startsWith("eyJ")) {
                    setRequestProperty("Authorization", "Bearer ${config.anonKey}")
                }
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull() ?: return@withContext 0

        var importedCount = 0
        val cacheBuilder = StringBuilder()
        runCatching {
            val array = JSONArray(responseText)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val hash = obj.getLong("zobrist_hash")
                val row = obj.getInt("best_row")
                val col = obj.getInt("best_col")
                if (row in 0 until boardSize && col in 0 until boardSize) {
                    book.putVerifiedBestMove(hash, Cell(row, col))
                    cacheBuilder.append(hash).append('|').append(row).append('|').append(col).append('\n')
                    importedCount++
                }
            }
        }

        if (importedCount > 0) {
            store.saveVerifiedCloudBook(cacheBuilder.toString())
        }
        importedCount
    }

    /**
     * Kiểm tra bảng `ai_model_releases` trên Supabase; nếu có bản `.tflite` mới hơn máy hiện tại,
     * tự tải về (hỗ trợ redirect từ GitHub Releases), kiểm tra chữ ký SHA-256 và nạp nóng vào LiteRT.
     */
    suspend fun syncActiveNeuralModel(
        boardSize: Int,
        store: MatchTelemetryStore,
        onModelReady: (File, String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (!config.isConfigured) return@withContext false

        val endpoint = "$baseRestUrl/ai_model_releases" +
            "?board_size=eq.$boardSize" +
            "&is_active=eq.true" +
            "&select=version,download_url,sha256" +
            "&order=created_at.desc&limit=1"

        val responseText = runCatching {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("apikey", config.anonKey)
                if (config.anonKey.startsWith("eyJ")) {
                    setRequestProperty("Authorization", "Bearer ${config.anonKey}")
                }
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull() ?: return@withContext false

        val release = runCatching {
            val arr = JSONArray(responseText)
            if (arr.length() == 0) null else arr.getJSONObject(0)
        }.getOrNull() ?: return@withContext false

        val remoteVersion = release.optString("version", "")
        val downloadUrl = release.optString("download_url", "")
        val expectedSha256 = release.optString("sha256", "").lowercase()
        if (remoteVersion.isBlank() || downloadUrl.isBlank()) return@withContext false

        val localFile = store.getActiveModelFile()
        if (store.getActiveModelVersion() == remoteVersion && localFile.exists() && localFile.length() > 0L) {
            return@withContext false
        }

        val tempFile = store.getTempModelFile()
        val downloaded = runCatching {
            var currentUrl = downloadUrl
            var finalConn: HttpURLConnection? = null
            for (hop in 0 until 6) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 45_000
                    setRequestProperty("User-Agent", "CaroVN-Android/1.0")
                    setRequestProperty("Accept", "application/octet-stream")
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) return@runCatching false
                    currentUrl = URL(URL(currentUrl), location).toString()
                } else {
                    finalConn = conn
                    break
                }
            }
            val conn = finalConn ?: return@runCatching false
            try {
                if (conn.responseCode !in 200..299) return@runCatching false
                val digest = MessageDigest.getInstance("SHA-256")
                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (expectedSha256.isNotBlank()) {
                    val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                    if (actualSha256 != expectedSha256) {
                        tempFile.delete()
                        return@runCatching false
                    }
                }
                true
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)

        if (!downloaded) {
            tempFile.delete()
            return@withContext false
        }

        if (localFile.exists()) localFile.delete()
        val renamed = tempFile.renameTo(localFile)
        if (renamed) {
            store.saveActiveModelVersion(remoteVersion)
            onModelReady(localFile, remoteVersion)
            true
        } else {
            tempFile.delete()
            false
        }
    }
}
