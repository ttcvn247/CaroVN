package com.caro.vn.domain.ai

import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Player
import kotlin.math.abs

/**
 * Bộ chấm điểm Heuristic cho cờ Caro Luật Việt Nam.
 * Tuân thủ luật chặn 2 đầu không thắng (5 quân bị chặn 2 đầu = 0 điểm).
 */
class CaroHeuristicEvaluator(
    private val config: CaroRuleConfig = CaroRuleConfig()
) {
    companion object {
        const val SCORE_WIN = 100_000_000
        const val SCORE_LIVE_FOUR = 1_000_000
        const val SCORE_DOUBLE_FOUR = 900_000
        const val SCORE_FOUR_THREE = 600_000
        const val SCORE_DOUBLE_THREE = 250_000
        const val SCORE_LIVE_THREE = 45_000
        const val SCORE_BROKEN_LIVE_THREE = 28_000
        // Hạ Dead-Four đơn lẻ xuống thấp hơn Live-Three để AI bỏ thói quen kéo 4 đơn lẻ vô nghĩa (tự làm chết quân)
        const val SCORE_DEAD_FOUR = 18_000
        const val SCORE_THREE_TWO_SYNERGY = 32_000
        const val SCORE_DOUBLE_LIVE_TWO = 12_000
        const val SCORE_DEAD_THREE = 1_500
        const val SCORE_LIVE_TWO = 1_200
        const val SCORE_DEAD_TWO = 120
        const val SCORE_BLOCKED_FIVE = 0

        private val DIRECTIONS = arrayOf(
            intArrayOf(0, 1),   // Ngang
            intArrayOf(1, 0),   // Dọc
            intArrayOf(1, 1),   // Chéo chính (\)
            intArrayOf(1, -1)   // Chéo phụ (/)
        )
    }

    /**
     * Chấm điểm toàn bàn cờ theo góc nhìn của [aiPlayer].
     * Giá trị dương có lợi cho [aiPlayer], giá trị âm có lợi cho đối thủ.
     */
    fun evaluateBoard(board: Array<Array<Player?>>, aiPlayer: Player): Int {
        val size = config.boardSize
        val opponent = aiPlayer.opponent()
        var aiScore = 0L
        var oppScore = 0L

        // 1. Quét tất cả hàng ngang
        for (r in 0 until size) {
            val pair = evaluateLine(board, r, 0, 0, 1, size, aiPlayer, opponent)
            aiScore += pair.first
            oppScore += pair.second
        }

        // 2. Quét tất cả cột dọc
        for (c in 0 until size) {
            val pair = evaluateLine(board, 0, c, 1, 0, size, aiPlayer, opponent)
            aiScore += pair.first
            oppScore += pair.second
        }

        // 3. Quét các đường chéo chính (\) có độ dài >= winCount
        for (startCol in 0..size - config.winCount) {
            val len = size - startCol
            val pair = evaluateLine(board, 0, startCol, 1, 1, len, aiPlayer, opponent)
            aiScore += pair.first
            oppScore += pair.second
        }
        for (startRow in 1..size - config.winCount) {
            val len = size - startRow
            val pair = evaluateLine(board, startRow, 0, 1, 1, len, aiPlayer, opponent)
            aiScore += pair.first
            oppScore += pair.second
        }

        // 4. Quét các đường chéo phụ (/) có độ dài >= winCount
        for (startCol in config.winCount - 1 until size) {
            val len = startCol + 1
            val pair = evaluateLine(board, 0, startCol, 1, -1, len, aiPlayer, opponent)
            aiScore += pair.first
            oppScore += pair.second
        }
        for (startRow in 1..size - config.winCount) {
            val len = size - startRow
            val pair = evaluateLine(board, startRow, size - 1, 1, -1, len, aiPlayer, opponent)
            aiScore += pair.first
            oppScore += pair.second
        }

        // Ưu tiên phòng thủ nhẹ (1.1x) tại node lá để tránh bỏ sót đe dọa ở chân trời tìm kiếm
        val total = aiScore - (oppScore * 11L) / 10L
        return total.coerceIn(Int.MIN_VALUE.toLong() + 1L, Int.MAX_VALUE.toLong() - 1L).toInt()
    }

    enum class MoveThreatLevel(val severity: Int) {
        NONE(0),
        LIVE_THREE(1),
        DEAD_FOUR(2),
        DOUBLE_THREE(3),
        FOUR_THREE(4),
        DOUBLE_FOUR(5),
        LIVE_FOUR(6)
    }

    /**
     * Phân loại mức độ đe doạ chiến thuật O(1) nếu [player] đặt quân tại (row, col).
     * Dùng cho Fork Intersection Guard (chặn tử huyệt 4-3 / 4-4 / 3-3) và VCT.
     */
    fun classifyMoveThreat(
        board: Array<Array<Player?>>,
        row: Int,
        col: Int,
        player: Player
    ): MoveThreatLevel {
        if (board[row][col] != null) return MoveThreatLevel.NONE
        val opponent = player.opponent()
        var liveFours = 0
        var deadFours = 0
        var liveThrees = 0

        for (dir in DIRECTIONS) {
            val dr = dir[0]
            val dc = dir[1]

            var posCount = 0
            var r = row + dr
            var c = col + dc
            while (isInBounds(r, c) && board[r][c] == player) {
                posCount++
                r += dr
                c += dc
            }
            val blockedPos = isBlocked(board, r, c, opponent)
            var posGapCount = 0
            var blockedAfterPosGap = true
            if (!blockedPos && isInBounds(r, c) && board[r][c] == null) {
                var r2 = r + dr
                var c2 = c + dc
                while (isInBounds(r2, c2) && board[r2][c2] == player) {
                    posGapCount++
                    r2 += dr
                    c2 += dc
                }
                if (posGapCount > 0) {
                    blockedAfterPosGap = isBlocked(board, r2, c2, opponent)
                }
            }

            var negCount = 0
            r = row - dr
            c = col - dc
            while (isInBounds(r, c) && board[r][c] == player) {
                negCount++
                r -= dr
                c -= dc
            }
            val blockedNeg = isBlocked(board, r, c, opponent)
            var negGapCount = 0
            var blockedAfterNegGap = true
            if (!blockedNeg && isInBounds(r, c) && board[r][c] == null) {
                var r2 = r - dr
                var c2 = c - dc
                while (isInBounds(r2, c2) && board[r2][c2] == player) {
                    negGapCount++
                    r2 -= dr
                    c2 -= dc
                }
                if (negGapCount > 0) {
                    blockedAfterNegGap = isBlocked(board, r2, c2, opponent)
                }
            }

            val total = 1 + posCount + negCount
            val openEnds = (if (!blockedPos) 1 else 0) + (if (!blockedNeg) 1 else 0)
            var dirLiveFour = false
            var dirDeadFour = false
            var dirLiveThree = false

            if (total == 4) {
                if (openEnds == 2) {
                    dirLiveFour = true
                } else if (openEnds == 1) {
                    dirDeadFour = true
                }
            } else if (total == 3 && openEnds == 2) {
                dirLiveThree = true
            }

            if (!dirLiveFour && !dirDeadFour && posGapCount > 0) {
                val gappedTotal = total + posGapCount
                if (gappedTotal >= config.winCount - 1 &&
                    (!config.blockTwoEndsNoWin || !(blockedNeg && blockedAfterPosGap))
                ) {
                    dirDeadFour = true
                    dirLiveThree = false // Cùng 1 hướng không được đếm kép thành Fork 4-3!
                } else if (gappedTotal == 3 && !blockedNeg && !blockedAfterPosGap) {
                    dirLiveThree = true
                }
            }
            if (!dirLiveFour && !dirDeadFour && negGapCount > 0) {
                val gappedTotal = total + negGapCount
                if (gappedTotal >= config.winCount - 1 &&
                    (!config.blockTwoEndsNoWin || !(blockedPos && blockedAfterNegGap))
                ) {
                    dirDeadFour = true
                    dirLiveThree = false // Cùng 1 hướng không được đếm kép thành Fork 4-3!
                } else if (gappedTotal == 3 && !blockedPos && !blockedAfterNegGap) {
                    dirLiveThree = true
                }
            }

            if (dirLiveFour) liveFours++
            else if (dirDeadFour) deadFours++
            else if (dirLiveThree) liveThrees++
        }

        return when {
            liveFours >= 1 -> MoveThreatLevel.LIVE_FOUR
            deadFours >= 2 -> MoveThreatLevel.DOUBLE_FOUR
            deadFours >= 1 && liveThrees >= 1 -> MoveThreatLevel.FOUR_THREE
            liveThrees >= 2 -> MoveThreatLevel.DOUBLE_THREE
            deadFours >= 1 -> MoveThreatLevel.DEAD_FOUR
            liveThrees >= 1 -> MoveThreatLevel.LIVE_THREE
            else -> MoveThreatLevel.NONE
        }
    }

    /**
     * Chấm điểm nhanh O(1) cho một ô ứng viên (phục vụ Move Ordering).
     * Ưu tiên mạnh các nước "kép" (Dual-Purpose): vừa chặn hướng công của đối thủ vừa tạo mầm tiến công cho mình.
     */
    fun evaluateMoveLocal(
        board: Array<Array<Player?>>,
        row: Int,
        col: Int,
        player: Player
    ): Int {
        val opponent = player.opponent()
        val attackScore = evaluatePointForPlayer(board, row, col, player)
        val defenseScore = evaluatePointForPlayer(board, row, col, opponent)
        val dualPurposeBonus = if (attackScore >= SCORE_LIVE_TWO && defenseScore >= SCORE_LIVE_TWO) {
            minOf(attackScore, defenseScore) / 2
        } else {
            0
        }
        val center = config.boardSize / 2
        val centerBonus = (config.boardSize - abs(row - center) - abs(col - center)).coerceAtLeast(0)
        return attackScore + (defenseScore * 95) / 100 + dualPurposeBonus + centerBonus
    }

    internal fun evaluatePointForPlayer(
        board: Array<Array<Player?>>,
        row: Int,
        col: Int,
        player: Player
    ): Int {
        val opponent = player.opponent()
        var score = 0
        var liveFours = 0
        var deadFours = 0
        var liveThrees = 0
        var liveTwos = 0

        for (dir in DIRECTIONS) {
            val dr = dir[0]
            val dc = dir[1]

            // Quét chiều dương
            var posCount = 0
            var r = row + dr
            var c = col + dc
            while (isInBounds(r, c) && board[r][c] == player) {
                posCount++
                r += dr
                c += dc
            }
            val blockedPos = isBlocked(board, r, c, opponent)
            var posGapCount = 0
            var blockedAfterPosGap = true
            if (!blockedPos && isInBounds(r, c) && board[r][c] == null) {
                var r2 = r + dr
                var c2 = c + dc
                while (isInBounds(r2, c2) && board[r2][c2] == player) {
                    posGapCount++
                    r2 += dr
                    c2 += dc
                }
                if (posGapCount > 0) {
                    blockedAfterPosGap = isBlocked(board, r2, c2, opponent)
                }
            }

            // Quét chiều âm
            var negCount = 0
            r = row - dr
            c = col - dc
            while (isInBounds(r, c) && board[r][c] == player) {
                negCount++
                r -= dr
                c -= dc
            }
            val blockedNeg = isBlocked(board, r, c, opponent)
            var negGapCount = 0
            var blockedAfterNegGap = true
            if (!blockedNeg && isInBounds(r, c) && board[r][c] == null) {
                var r2 = r - dr
                var c2 = c - dc
                while (isInBounds(r2, c2) && board[r2][c2] == player) {
                    negGapCount++
                    r2 -= dr
                    c2 -= dc
                }
                if (negGapCount > 0) {
                    blockedAfterNegGap = isBlocked(board, r2, c2, opponent)
                }
            }

            val total = 1 + posCount + negCount
            val patternScore = scorePattern(total, blockedPos, blockedNeg)
            score += patternScore

            val openEnds = (if (!blockedPos) 1 else 0) + (if (!blockedNeg) 1 else 0)
            if (total == 4) {
                if (openEnds == 2) liveFours++ else if (openEnds == 1) deadFours++
            } else if (total == 3 && openEnds == 2) {
                liveThrees++
            } else if (total == 2 && openEnds == 2) {
                liveTwos++
            }

            // Xét mẫu 4 đứt đoạn (XX_XX, XXX_X), 3 đứt đoạn mở (_XX_X_), và 2 nhảy 1 ô mở (_X_X_)
            if (posGapCount > 0) {
                val gappedTotal = total + posGapCount
                if (gappedTotal >= config.winCount - 1 &&
                    (!config.blockTwoEndsNoWin || !(blockedNeg && blockedAfterPosGap))
                ) {
                    score += SCORE_DEAD_FOUR / 2
                    deadFours++
                } else if (gappedTotal == 3 && !blockedNeg && !blockedAfterPosGap) {
                    score += SCORE_BROKEN_LIVE_THREE / 2
                    liveThrees++
                } else if (gappedTotal == 2 && !blockedNeg && !blockedAfterPosGap) {
                    score += SCORE_LIVE_TWO / 2
                    liveTwos++
                }
            }
            if (negGapCount > 0) {
                val gappedTotal = total + negGapCount
                if (gappedTotal >= config.winCount - 1 &&
                    (!config.blockTwoEndsNoWin || !(blockedPos && blockedAfterNegGap))
                ) {
                    score += SCORE_DEAD_FOUR / 2
                    deadFours++
                } else if (gappedTotal == 3 && !blockedPos && !blockedAfterNegGap) {
                    score += SCORE_BROKEN_LIVE_THREE / 2
                    liveThrees++
                } else if (gappedTotal == 2 && !blockedPos && !blockedAfterNegGap) {
                    score += SCORE_LIVE_TWO / 2
                    liveTwos++
                }
            }
        }

        // Thưởng liên kết đa hướng (Multi-Direction Synergy): ưu tiên ô tạo thế 2 hướng liên hoàn cho nước sau
        if (deadFours >= 2) {
            score += SCORE_DOUBLE_FOUR
        } else if (deadFours >= 1 && liveThrees >= 1) {
            score += SCORE_FOUR_THREE
        } else if (liveThrees >= 2) {
            score += SCORE_DOUBLE_THREE
        } else if (liveThrees >= 1 && liveTwos >= 1) {
            score += SCORE_THREE_TWO_SYNERGY
        } else if (liveTwos >= 2) {
            score += SCORE_DOUBLE_LIVE_TWO
        }

        return score
    }

    internal data class LineEvalResult(
        val aiScore: Long,
        val oppScore: Long,
        val aiLiveFours: Int,
        val aiDeadFours: Int,
        val aiLiveThrees: Int,
        val oppLiveFours: Int,
        val oppDeadFours: Int,
        val oppLiveThrees: Int
    )

    internal fun evaluateLineDetailed(
        board: Array<Array<Player?>>,
        startRow: Int,
        startCol: Int,
        dr: Int,
        dc: Int,
        length: Int,
        aiPlayer: Player,
        opponent: Player
    ): LineEvalResult {
        var aiTotal = 0L
        var oppTotal = 0L
        var aiLF = 0
        var aiDF = 0
        var aiLT = 0
        var oppLF = 0
        var oppDF = 0
        var oppLT = 0
        var i = 0

        while (i < length) {
            val r = startRow + i * dr
            val c = startCol + i * dc
            val cellPlayer = board[r][c]
            if (cellPlayer == null) {
                i++
                continue
            }

            val runStart = i
            while (i < length && board[startRow + i * dr][startCol + i * dc] == cellPlayer) {
                i++
            }
            val runEnd = i
            val count = runEnd - runStart
            val enemy = cellPlayer.opponent()

            val blockedStart = if (runStart == 0) {
                config.treatBoardEdgeAsBlocked
            } else {
                board[startRow + (runStart - 1) * dr][startCol + (runStart - 1) * dc] == enemy
            }

            val blockedEnd = if (runEnd == length) {
                config.treatBoardEdgeAsBlocked
            } else {
                board[startRow + runEnd * dr][startCol + runEnd * dc] == enemy
            }

            var lineScore = scorePattern(count, blockedStart, blockedEnd).toLong()
            val openEnds = (if (!blockedStart) 1 else 0) + (if (!blockedEnd) 1 else 0)
            var lf = 0
            var df = 0
            var lt = 0

            if (count == 4) {
                if (openEnds == 2) lf++ else if (openEnds == 1) df++
            } else if (count == 3 && openEnds == 2) {
                lt++
            }

            // Kiểm tra mẫu đứt đoạn 1 ô trống (XX_XX, X_XXX, XXX_X, X_XX)
            if (runEnd + 1 < length &&
                board[startRow + runEnd * dr][startCol + runEnd * dc] == null &&
                board[startRow + (runEnd + 1) * dr][startCol + (runEnd + 1) * dc] == cellPlayer
            ) {
                var nextEnd = runEnd + 1
                while (nextEnd < length &&
                    board[startRow + nextEnd * dr][startCol + nextEnd * dc] == cellPlayer
                ) {
                    nextEnd++
                }
                val count2 = nextEnd - (runEnd + 1)
                val combined = count + count2
                val blockedAfterSecond = if (nextEnd == length) {
                    config.treatBoardEdgeAsBlocked
                } else {
                    board[startRow + nextEnd * dr][startCol + nextEnd * dc] == enemy
                }

                val canFormValidWin = if (config.allowOverlineWin) {
                    combined + 1 >= config.winCount
                } else {
                    combined + 1 == config.winCount
                }

                if (canFormValidWin && (!config.blockTwoEndsNoWin || !(blockedStart && blockedAfterSecond))) {
                    lineScore += SCORE_DEAD_FOUR
                    df++
                } else if (combined == 3 && !blockedStart && !blockedAfterSecond) {
                    lineScore += SCORE_BROKEN_LIVE_THREE
                    lt++
                }
            }

            if (cellPlayer == aiPlayer) {
                aiTotal += lineScore
                aiLF += lf; aiDF += df; aiLT += lt
            } else if (cellPlayer == opponent) {
                oppTotal += lineScore
                oppLF += lf; oppDF += df; oppLT += lt
            }
        }

        return LineEvalResult(aiTotal, oppTotal, aiLF, aiDF, aiLT, oppLF, oppDF, oppLT)
    }

    internal fun evaluateLinePair(
        board: Array<Array<Player?>>,
        startRow: Int,
        startCol: Int,
        dr: Int,
        dc: Int,
        length: Int,
        aiPlayer: Player,
        opponent: Player
    ): Pair<Long, Long> = evaluateLine(board, startRow, startCol, dr, dc, length, aiPlayer, opponent)

    private fun evaluateLine(
        board: Array<Array<Player?>>,
        startRow: Int,
        startCol: Int,
        dr: Int,
        dc: Int,
        length: Int,
        aiPlayer: Player,
        opponent: Player
    ): Pair<Long, Long> {
        var aiTotal = 0L
        var oppTotal = 0L
        var i = 0

        while (i < length) {
            val r = startRow + i * dr
            val c = startCol + i * dc
            val cellPlayer = board[r][c]
            if (cellPlayer == null) {
                i++
                continue
            }

            val runStart = i
            while (i < length && board[startRow + i * dr][startCol + i * dc] == cellPlayer) {
                i++
            }
            val runEnd = i
            val count = runEnd - runStart
            val enemy = cellPlayer.opponent()

            val blockedStart = if (runStart == 0) {
                config.treatBoardEdgeAsBlocked
            } else {
                board[startRow + (runStart - 1) * dr][startCol + (runStart - 1) * dc] == enemy
            }

            val blockedEnd = if (runEnd == length) {
                config.treatBoardEdgeAsBlocked
            } else {
                board[startRow + runEnd * dr][startCol + runEnd * dc] == enemy
            }

            var lineScore = scorePattern(count, blockedStart, blockedEnd).toLong()

            // Kiểm tra mẫu đứt đoạn 1 ô trống (ví dụ: XX_XX, X_XXX, XXX_X, X_XX)
            if (runEnd + 1 < length &&
                board[startRow + runEnd * dr][startCol + runEnd * dc] == null &&
                board[startRow + (runEnd + 1) * dr][startCol + (runEnd + 1) * dc] == cellPlayer
            ) {
                var nextEnd = runEnd + 1
                while (nextEnd < length &&
                    board[startRow + nextEnd * dr][startCol + nextEnd * dc] == cellPlayer
                ) {
                    nextEnd++
                }
                val count2 = nextEnd - (runEnd + 1)
                val combined = count + count2
                val blockedAfterSecond = if (nextEnd == length) {
                    config.treatBoardEdgeAsBlocked
                } else {
                    board[startRow + nextEnd * dr][startCol + nextEnd * dc] == enemy
                }

                val canFormValidWin = if (config.allowOverlineWin) {
                    combined + 1 >= config.winCount
                } else {
                    combined + 1 == config.winCount
                }

                if (canFormValidWin && (!config.blockTwoEndsNoWin || !(blockedStart && blockedAfterSecond))) {
                    lineScore += SCORE_DEAD_FOUR
                } else if (combined == 3 && !blockedStart && !blockedAfterSecond) {
                    lineScore += SCORE_BROKEN_LIVE_THREE
                }
            }

            if (cellPlayer == aiPlayer) {
                aiTotal += lineScore
            } else if (cellPlayer == opponent) {
                oppTotal += lineScore
            }
        }

        return aiTotal to oppTotal
    }

    private fun scorePattern(count: Int, blockedStart: Boolean, blockedEnd: Boolean): Int {
        val isWinLength = if (config.allowOverlineWin) {
            count >= config.winCount
        } else {
            count == config.winCount
        }

        if (isWinLength) {
            if (config.blockTwoEndsNoWin && blockedStart && blockedEnd) {
                return SCORE_BLOCKED_FIVE
            }
            return SCORE_WIN
        }

        if (count > config.winCount && !config.allowOverlineWin) {
            return 0
        }

        val openEnds = (if (!blockedStart) 1 else 0) + (if (!blockedEnd) 1 else 0)
        if (openEnds == 0) return 0

        return when (count) {
            4 -> if (openEnds == 2) SCORE_LIVE_FOUR else SCORE_DEAD_FOUR
            3 -> if (openEnds == 2) SCORE_LIVE_THREE else SCORE_DEAD_THREE
            2 -> if (openEnds == 2) SCORE_LIVE_TWO else SCORE_DEAD_TWO
            else -> 0
        }
    }

    private fun isInBounds(row: Int, col: Int): Boolean {
        return row in 0 until config.boardSize && col in 0 until config.boardSize
    }

    private fun isBlocked(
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

/**
 * Bộ đánh giá gia tăng O(1) mỗi nước đi kèm bộ đếm đe doạ theo lượt (Tempo-Aware):
 * Cache sẵn điểm + số lượng (LiveFour, DeadFour, LiveThree) của từng hàng, cột, đường chéo.
 * Khi đặt/gỡ 1 quân tại (row, col), chỉ tính lại đúng 4 đường đi qua (row, col).
 */
internal class IncrementalBoardEvaluator(
    private val config: CaroRuleConfig,
    private val evaluator: CaroHeuristicEvaluator,
    private val aiPlayer: Player
) {
    private val size = config.boardSize
    private val opponent = aiPlayer.opponent()
    private val diagCount = 2 * size - 1

    private val rowAi = LongArray(size)
    private val rowOpp = LongArray(size)
    private val rowAiLF = IntArray(size); private val rowAiDF = IntArray(size); private val rowAiLT = IntArray(size)
    private val rowOppLF = IntArray(size); private val rowOppDF = IntArray(size); private val rowOppLT = IntArray(size)

    private val colAi = LongArray(size)
    private val colOpp = LongArray(size)
    private val colAiLF = IntArray(size); private val colAiDF = IntArray(size); private val colAiLT = IntArray(size)
    private val colOppLF = IntArray(size); private val colOppDF = IntArray(size); private val colOppLT = IntArray(size)

    private val diag1Ai = LongArray(diagCount)
    private val diag1Opp = LongArray(diagCount)
    private val diag1AiLF = IntArray(diagCount); private val diag1AiDF = IntArray(diagCount); private val diag1AiLT = IntArray(diagCount)
    private val diag1OppLF = IntArray(diagCount); private val diag1OppDF = IntArray(diagCount); private val diag1OppLT = IntArray(diagCount)

    private val diag2Ai = LongArray(diagCount)
    private val diag2Opp = LongArray(diagCount)
    private val diag2AiLF = IntArray(diagCount); private val diag2AiDF = IntArray(diagCount); private val diag2AiLT = IntArray(diagCount)
    private val diag2OppLF = IntArray(diagCount); private val diag2OppDF = IntArray(diagCount); private val diag2OppLT = IntArray(diagCount)

    private var totalAiScore = 0L
    private var totalOppScore = 0L
    private var totalAiLF = 0; private var totalAiDF = 0; private var totalAiLT = 0
    private var totalOppLF = 0; private var totalOppDF = 0; private var totalOppLT = 0

    fun initFromBoard(board: Array<Array<Player?>>) {
        totalAiScore = 0L; totalOppScore = 0L
        totalAiLF = 0; totalAiDF = 0; totalAiLT = 0
        totalOppLF = 0; totalOppDF = 0; totalOppLT = 0

        rowAi.fill(0L); rowOpp.fill(0L)
        rowAiLF.fill(0); rowAiDF.fill(0); rowAiLT.fill(0); rowOppLF.fill(0); rowOppDF.fill(0); rowOppLT.fill(0)
        colAi.fill(0L); colOpp.fill(0L)
        colAiLF.fill(0); colAiDF.fill(0); colAiLT.fill(0); colOppLF.fill(0); colOppDF.fill(0); colOppLT.fill(0)
        diag1Ai.fill(0L); diag1Opp.fill(0L)
        diag1AiLF.fill(0); diag1AiDF.fill(0); diag1AiLT.fill(0); diag1OppLF.fill(0); diag1OppDF.fill(0); diag1OppLT.fill(0)
        diag2Ai.fill(0L); diag2Opp.fill(0L)
        diag2AiLF.fill(0); diag2AiDF.fill(0); diag2AiLT.fill(0); diag2OppLF.fill(0); diag2OppDF.fill(0); diag2OppLT.fill(0)

        for (r in 0 until size) {
            applyRow(r, evaluator.evaluateLineDetailed(board, r, 0, 0, 1, size, aiPlayer, opponent))
        }
        for (c in 0 until size) {
            applyCol(c, evaluator.evaluateLineDetailed(board, 0, c, 1, 0, size, aiPlayer, opponent))
        }
        for (startCol in 0..size - config.winCount) {
            val idx = -startCol + (size - 1)
            applyDiag1(idx, evaluator.evaluateLineDetailed(board, 0, startCol, 1, 1, size - startCol, aiPlayer, opponent))
        }
        for (startRow in 1..size - config.winCount) {
            val idx = startRow + (size - 1)
            applyDiag1(idx, evaluator.evaluateLineDetailed(board, startRow, 0, 1, 1, size - startRow, aiPlayer, opponent))
        }
        for (startCol in config.winCount - 1 until size) {
            applyDiag2(startCol, evaluator.evaluateLineDetailed(board, 0, startCol, 1, -1, startCol + 1, aiPlayer, opponent))
        }
        for (startRow in 1..size - config.winCount) {
            val idx = startRow + (size - 1)
            applyDiag2(idx, evaluator.evaluateLineDetailed(board, startRow, size - 1, 1, -1, size - startRow, aiPlayer, opponent))
        }
    }

    fun updateAt(board: Array<Array<Player?>>, row: Int, col: Int) {
        applyRow(row, evaluator.evaluateLineDetailed(board, row, 0, 0, 1, size, aiPlayer, opponent))
        applyCol(col, evaluator.evaluateLineDetailed(board, 0, col, 1, 0, size, aiPlayer, opponent))

        val d1Idx = row - col + (size - 1)
        val d1StartRow = if (row >= col) row - col else 0
        val d1StartCol = if (col > row) col - row else 0
        val d1Len = size - maxOf(d1StartRow, d1StartCol)
        if (d1Len >= config.winCount) {
            applyDiag1(d1Idx, evaluator.evaluateLineDetailed(board, d1StartRow, d1StartCol, 1, 1, d1Len, aiPlayer, opponent))
        }

        val d2Idx = row + col
        val d2StartRow = if (d2Idx < size) 0 else d2Idx - (size - 1)
        val d2StartCol = if (d2Idx < size) d2Idx else size - 1
        val d2Len = minOf(size - d2StartRow, d2StartCol + 1)
        if (d2Len >= config.winCount) {
            applyDiag2(d2Idx, evaluator.evaluateLineDetailed(board, d2StartRow, d2StartCol, 1, -1, d2Len, aiPlayer, opponent))
        }
    }

    private fun applyRow(r: Int, res: CaroHeuristicEvaluator.LineEvalResult) {
        totalAiScore += res.aiScore - rowAi[r]; totalOppScore += res.oppScore - rowOpp[r]
        totalAiLF += res.aiLiveFours - rowAiLF[r]; totalAiDF += res.aiDeadFours - rowAiDF[r]; totalAiLT += res.aiLiveThrees - rowAiLT[r]
        totalOppLF += res.oppLiveFours - rowOppLF[r]; totalOppDF += res.oppDeadFours - rowOppDF[r]; totalOppLT += res.oppLiveThrees - rowOppLT[r]
        rowAi[r] = res.aiScore; rowOpp[r] = res.oppScore
        rowAiLF[r] = res.aiLiveFours; rowAiDF[r] = res.aiDeadFours; rowAiLT[r] = res.aiLiveThrees
        rowOppLF[r] = res.oppLiveFours; rowOppDF[r] = res.oppDeadFours; rowOppLT[r] = res.oppLiveThrees
    }

    private fun applyCol(c: Int, res: CaroHeuristicEvaluator.LineEvalResult) {
        totalAiScore += res.aiScore - colAi[c]; totalOppScore += res.oppScore - colOpp[c]
        totalAiLF += res.aiLiveFours - colAiLF[c]; totalAiDF += res.aiDeadFours - colAiDF[c]; totalAiLT += res.aiLiveThrees - colAiLT[c]
        totalOppLF += res.oppLiveFours - colOppLF[c]; totalOppDF += res.oppDeadFours - colOppDF[c]; totalOppLT += res.oppLiveThrees - colOppLT[c]
        colAi[c] = res.aiScore; colOpp[c] = res.oppScore
        colAiLF[c] = res.aiLiveFours; colAiDF[c] = res.aiDeadFours; colAiLT[c] = res.aiLiveThrees
        colOppLF[c] = res.oppLiveFours; colOppDF[c] = res.oppDeadFours; colOppLT[c] = res.oppLiveThrees
    }

    private fun applyDiag1(idx: Int, res: CaroHeuristicEvaluator.LineEvalResult) {
        totalAiScore += res.aiScore - diag1Ai[idx]; totalOppScore += res.oppScore - diag1Opp[idx]
        totalAiLF += res.aiLiveFours - diag1AiLF[idx]; totalAiDF += res.aiDeadFours - diag1AiDF[idx]; totalAiLT += res.aiLiveThrees - diag1AiLT[idx]
        totalOppLF += res.oppLiveFours - diag1OppLF[idx]; totalOppDF += res.oppDeadFours - diag1OppDF[idx]; totalOppLT += res.oppLiveThrees - diag1OppLT[idx]
        diag1Ai[idx] = res.aiScore; diag1Opp[idx] = res.oppScore
        diag1AiLF[idx] = res.aiLiveFours; diag1AiDF[idx] = res.aiDeadFours; diag1AiLT[idx] = res.aiLiveThrees
        diag1OppLF[idx] = res.oppLiveFours; diag1OppDF[idx] = res.oppDeadFours; diag1OppLT[idx] = res.oppLiveThrees
    }

    private fun applyDiag2(idx: Int, res: CaroHeuristicEvaluator.LineEvalResult) {
        totalAiScore += res.aiScore - diag2Ai[idx]; totalOppScore += res.oppScore - diag2Opp[idx]
        totalAiLF += res.aiLiveFours - diag2AiLF[idx]; totalAiDF += res.aiDeadFours - diag2AiDF[idx]; totalAiLT += res.aiLiveThrees - diag2AiLT[idx]
        totalOppLF += res.oppLiveFours - diag2OppLF[idx]; totalOppDF += res.oppDeadFours - diag2OppDF[idx]; totalOppLT += res.oppLiveThrees - diag2OppLT[idx]
        diag2Ai[idx] = res.aiScore; diag2Opp[idx] = res.oppScore
        diag2AiLF[idx] = res.aiLiveFours; diag2AiDF[idx] = res.aiDeadFours; diag2AiLT[idx] = res.aiLiveThrees
        diag2OppLF[idx] = res.oppLiveFours; diag2OppDF[idx] = res.oppDeadFours; diag2OppLT[idx] = res.oppLiveThrees
    }

    /**
     * Điểm tĩnh thuần (khớp 100% với evaluateBoard).
     */
    fun currentScore(): Int {
        val total = totalAiScore - (totalOppScore * 11L) / 10L
        return total.coerceIn(Int.MIN_VALUE.toLong() + 1L, Int.MAX_VALUE.toLong() - 1L).toInt()
    }

    /**
     * Điểm đánh giá nhận biết Lượt đi (Tempo) & Tổ hợp Nước đôi (4-4, 4-3, 3-3) tại node lá.
     * Trả về điểm theo góc nhìn của [sideToMove].
     */
    fun evaluateForSideToMove(sideToMove: Player): Int {
        val myLF: Int; val myDF: Int; val myLT: Int
        val enLF: Int; val enDF: Int; val enLT: Int
        val baseScore: Long

        if (sideToMove == aiPlayer) {
            myLF = totalAiLF; myDF = totalAiDF; myLT = totalAiLT
            enLF = totalOppLF; enDF = totalOppDF; enLT = totalOppLT
            baseScore = totalAiScore - (totalOppScore * 11L) / 10L
        } else {
            myLF = totalOppLF; myDF = totalOppDF; myLT = totalOppLT
            enLF = totalAiLF; enDF = totalAiDF; enLT = totalAiLT
            baseScore = totalOppScore - (totalAiScore * 11L) / 10L
        }

        // 1. Đến lượt mình mà mình đang có 4 (mở hoặc chặn 1 đầu) -> thắng ngay lập tức!
        if (myLF > 0 || myDF > 0) {
            return 45_000_000
        }
        // 2. Đối thủ có 4 mở hoặc 2 đường 4 (Double Four) -> không thể đỡ nổi!
        if (enLF > 0 || enDF >= 2) {
            return -35_000_000
        }
        // 3. Đối thủ có Fork 4-3 (1 đường 4 + 1 đường 3 mở) -> ép đỡ 4 rồi mở 4 thắng chắc!
        if (enDF >= 1 && enLT >= 1) {
            return -20_000_000
        }

        var tacticalBonus = 0L
        // 4. Đến lượt mình, đối thủ không có 4, mà mình có 3 mở -> mở thành 4 mở thắng!
        if (enDF == 0 && myLT > 0) {
            tacticalBonus += 6_000_000L
        }
        // 5. Đối thủ có Song Tam (3-3) mà mình không có 4 phản công -> cực kỳ nguy hiểm!
        if (enLT >= 2) {
            tacticalBonus -= 8_000_000L
        }
        // 6. Bản thân mình có Song Tam (3-3)
        if (myLT >= 2) {
            tacticalBonus += 4_000_000L
        }

        val total = baseScore + tacticalBonus
        return total.coerceIn(Int.MIN_VALUE.toLong() + 1L, Int.MAX_VALUE.toLong() - 1L).toInt()
    }
}
