package com.caro.vn.domain.ai

import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.model.WinResult
import com.caro.vn.domain.rule.VietnamCaroRuleEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Triển khai CaroAI nâng cao (Giai đoạn 1 + 2):
 * - Candidate Generation bán kính 2
 * - Incremental Evaluation O(1) mỗi nước đi (chỉ cập nhật 4 đường đi qua ô mới đánh)
 * - Zobrist Hashing + Transposition Table (zero-GC)
 * - Move Ordering: TT Best Move -> Fork/Local Heuristic -> Killer Moves -> History Heuristic
 * - Principal Variation Search (PVS / Negamax Alpha-Beta) + Iterative Deepening (depth 2..8)
 * - Deep Attacking VCF (depth 14) + Defensive VCF (lọc nước hóa giải đòn ép thắng của đối thủ)
 */
class MinimaxCaroAI(
    private val config: CaroRuleConfig = CaroRuleConfig(),
    private val ruleEngine: VietnamCaroRuleEngine = VietnamCaroRuleEngine(config),
    private val evaluator: CaroHeuristicEvaluator = CaroHeuristicEvaluator(config),
    private val experienceBook: ExperienceBook? = null,
    private val neuralEvaluator: NeuralPolicyValueEvaluator? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val random: Random = Random.Default,
    private val hardTimeBudgetMs: Long = 1_500L,
    private val onSearchThreadObserved: ((String) -> Unit)? = null
) : CaroAI {

    companion object {
        private const val CANDIDATE_RADIUS = 2
        private const val EASY_NOISE_BOUND = 2_500
        private const val MEDIUM_MAX_CANDIDATES = 20
        private const val MEDIUM_MAX_DEPTH = 4
        private const val HARD_ROOT_CANDIDATES = 24
        private const val HARD_INNER_CANDIDATES = 16
        private const val HARD_MAX_DEPTH = 10
        private const val MAX_PLY = 20
        private const val MAX_CHECK_EXTENSION_PLY = 12
        private const val VCF_ATTACK_MAX_DEPTH = 16
        private const val VCF_DEFENSE_MAX_DEPTH = 12
        private const val WIN_SCORE_BASE = CaroHeuristicEvaluator.SCORE_WIN
        private const val WIN_THRESHOLD = WIN_SCORE_BASE / 2
    }

    private class SearchTimeoutException : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private data class ScoredMove(val cell: Cell, val score: Int)

    private val hasher = CaroZobristHasher(config.boardSize)
    private val transpositionTable = CaroTranspositionTable(config.boardSize)
    private val vcfFailTable = VcfFailTable()

    override suspend fun findBestMove(
        board: Array<Array<Player?>>,
        aiPlayer: Player,
        difficulty: Difficulty
    ): Cell? = withContext(dispatcher) {
        onSearchThreadObserved?.invoke(Thread.currentThread().name)
        findBestMoveSync(board, aiPlayer, difficulty)
    }

    override fun findBestMoveSync(
        board: Array<Array<Player?>>,
        aiPlayer: Player,
        difficulty: Difficulty
    ): Cell? {
        val size = config.boardSize
        val workBoard = Array(size) { r -> board[r].copyOf() }
        var totalMoves = 0
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (workBoard[r][c] != null) totalMoves++
            }
        }

        val maxMoves = size * size
        if (totalMoves >= maxMoves) return null
        if (totalMoves == 0) return Cell(size / 2, size / 2)

        val candidates = generateCandidates(workBoard)
        if (candidates.isEmpty()) return null

        val opponent = aiPlayer.opponent()

        // 1. Kiểm tra thắng ngay trong 1 nước (áp dụng mọi cấp độ)
        findImmediateWinningMove(workBoard, candidates, aiPlayer, totalMoves)?.let { return it }

        // 2. Với MEDIUM và HARD: bắt buộc chặn nếu đối thủ sắp thắng trong 1 nước
        if (difficulty != Difficulty.EASY) {
            val opponentWins = findAllWinningMoves(workBoard, candidates, opponent, totalMoves)
            if (opponentWins.isNotEmpty()) {
                return opponentWins.maxByOrNull {
                    evaluator.evaluateMoveLocal(workBoard, it.row, it.col, aiPlayer)
                }
            }
        }

        return when (difficulty) {
            Difficulty.EASY -> findMoveEasy(workBoard, candidates, aiPlayer)
            Difficulty.MEDIUM -> findMoveMedium(workBoard, candidates, aiPlayer, totalMoves)
            Difficulty.HARD -> findMoveHard(workBoard, candidates, aiPlayer, totalMoves)
        }
    }

    private fun findMoveEasy(
        board: Array<Array<Player?>>,
        candidates: List<Cell>,
        aiPlayer: Player
    ): Cell {
        val incEval = IncrementalBoardEvaluator(config, evaluator, aiPlayer)
        incEval.initFromBoard(board)

        var bestCell = candidates.first()
        var bestScore = Int.MIN_VALUE

        for (cell in candidates) {
            board[cell.row][cell.col] = aiPlayer
            incEval.updateAt(board, cell.row, cell.col)
            val eval = incEval.currentScore()
            board[cell.row][cell.col] = null
            incEval.updateAt(board, cell.row, cell.col)

            val noise = random.nextInt(-EASY_NOISE_BOUND, EASY_NOISE_BOUND + 1)
            val noisyScore = eval + noise
            if (noisyScore > bestScore) {
                bestScore = noisyScore
                bestCell = cell
            }
        }

        return bestCell
    }

    private fun findMoveMedium(
        board: Array<Array<Player?>>,
        candidates: List<Cell>,
        aiPlayer: Player,
        totalMoves: Int
    ): Cell {
        // Ngân sách Vừa tỷ lệ thuận (~30% của Khó), kết hợp Fork cơ bản + Iterative Deepening PVS depth 2..4
        val mediumBudgetMs = (hardTimeBudgetMs * 3L / 10L).coerceIn(180L, 600L)
        val deadlineNanos = System.nanoTime() + mediumBudgetMs * 1_000_000L
        val opponent = aiPlayer.opponent()

        // 1. Nếu AI tạo được 4 mở / 4-4 / 4-3 ngay -> đánh luôn
        for (cell in candidates) {
            val t = evaluator.classifyMoveThreat(board, cell.row, cell.col, aiPlayer)
            if (t.severity >= CaroHeuristicEvaluator.MoveThreatLevel.FOUR_THREE.severity) {
                return cell
            }
        }

        val incEval = IncrementalBoardEvaluator(config, evaluator, aiPlayer)
        incEval.initFromBoard(board)

        var ordered = orderCandidates(
            board = board,
            candidates = candidates,
            player = aiPlayer,
            limit = MEDIUM_MAX_CANDIDATES,
            ttBestMove = null,
            killer1 = null,
            killer2 = null,
            history = null
        )

        var bestMoveOverall = ordered.first()
        var nodesVisited = 0

        for (targetDepth in 2..MEDIUM_MAX_DEPTH) {
            if (System.nanoTime() >= deadlineNanos) break
            try {
                var bestAtDepth = ordered.first()
                var bestScore = -WIN_SCORE_BASE * 2
                var alpha = -WIN_SCORE_BASE * 2
                val beta = WIN_SCORE_BASE * 2

                for (cell in ordered) {
                    if (System.nanoTime() >= deadlineNanos) throw SearchTimeoutException()
                    board[cell.row][cell.col] = aiPlayer
                    incEval.updateAt(board, cell.row, cell.col)
                    val score = try {
                        -pvsNegamax(
                            board = board,
                            incEval = incEval,
                            depth = targetDepth - 1,
                            ply = 1,
                            alpha = -beta,
                            beta = -alpha,
                            currentPlayer = opponent,
                            aiPlayer = aiPlayer,
                            lastMove = cell,
                            totalMoves = totalMoves + 1,
                            hash = 0L,
                            useTT = false,
                            maxCandidates = 12,
                            killers = null,
                            history = null,
                            deadlineNanos = deadlineNanos,
                            nodesCounter = { ++nodesVisited }
                        )
                    } finally {
                        board[cell.row][cell.col] = null
                        incEval.updateAt(board, cell.row, cell.col)
                    }

                    if (score > bestScore) {
                        bestScore = score
                        bestAtDepth = cell
                    }
                    if (score > alpha) alpha = score
                    if (bestScore >= WIN_THRESHOLD) break
                }

                bestMoveOverall = bestAtDepth
                if (bestAtDepth != ordered.first()) {
                    val reordered = ArrayList<Cell>(ordered.size)
                    reordered.add(bestAtDepth)
                    for (c in ordered) if (c != bestAtDepth) reordered.add(c)
                    ordered = reordered
                }
                if (bestScore >= WIN_THRESHOLD) break
            } catch (_: SearchTimeoutException) {
                break
            }
        }

        return bestMoveOverall
    }

    private fun findMoveHard(
        board: Array<Array<Player?>>,
        candidates: List<Cell>,
        aiPlayer: Player,
        totalMoves: Int
    ): Cell {
        val startNanos = System.nanoTime()
        val totalDeadlineNanos = startNanos + hardTimeBudgetMs * 1_000_000L
        val vcfAttackBudgetMs = (hardTimeBudgetMs * 15L / 100L).coerceIn(80L, 260L)
        val vcfDefenseBudgetMs = (hardTimeBudgetMs * 16L / 100L).coerceIn(80L, 260L)
        val counterVcfReserveMs = (hardTimeBudgetMs * 12L / 100L).coerceIn(60L, 200L)
        val pvsDeadlineNanos = totalDeadlineNanos - counterVcfReserveMs * 1_000_000L
        val rootHash = hasher.computeHash(board, aiPlayer)

        // 0. Tra cứu Cloud Global Verified Book (O(1)) nếu thế cờ đã có lời giải chuẩn
        experienceBook?.lookupVerifiedBestMove(rootHash)?.let { bookMove ->
            if (bookMove.row in 0 until config.boardSize &&
                bookMove.col in 0 until config.boardSize &&
                board[bookMove.row][bookMove.col] == null
            ) {
                return bookMove
            }
        }

        // 1. Deep Attacking VCF (Victory by Continuous Four, depth 16) có Zobrist Fail-Table
        vcfFailTable.clear()
        val vcfAttackDeadline = min(pvsDeadlineNanos, startNanos + vcfAttackBudgetMs * 1_000_000L)
        val vcfWinMove = findVcfMove(
            board = board,
            attacker = aiPlayer,
            totalMoves = totalMoves,
            depthLeft = VCF_ATTACK_MAX_DEPTH,
            hash = rootHash,
            deadlineNanos = vcfAttackDeadline
        )
        if (vcfWinMove != null) {
            return vcfWinMove
        }

        val opponent = aiPlayer.opponent()

        // 1.5. Quét tử huyệt Fork (4 mở / Double-4 / Fork 4-3 / Double-3) cho cả AI và đối thủ
        var bestAiForkMove: Cell? = null
        var bestAiForkSeverity = 0
        val aiCounterFourMoves = ArrayList<Cell>()
        val oppLiveFourCells = ArrayList<Cell>()     // LIVE_FOUR (nguy hiểm tuyệt đối số 1)
        val oppLethalForkCells = ArrayList<Cell>()   // DOUBLE_FOUR, FOUR_THREE
        val oppDoubleThreeCells = ArrayList<Cell>()

        for (cell in candidates) {
            val aiThreat = evaluator.classifyMoveThreat(board, cell.row, cell.col, aiPlayer)
            if (aiThreat.severity >= CaroHeuristicEvaluator.MoveThreatLevel.FOUR_THREE.severity &&
                aiThreat.severity > bestAiForkSeverity
            ) {
                bestAiForkSeverity = aiThreat.severity
                bestAiForkMove = cell
            }
            if (aiThreat == CaroHeuristicEvaluator.MoveThreatLevel.DEAD_FOUR ||
                aiThreat.severity >= CaroHeuristicEvaluator.MoveThreatLevel.FOUR_THREE.severity
            ) {
                aiCounterFourMoves.add(cell)
            }

            val oppThreat = evaluator.classifyMoveThreat(board, cell.row, cell.col, opponent)
            when {
                oppThreat == CaroHeuristicEvaluator.MoveThreatLevel.LIVE_FOUR -> oppLiveFourCells.add(cell)
                oppThreat.severity >= CaroHeuristicEvaluator.MoveThreatLevel.FOUR_THREE.severity -> oppLethalForkCells.add(cell)
                oppThreat == CaroHeuristicEvaluator.MoveThreatLevel.DOUBLE_THREE -> oppDoubleThreeCells.add(cell)
            }
        }

        // Nếu AI có nước tạo 4 mở / Double-4 / Fork 4-3 ngay (và đối thủ không thắng ngay trong 1 nước) -> đánh ngay!
        if (bestAiForkMove != null) {
            return bestAiForkMove
        }

        // 2. Sắp xếp ứng viên gốc (kết hợp ExperienceBook + trực giác Neural Policy nếu model .tflite đã sẵn sàng)
        val neuralPriors = if (neuralEvaluator?.isReady == true) {
            neuralEvaluator.evaluate(board, aiPlayer, null, config)?.policyPriors
        } else {
            null
        }
        val initialOrdered = orderCandidates(
            board = board,
            candidates = candidates,
            player = aiPlayer,
            limit = HARD_ROOT_CANDIDATES,
            ttBestMove = transpositionTable.probeBestMove(rootHash),
            killer1 = null,
            killer2 = null,
            history = null,
            rootHashForBook = rootHash,
            neuralPriors = neuralPriors
        )

        // Fork Intersection Guard theo đúng thứ bậc nguy hiểm: LIVE_FOUR > DOUBLE_FOUR/FOUR_THREE > DOUBLE_THREE
        // Lưu ý: tới bước này AI đã chứng minh KHÔNG có VCF thắng ngay và KHÔNG có LIVE_FOUR/4-3/4-4.
        // Do đó khi đối thủ đe dọa LIVE_FOUR, mọi nước DEAD_FOUR đơn lẻ (spite-four như n10, m13, p16)
        // chỉ đẩy thua qua đường chân trời (Horizon Effect) và còn tặng quân miễn phí cho đối thủ -> loại bỏ!
        var rootMoves: List<Cell> = when {
            oppLiveFourCells.isNotEmpty() -> {
                orderCandidates(
                    board = board,
                    candidates = oppLiveFourCells,
                    player = aiPlayer,
                    limit = oppLiveFourCells.size,
                    ttBestMove = transpositionTable.probeBestMove(rootHash),
                    killer1 = null,
                    killer2 = null,
                    history = null,
                    rootHashForBook = rootHash
                )
            }
            oppLethalForkCells.isNotEmpty() -> {
                val mustConsider = LinkedHashSet<Cell>(oppLethalForkCells.size + aiCounterFourMoves.size)
                mustConsider.addAll(oppLethalForkCells)
                mustConsider.addAll(aiCounterFourMoves)
                orderCandidates(
                    board = board,
                    candidates = mustConsider.toList(),
                    player = aiPlayer,
                    limit = mustConsider.size,
                    ttBestMove = transpositionTable.probeBestMove(rootHash),
                    killer1 = null,
                    killer2 = null,
                    history = null,
                    rootHashForBook = rootHash
                )
            }
            oppDoubleThreeCells.isNotEmpty() -> {
                val mustConsider = LinkedHashSet<Cell>(oppDoubleThreeCells.size + aiCounterFourMoves.size + 4)
                mustConsider.addAll(oppDoubleThreeCells)
                mustConsider.addAll(aiCounterFourMoves)
                // Giữ thêm top 4 nước tấn công mạnh nhất của AI (phòng trường hợp AI có 3 mở đối công)
                for (c in initialOrdered.take(4)) mustConsider.add(c)
                orderCandidates(
                    board = board,
                    candidates = mustConsider.toList(),
                    player = aiPlayer,
                    limit = mustConsider.size,
                    ttBestMove = transpositionTable.probeBestMove(rootHash),
                    killer1 = null,
                    killer2 = null,
                    history = null,
                    rootHashForBook = rootHash
                )
            }
            else -> initialOrdered
        }

        // 2.5. Defensive VCF: nếu đối thủ có đòn ép thắng liên hoàn, lọc ra các nước hóa giải
        val vcfDefenseDeadline = min(pvsDeadlineNanos, System.nanoTime() + vcfDefenseBudgetMs * 1_000_000L)
        val oppRootHash = hasher.computeHash(board, opponent)
        if (rootMoves.size > 1 && System.nanoTime() < vcfDefenseDeadline) {
            vcfFailTable.clear()
            val oppVcfThreat = findVcfMove(
                board = board,
                attacker = opponent,
                totalMoves = totalMoves,
                depthLeft = VCF_DEFENSE_MAX_DEPTH,
                hash = oppRootHash,
                deadlineNanos = vcfDefenseDeadline
            )
            if (oppVcfThreat != null) {
                val safeMoves = ArrayList<Cell>(rootMoves.size)
                for (move in rootMoves) {
                    if (System.nanoTime() >= vcfDefenseDeadline) break

                    board[move.row][move.col] = aiPlayer
                    val nextOppHash = oppRootHash xor hasher.pieceKey(move.row, move.col, aiPlayer)
                    vcfFailTable.clear()
                    val oppStillWins = findVcfMove(
                        board = board,
                        attacker = opponent,
                        totalMoves = totalMoves + 1,
                        depthLeft = VCF_DEFENSE_MAX_DEPTH - 2,
                        hash = nextOppHash,
                        deadlineNanos = vcfDefenseDeadline
                    ) != null
                    board[move.row][move.col] = null

                    if (!oppStillWins) {
                        safeMoves.add(move)
                    }
                }
                if (safeMoves.isNotEmpty()) {
                    rootMoves = safeMoves
                }
            }
        }

        if (rootMoves.size == 1) return rootMoves.first()

        // 3. Iterative Deepening PVS (Negamax + Alpha-Beta + Zobrist TT + Incremental Eval + Killers + History)
        val incEval = IncrementalBoardEvaluator(config, evaluator, aiPlayer)
        incEval.initFromBoard(board)

        val killers = Array(MAX_PLY) { arrayOfNulls<Cell>(2) }
        val history = IntArray(config.boardSize * config.boardSize)
        var bestMoveOverall = rootMoves.first()
        var nodesVisited = 0

        for (targetDepth in 2..HARD_MAX_DEPTH) {
            if (System.nanoTime() >= pvsDeadlineNanos) break

            try {
                var bestMoveAtDepth = rootMoves.first()
                var bestScoreAtDepth = -WIN_SCORE_BASE * 2
                var alpha = -WIN_SCORE_BASE * 2
                val beta = WIN_SCORE_BASE * 2

                for (index in rootMoves.indices) {
                    if (System.nanoTime() >= pvsDeadlineNanos) throw SearchTimeoutException()
                    val cell = rootMoves[index]

                    board[cell.row][cell.col] = aiPlayer
                    incEval.updateAt(board, cell.row, cell.col)
                    val childHash = rootHash xor hasher.pieceKey(cell.row, cell.col, aiPlayer) xor hasher.sideToMoveKey

                    val score = try {
                        if (index == 0) {
                            -pvsNegamax(
                                board = board,
                                incEval = incEval,
                                depth = targetDepth - 1,
                                ply = 1,
                                alpha = -beta,
                                beta = -alpha,
                                currentPlayer = opponent,
                                aiPlayer = aiPlayer,
                                lastMove = cell,
                                totalMoves = totalMoves + 1,
                                hash = childHash,
                                useTT = true,
                                maxCandidates = HARD_INNER_CANDIDATES,
                                killers = killers,
                                history = history,
                                deadlineNanos = pvsDeadlineNanos,
                                nodesCounter = { ++nodesVisited }
                            )
                        } else {
                            // Null-Window Search (PVS)
                            var s = -pvsNegamax(
                                board = board,
                                incEval = incEval,
                                depth = targetDepth - 1,
                                ply = 1,
                                alpha = -alpha - 1,
                                beta = -alpha,
                                currentPlayer = opponent,
                                aiPlayer = aiPlayer,
                                lastMove = cell,
                                totalMoves = totalMoves + 1,
                                hash = childHash,
                                useTT = true,
                                maxCandidates = HARD_INNER_CANDIDATES,
                                killers = killers,
                                history = history,
                                deadlineNanos = pvsDeadlineNanos,
                                nodesCounter = { ++nodesVisited }
                            )
                            if (s > alpha && s < beta) {
                                s = -pvsNegamax(
                                    board = board,
                                    incEval = incEval,
                                    depth = targetDepth - 1,
                                    ply = 1,
                                    alpha = -beta,
                                    beta = -alpha,
                                    currentPlayer = opponent,
                                    aiPlayer = aiPlayer,
                                    lastMove = cell,
                                    totalMoves = totalMoves + 1,
                                    hash = childHash,
                                    useTT = true,
                                    maxCandidates = HARD_INNER_CANDIDATES,
                                    killers = killers,
                                    history = history,
                                    deadlineNanos = pvsDeadlineNanos,
                                    nodesCounter = { ++nodesVisited }
                                )
                            }
                            s
                        }
                    } finally {
                        board[cell.row][cell.col] = null
                        incEval.updateAt(board, cell.row, cell.col)
                    }

                    if (score > bestScoreAtDepth) {
                        bestScoreAtDepth = score
                        bestMoveAtDepth = cell
                    }
                    if (score > alpha) {
                        alpha = score
                    }
                    if (bestScoreAtDepth >= WIN_THRESHOLD) break
                }

                bestMoveOverall = bestMoveAtDepth
                transpositionTable.store(
                    hash = rootHash,
                    depth = targetDepth,
                    score = bestScoreAtDepth,
                    flag = CaroTranspositionTable.FLAG_EXACT,
                    bestMove = bestMoveAtDepth
                )

                // Đưa nước PV lên đầu cho lần lặp sâu hơn
                if (bestMoveAtDepth != rootMoves.first()) {
                    val reordered = ArrayList<Cell>(rootMoves.size)
                    reordered.add(bestMoveAtDepth)
                    for (c in rootMoves) {
                        if (c != bestMoveAtDepth) reordered.add(c)
                    }
                    rootMoves = reordered
                }

                if (bestScoreAtDepth >= WIN_THRESHOLD) break
            } catch (_: SearchTimeoutException) {
                break
            }
        }

        // 4. Post-PVS Counter-VCF Guard: kiểm tra top 5 nước tốt nhất tránh tự "mớm" nước phản công 4 (như n13 -> n14)
        if (System.nanoTime() < totalDeadlineNanos) {
            val topToVerify = rootMoves.take(5)
            for (candidate in topToVerify) {
                if (System.nanoTime() >= totalDeadlineNanos) break
                board[candidate.row][candidate.col] = aiPlayer
                val nextOppHash = oppRootHash xor hasher.pieceKey(candidate.row, candidate.col, aiPlayer)
                vcfFailTable.clear()
                val allowsCounterVcf = findVcfMove(
                    board = board,
                    attacker = opponent,
                    totalMoves = totalMoves + 1,
                    depthLeft = VCF_DEFENSE_MAX_DEPTH,
                    hash = nextOppHash,
                    deadlineNanos = totalDeadlineNanos
                ) != null
                board[candidate.row][candidate.col] = null

                if (!allowsCounterVcf) {
                    return candidate
                }
            }
        }

        return bestMoveOverall
    }

    /**
     * Negamax Principal Variation Search (PVS) kết hợp Zobrist TT, Incremental Evaluation,
     * Killer Moves và History Heuristic.
     * Giá trị trả về luôn theo góc nhìn của [currentPlayer].
     */
    private fun pvsNegamax(
        board: Array<Array<Player?>>,
        incEval: IncrementalBoardEvaluator,
        depth: Int,
        ply: Int,
        alpha: Int,
        beta: Int,
        currentPlayer: Player,
        aiPlayer: Player,
        lastMove: Cell,
        totalMoves: Int,
        hash: Long,
        useTT: Boolean,
        maxCandidates: Int,
        killers: Array<Array<Cell?>>?,
        history: IntArray?,
        deadlineNanos: Long,
        nodesCounter: () -> Int
    ): Int {
        val nodes = nodesCounter()
        if (deadlineNanos != Long.MAX_VALUE && (nodes and 0x7F) == 0 && System.nanoTime() >= deadlineNanos) {
            throw SearchTimeoutException()
        }

        // 1. Kiểm tra kết thúc ván đấu bằng RuleEngine (O(1))
        when (val winResult = ruleEngine.checkWin(board, lastMove, totalMoves)) {
            is WinResult.Win -> {
                val winScore = WIN_SCORE_BASE + depth
                return if (winResult.winner == currentPlayer) winScore else -winScore
            }
            is WinResult.Draw -> return 0
            is WinResult.None -> Unit
        }

        // 2. Đánh giá node lá trong O(1) kèm nhận biết Lượt đi (Tempo) & Nước đôi (4-4, 4-3, 3-3)
        if (depth <= 0) {
            return incEval.evaluateForSideToMove(currentPlayer)
        }

        // 3. Tra cứu Transposition Table
        val origAlpha = alpha
        var curAlpha = alpha
        if (useTT) {
            val ttScore = transpositionTable.probeScore(hash, depth, curAlpha, beta)
            if (ttScore != Int.MIN_VALUE) {
                return ttScore
            }
        }

        val rawCandidates = generateCandidates(board)
        if (rawCandidates.isEmpty()) return 0

        val nextPlayer = currentPlayer.opponent()

        // 4. Kiểm tra thắng ngay hoặc bắt buộc đỡ 4 trong node nội bộ (giảm nhánh xuống 1-2 khi có nước ép!)
        if (findImmediateWinningMove(board, rawCandidates, currentPlayer, totalMoves) != null) {
            return WIN_SCORE_BASE + depth
        }
        val forcedDefenses = findAllWinningMoves(board, rawCandidates, nextPlayer, totalMoves)
        if (forcedDefenses.size > 1) {
            // Đối thủ đã có từ 2 ô thắng ngay trở lên (Tứ sống / Tứ kép) -> không thể đỡ cả hai -> thua chắc!
            return -(WIN_SCORE_BASE + depth - 1)
        }

        // Singular/Check Extension: khi bị ép chỉ có đúng 1 nước đỡ (nhánh = 1), không trừ depth
        // để nhìn xuyên qua các chuỗi kéo 4 chết câu giờ (chống Horizon Effect).
        val nextDepth = if (forcedDefenses.size == 1 && ply < MAX_CHECK_EXTENSION_PLY) {
            depth
        } else {
            depth - 1
        }

        val ttBestMove = if (useTT) transpositionTable.probeBestMove(hash) else null
        val killer1 = if (killers != null && ply < MAX_PLY) killers[ply][0] else null
        val killer2 = if (killers != null && ply < MAX_PLY) killers[ply][1] else null

        val candidates = if (forcedDefenses.isNotEmpty()) {
            forcedDefenses
        } else {
            orderCandidates(
                board = board,
                candidates = rawCandidates,
                player = currentPlayer,
                limit = maxCandidates,
                ttBestMove = ttBestMove,
                killer1 = killer1,
                killer2 = killer2,
                history = history
            )
        }

        var bestScore = -WIN_SCORE_BASE * 2
        var bestMove: Cell? = candidates.firstOrNull()

        for (i in candidates.indices) {
            val cell = candidates[i]
            board[cell.row][cell.col] = currentPlayer
            incEval.updateAt(board, cell.row, cell.col)
            val childHash = if (useTT) {
                hash xor hasher.pieceKey(cell.row, cell.col, currentPlayer) xor hasher.sideToMoveKey
            } else {
                0L
            }

            val score = try {
                if (i == 0) {
                    -pvsNegamax(
                        board = board,
                        incEval = incEval,
                        depth = nextDepth,
                        ply = ply + 1,
                        alpha = -beta,
                        beta = -curAlpha,
                        currentPlayer = nextPlayer,
                        aiPlayer = aiPlayer,
                        lastMove = cell,
                        totalMoves = totalMoves + 1,
                        hash = childHash,
                        useTT = useTT,
                        maxCandidates = maxCandidates,
                        killers = killers,
                        history = history,
                        deadlineNanos = deadlineNanos,
                        nodesCounter = nodesCounter
                    )
                } else {
                    var s = -pvsNegamax(
                        board = board,
                        incEval = incEval,
                        depth = nextDepth,
                        ply = ply + 1,
                        alpha = -curAlpha - 1,
                        beta = -curAlpha,
                        currentPlayer = nextPlayer,
                        aiPlayer = aiPlayer,
                        lastMove = cell,
                        totalMoves = totalMoves + 1,
                        hash = childHash,
                        useTT = useTT,
                        maxCandidates = maxCandidates,
                        killers = killers,
                        history = history,
                        deadlineNanos = deadlineNanos,
                        nodesCounter = nodesCounter
                    )
                    if (s > curAlpha && s < beta) {
                        s = -pvsNegamax(
                            board = board,
                            incEval = incEval,
                            depth = nextDepth,
                            ply = ply + 1,
                            alpha = -beta,
                            beta = -curAlpha,
                            currentPlayer = nextPlayer,
                            aiPlayer = aiPlayer,
                            lastMove = cell,
                            totalMoves = totalMoves + 1,
                            hash = childHash,
                            useTT = useTT,
                            maxCandidates = maxCandidates,
                            killers = killers,
                            history = history,
                            deadlineNanos = deadlineNanos,
                            nodesCounter = nodesCounter
                        )
                    }
                    s
                }
            } finally {
                board[cell.row][cell.col] = null
                incEval.updateAt(board, cell.row, cell.col)
            }

            if (score > bestScore) {
                bestScore = score
                bestMove = cell
            }
            if (score > curAlpha) {
                curAlpha = score
            }
            if (curAlpha >= beta) {
                // Ghi nhận Killer Move & History Heuristic khi xảy ra Beta Cutoff
                if (killers != null && ply < MAX_PLY && killers[ply][0] != cell) {
                    killers[ply][1] = killers[ply][0]
                    killers[ply][0] = cell
                }
                if (history != null) {
                    val idx = cell.row * config.boardSize + cell.col
                    history[idx] = (history[idx] + depth * depth).coerceAtMost(500_000)
                }
                break
            }
        }

        if (useTT) {
            val flag = when {
                bestScore <= origAlpha -> CaroTranspositionTable.FLAG_UPPER
                bestScore >= beta -> CaroTranspositionTable.FLAG_LOWER
                else -> CaroTranspositionTable.FLAG_EXACT
            }
            transpositionTable.store(hash, depth, bestScore, flag, bestMove)
        }

        return bestScore
    }

    /**
     * Deep VCF (Victory by Continuous Four) có VcfFailTable chống duyệt lặp nhánh thất bại.
     */
    private fun findVcfMove(
        board: Array<Array<Player?>>,
        attacker: Player,
        totalMoves: Int,
        depthLeft: Int,
        hash: Long,
        deadlineNanos: Long
    ): Cell? {
        if (depthLeft <= 0 || System.nanoTime() >= deadlineNanos) return null
        if (vcfFailTable.isKnownFail(hash, depthLeft)) return null

        val defender = attacker.opponent()
        val candidates = generateCandidates(board)
        if (candidates.isEmpty()) return null

        val defenderImmediateWins = findAllWinningMoves(board, candidates, defender, totalMoves)
        val forcingCandidates = if (defenderImmediateWins.isNotEmpty()) {
            if (defenderImmediateWins.size > 1) {
                vcfFailTable.recordFail(hash, depthLeft)
                return null
            }
            defenderImmediateWins
        } else {
            // Chỉ lọc các ô THỰC SỰ tạo được ít nhất 4 (FIVE / LIVE_FOUR / DOUBLE_FOUR / FOUR_THREE / DEAD_FOUR)
            // Dùng classifyMoveThreat thay vì evaluateMoveLocal để không bị LIVE_THREE / defenseScore chiếm mất top 10
            val scored = ArrayList<ScoredMove>(16)
            for (cell in candidates) {
                val threat = evaluator.classifyMoveThreat(board, cell.row, cell.col, attacker)
                if (threat == CaroHeuristicEvaluator.MoveThreatLevel.DEAD_FOUR ||
                    threat.severity >= CaroHeuristicEvaluator.MoveThreatLevel.FOUR_THREE.severity
                ) {
                    val priority = threat.severity * 1_000_000 +
                        evaluator.evaluatePointForPlayer(board, cell.row, cell.col, attacker)
                    scored.add(ScoredMove(cell, priority))
                }
            }
            if (scored.isEmpty()) {
                vcfFailTable.recordFail(hash, depthLeft)
                return null
            }
            scored.sortByDescending { it.score }
            val limit = min(16, scored.size)
            val result = ArrayList<Cell>(limit)
            for (i in 0 until limit) result.add(scored[i].cell)
            result
        }

        for (move in forcingCandidates) {
            if (System.nanoTime() >= deadlineNanos) return null

            board[move.row][move.col] = attacker

            // 1. Đánh xong thắng luôn
            if (ruleEngine.checkWin(board, move, totalMoves + 1) is WinResult.Win) {
                board[move.row][move.col] = null
                return move
            }

            // 2. Quét các ô thắng ngay của attacker sau nước [move]
            val attackerThreats = findLocalWinningThreats(board, move, attacker, totalMoves + 2)

            if (attackerThreats.size >= 2) {
                // Tạo Live Four hoặc Double Four -> chắc thắng
                board[move.row][move.col] = null
                return move
            }

            if (attackerThreats.size == 1 && depthLeft >= 2) {
                val forcedDefense = attackerThreats[0]
                board[forcedDefense.row][forcedDefense.col] = defender

                val defenderWon = ruleEngine.checkWin(board, forcedDefense, totalMoves + 2) is WinResult.Win
                val nextVcf = if (!defenderWon) {
                    val nextHash = hash xor
                        hasher.pieceKey(move.row, move.col, attacker) xor
                        hasher.pieceKey(forcedDefense.row, forcedDefense.col, defender)
                    findVcfMove(
                        board = board,
                        attacker = attacker,
                        totalMoves = totalMoves + 2,
                        depthLeft = depthLeft - 2,
                        hash = nextHash,
                        deadlineNanos = deadlineNanos
                    )
                } else {
                    null
                }

                board[forcedDefense.row][forcedDefense.col] = null
                if (nextVcf != null) {
                    board[move.row][move.col] = null
                    return move
                }
            }

            board[move.row][move.col] = null
        }

        vcfFailTable.recordFail(hash, depthLeft)
        return null
    }

    private fun findLocalWinningThreats(
        board: Array<Array<Player?>>,
        origin: Cell,
        player: Player,
        nextTotalMoves: Int
    ): List<Cell> {
        val threats = ArrayList<Cell>(4)
        val dirs = arrayOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
        val span = config.winCount

        for ((dr, dc) in dirs) {
            for (step in -span..span) {
                if (step == 0) continue
                val r = origin.row + step * dr
                val c = origin.col + step * dc
                if (r !in 0 until config.boardSize || c !in 0 until config.boardSize) continue
                if (board[r][c] != null) continue

                board[r][c] = player
                val candidate = Cell(r, c)
                val isWin = ruleEngine.checkWin(board, candidate, nextTotalMoves) is WinResult.Win
                board[r][c] = null

                if (isWin && threats.none { it == candidate }) {
                    threats.add(candidate)
                    if (threats.size >= 2) return threats
                }
            }
        }
        return threats
    }

    internal fun generateCandidates(board: Array<Array<Player?>>): List<Cell> {
        val size = config.boardSize
        val visited = BooleanArray(size * size)
        val result = ArrayList<Cell>(48)

        for (r in 0 until size) {
            for (c in 0 until size) {
                if (board[r][c] == null) continue
                val minR = max(0, r - CANDIDATE_RADIUS)
                val maxR = min(size - 1, r + CANDIDATE_RADIUS)
                val minC = max(0, c - CANDIDATE_RADIUS)
                val maxC = min(size - 1, c + CANDIDATE_RADIUS)

                for (nr in minR..maxR) {
                    val rowOffset = nr * size
                    for (nc in minC..maxC) {
                        val idx = rowOffset + nc
                        if (!visited[idx] && board[nr][nc] == null) {
                            visited[idx] = true
                            result.add(Cell(nr, nc))
                        }
                    }
                }
            }
        }

        return result
    }

    /**
     * Move Ordering đa tầng: TT Best Move > Local/Fork Heuristic > Killer Moves > History Heuristic.
     */
    private fun orderCandidates(
        board: Array<Array<Player?>>,
        candidates: List<Cell>,
        player: Player,
        limit: Int,
        ttBestMove: Cell?,
        killer1: Cell?,
        killer2: Cell?,
        history: IntArray?,
        rootHashForBook: Long? = null,
        neuralPriors: FloatArray? = null
    ): List<Cell> {
        val size = config.boardSize
        val scored = ArrayList<ScoredMove>(candidates.size)
        for (cell in candidates) {
            var score = evaluator.evaluateMoveLocal(board, cell.row, cell.col, player)
            if (cell == ttBestMove) {
                score += 50_000_000
            } else if (cell == killer1) {
                score += 25_000
            } else if (cell == killer2) {
                score += 15_000
            }
            if (history != null) {
                score += history[cell.row * size + cell.col]
            }
            if (rootHashForBook != null && experienceBook != null) {
                score += experienceBook.getMoveBias(rootHashForBook, cell)
            }
            if (neuralPriors != null) {
                val idx = cell.row * size + cell.col
                if (idx in neuralPriors.indices) {
                    score += (neuralPriors[idx] * 25_000f).toInt()
                }
            }
            scored.add(ScoredMove(cell, score))
        }
        scored.sortByDescending { it.score }
        val takeCount = min(limit, scored.size)
        val ordered = ArrayList<Cell>(takeCount)
        for (i in 0 until takeCount) {
            ordered.add(scored[i].cell)
        }
        return ordered
    }

    private fun findImmediateWinningMove(
        board: Array<Array<Player?>>,
        candidates: List<Cell>,
        player: Player,
        totalMoves: Int
    ): Cell? {
        for (cell in candidates) {
            board[cell.row][cell.col] = player
            val isWin = ruleEngine.checkWin(board, cell, totalMoves + 1) is WinResult.Win
            board[cell.row][cell.col] = null
            if (isWin) return cell
        }
        return null
    }

    private fun findAllWinningMoves(
        board: Array<Array<Player?>>,
        candidates: List<Cell>,
        player: Player,
        totalMoves: Int
    ): List<Cell> {
        val wins = ArrayList<Cell>()
        for (cell in candidates) {
            board[cell.row][cell.col] = player
            val isWin = ruleEngine.checkWin(board, cell, totalMoves + 1) is WinResult.Win
            board[cell.row][cell.col] = null
            if (isWin) wins.add(cell)
        }
        return wins
    }
}
