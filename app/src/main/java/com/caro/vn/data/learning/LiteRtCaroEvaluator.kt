package com.caro.vn.data.learning

import com.caro.vn.domain.ai.NeuralEvaluation
import com.caro.vn.domain.ai.NeuralPolicyValueEvaluator
import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Player
import org.tensorflow.lite.Interpreter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Bộ suy luận Mạng Nơ-ron trên thiết bị Android dùng Google LiteRT (TFLite).
 * - Đọc trực tiếp file `caro_vn_20x20.tflite` được huấn luyện trên Google Colab GPU và tải OTA về máy.
 * - Đầu vào: Tensor NHWC [1, boardSize, boardSize, 5] (me, opp, empty, lastMove, vnRule).
 * - Đầu ra: policy [1, boardSize * boardSize] và value [1, 1] trong [-1f, +1f].
 * - Khi chưa có file model trên máy, [isReady] = false và engine tự động dùng thuần Minimax/PVS/VCF.
 */
class LiteRtCaroEvaluator(
    private val boardSize: Int = 20
) : NeuralPolicyValueEvaluator {

    private val lock = Any()
    @Volatile
    private var interpreter: Interpreter? = null
    @Volatile
    private var loadedVersion: String = "none"

    override val modelVersion: String
        get() = loadedVersion

    override val isReady: Boolean
        get() = interpreter != null

    /**
     * Nạp hoặc nóng-cập-nhật (hot-reload) model `.tflite` từ bộ nhớ cục bộ.
     */
    fun loadFromFile(modelFile: File, version: String): Boolean = synchronized(lock) {
        if (!modelFile.exists() || modelFile.length() == 0L) return false
        return runCatching {
            val options = Interpreter.Options().apply {
                setNumThreads(2)
            }
            val newInterpreter = Interpreter(modelFile, options)
            val old = interpreter
            interpreter = newInterpreter
            loadedVersion = version
            old?.close()
            true
        }.getOrDefault(false)
    }

    override fun evaluate(
        board: Array<Array<Player?>>,
        sideToMove: Player,
        lastMove: Cell?,
        config: CaroRuleConfig
    ): NeuralEvaluation? {
        if (config.boardSize != boardSize) return null
        val activeInterpreter = interpreter ?: return null

        return synchronized(lock) {
            runCatching {
                val inputBuffer = ByteBuffer
                    .allocateDirect(4 * boardSize * boardSize * 5)
                    .order(ByteOrder.nativeOrder())

                val opponent = sideToMove.opponent()
                val vnRuleVal = if (config.blockTwoEndsNoWin) 1f else 0f

                for (r in 0 until boardSize) {
                    val rowCells = board[r]
                    for (c in 0 until boardSize) {
                        val p = rowCells[c]
                        inputBuffer.putFloat(if (p == sideToMove) 1f else 0f)
                        inputBuffer.putFloat(if (p == opponent) 1f else 0f)
                        inputBuffer.putFloat(if (p == null) 1f else 0f)
                        inputBuffer.putFloat(if (lastMove != null && lastMove.row == r && lastMove.col == c) 1f else 0f)
                        inputBuffer.putFloat(vnRuleVal)
                    }
                }
                inputBuffer.rewind()

                val policyOut = Array(1) { FloatArray(boardSize * boardSize) }
                val valueOut = Array(1) { FloatArray(1) }

                val outputs = mutableMapOf<Int, Any>()
                // Khớp động theo kích thước output tensor (không phụ thuộc thứ tự policy/value khi export)
                val out0Shape = activeInterpreter.getOutputTensor(0).shape()
                if (out0Shape.last() == boardSize * boardSize) {
                    outputs[0] = policyOut
                    outputs[1] = valueOut
                } else {
                    outputs[0] = valueOut
                    outputs[1] = policyOut
                }

                activeInterpreter.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputs)
                NeuralEvaluation(
                    policyPriors = policyOut[0],
                    value = valueOut[0][0].coerceIn(-1f, 1f)
                )
            }.getOrNull()
        }
    }

    fun close() = synchronized(lock) {
        interpreter?.close()
        interpreter = null
        loadedVersion = "none"
    }
}
