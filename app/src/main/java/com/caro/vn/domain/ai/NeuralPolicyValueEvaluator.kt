package com.caro.vn.domain.ai

import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Player

/**
 * Kết quả suy luận từ mạng nơ-ron Policy + Value (Step 3: AlphaZero / KataGomo trên Cloud GPU).
 * - [policyPriors]: mảng xác suất kích thước boardSize * boardSize cho các ô ứng viên.
 * - [value]: ước lượng tỷ lệ thắng trong khoảng [-1f, +1f] theo góc nhìn của [sideToMove].
 */
data class NeuralEvaluation(
    val policyPriors: FloatArray,
    val value: Float
)

/**
 * Giao diện cắm nóng (pluggable) cho bộ suy luận mạng nơ-ron (LiteRT / TFLite / ONNX Runtime).
 * Khi model `.tflite` được huấn luyện xong trên Cloud GPU và tải về qua OTA,
 * chỉ cần triển khai interface này và truyền vào Hybrid MCTS / Minimax Engine mà không phải sửa UI hay Rule Engine.
 */
interface NeuralPolicyValueEvaluator {
    val modelVersion: String
    val isReady: Boolean

    fun evaluate(
        board: Array<Array<Player?>>,
        sideToMove: Player,
        lastMove: Cell?,
        config: CaroRuleConfig
    ): NeuralEvaluation?
}
