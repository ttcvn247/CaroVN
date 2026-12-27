package com.caro.vn.tools

import com.caro.vn.domain.ai.CaroZobristHasher
import com.caro.vn.domain.ai.InMemoryExperienceBook
import com.caro.vn.domain.ai.MinimaxCaroAI
import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.rule.VietnamCaroRuleEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Robot tự học toàn cầu (Deep Loss Verifier):
 * - Chạy tự động định kỳ trên GitHub Actions (0 đồng) hoặc chạy tay khi có SUPABASE_URL + SUPABASE_SERVICE_ROLE_KEY.
 * - Dùng chính CaroZobristHasher + VietnamCaroRuleEngine + MinimaxCaroAI (ngân sách 4000ms/nước, sâu gấp 6 lần tablet)
 *   để phân tích các ván AI thua trong `match_telemetry`, tìm nước phản công tối ưu và UPSERT vào `global_experience_book`.
 * - Khi chạy Unit Test bình thường (không có env key), bài test tự động chỉ chạy phần kiểm thử offline.
 */
class DeepLossVerifierRunner {

    data class VerifiedCorrection(
        val boardSize: Int,
        val blockTwoEndsNoWin: Boolean,
        val zobristHash: Long,
        val bestMove: Cell,
        val replacedLosingMove: Cell
    )

    /**
     * Phân tích 1 ván AI thua: duyệt tối đa 3 nước bước ngoặt của AI trước khi bị chiếu bí,
     * cho AI nghĩ sâu (mặc định 4000ms/nước) kèm phạt nước đi cũ để tìm lời giải phản công chuẩn xác nhất.
     */
    fun analyzeLosingMatch(
        boardSize: Int,
        blockTwoEndsNoWin: Boolean,
        aiPlayer: Player,
        moves: List<Pair<Cell, Player>>,
        deepTimeBudgetMs: Long = 4_000L
    ): List<VerifiedCorrection> {
        if (moves.size < 6) return emptyList()

        val config = CaroRuleConfig(boardSize = boardSize, blockTwoEndsNoWin = blockTwoEndsNoWin)
        val ruleEngine = VietnamCaroRuleEngine(config)
        val hasher = CaroZobristHasher(boardSize)

        // Chọn tối đa 3 nước bước ngoặt của AI ngay trước chuỗi thua (bỏ qua 1 nước cuối đã hết cứu)
        val aiMoveIndices = moves.indices.filter { moves[it].second == aiPlayer }
        val turningPoints = aiMoveIndices.dropLast(1).takeLast(3)
        if (turningPoints.isEmpty()) return emptyList()

        val corrections = mutableListOf<VerifiedCorrection>()
        val board = Array(boardSize) { Array<Player?>(boardSize) { null } }

        for (i in moves.indices) {
            if (i in turningPoints) {
                val losingMove = moves[i].first
                val hash = hasher.computeHash(board, aiPlayer)

                // Tạo sổ tạm phạt nặng nước đã thua để Deep Verifier chủ động tìm phương án tốt hơn
                val tempBook = InMemoryExperienceBook(boardSize)
                tempBook.recordGameOutcome(boardSize, moves, aiPlayer, aiPlayer.opponent())

                val deepAi = MinimaxCaroAI(
                    config = config,
                    ruleEngine = ruleEngine,
                    experienceBook = tempBook,
                    hardTimeBudgetMs = deepTimeBudgetMs
                )
                val betterMove = deepAi.findBestMoveSync(board, aiPlayer, Difficulty.HARD)
                if (betterMove != null && betterMove != losingMove) {
                    corrections.add(
                        VerifiedCorrection(
                            boardSize = boardSize,
                            blockTwoEndsNoWin = blockTwoEndsNoWin,
                            zobristHash = hash,
                            bestMove = betterMove,
                            replacedLosingMove = losingMove
                        )
                    )
                }
            }
            val (cell, player) = moves[i]
            if (cell.row in 0 until boardSize && cell.col in 0 until boardSize) {
                board[cell.row][cell.col] = player
            }
        }

        return corrections
    }

    @Test
    fun `offline verifier finds better move for losing game`() {
        val boardSize = 15
        // Ván thua mẫu: X đi (7,5..7,9), O đi lung tung ở góc (0,0), (0,1), (0,2), (0,3)
        val moves = listOf(
            Cell(7, 5) to Player.X, Cell(0, 0) to Player.O,
            Cell(7, 6) to Player.X, Cell(0, 1) to Player.O,
            Cell(7, 7) to Player.X, Cell(0, 2) to Player.O,
            Cell(7, 8) to Player.X, Cell(0, 3) to Player.O,
            Cell(7, 9) to Player.X
        )

        val corrections = analyzeLosingMatch(
            boardSize = boardSize,
            blockTwoEndsNoWin = true,
            aiPlayer = Player.O,
            moves = moves,
            deepTimeBudgetMs = 400L
        )

        assertTrue("Verifier must find at least 1 better defensive move", corrections.isNotEmpty())
        assertTrue(
            "Verifier should suggest blocking row 7 instead of (0,2)/(0,3)",
            corrections.any { it.bestMove.row == 7 && (it.bestMove.col == 4 || it.bestMove.col == 8 || it.bestMove.col == 9) }
        )
    }

