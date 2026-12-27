package com.caro.vn.presentation.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.caro.vn.domain.ai.CaroAI
import com.caro.vn.domain.ai.ExperienceBook
import com.caro.vn.domain.ai.MinimaxCaroAI
import com.caro.vn.domain.ai.NeuralPolicyValueEvaluator
import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.model.WinResult
import com.caro.vn.domain.rule.VietnamCaroRuleEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GameViewModel(
    private val config: CaroRuleConfig = CaroRuleConfig(),
    private val ruleEngine: VietnamCaroRuleEngine = VietnamCaroRuleEngine(config),
    private val experienceBook: ExperienceBook? = null,
    private val neuralEvaluator: NeuralPolicyValueEvaluator? = null,
    private val caroAI: CaroAI = MinimaxCaroAI(
        config = config,
        ruleEngine = ruleEngine,
        experienceBook = experienceBook,
        neuralEvaluator = neuralEvaluator
    ),
    private val aiDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val coroutineScopeOverride: CoroutineScope? = null,
    private val timerTickMillis: Long = 1_000L,
    private val onMatchFinished: ((GameUiState) -> Unit)? = null
) : ViewModel() {

    private var activeConfig: CaroRuleConfig = config
    private var activeRuleEngine: VietnamCaroRuleEngine = ruleEngine
    private var activeCaroAI: CaroAI = caroAI

    private val _uiState = MutableStateFlow(
        GameUiState(
            boardSize = config.boardSize,
            blockTwoEndsNoWin = config.blockTwoEndsNoWin,
            aiModelVersion = if (neuralEvaluator?.isReady == true) neuralEvaluator.modelVersion else null
        )
    )
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    fun onNeuralModelUpdated(version: String) {
        _uiState.update { it.copy(aiModelVersion = version) }
    }

    private val _soundEvents = MutableSharedFlow<GameSoundEvent>(extraBufferCapacity = 8)
    val soundEvents: SharedFlow<GameSoundEvent> = _soundEvents.asSharedFlow()

    private val scope: CoroutineScope
        get() = coroutineScopeOverride ?: viewModelScope

    private var aiJob: Job? = null
    private var hintJob: Job? = null
    private var timerJob: Job? = null

    fun onIntent(intent: GameIntent) {
        when (intent) {
            GameIntent.StartGame -> handleStartGame()
            is GameIntent.TapCell -> handleTapCell(intent.cell)
            GameIntent.RequestHint -> handleRequestHint()
            GameIntent.Undo -> handleUndo()
            GameIntent.NewGame -> handleNewGame()
            is GameIntent.SelectDifficulty -> handleSelectDifficulty(intent.difficulty)
            is GameIntent.SelectRule -> handleSelectRule(intent.blockTwoEndsNoWin)
            is GameIntent.SelectHumanSide -> handleSelectHumanSide(intent.player)
            is GameIntent.SelectTurnTimer -> handleSelectTurnTimer(intent.option)
            GameIntent.ToggleSound -> _uiState.update { it.copy(isSoundEnabled = !it.isSoundEnabled) }
            GameIntent.ToggleHaptic -> _uiState.update { it.copy(isHapticEnabled = !it.isHapticEnabled) }
            GameIntent.ToggleTheme -> _uiState.update { it.copy(isDarkTheme = !it.isDarkTheme) }
        }
    }

    private fun handleTapCell(cell: Cell) {
        val state = _uiState.value
        if (!state.isGameStarted || state.isGameOver || state.isAiThinking || state.currentTurn != state.humanPlayer) {
            return
        }
        if (cell.row !in 0 until state.boardSize || cell.col !in 0 until state.boardSize) {
            return
        }
        if (state.board[cell.row][cell.col] != null) {
            return
        }

        commitHumanMove(cell)
    }

    private fun commitHumanMove(cell: Cell) {
        val state = _uiState.value
        if (state.isGameOver || state.isAiThinking || state.currentTurn != state.humanPlayer) {
            return
        }
        if (state.board[cell.row][cell.col] != null) {
            return
        }

        val updatedBoard = state.board.withMove(cell, state.humanPlayer)
        val updatedHistory = state.moveHistory + MoveRecord(cell, state.humanPlayer)
        val winResult = activeRuleEngine.checkWin(
            board = updatedBoard.toTypedBoardArray(),
            lastMove = cell,
            totalMovesPlayed = updatedHistory.size
        )

        hintJob?.cancel()
        stopTurnTimer()

        if (winResult !is WinResult.None) {
            _uiState.update {
                it.copy(
                    board = updatedBoard,
                    lastMove = cell,
                    hintCell = null,
                    isCalculatingHint = false,
                    remainingTurnSeconds = null,
                    isTimeoutLoss = false,
                    moveHistory = updatedHistory,
                    winResult = winResult,
                    isAiThinking = false
                )
            }
            emitSound(GameSoundEvent.GAME_OVER)
            recordFinishedMatch(_uiState.value)
            return
        }

        _uiState.update {
            it.copy(
                board = updatedBoard,
                lastMove = cell,
                hintCell = null,
                isCalculatingHint = false,
                remainingTurnSeconds = it.turnTimerOption.seconds,
                moveHistory = updatedHistory,
                currentTurn = state.aiPlayer,
                isAiThinking = true
            )
        }
        emitSound(GameSoundEvent.PLACE_PIECE)

        triggerAiMove()
    }

    private fun handleRequestHint() {
        val state = _uiState.value
        if (!state.canRequestHint) return

        hintJob?.cancel()
        _uiState.update { it.copy(isCalculatingHint = true, hintCell = null) }

        hintJob = scope.launch {
            val snapshot = _uiState.value
            val boardArray = snapshot.board.toTypedBoardArray()
            val suggested = withContext(aiDispatcher) {
                activeCaroAI.findBestMove(
                    board = boardArray,
                    aiPlayer = snapshot.humanPlayer,
                    difficulty = Difficulty.HARD
                )
            }
            _uiState.update { current ->
                if (!current.isPlaying || current.currentTurn != current.humanPlayer) {
                    current.copy(isCalculatingHint = false, hintCell = null)
                } else {
                    current.copy(isCalculatingHint = false, hintCell = suggested)
                }
            }
        }
    }

    private fun triggerAiMove() {
        aiJob?.cancel()
        aiJob = scope.launch {
            val snapshot = _uiState.value
            val boardArray = snapshot.board.toTypedBoardArray()

            val aiMove = withContext(aiDispatcher) {
                activeCaroAI.findBestMove(
                    board = boardArray,
                    aiPlayer = snapshot.aiPlayer,
                    difficulty = snapshot.difficulty
                )
            }

            if (aiMove == null) {
                _uiState.update {
                    it.copy(
                        isAiThinking = false,
                        remainingTurnSeconds = null,
                        winResult = WinResult.Draw
                    )
                }
                emitSound(GameSoundEvent.GAME_OVER)
                return@launch
            }

            var soundToEmit: GameSoundEvent? = null
            var shouldStartHumanTimer = false

            _uiState.update { current ->
                if (current.isGameOver || current.board[aiMove.row][aiMove.col] != null) {
                    current.copy(isAiThinking = false)
                } else {
                    val nextBoard = current.board.withMove(aiMove, current.aiPlayer)
                    val nextHistory = current.moveHistory + MoveRecord(aiMove, current.aiPlayer)
                    val nextBoardArray = nextBoard.toTypedBoardArray()
                    val winResult = activeRuleEngine.checkWin(
                        board = nextBoardArray,
                        lastMove = aiMove,
                        totalMovesPlayed = nextHistory.size
                    )

                    soundToEmit = when {
                        winResult !is WinResult.None -> GameSoundEvent.GAME_OVER
                        hasImmediateWinningThreat(nextBoardArray, aiMove, current.aiPlayer, nextHistory.size) ->
                            GameSoundEvent.THREAT_WARNING
                        else -> GameSoundEvent.PLACE_PIECE
                    }
                    shouldStartHumanTimer = winResult is WinResult.None

                    current.copy(
                        board = nextBoard,
                        lastMove = aiMove,
                        hintCell = null,
                        moveHistory = nextHistory,
                        winResult = winResult,
                        currentTurn = current.humanPlayer,
                        isAiThinking = false,
                        remainingTurnSeconds = if (winResult is WinResult.None) {
                            current.turnTimerOption.seconds
                        } else {
                            null
                        }
                    )
                }
            }

            soundToEmit?.let { emitSound(it) }
            if (shouldStartHumanTimer) {
                startHumanTurnTimerIfEnabled()
            } else if (_uiState.value.isGameOver) {
                recordFinishedMatch(_uiState.value)
            }
        }
    }

    private fun handleUndo() {
        val state = _uiState.value
        if (!state.canUndo) return

        aiJob?.cancel()
        hintJob?.cancel()
        stopTurnTimer()

        // Nếu nước cuối là của AI, lùi cả cặp (AI + người chơi) để trả lại đúng lượt người chơi
        val stepsToRemove = if (state.moveHistory.last().player == state.aiPlayer && state.moveHistory.size >= 2) {
            2
        } else {
            1
        }

        val remainingHistory = state.moveHistory.dropLast(stepsToRemove)
        val rebuiltBoard = buildBoardFromHistory(state.boardSize, remainingHistory)

        _uiState.update {
            it.copy(
                board = rebuiltBoard,
                moveHistory = remainingHistory,
                lastMove = remainingHistory.lastOrNull()?.cell,
                hintCell = null,
                isCalculatingHint = false,
                winResult = WinResult.None,
                isTimeoutLoss = false,
                currentTurn = state.humanPlayer,
                isAiThinking = false,
                remainingTurnSeconds = it.turnTimerOption.seconds
            )
        }
        startHumanTurnTimerIfEnabled()
    }

    private fun handleStartGame() {
        val current = _uiState.value
        if (current.isPlaying) return

        aiJob?.cancel()
        hintJob?.cancel()
        stopTurnTimer()
        val aiMovesFirst = current.aiPlayer == Player.X

        _uiState.value = GameUiState(
            boardSize = activeConfig.boardSize,
            currentTurn = Player.X,
            humanPlayer = current.humanPlayer,
            aiPlayer = current.aiPlayer,
            difficulty = current.difficulty,
            blockTwoEndsNoWin = current.blockTwoEndsNoWin,
            isGameStarted = true,
            turnTimerOption = current.turnTimerOption,
            remainingTurnSeconds = current.turnTimerOption.seconds,
            isSoundEnabled = current.isSoundEnabled,
            isHapticEnabled = current.isHapticEnabled,
            aiModelVersion = current.aiModelVersion,
            isAiThinking = aiMovesFirst,
            isDarkTheme = current.isDarkTheme
        )

        if (aiMovesFirst) {
            triggerAiMove()
        } else {
            startHumanTurnTimerIfEnabled()
        }
    }

    private fun handleNewGame() {
        val current = _uiState.value
        resetToLobby(
            humanPlayer = current.humanPlayer,
            blockTwoEndsNoWin = current.blockTwoEndsNoWin,
            difficulty = current.difficulty,
            turnTimerOption = current.turnTimerOption,
            isSoundEnabled = current.isSoundEnabled,
            isHapticEnabled = current.isHapticEnabled,
            isDarkTheme = current.isDarkTheme
        )
    }

    private fun handleSelectDifficulty(difficulty: Difficulty) {
        val current = _uiState.value
        if (current.isPlaying || current.difficulty == difficulty) return
        _uiState.update { it.copy(difficulty = difficulty) }
    }

    private fun handleSelectTurnTimer(option: TurnTimerOption) {
        val current = _uiState.value
        if (current.isPlaying || current.turnTimerOption == option) return
        _uiState.update {
            it.copy(
                turnTimerOption = option,
                remainingTurnSeconds = option.seconds
            )
        }
    }

    private fun handleSelectRule(blockTwoEndsNoWin: Boolean) {
        val current = _uiState.value
        if (current.isPlaying || current.blockTwoEndsNoWin == blockTwoEndsNoWin) return

        activeConfig = activeConfig.copy(blockTwoEndsNoWin = blockTwoEndsNoWin)
        activeRuleEngine = VietnamCaroRuleEngine(activeConfig)
        if (activeCaroAI is MinimaxCaroAI) {
            activeCaroAI = MinimaxCaroAI(
                config = activeConfig,
                ruleEngine = activeRuleEngine,
                experienceBook = experienceBook,
                neuralEvaluator = neuralEvaluator,
                dispatcher = aiDispatcher
            )
        }

        resetToLobby(
            humanPlayer = current.humanPlayer,
            blockTwoEndsNoWin = blockTwoEndsNoWin,
            difficulty = current.difficulty,
            turnTimerOption = current.turnTimerOption,
            isSoundEnabled = current.isSoundEnabled,
            isHapticEnabled = current.isHapticEnabled,
            isDarkTheme = current.isDarkTheme
        )
    }

    private fun handleSelectHumanSide(player: Player) {
        val current = _uiState.value
        if (current.isPlaying || current.humanPlayer == player) return

        resetToLobby(
            humanPlayer = player,
            blockTwoEndsNoWin = current.blockTwoEndsNoWin,
            difficulty = current.difficulty,
            turnTimerOption = current.turnTimerOption,
            isSoundEnabled = current.isSoundEnabled,
            isHapticEnabled = current.isHapticEnabled,
            isDarkTheme = current.isDarkTheme
        )
    }

    private fun resetToLobby(
        humanPlayer: Player,
        blockTwoEndsNoWin: Boolean,
        difficulty: Difficulty,
        turnTimerOption: TurnTimerOption,
        isSoundEnabled: Boolean,
        isHapticEnabled: Boolean,
        isDarkTheme: Boolean
    ) {
        aiJob?.cancel()
        hintJob?.cancel()
        stopTurnTimer()
        _uiState.value = GameUiState(
            boardSize = activeConfig.boardSize,
            currentTurn = Player.X,
            humanPlayer = humanPlayer,
            aiPlayer = humanPlayer.opponent(),
            difficulty = difficulty,
            blockTwoEndsNoWin = blockTwoEndsNoWin,
            isGameStarted = false,
            turnTimerOption = turnTimerOption,
            remainingTurnSeconds = turnTimerOption.seconds,
            isSoundEnabled = isSoundEnabled,
            isHapticEnabled = isHapticEnabled,
            aiModelVersion = _uiState.value.aiModelVersion,
            isAiThinking = false,
            isDarkTheme = isDarkTheme
        )
    }

    private fun startHumanTurnTimerIfEnabled() {
        stopTurnTimer()
        val initialSeconds = _uiState.value.turnTimerOption.seconds ?: return
        _uiState.update { it.copy(remainingTurnSeconds = initialSeconds) }

        timerJob = scope.launch {
            var remaining = initialSeconds
            while (remaining > 0) {
                delay(timerTickMillis)
                val current = _uiState.value
                if (!current.isPlaying || current.currentTurn != current.humanPlayer) {
                    return@launch
                }
                remaining -= 1
                if (remaining > 0) {
                    _uiState.update { it.copy(remainingTurnSeconds = remaining) }
                } else {
                    hintJob?.cancel()
                    _uiState.update {
                        it.copy(
                            remainingTurnSeconds = 0,
                            hintCell = null,
                            isCalculatingHint = false,
                            isTimeoutLoss = true,
                            winResult = WinResult.Win(
                                winner = it.aiPlayer,
                                winningCells = emptyList()
                            )
                        )
                    }
                    emitSound(GameSoundEvent.GAME_OVER)
                }
            }
        }
    }

    private fun stopTurnTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    private fun emitSound(event: GameSoundEvent) {
        if (_uiState.value.isSoundEnabled) {
            _soundEvents.tryEmit(event)
        }
    }

    private fun recordFinishedMatch(finalState: GameUiState) {
        val winner = (finalState.winResult as? WinResult.Win)?.winner
        val moves = finalState.moveHistory.map { it.cell to it.player }
        experienceBook?.recordGameOutcome(
            boardSize = finalState.boardSize,
            moves = moves,
            aiPlayer = finalState.aiPlayer,
            winner = winner
        )
        onMatchFinished?.invoke(finalState)
    }

    /**
     * Kiểm tra O(1) quanh [origin] xem [player] có đang tạo đe doạ thắng ngay ở nước kế tiếp không (thế 4 quân mở/hở).
     */
    private fun hasImmediateWinningThreat(
        board: Array<Array<Player?>>,
        origin: Cell,
        player: Player,
        currentTotalMoves: Int
    ): Boolean {
        val dirs = arrayOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
        val span = activeConfig.winCount
        val size = activeConfig.boardSize

        for ((dr, dc) in dirs) {
            for (step in -span..span) {
                if (step == 0) continue
                val r = origin.row + step * dr
                val c = origin.col + step * dc
                if (r !in 0 until size || c !in 0 until size) continue
                if (board[r][c] != null) continue

                board[r][c] = player
                val isWin = activeRuleEngine.checkWin(board, Cell(r, c), currentTotalMoves + 1) is WinResult.Win
                board[r][c] = null
                if (isWin) return true
            }
        }
        return false
    }

    override fun onCleared() {
        aiJob?.cancel()
        hintJob?.cancel()
        stopTurnTimer()
        super.onCleared()
    }

    private fun List<List<Player?>>.withMove(cell: Cell, player: Player): List<List<Player?>> {
        return mapIndexed { r, rowList ->
            if (r != cell.row) {
                rowList
            } else {
                rowList.mapIndexed { c, existing ->
                    if (c == cell.col) player else existing
                }
            }
        }
    }

    private fun List<List<Player?>>.toTypedBoardArray(): Array<Array<Player?>> {
        return Array(size) { r ->
            Array(this[r].size) { c -> this[r][c] }
        }
    }

    private fun buildBoardFromHistory(
        boardSize: Int,
        history: List<MoveRecord>
    ): List<List<Player?>> {
        val mutable = Array(boardSize) { Array<Player?>(boardSize) { null } }
        for (record in history) {
            mutable[record.cell.row][record.cell.col] = record.player
        }
        return mutable.map { it.toList() }
    }
}
