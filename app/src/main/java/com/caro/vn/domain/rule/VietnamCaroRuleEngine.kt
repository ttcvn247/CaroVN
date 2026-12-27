package com.caro.vn.domain.rule

import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.model.WinResult

class VietnamCaroRuleEngine(
    private val config: CaroRuleConfig = CaroRuleConfig()
) {
    private val directions = listOf(
        0 to 1,   // Ngang
        1 to 0,   // Dọc
        1 to 1,   // Chéo chính (\)
        1 to -1   // Chéo phụ (/)
    )

    /**
     * Kiểm tra kết quả ván đấu dựa trên nước đi vừa thực hiện (lastMove).
     * Tối ưu O(1) thay vì quét toàn bộ bàn cờ.
     */
    fun checkWin(
        board: Array<Array<Player?>>,
        lastMove: Cell,
        totalMovesPlayed: Int
    ): WinResult {
        val player = board.getOrNull(lastMove.row)?.getOrNull(lastMove.col)
            ?: return WinResult.None

        val opponent = player.opponent()

        for ((dRow, dCol) in directions) {
            val lineCells = mutableListOf(lastMove)

            // Quét chiều dương (+dRow, +dCol)
            var r = lastMove.row + dRow
            var c = lastMove.col + dCol
            while (isInBounds(r, c) && board[r][c] == player) {
                lineCells.add(Cell(r, c))
                r += dRow
                c += dCol
            }
            val blockedPositive = isBlockedEnd(board, r, c, opponent)

            // Quét chiều âm (-dRow, -dCol)
            r = lastMove.row - dRow
            c = lastMove.col - dCol
            while (isInBounds(r, c) && board[r][c] == player) {
                lineCells.add(0, Cell(r, c))
                r -= dRow
                c -= dCol
            }
            val blockedNegative = isBlockedEnd(board, r, c, opponent)

            val isLengthValid = if (config.allowOverlineWin) {
                lineCells.size >= config.winCount
            } else {
                lineCells.size == config.winCount
            }

            if (isLengthValid) {
                val isBlockedBothEnds = blockedPositive && blockedNegative
                if (!config.blockTwoEndsNoWin || !isBlockedBothEnds) {
                    return WinResult.Win(
                        winner = player,
                        winningCells = lineCells
                    )
                }
            }
        }

        val maxMoves = config.boardSize * config.boardSize
        return if (totalMovesPlayed >= maxMoves) WinResult.Draw else WinResult.None
    }

    private fun isInBounds(row: Int, col: Int): Boolean {
        return row in 0 until config.boardSize && col in 0 until config.boardSize
    }

    private fun isBlockedEnd(
        board: Array<Array<Player?>>,
        row: Int,
        col: Int,
        opponent: Player
    ): Boolean {
        if (!isInBounds(row, col)) {
            return config.treatBoardEdgeAsBlocked
        }
        return board[row][col] == opponent
    }
}
