package com.caro.vn.domain.ai

import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.model.WinResult
import com.caro.vn.domain.rule.VietnamCaroRuleEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

/**
 * Benchmark hiệu năng theo workflow /benchmark-ai:
 * - Chạy AI độ khó HARD trên bàn 15x15
 * - Thời gian trung bình mỗi nước đi phải < 800ms
 * - Xác nhận thực thi ngoài Main/caller thread (Dispatchers.Default)
 */
class CaroAIBenchmarkTest {

    @Test
    fun `HARD AI average move time on 15x15 board should be under 800ms`() = runBlocking {
        val config = CaroRuleConfig(boardSize = 15)
        val ruleEngine = VietnamCaroRuleEngine(config)
        val observedThreads = mutableSetOf<String>()
        val callerThread = Thread.currentThread().name

        val ai = MinimaxCaroAI(
            config = config,
            ruleEngine = ruleEngine,
            dispatcher = Dispatchers.Default,
            hardTimeBudgetMs = 650L,
            onSearchThreadObserved = { observedThreads.add(it) }
        )

        val board = Array(config.boardSize) { Array<Player?>(config.boardSize) { null } }

        // Khởi tạo thế cờ trung cuộc phức tạp trên bàn 15x15 (10 nước đã đánh)
        val openingMoves = listOf(
            7 to 7, 7 to 8,
            8 to 7, 6 to 7,
            8 to 8, 9 to 9,
            6 to 8, 8 to 6,
            9 to 7, 5 to 9
        )
        var currentPlayer = Player.X
        var totalMoves = 0
        for ((r, c) in openingMoves) {
            board[r][c] = currentPlayer
            currentPlayer = currentPlayer.opponent()
            totalMoves++
        }

        val measuredMoves = 6
        val durationsMs = mutableListOf<Long>()

        repeat(measuredMoves) {
            var chosenMove: com.caro.vn.domain.model.Cell? = null
            val elapsedMs = measureTimeMillis {
                chosenMove = ai.findBestMove(board, currentPlayer, Difficulty.HARD)
            }
            assertNotNull("AI must return a move on non-full board", chosenMove)
            durationsMs.add(elapsedMs)

            val move = chosenMove!!
            board[move.row][move.col] = currentPlayer
            totalMoves++

            if (ruleEngine.checkWin(board, move, totalMoves) !is WinResult.None) {
                return@repeat
            }
            currentPlayer = currentPlayer.opponent()
        }

        val averageMs = durationsMs.average()
        assertTrue(
            "Expected average HARD move time < 800ms, got ${"%.2f".format(averageMs)}ms ($durationsMs)",
            averageMs < 800.0
        )
        assertTrue("Expected AI to record execution thread", observedThreads.isNotEmpty())
        assertNotEquals(
            "AI must not execute on caller/Main thread",
            setOf(callerThread),
            observedThreads
        )
    }

    @Test
    fun `HARD AI average move time on 20x20 board should be under 800ms`() = runBlocking {
        val config = CaroRuleConfig(boardSize = 20)
        val ruleEngine = VietnamCaroRuleEngine(config)

        val ai = MinimaxCaroAI(
            config = config,
            ruleEngine = ruleEngine,
            dispatcher = Dispatchers.Default,
            hardTimeBudgetMs = 650L
        )

        val board = Array(config.boardSize) { Array<Player?>(config.boardSize) { null } }
        val openingMoves = listOf(
            10 to 10, 10 to 11,
            11 to 10, 9 to 10,
            11 to 11, 12 to 12,
            9 to 11, 11 to 9,
            12 to 10, 8 to 12
        )
        var currentPlayer = Player.X
        var totalMoves = 0
        for ((r, c) in openingMoves) {
            board[r][c] = currentPlayer
            currentPlayer = currentPlayer.opponent()
            totalMoves++
        }

        val durationsMs = mutableListOf<Long>()
        repeat(6) {
            var chosenMove: com.caro.vn.domain.model.Cell? = null
            val elapsedMs = measureTimeMillis {
                chosenMove = ai.findBestMove(board, currentPlayer, Difficulty.HARD)
            }
            assertNotNull("AI must return a move on 20x20 board", chosenMove)
            durationsMs.add(elapsedMs)

            val move = chosenMove!!
            board[move.row][move.col] = currentPlayer
            totalMoves++
            if (ruleEngine.checkWin(board, move, totalMoves) !is WinResult.None) {
                return@repeat
            }
            currentPlayer = currentPlayer.opponent()
        }

        val averageMs = durationsMs.average()
        assertTrue(
            "Expected average HARD move time on 20x20 < 800ms, got ${"%.2f".format(averageMs)}ms ($durationsMs)",
            averageMs < 800.0
        )
    }
}
