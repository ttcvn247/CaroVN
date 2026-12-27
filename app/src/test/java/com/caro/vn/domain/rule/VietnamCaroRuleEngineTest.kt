package com.caro.vn.domain.rule

import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.model.WinResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VietnamCaroRuleEngineTest {

    private lateinit var engine: VietnamCaroRuleEngine
    private val boardSize = 15

    @Before
    fun setup() {
        engine = VietnamCaroRuleEngine(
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
    fun `5 consecutive horizontal unblocked should win`() {
        val board = createEmptyBoard()
        for (c in 3..7) board[5][c] = Player.X

        val result = engine.checkWin(board, Cell(5, 7), totalMovesPlayed = 5)
        assertTrue(result is WinResult.Win)
        result as WinResult.Win
        assertEquals(Player.X, result.winner)
        assertEquals(5, result.winningCells.size)
    }

    @Test
    fun `5 consecutive blocked on one end should still win`() {
        val board = createEmptyBoard()
        board[5][2] = Player.O // Chặn đầu trái
        for (c in 3..7) board[5][c] = Player.X

        val result = engine.checkWin(board, Cell(5, 5), totalMovesPlayed = 6)
        assertTrue(result is WinResult.Win)
        assertEquals(Player.X, (result as WinResult.Win).winner)
    }

    @Test
    fun `5 consecutive blocked on both ends should NOT win in Vietnam rules`() {
        val board = createEmptyBoard()
        board[5][2] = Player.O // Chặn đầu trái
        for (c in 3..7) board[5][c] = Player.X
        board[5][8] = Player.O // Chặn đầu phải

        val result = engine.checkWin(board, Cell(5, 7), totalMovesPlayed = 7)
        assertEquals(WinResult.None, result)
    }

    @Test
    fun `5 consecutive touching board edge and blocked on other end should win`() {
        val board = createEmptyBoard()
        // Sát biên trái (col = 0..4), bị O chặn ở col = 5
        for (c in 0..4) board[7][c] = Player.X
        board[7][5] = Player.O

        val result = engine.checkWin(board, Cell(7, 0), totalMovesPlayed = 6)
        assertTrue(result is WinResult.Win)
        assertEquals(Player.X, (result as WinResult.Win).winner)
    }

    @Test
    fun `5 consecutive diagonal blocked both ends should NOT win`() {
        val board = createEmptyBoard()
        board[2][2] = Player.X
        for (i in 3..7) board[i][i] = Player.O
        board[8][8] = Player.X

        val result = engine.checkWin(board, Cell(5, 5), totalMovesPlayed = 7)
        assertEquals(WinResult.None, result)
    }

    @Test
    fun `6 consecutive unblocked should win when allowOverlineWin is true`() {
        val board = createEmptyBoard()
        for (r in 4..9) board[r][6] = Player.O

        val result = engine.checkWin(board, Cell(9, 6), totalMovesPlayed = 6)
        assertTrue(result is WinResult.Win)
        result as WinResult.Win
        assertEquals(Player.O, result.winner)
        assertEquals(6, result.winningCells.size)
    }

    @Test
    fun `full board with no winner should return Draw`() {
        val board = createEmptyBoard()
        board[0][0] = Player.X
        val result = engine.checkWin(board, Cell(0, 0), totalMovesPlayed = boardSize * boardSize)
        assertEquals(WinResult.Draw, result)
    }
}
