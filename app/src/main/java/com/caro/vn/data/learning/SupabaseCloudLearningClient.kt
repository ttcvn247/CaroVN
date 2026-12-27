package com.caro.vn.data.learning

import com.caro.vn.domain.ai.InMemoryExperienceBook
import com.caro.vn.domain.model.Cell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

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
}
