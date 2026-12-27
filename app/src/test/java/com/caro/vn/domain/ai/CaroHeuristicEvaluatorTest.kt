package com.caro.vn.domain.ai

import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CaroHeuristicEvaluatorTest {

    private val boardSize = 15
    private lateinit var evaluator: CaroHeuristicEvaluator

    @Before
    fun setup() {
        evaluator = CaroHeuristicEvaluator(
            CaroRuleConfig(
                boardSize = boardSize,
                winCount = 5,
                blockTwoEndsNoWin = true,
                allowOverlineWin = true,
                treatBoardEdgeAsBlocked = false
            )
        )
    }

    private fun createEmptyBoard(): Array<Array<Player?>> {
        return Array(boardSize) { Array<Player?>(boardSize) { null } }
    }

    @Test
    fun `5 consecutive unblocked scores SCORE_WIN`() {
        val board = createEmptyBoard()
        for (c in 4..8) board[7][c] = Player.O

        val score = evaluator.evaluateBoard(board, Player.O)
        assertEquals(CaroHeuristicEvaluator.SCORE_WIN, score)
    }

    @Test
    fun `5 consecutive blocked on both ends scores 0 under Vietnam rules`() {
        val board = createEmptyBoard()
        board[7][3] = Player.X
        for (c in 4..8) board[7][c] = Player.O
        board[7][9] = Player.X

        val score = evaluator.evaluateBoard(board, Player.O)
        assertEquals(CaroHeuristicEvaluator.SCORE_BLOCKED_FIVE, score)
    }

    @Test
    fun `live four scores SCORE_LIVE_FOUR`() {
        val board = createEmptyBoard()
        for (c in 5..8) board[7][c] = Player.O

        val score = evaluator.evaluateBoard(board, Player.O)
        assertEquals(CaroHeuristicEvaluator.SCORE_LIVE_FOUR, score)
    }

    @Test
    fun `dead four scores SCORE_DEAD_FOUR`() {
        val board = createEmptyBoard()
        board[7][4] = Player.X
        for (c in 5..8) board[7][c] = Player.O

        val score = evaluator.evaluateBoard(board, Player.O)
        assertEquals(CaroHeuristicEvaluator.SCORE_DEAD_FOUR, score)
    }

    @Test
    fun `live three scores SCORE_LIVE_THREE`() {
        val board = createEmptyBoard()
        for (c in 6..8) board[7][c] = Player.O

        val score = evaluator.evaluateBoard(board, Player.O)
        assertEquals(CaroHeuristicEvaluator.SCORE_LIVE_THREE, score)
    }

    @Test
    fun `broken four XX_XX contributes dead four threat score`() {
        val board = createEmptyBoard()
        board[7][4] = Player.O
        board[7][5] = Player.O
        board[7][7] = Player.O
        board[7][8] = Player.O

        val score = evaluator.evaluateBoard(board, Player.O)
        assertTrue(
            "Broken four should score at least SCORE_DEAD_FOUR, got $score",
            score >= CaroHeuristicEvaluator.SCORE_DEAD_FOUR
        )
    }

    @Test
    fun `incremental evaluator matches full evaluateBoard across make and unmake moves`() {
        val config = CaroRuleConfig(boardSize = 20)
        val eval20 = CaroHeuristicEvaluator(config)
        val board = Array(20) { Array<Player?>(20) { null } }
        val inc = IncrementalBoardEvaluator(config, eval20, Player.O)
        inc.initFromBoard(board)

        val moves = listOf(
            Triple(10, 10, Player.X),
            Triple(10, 11, Player.O),
            Triple(9, 10, Player.X),
            Triple(11, 11, Player.O),
            Triple(8, 10, Player.X),
            Triple(12, 11, Player.O),
            Triple(7, 10, Player.X),
            Triple(10, 9, Player.O),
            Triple(9, 9, Player.X),
            Triple(11, 12, Player.O)
        )

        for ((r, c, p) in moves) {
            board[r][c] = p
            inc.updateAt(board, r, c)
            assertEquals(
                "Mismatch after placing $p at ($r,$c)",
                eval20.evaluateBoard(board, Player.O),
                inc.currentScore()
            )
        }

        for ((r, c, _) in moves.reversed()) {
            board[r][c] = null
            inc.updateAt(board, r, c)
            assertEquals(
                "Mismatch after removing ($r,$c)",
                eval20.evaluateBoard(board, Player.O),
                inc.currentScore()
            )
        }
    }

    @Test
    fun `fork 4-3 local evaluation scores significantly higher than single dead four`() {
        val board = createEmptyBoard()
        // Tạo thế O đánh (7,7) thành 4 chặn 1 đầu (ngang) + 3 mở (dọc) = Fork 4-3
        board[7][3] = Player.X
        board[7][4] = Player.O
        board[7][5] = Player.O
        board[7][6] = Player.O
        board[5][7] = Player.O
        board[6][7] = Player.O

        val forkScore = evaluator.evaluateMoveLocal(board, 7, 7, Player.O)
        val normalScore = evaluator.evaluateMoveLocal(board, 8, 7, Player.O)

        assertTrue(
            "Expected 4-3 fork score ($forkScore) > SCORE_FOUR_THREE and > normalScore ($normalScore)",
            forkScore >= CaroHeuristicEvaluator.SCORE_FOUR_THREE && forkScore > normalScore
        )
    }
}
