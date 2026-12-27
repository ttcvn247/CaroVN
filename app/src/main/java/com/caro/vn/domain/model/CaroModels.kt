package com.caro.vn.domain.model

enum class Player {
    X, O;

    fun opponent(): Player = if (this == X) O else X
}

enum class Difficulty {
    EASY,
    MEDIUM,
    HARD
}

data class Cell(val row: Int, val col: Int)

sealed class WinResult {
    data object None : WinResult()
    data object Draw : WinResult()
    data class Win(
        val winner: Player,
        val winningCells: List<Cell>
    ) : WinResult()
}

data class CaroRuleConfig(
    val boardSize: Int = 20,
    val winCount: Int = 5,
    /**
     * true: 5 quân liên tiếp bị đối thủ chặn cả 2 đầu KHÔNG thắng (Luật VN).
     */
    val blockTwoEndsNoWin: Boolean = true,
    /**
     * true: >= 6 quân liên tiếp (overline) không bị chặn 2 đầu vẫn thắng.
     * false: bắt buộc đúng 5 quân liên tiếp (exact 5).
     */
    val allowOverlineWin: Boolean = true,
    /**
     * false: Cạnh bàn cờ không được tính là một đầu bị chặn (phổ biến tại VN).
     */
    val treatBoardEdgeAsBlocked: Boolean = false
)