    @Test
    fun `run cloud auto-learning batch when Supabase credentials are configured`() {
        val supabaseUrl = System.getenv("SUPABASE_URL")?.trim()?.trimEnd('/')?.removeSuffix("/rest/v1") ?: ""
        val serviceRoleKey = System.getenv("SUPABASE_SERVICE_ROLE_KEY")?.trim() ?: ""

        if (supabaseUrl.isBlank() || serviceRoleKey.isBlank()) {
            println("[DeepLossVerifier] Skipped cloud sync (SUPABASE_URL / SUPABASE_SERVICE_ROLE_KEY not set).")
            return
        }

        val restBase = "$supabaseUrl/rest/v1"
        val pendingJson = httpRequest(
            method = "GET",
            url = "$restBase/match_telemetry?processed=eq.false&order=created_at.asc&limit=20" +
                "&select=id,board_size,block_two_ends_no_win,ai_player,winner,moves",
            serviceRoleKey = serviceRoleKey,
            body = null
        ) ?: error("Failed to fetch unprocessed matches from Supabase")

        val matches = parseMatchList(pendingJson)
        println("[DeepLossVerifier] Fetched ${matches.size} unprocessed match(es).")

        var totalCorrections = 0
        for (match in matches) {
            val isAiLoss = match.winner != "DRAW" && match.winner != match.aiPlayer.name
            if (isAiLoss) {
                val corrections = analyzeLosingMatch(
                    boardSize = match.boardSize,
                    blockTwoEndsNoWin = match.blockTwoEndsNoWin,
                    aiPlayer = match.aiPlayer,
                    moves = match.moves,
                    deepTimeBudgetMs = 4_000L
                )
                for (c in corrections) {
                    val payload = """
                        {
                          "board_size": ${c.boardSize},
                          "block_two_ends_no_win": ${c.blockTwoEndsNoWin},
                          "zobrist_hash": ${c.zobristHash},
                          "best_row": ${c.bestMove.row},
                          "best_col": ${c.bestMove.col},
                          "confidence": 1.0
                        }
                    """.trimIndent()
                    httpRequest(
                        method = "POST",
                        url = "$restBase/global_experience_book?on_conflict=board_size,block_two_ends_no_win,zobrist_hash",
                        serviceRoleKey = serviceRoleKey,
                        body = payload,
                        preferHeader = "resolution=merge-duplicates,return=minimal"
                    )
                    totalCorrections++
                }
            }

            // Đánh dấu ván đã xử lý xong để không duyệt lại
            httpRequest(
                method = "PATCH",
                url = "$restBase/match_telemetry?id=eq.${match.id}",
                serviceRoleKey = serviceRoleKey,
                body = """{"processed":true}""",
                preferHeader = "return=minimal"
            )
        }

        println("[DeepLossVerifier] Completed! Upserted $totalCorrections verified move(s) to global_experience_book.")
    }

    private data class RemoteMatch(
        val id: String,
        val boardSize: Int,
        val blockTwoEndsNoWin: Boolean,
        val aiPlayer: Player,
        val winner: String,
        val moves: List<Pair<Cell, Player>>
    )

    private fun parseMatchList(json: String): List<RemoteMatch> {
        val trimmed = json.trim()
        if (trimmed == "[]" || trimmed.length < 4) return emptyList()

        val result = mutableListOf<RemoteMatch>()
        val objectRegex = Regex("""\{[^{}]*"moves"\s*:\s*\[[^\]]*\][^{}]*\}""")
        for (match in objectRegex.findAll(trimmed)) {
            val obj = match.value
            val id = Regex(""""id"\s*:\s*"([^"]+)"""").find(obj)?.groupValues?.get(1) ?: continue
            val size = Regex(""""board_size"\s*:\s*(\d+)""").find(obj)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val vnRule = Regex(""""block_two_ends_no_win"\s*:\s*(true|false)""").find(obj)?.groupValues?.get(1) == "true"
            val aiStr = Regex(""""ai_player"\s*:\s*"(X|O)"""").find(obj)?.groupValues?.get(1) ?: continue
            val winner = Regex(""""winner"\s*:\s*"(X|O|DRAW)"""").find(obj)?.groupValues?.get(1) ?: continue
            val movesRaw = Regex(""""moves"\s*:\s*\[([^\]]*)\]""").find(obj)?.groupValues?.get(1) ?: continue

            val moves = Regex(""""(X|O):(\d+),(\d+)"""").findAll(movesRaw).map { m ->
                val p = if (m.groupValues[1] == "X") Player.X else Player.O
                val r = m.groupValues[2].toInt()
                val c = m.groupValues[3].toInt()
                Cell(r, c) to p
            }.toList()

            if (moves.isNotEmpty()) {
                result.add(
                    RemoteMatch(
                        id = id,
                        boardSize = size,
                        blockTwoEndsNoWin = vnRule,
                        aiPlayer = if (aiStr == "X") Player.X else Player.O,
                        winner = winner,
                        moves = moves
                    )
                )
            }
        }
        return result
    }

    private fun httpRequest(
        method: String,
        url: String,
        serviceRoleKey: String,
        body: String?,
        preferHeader: String? = null
    ): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") {
                setRequestProperty("X-HTTP-Method-Override", "PATCH")
            }
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("apikey", serviceRoleKey)
            if (serviceRoleKey.startsWith("eyJ")) {
                setRequestProperty("Authorization", "Bearer $serviceRoleKey")
            }
            setRequestProperty("Accept", "application/json")
            if (preferHeader != null) {
                setRequestProperty("Prefer", preferHeader)
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        return try {
            if (body != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                println("[DeepLossVerifier] HTTP ${conn.responseCode} on $method $url: $err")
                null
            }
        } finally {
            conn.disconnect()
        }
    }
}
