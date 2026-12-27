package com.caro.vn.domain.ai

import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Player
import kotlin.random.Random

/**
 * Zobrist Hashing cho bàn cờ Caro kích thước bất kỳ (15x15, 20x20, 25x25...).
 * Cho phép cập nhật mã băm O(1) bằng phép XOR mỗi khi đặt/gỡ quân.
 */
internal class CaroZobristHasher(
    private val boardSize: Int,
    seed: Long = 0x5CA90123456789ABL
) {
    // [row * boardSize + col][playerOrdinal]
    private val pieceKeys: LongArray
    val sideToMoveKey: Long

    init {
        val rng = Random(seed)
        pieceKeys = LongArray(boardSize * boardSize * 2) { rng.nextLong() }
        sideToMoveKey = rng.nextLong()
    }

    fun pieceKey(row: Int, col: Int, player: Player): Long {
        val playerIdx = if (player == Player.X) 0 else 1
        return pieceKeys[((row * boardSize + col) shl 1) or playerIdx]
    }

    fun computeHash(board: Array<Array<Player?>>, sideToMove: Player): Long {
        var hash = 0L
        for (r in 0 until boardSize) {
            val rowCells = board[r]
            for (c in 0 until boardSize) {
                val p = rowCells[c]
                if (p != null) {
                    hash = hash xor pieceKey(r, c, p)
                }
            }
        }
        if (sideToMove == Player.O) {
            hash = hash xor sideToMoveKey
        }
        return hash
    }
}

/**
 * Transposition Table dùng mảng nguyên thuỷ cố định (zero-GC) cho PVS/Alpha-Beta.
 * Lưu trữ (key, depth, score, flag, bestMove) để tránh tính lại các thế cờ hoán vị trùng nhau.
 */
internal class CaroTranspositionTable(
    private val boardSize: Int,
    sizePowerOfTwo: Int = 17 // 131,072 entries (~3.0 MB)
) {
    companion object {
        const val FLAG_NONE: Byte = 0
        const val FLAG_EXACT: Byte = 1
        const val FLAG_LOWER: Byte = 2
        const val FLAG_UPPER: Byte = 3
        const val NO_MOVE: Short = -1
    }

    private val size = 1 shl sizePowerOfTwo
    private val mask = size - 1

    private val keys = LongArray(size)
    private val scores = IntArray(size)
    private val depths = ByteArray(size)
    private val flags = ByteArray(size)
    private val bestMoves = ShortArray(size) { NO_MOVE }

    fun clear() {
        flags.fill(FLAG_NONE)
        bestMoves.fill(NO_MOVE)
    }

    fun encodeMove(cell: Cell): Short = (cell.row * boardSize + cell.col).toShort()

    fun decodeMove(encoded: Short): Cell? {
        if (encoded < 0) return null
        val idx = encoded.toInt()
        return Cell(idx / boardSize, idx % boardSize)
    }

    fun probeBestMove(hash: Long): Cell? {
        val slot = (hash.toInt()) and mask
        if (flags[slot] != FLAG_NONE && keys[slot] == hash) {
            return decodeMove(bestMoves[slot])
        }
        return null
    }

    /**
     * Tra cứu bảng băm. Trả về [Int.MIN_VALUE] nếu không đủ điều kiện cắt tỉa ngay.
     */
    fun probeScore(hash: Long, depth: Int, alpha: Int, beta: Int): Int {
        val slot = (hash.toInt()) and mask
        val flag = flags[slot]
        if (flag == FLAG_NONE || keys[slot] != hash) return Int.MIN_VALUE
        if (depths[slot].toInt() < depth) return Int.MIN_VALUE

        val score = scores[slot]
        return when (flag) {
            FLAG_EXACT -> score
            FLAG_LOWER -> if (score >= beta) score else Int.MIN_VALUE
            FLAG_UPPER -> if (score <= alpha) score else Int.MIN_VALUE
            else -> Int.MIN_VALUE
        }
    }

    fun store(hash: Long, depth: Int, score: Int, flag: Byte, bestMove: Cell?) {
        val slot = (hash.toInt()) and mask
        val existingFlag = flags[slot]
        // Ưu tiên giữ nhánh sâu hơn nếu đụng độ khác key; luôn ghi đè nếu cùng key hoặc độ sâu >= cũ
        if (existingFlag == FLAG_NONE || keys[slot] == hash || depth >= depths[slot].toInt()) {
            keys[slot] = hash
            scores[slot] = score
            depths[slot] = depth.coerceIn(0, 127).toByte()
            flags[slot] = flag
            bestMoves[slot] = if (bestMove != null) encodeMove(bestMove) else NO_MOVE
        }
    }
}

/**
 * Bảng băm gọn cho VCF: ghi nhớ các trạng thái đã chứng minh KHÔNG có đường VCF ở độ sâu >= depthLeft.
 */
internal class VcfFailTable(sizePowerOfTwo: Int = 15) { // 32,768 entries
    private val size = 1 shl sizePowerOfTwo
    private val mask = size - 1
    private val keys = LongArray(size)
    private val maxFailedDepth = ByteArray(size)

    fun clear() {
        maxFailedDepth.fill(0)
    }

    fun isKnownFail(hash: Long, depthLeft: Int): Boolean {
        val slot = (hash.toInt()) and mask
        return keys[slot] == hash && maxFailedDepth[slot].toInt() >= depthLeft
    }

    fun recordFail(hash: Long, depthLeft: Int) {
        val slot = (hash.toInt()) and mask
        val d = depthLeft.coerceIn(1, 127).toByte()
        if (keys[slot] != hash || d > maxFailedDepth[slot]) {
            keys[slot] = hash
            maxFailedDepth[slot] = d
        }
    }
}
