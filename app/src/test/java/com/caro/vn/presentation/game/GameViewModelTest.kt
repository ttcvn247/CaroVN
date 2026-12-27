package com.caro.vn.presentation.game

import com.caro.vn.domain.ai.CaroAI
import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.model.WinResult
import com.caro.vn.domain.rule.VietnamCaroRuleEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GameViewModelTest {

    private lateinit var testScope: CoroutineScope
    private lateinit var viewModel: GameViewModel

    private class FakeCaroAI(private val scriptedMoves: MutableList<Cell>) : CaroAI {
        override suspend fun findBestMove(
            board: Array<Array<Player?>>,
            aiPlayer: Player,
            difficulty: Difficulty
        ): Cell? = findBestMoveSync(board, aiPlayer, difficulty)

        override fun findBestMoveSync(
            board: Array<Array<Player?>>,
            aiPlayer: Player,
            difficulty: Difficulty
        ): Cell? = scriptedMoves.removeFirstOrNull()
    }

    @Before
    fun setup() {
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val config = CaroRuleConfig(boardSize = 15)
        viewModel = GameViewModel(
            config = config,
            ruleEngine = VietnamCaroRuleEngine(config),
            caroAI = FakeCaroAI(mutableListOf(Cell(7, 8), Cell(6, 8), Cell(5, 8))),
            aiDispatcher = Dispatchers.Unconfined,
            coroutineScopeOverride = testScope
        )
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun `tapping board before starting game is ignored until StartGame is triggered`() {
        assertFalse(viewModel.uiState.value.isGameStarted)
        assertFalse(viewModel.uiState.value.isPlaying)

        // Chạm trước khi bấm Bắt đầu -> không đặt quân
        viewModel.onIntent(GameIntent.TapCell(Cell(7, 7)))
        assertNull(viewModel.uiState.value.board[7][7])
        assertTrue(viewModel.uiState.value.moveHistory.isEmpty())

        // Bấm Bắt đầu -> vào trận và đặt quân ngay khi chạm
        viewModel.onIntent(GameIntent.StartGame)
        assertTrue(viewModel.uiState.value.isGameStarted)
        assertTrue(viewModel.uiState.value.isPlaying)

        viewModel.onIntent(GameIntent.TapCell(Cell(7, 7)))
        val state = viewModel.uiState.value
        assertEquals(Player.X, state.board[7][7])
        assertEquals(Player.O, state.board[7][8])
        assertEquals(Cell(7, 8), state.lastMove)
        assertEquals(Player.X, state.currentTurn)
        assertFalse(state.isAiThinking)
    }

    @Test
    fun `undo removes both AI and human moves to restore human turn`() {
        viewModel.onIntent(GameIntent.StartGame)
        viewModel.onIntent(GameIntent.TapCell(Cell(7, 7)))

        assertEquals(2, viewModel.uiState.value.moveHistory.size)
        assertTrue(viewModel.uiState.value.canUndo)

        viewModel.onIntent(GameIntent.Undo)
        val state = viewModel.uiState.value
        assertEquals(0, state.moveHistory.size)
        assertNull(state.board[7][7])
        assertNull(state.board[7][8])
        assertNull(state.lastMove)
        assertEquals(Player.X, state.currentTurn)
    }

    @Test
    fun `new game resets board to lobby while preserving difficulty and theme`() {
        viewModel.onIntent(GameIntent.SelectDifficulty(Difficulty.HARD))
        viewModel.onIntent(GameIntent.ToggleTheme)
        viewModel.onIntent(GameIntent.StartGame)
        viewModel.onIntent(GameIntent.TapCell(Cell(7, 7)))

        viewModel.onIntent(GameIntent.NewGame)
        val state = viewModel.uiState.value
        assertFalse(state.isGameStarted)
        assertFalse(state.isPlaying)
        assertEquals(Difficulty.HARD, state.difficulty)
        assertTrue(state.isDarkTheme)
        assertTrue(state.moveHistory.isEmpty())
        assertNull(state.board[7][7])
        assertEquals(WinResult.None, state.winResult)
    }

    @Test
    fun `human winning stops AI from moving`() {
        val config = CaroRuleConfig(boardSize = 15)
        val vm = GameViewModel(
            config = config,
            ruleEngine = VietnamCaroRuleEngine(config),
            caroAI = FakeCaroAI(mutableListOf(Cell(0, 0), Cell(0, 1), Cell(0, 2), Cell(0, 3), Cell(0, 4))),
            aiDispatcher = Dispatchers.Unconfined,
            coroutineScopeOverride = testScope
        )
        vm.onIntent(GameIntent.StartGame)

        for (c in 3..7) {
            vm.onIntent(GameIntent.TapCell(Cell(7, c)))
        }

        val state = vm.uiState.value
        assertTrue(state.winResult is WinResult.Win)
        assertEquals(Player.X, (state.winResult as WinResult.Win).winner)
        assertEquals(5, state.winningCells.size)
        assertNotNull(state.lastMove)
        assertEquals(Cell(7, 7), state.lastMove)
        assertFalse(state.isPlaying)
        // AI không được đánh nước thứ 5 sau khi X đã thắng
        assertNull(state.board[0][4])
    }

    @Test
    fun `selecting O does not auto-start until StartGame is pressed`() {
        viewModel.onIntent(GameIntent.SelectHumanSide(Player.O))

        // Chưa bấm Bắt đầu -> bàn cờ vẫn trống, AI chưa đi
        val beforeStart = viewModel.uiState.value
        assertEquals(Player.O, beforeStart.humanPlayer)
        assertEquals(Player.X, beforeStart.aiPlayer)
        assertFalse(beforeStart.isGameStarted)
        assertTrue(beforeStart.moveHistory.isEmpty())

        // Bấm Bắt đầu -> AI (X) tự động đi nước đầu tiên
        viewModel.onIntent(GameIntent.StartGame)
        val state = viewModel.uiState.value
        assertTrue(state.isGameStarted)
        assertTrue(state.isPlaying)
        assertEquals(Player.X, state.board[7][8])
        assertEquals(1, state.moveHistory.size)
        assertEquals(Player.O, state.currentTurn)
        assertFalse(state.isAiThinking)
        assertFalse(state.canUndo)
    }

    @Test
    fun `selecting free rule allows blocked two ends five to win`() {
        val config = CaroRuleConfig(boardSize = 15, blockTwoEndsNoWin = true)
        val vm = GameViewModel(
            config = config,
            ruleEngine = VietnamCaroRuleEngine(config),
            caroAI = FakeCaroAI(mutableListOf(Cell(7, 2), Cell(7, 8), Cell(0, 0), Cell(0, 1), Cell(0, 2))),
            aiDispatcher = Dispatchers.Unconfined,
            coroutineScopeOverride = testScope
        )

        // Chuyển sang luật Tự do (không áp dụng chặn 2 đầu) rồi bấm Bắt đầu
        vm.onIntent(GameIntent.SelectRule(blockTwoEndsNoWin = false))
        assertFalse(vm.uiState.value.blockTwoEndsNoWin)
        vm.onIntent(GameIntent.StartGame)

        // X đánh 5 quân liên tiếp tại (7,3..7) trong khi O chặn 2 đầu tại (7,2) và (7,8)
        for (c in 3..7) {
            vm.onIntent(GameIntent.TapCell(Cell(7, c)))
        }

        val state = vm.uiState.value
        assertTrue(state.winResult is WinResult.Win)
        assertEquals(Player.X, (state.winResult as WinResult.Win).winner)
    }

    @Test
    fun `requesting hint highlights AI suggested cell and clears after human moves`() {
        viewModel.onIntent(GameIntent.StartGame)
        assertTrue(viewModel.uiState.value.canRequestHint)

        // FakeCaroAI trả về Cell(7,8) cho gợi ý đầu tiên
        viewModel.onIntent(GameIntent.RequestHint)
        assertEquals(Cell(7, 8), viewModel.uiState.value.hintCell)
        assertFalse(viewModel.uiState.value.isCalculatingHint)

        // Khi người chơi đặt quân -> hintCell tự động xoá
        viewModel.onIntent(GameIntent.TapCell(Cell(7, 8)))
        assertNull(viewModel.uiState.value.hintCell)
    }

    @Test
    fun `turn timer counts down and ends game on timeout`() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val config = CaroRuleConfig(boardSize = 15)
        val vm = GameViewModel(
            config = config,
            ruleEngine = VietnamCaroRuleEngine(config),
            caroAI = FakeCaroAI(mutableListOf(Cell(7, 8))),
            aiDispatcher = dispatcher,
            coroutineScopeOverride = scope,
            timerTickMillis = 100L
        )

        vm.onIntent(GameIntent.SelectTurnTimer(TurnTimerOption.SEC_30))
        assertEquals(TurnTimerOption.SEC_30, vm.uiState.value.turnTimerOption)

        vm.onIntent(GameIntent.StartGame)
        scope.runCurrent()
        assertEquals(30, vm.uiState.value.remainingTurnSeconds)

        // Trôi qua 30 nhịp (30 * 100ms = 3000ms) -> hết giờ, Máy thắng
        scope.advanceTimeBy(3_000L)
        scope.runCurrent()

        val state = vm.uiState.value
        assertTrue(state.isTimeoutLoss)
        assertEquals(0, state.remainingTurnSeconds)
        assertTrue(state.winResult is WinResult.Win)
        assertEquals(Player.O, (state.winResult as WinResult.Win).winner)
    }

    @Test
    fun `sound and haptic toggle independently and threat warning fires on opponent four`() {
        assertTrue(viewModel.uiState.value.isSoundEnabled)
        assertTrue(viewModel.uiState.value.isHapticEnabled)

        viewModel.onIntent(GameIntent.ToggleHaptic)
        assertTrue(viewModel.uiState.value.isSoundEnabled)
        assertFalse(viewModel.uiState.value.isHapticEnabled)

        val config = CaroRuleConfig(boardSize = 15)
        val vm = GameViewModel(
            config = config,
            ruleEngine = VietnamCaroRuleEngine(config),
            // AI (O) đánh liên tiếp (5,3), (5,4), (5,5), (5,6) tạo 4 quân mở đe doạ thắng ngay!
            caroAI = FakeCaroAI(mutableListOf(Cell(5, 3), Cell(5, 4), Cell(5, 5), Cell(5, 6))),
            aiDispatcher = Dispatchers.Unconfined,
            coroutineScopeOverride = testScope
        )
        val events = mutableListOf<GameSoundEvent>()
        val collector = testScope.launch { vm.soundEvents.collect { events.add(it) } }

        vm.onIntent(GameIntent.StartGame)
        vm.onIntent(GameIntent.TapCell(Cell(0, 0)))
        vm.onIntent(GameIntent.TapCell(Cell(0, 2)))
        vm.onIntent(GameIntent.TapCell(Cell(0, 4)))
        vm.onIntent(GameIntent.TapCell(Cell(0, 6)))

        assertTrue("Expected THREAT_WARNING sound when AI forms open four", events.contains(GameSoundEvent.THREAT_WARNING))

        // Tắt âm thanh -> không phát sự kiện âm thanh nữa
        val countBeforeMute = events.size
        vm.onIntent(GameIntent.ToggleSound)
        assertFalse(vm.uiState.value.isSoundEnabled)
        vm.onIntent(GameIntent.TapCell(Cell(1, 1)))
        assertEquals(countBeforeMute, events.size)

        collector.cancel()
    }
}
