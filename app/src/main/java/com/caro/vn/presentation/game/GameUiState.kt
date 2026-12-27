package com.caro.vn.presentation.game

import androidx.compose.runtime.Immutable
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.model.WinResult

@Immutable
data class MoveRecord(
    val cell: Cell,
    val player: Player
)

enum class TurnTimerOption(val seconds: Int?, val label: String) {
    OFF(null, "Tắt"),
    SEC_30(30, "30s"),
    SEC_45(45, "45s")
}

enum class GameSoundEvent {
    PLACE_PIECE,
    THREAT_WARNING,
    GAME_OVER
}

@Immutable
data class GameUiState(
    val boardSize: Int = 20,
    val board: List<List<Player?>> = List(boardSize) { List(boardSize) { null } },
    val currentTurn: Player = Player.X,
    val humanPlayer: Player = Player.X,
    val aiPlayer: Player = Player.O,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val blockTwoEndsNoWin: Boolean = true,
    val isGameStarted: Boolean = false,
    val lastMove: Cell? = null,
    val hintCell: Cell? = null,
    val isCalculatingHint: Boolean = false,
    val turnTimerOption: TurnTimerOption = TurnTimerOption.OFF,
    val remainingTurnSeconds: Int? = null,
    val isTimeoutLoss: Boolean = false,
    val isSoundEnabled: Boolean = true,
    val isHapticEnabled: Boolean = true,
    val aiModelVersion: String? = null,
    val isAiThinking: Boolean = false,
    val winResult: WinResult = WinResult.None,
    val moveHistory: List<MoveRecord> = emptyList(),
    val isDarkTheme: Boolean = false
) {
    val isGameOver: Boolean
        get() = winResult !is WinResult.None

    val isPlaying: Boolean
        get() = isGameStarted && !isGameOver

    val canUndo: Boolean
        get() = isGameStarted && !isAiThinking && moveHistory.any { it.player == humanPlayer }

    val canRequestHint: Boolean
        get() = isPlaying && !isAiThinking && !isCalculatingHint && currentTurn == humanPlayer

    val winningCells: List<Cell>
        get() = (winResult as? WinResult.Win)?.winningCells.orEmpty()
}

sealed interface GameIntent {
    data object StartGame : GameIntent
    data class TapCell(val cell: Cell) : GameIntent
    data object RequestHint : GameIntent
    data object Undo : GameIntent
    data object NewGame : GameIntent
    data class SelectDifficulty(val difficulty: Difficulty) : GameIntent
    data class SelectRule(val blockTwoEndsNoWin: Boolean) : GameIntent
    data class SelectHumanSide(val player: Player) : GameIntent
    data class SelectTurnTimer(val option: TurnTimerOption) : GameIntent
    data object ToggleSound : GameIntent
    data object ToggleHaptic : GameIntent
    data object ToggleTheme : GameIntent
}
