package com.caro.vn.domain.ai

import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player

/**
 * Giao diện AI cho cờ Caro Luật Việt Nam (pure Kotlin, không phụ thuộc Android Framework).
 */
interface CaroAI {
    /**
     * Tìm nước đi tốt nhất cho [aiPlayer] theo [difficulty].
     * Luôn thực thi ngoài Main Thread (mặc định trên Dispatchers.Default).
     * Trả về null nếu bàn cờ đã đầy.
     */
    suspend fun findBestMove(
        board: Array<Array<Player?>>,
        aiPlayer: Player,
        difficulty: Difficulty
    ): Cell?

    /**
     * Phiên bản đồng bộ phục vụ kiểm thử hoặc gọi từ worker thread có sẵn.
     */
    fun findBestMoveSync(
        board: Array<Array<Player?>>,
        aiPlayer: Player,
        difficulty: Difficulty
    ): Cell?
}
