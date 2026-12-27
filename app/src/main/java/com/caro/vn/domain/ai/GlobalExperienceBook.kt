package com.caro.vn.domain.ai

import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Player
import java.util.concurrent.ConcurrentHashMap

/**
 * Kho tri thức kinh nghiệm AI (Global Cloud Book + Local Mistake Learning).
 * - Lưu theo Zobrist Hash của thế cờ -> điểm thưởng/phạt cho từng nước đi.
 * - Khi đồng bộ từ Cloud (Global Book đã được Deep Verifier kiểm chứng), nước chuẩn được ưu tiên tra cứu O(1).
 * - Khi AI thua trên máy, các nước bước ngoặt của AI bị trừ điểm để ván sau tự né sai lầm cũ.
 */
interface ExperienceBook {
    fun lookupVerifiedBestMove(boardHash: Long): Cell?
    fun getMoveBias(boardHash: Long, cell: Cell): Int
    fun recordGameOutcome(
        boardSize: Int,
        moves: List<Pair<Cell, Player>>,
        aiPlayer: Player,
        winner: Player?
    )
}

class InMemoryExperienceBook(
    private val boardSize: Int
) : ExperienceBook {

    private val hasher = CaroZobristHasher(boardSize)

    // hash -> Verified best move từ Cloud Global Book (nếu có)
    private val verifiedBestMoves = ConcurrentHashMap<Long, Cell>()

    // hash -> (encodedCell -> biasScore: âm là né nước từng thua, dương là ưu tiên nước từng thắng)
    private val moveBiases = ConcurrentHashMap<Long, ConcurrentHashMap<Int, Int>>()

    override fun lookupVerifiedBestMove(boardHash: Long): Cell? = verifiedBestMoves[boardHash]

    override fun getMoveBias(boardHash: Long, cell: Cell): Int {
        val map = moveBiases[boardHash] ?: return 0
        return map[cell.row * boardSize + cell.col] ?: 0
    }

    fun putVerifiedBestMove(boardHash: Long, cell: Cell) {
        verifiedBestMoves[boardHash] = cell
    }

    override fun recordGameOutcome(
        boardSize: Int,
        moves: List<Pair<Cell, Player>>,
        aiPlayer: Player,
        winner: Player?
    ) {
        if (boardSize != this.boardSize || winner == null || moves.size < 4) return

        val aiWon = winner == aiPlayer
        // Chỉ học từ 8 nước cuối của ván đấu (vùng bước ngoặt quyết định thắng/thua)
        val focusStartIndex = (moves.size - 10).coerceAtLeast(0)

        var hash = 0L
        var sideToMove = Player.X
        for (i in moves.indices) {
            val (cell, player) = moves[i]
            val currentHash = if (sideToMove == Player.O) hash xor hasher.sideToMoveKey else hash

            if (i >= focusStartIndex && player == aiPlayer) {
                // Nước càng gần cuối ván trọng số học càng lớn
                val recencyFactor = (i - focusStartIndex + 1)
                val delta = if (aiWon) {
                    recencyFactor * 1_500
                } else {
                    -recencyFactor * 12_000
                }
                val cellMap = moveBiases.computeIfAbsent(currentHash) { ConcurrentHashMap() }
                val key = cell.row * boardSize + cell.col
                cellMap.merge(key, delta) { old, add -> (old + add).coerceIn(-250_000, 150_000) }
            }

            hash = hash xor hasher.pieceKey(cell.row, cell.col, player)
            sideToMove = sideToMove.opponent()
        }
    }

    /**
     * Xuất bảng kinh nghiệm dạng văn bản gọn (mỗi dòng: hash|cellIdx|bias) để lưu bền vững / đồng bộ.
     */
    fun serializeBiases(): String = buildString {
        for ((hash, cells) in moveBiases) {
            for ((cellIdx, bias) in cells) {
                if (bias != 0) {
                    append(hash).append('|').append(cellIdx).append('|').append(bias).append('\n')
                }
            }
        }
    }

    fun loadBiases(serialized: String) {
        serialized.lineSequence().forEach { line ->
            val parts = line.trim().split('|')
            if (parts.size == 3) {
                val hash = parts[0].toLongOrNull() ?: return@forEach
                val cellIdx = parts[1].toIntOrNull() ?: return@forEach
                val bias = parts[2].toIntOrNull() ?: return@forEach
                val cellMap = moveBiases.computeIfAbsent(hash) { ConcurrentHashMap() }
                cellMap[cellIdx] = bias
            }
        }
    }

    fun learnedPositionCount(): Int = moveBiases.size + verifiedBestMoves.size
}
