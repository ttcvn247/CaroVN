package com.caro.vn.domain.ai

import com.caro.vn.domain.model.CaroRuleConfig
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.rule.VietnamCaroRuleEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

class CaroAITest {

    private val boardSize = 15
    private lateinit var config: CaroRuleConfig
    private lateinit var ruleEngine: VietnamCaroRuleEngine
    private lateinit var ai: MinimaxCaroAI

    @Before
    fun setup() {
        config = CaroRuleConfig(
            boardSize = boardSize,
            winCount = 5,
            blockTwoEndsNoWin = true,
            allowOverlineWin = true,
            treatBoardEdgeAsBlocked = false
        )
        ruleEngine = VietnamCaroRuleEngine(config)
        ai = MinimaxCaroAI(
            config = config,
            ruleEngine = ruleEngine,
            dispatcher = Dispatchers.Default,
            random = Random(42)
        )
    }

    private fun createEmptyBoard(): Array<Array<Player?>> {
        return Array(boardSize) { Array<Player?>(boardSize) { null } }
    }

    @Test
    fun `empty board should return center cell`() {
        val board = createEmptyBoard()
        val move = ai.findBestMoveSync(board, Player.O, Difficulty.MEDIUM)
        assertEquals(Cell(7, 7), move)
    }

    @Test
    fun `full board should return null`() {
        val board = Array(boardSize) { r ->
            Array<Player?>(boardSize) { c ->
                if ((r + c) % 2 == 0) Player.X else Player.O
            }
        }
        val move = ai.findBestMoveSync(board, Player.O, Difficulty.HARD)
        assertNull(move)
    }

    @Test
    fun `AI should take immediate winning move when having 4 in a row`() {
        val board = createEmptyBoard()
        for (c in 5..8) board[7][c] = Player.O
        board[6][5] = Player.X
        board[6][6] = Player.X

        val move = ai.findBestMoveSync(board, Player.O, Difficulty.MEDIUM)
        assertTrue(
            "Expected (7,4) or (7,9) to win immediately, got $move",
            move == Cell(7, 4) || move == Cell(7, 9)
        )
    }

    @Test
    fun `AI should block opponent immediate winning threat of 4 in a row`() {
        val board = createEmptyBoard()
        // X có 4 quân liên tiếp bị chặn 1 đầu -> bắt buộc O phải chặn đầu còn lại
        board[7][4] = Player.O
        for (c in 5..8) board[7][c] = Player.X

        val move = ai.findBestMoveSync(board, Player.O, Difficulty.MEDIUM)
        assertEquals(Cell(7, 9), move)
    }

    @Test
    fun `AI should block broken four threat XX_XX`() {
        val board = createEmptyBoard()
        board[7][4] = Player.X
        board[7][5] = Player.X
        // (7, 6) trống
        board[7][7] = Player.X
        board[7][8] = Player.X
        board[6][5] = Player.O
        board[6][7] = Player.O

        val move = ai.findBestMoveSync(board, Player.O, Difficulty.MEDIUM)
        assertEquals(Cell(7, 6), move)
    }

    @Test
    fun `Vietnam rules - AI should NOT treat 5 blocked on both ends as a win`() {
        val board = createEmptyBoard()
        // O có 4 quân (7,4..7) bị X chặn ở (7,3) VÀ (7,9) -> nếu O đánh (7,8) sẽ thành 5 bị chặn 2 đầu (KHÔNG thắng)
        board[7][3] = Player.X
        board[7][4] = Player.O
        board[7][5] = Player.O
        board[7][6] = Player.O
        board[7][7] = Player.O
        board[7][9] = Player.X

        // Trong khi đó O có 4 quân thật sự thắng được ở hàng 3: (3,4..7) mở 2 đầu
        board[3][4] = Player.O
        board[3][5] = Player.O
        board[3][6] = Player.O
        board[3][7] = Player.O

        val move = ai.findBestMoveSync(board, Player.O, Difficulty.HARD)
        assertTrue(
            "AI must win on row 3 instead of blocked-both-ends row 7, got $move",
            move == Cell(3, 3) || move == Cell(3, 8)
        )
    }

    @Test
    fun `AI should block opponent open live three`() {
        val board = createEmptyBoard()
        board[7][6] = Player.X
        board[7][7] = Player.X
        board[7][8] = Player.X
        board[5][5] = Player.O
        board[5][6] = Player.O

        val move = ai.findBestMoveSync(board, Player.O, Difficulty.MEDIUM)
        assertTrue(
            "Expected AI to block open three at (7,5) or (7,9), got $move",
            move == Cell(7, 5) || move == Cell(7, 9)
        )
    }

    @Test
    fun `HARD AI should find VCF double-four forcing win`() {
        val board = createEmptyBoard()
        // Bố cục: O đánh (7,7) sẽ tạo đồng thời 2 đường 4 (ngang 7,4..7 và dọc 4..7,7)
        // hoặc ép thắng liên hoàn
        board[7][4] = Player.O
        board[7][5] = Player.O
        board[7][6] = Player.O
        board[4][7] = Player.O
        board[5][7] = Player.O
        board[6][7] = Player.O

        // Chặn 1 đầu mỗi đường để không phải Live Three đơn thuần, buộc phải giao nhau ở (7,7) tạo Double Dead Four
        board[7][3] = Player.X
        board[3][7] = Player.X
        board[10][10] = Player.X
        board[10][11] = Player.X

        val move = ai.findBestMoveSync(board, Player.O, Difficulty.HARD)
        assertEquals(Cell(7, 7), move)
    }

    @Test
    fun `HARD AI defensive VCF should block opponent double-four forcing threat`() {
        val board = createEmptyBoard()
        // X chuẩn bị đánh (7,7) để tạo Double Dead Four (thắng cưỡng bức ngay)
        board[7][3] = Player.O
        board[7][4] = Player.X
        board[7][5] = Player.X
        board[7][6] = Player.X

        board[3][7] = Player.O
        board[4][7] = Player.X
        board[5][7] = Player.X
        board[6][7] = Player.X

        // O có vài quân rời ở góc khác
        board[11][11] = Player.O
        board[11][12] = Player.O

        val move = ai.findBestMoveSync(board, Player.O, Difficulty.HARD)
        assertEquals("Defensive VCF must block opponent's forcing fork at (7,7)", Cell(7, 7), move)
    }

    @Test
    fun `HARD AI should find 4-3 fork attack`() {
        val board = createEmptyBoard()
        // O đánh (7,7) tạo đồng thời 4 chặn 1 đầu ngang + 3 mở dọc (Fork 4-3)
        board[7][3] = Player.X
        board[7][4] = Player.O
        board[7][5] = Player.O
        board[7][6] = Player.O
        board[5][7] = Player.O
        board[6][7] = Player.O

        board[10][10] = Player.X
        board[10][11] = Player.X

        val move = ai.findBestMoveSync(board, Player.O, Difficulty.HARD)
        assertEquals("HARD AI should play the 4-3 fork at (7,7)", Cell(7, 7), move)
    }

    @Test
    fun `HARD AI on 20x20 should not blunder k8 and allow l14-m14 4-3 fork`() {
        val cfg20 = CaroRuleConfig(boardSize = 20, blockTwoEndsNoWin = true)
        val engine20 = VietnamCaroRuleEngine(cfg20)
        val ai20 = MinimaxCaroAI(
            config = cfg20,
            ruleEngine = engine20,
            dispatcher = Dispatchers.Default
        )
        val board = Array(20) { Array<Player?>(20) { null } }
        fun cell(colChar: Char, rowNum: Int) = Cell(20 - rowNum, colChar - 'a')

        val moves = listOf(
            cell('j', 11) to Player.X,
            cell('k', 10) to Player.O,
            cell('k', 12) to Player.X,
            cell('i', 10) to Player.O,
            cell('l', 13) to Player.X,
            cell('j', 10) to Player.O,
            cell('l', 10) to Player.X,
            cell('j', 9) to Player.O,
            cell('l', 11) to Player.X,
            cell('l', 9) to Player.O,
            cell('k', 14) to Player.X
        )
        for ((c, p) in moves) board[c.row][c.col] = p

        val chosen = ai20.findBestMoveSync(board, Player.O, Difficulty.HARD)
        assertNotNull(chosen)
        assertNotEquals("AI must not blunder passive k8 allowing unstoppable l14->m14 fork", cell('k', 8), chosen)
    }

    @Test
    fun `HARD AI on 20x20 should block highest-severity lethal fork threat at move 24`() {
        val cfg20 = CaroRuleConfig(boardSize = 20, blockTwoEndsNoWin = true)
        val engine20 = VietnamCaroRuleEngine(cfg20)
        val ai20 = MinimaxCaroAI(
            config = cfg20,
            ruleEngine = engine20,
            dispatcher = Dispatchers.Default
        )
        val board = Array(20) { Array<Player?>(20) { null } }
        fun cell(colChar: Char, rowNum: Int) = Cell(20 - rowNum, colChar - 'a')

        // Tái hiện chính xác 23 nước đầu của ván 29 nước trên bàn 20x20 (trước nước 24 của O):
        // X đang có đồng thời 2 tử huyệt: i9 (LIVE_FOUR: i9-j10-k11-l12) và j14 (FOUR_THREE)
        val moves = listOf(
            cell('j', 11) to Player.X, cell('k', 10) to Player.O,
            cell('i', 12) to Player.X, cell('l', 11) to Player.O,
            cell('h', 13) to Player.X, cell('j', 9) to Player.O,
            cell('g', 14) to Player.X, cell('f', 15) to Player.O,
            cell('m', 12) to Player.X, cell('l', 10) to Player.O,
            cell('l', 12) to Player.X, cell('k', 12) to Player.O,
            cell('j', 13) to Player.X, cell('k', 9) to Player.O,
            cell('k', 13) to Player.X, cell('i', 8) to Player.O,
            cell('h', 7) to Player.X, cell('k', 8) to Player.O,
            cell('k', 11) to Player.X, cell('k', 7) to Player.O,
            cell('k', 6) to Player.X, cell('l', 13) to Player.O,
            cell('j', 10) to Player.X
        )
        for ((c, p) in moves) board[c.row][c.col] = p

        val eval20 = CaroHeuristicEvaluator(cfg20)
        val j14 = cell('j', 14)
        val i9 = cell('i', 9)
        assertEquals(CaroHeuristicEvaluator.MoveThreatLevel.FOUR_THREE, eval20.classifyMoveThreat(board, j14.row, j14.col, Player.X))
        assertEquals(CaroHeuristicEvaluator.MoveThreatLevel.LIVE_FOUR, eval20.classifyMoveThreat(board, i9.row, i9.col, Player.X))

        val chosen = ai20.findBestMoveSync(board, Player.O, Difficulty.HARD)
        assertTrue("AI must block one of the lethal threats (i9 LIVE_FOUR or j14 FOUR_THREE), got $chosen", chosen == i9 || chosen == j14)
    }

    @Test
    fun `HARD AI on 20x20 should block m9 LIVE_FOUR threat at move 24 instead of j13`() {
        val cfg20 = CaroRuleConfig(boardSize = 20, blockTwoEndsNoWin = true)
        val engine20 = VietnamCaroRuleEngine(cfg20)
        val ai20 = MinimaxCaroAI(
            config = cfg20,
            ruleEngine = engine20,
            dispatcher = Dispatchers.Default
        )
        val board = Array(20) { Array<Player?>(20) { null } }
        fun cell(colChar: Char, rowNum: Int) = Cell(20 - rowNum, colChar - 'a')

        val moves = listOf(
            cell('j', 11) to Player.X, cell('l', 12) to Player.O,
            cell('j', 10) to Player.X, cell('j', 12) to Player.O,
            cell('k', 12) to Player.X, cell('l', 13) to Player.O,
            cell('k', 10) to Player.X, cell('l', 14) to Player.O,
            cell('l', 11) to Player.X, cell('k', 13) to Player.O,
            cell('i', 11) to Player.X, cell('m', 15) to Player.O,
            cell('n', 16) to Player.X, cell('l', 15) to Player.O,
            cell('l', 16) to Player.X, cell('k', 11) to Player.O,
            cell('k', 9) to Player.X, cell('h', 12) to Player.O,
            cell('l', 9) to Player.X, cell('i', 12) to Player.O,
            cell('n', 9) to Player.X, cell('g', 12) to Player.O,
            cell('f', 12) to Player.X
        )
        for ((c, p) in moves) board[c.row][c.col] = p

        val eval20 = CaroHeuristicEvaluator(cfg20)
        val m9 = cell('m', 9)
        val m10 = cell('m', 10)
        val j13 = cell('j', 13)

        // Regression check: j13 for X (j13-k12-l11-_-n9) must NOT be double-counted as FOUR_THREE
        assertEquals(
            CaroHeuristicEvaluator.MoveThreatLevel.DEAD_FOUR,
            eval20.classifyMoveThreat(board, j13.row, j13.col, Player.X)
        )
        assertEquals(
            CaroHeuristicEvaluator.MoveThreatLevel.LIVE_FOUR,
            eval20.classifyMoveThreat(board, m9.row, m9.col, Player.X)
        )
        assertEquals(
            CaroHeuristicEvaluator.MoveThreatLevel.LIVE_FOUR,
            eval20.classifyMoveThreat(board, m10.row, m10.col, Player.X)
        )

        val chosen = ai20.findBestMoveSync(board, Player.O, Difficulty.HARD)
        assertTrue(
            "AI must block one of X's genuine LIVE_FOUR threats (m9 or m10) instead of j13, got $chosen",
            chosen == m9 || chosen == m10
        )
    }

    @Test
    fun `heuristic prefers live three and dual-purpose synergy over isolated dead four`() {
        val cfg20 = CaroRuleConfig(boardSize = 20, blockTwoEndsNoWin = true)
        val eval20 = CaroHeuristicEvaluator(cfg20)
        val board = Array(20) { Array<Player?>(20) { null } }

        // Isolated dead-four setup for O: X at (10, 6), O at (10, 7), (10, 8), (10, 9) -> playing (10, 10) is a DEAD_FOUR
        board[10][6] = Player.X
        board[10][7] = Player.O
        board[10][8] = Player.O
        board[10][9] = Player.O

        // Live-three + live-two synergy setup for O elsewhere on board:
        // Horizontal O at (14, 10), (14, 11) + Vertical O at (13, 12) -> playing (14, 12) makes LIVE_THREE + LIVE_TWO
        board[14][10] = Player.O
        board[14][11] = Player.O
        board[13][12] = Player.O

        val deadFourScore = eval20.evaluateMoveLocal(board, 10, 10, Player.O)
        val synergyScore = eval20.evaluateMoveLocal(board, 14, 12, Player.O)
        assertTrue(
            "Live Three + Live Two synergy ($synergyScore) should outrank isolated Dead Four ($deadFourScore)",
            synergyScore > deadFourScore
        )
    }

    @Test
    fun `HARD AI defensive VCF detects 6-ply forced win m11-o13-n14 on crowded 20x20 board`() {
        val cfg20 = CaroRuleConfig(boardSize = 20, blockTwoEndsNoWin = true)
        val engine20 = VietnamCaroRuleEngine(cfg20)
        val ai20 = MinimaxCaroAI(
            config = cfg20,
            ruleEngine = engine20,
            dispatcher = Dispatchers.Default
        )
        val board = Array(20) { Array<Player?>(20) { null } }
        fun cell(colChar: Char, rowNum: Int) = Cell(20 - rowNum, colChar - 'a')

        // Exact 45-move board right after move 38 (h11=O), before X plays 39:m11 -> 40:n11 -> 41:o13 -> 42:n12 -> 43:n14
        val xCells = listOf(
            cell('l', 16), cell('j', 15), cell('k', 15), cell('m', 15),
            cell('h', 14), cell('m', 14), cell('i', 13), cell('j', 13),
            cell('h', 12), cell('l', 12), cell('j', 11), cell('k', 11), cell('l', 11),
            cell('h', 10), cell('l', 10), cell('h', 9), cell('k', 9),
            cell('i', 7), cell('j', 6)
        )
        val oCells = listOf(
            cell('i', 16), cell('l', 15), cell('i', 14), cell('j', 14), cell('k', 14), cell('l', 14),
            cell('k', 13), cell('l', 13), cell('i', 12), cell('j', 12), cell('k', 12),
            cell('h', 11), cell('i', 11), cell('i', 10), cell('j', 10), cell('j', 9),
            cell('i', 8), cell('j', 8), cell('j', 7)
        )
        for (c in xCells) board[c.row][c.col] = Player.X
        for (c in oCells) board[c.row][c.col] = Player.O

        // From X's perspective, m11 initiates a 6-ply forced VCF (m11 -> n11 -> o13 -> n12 -> n14)
        val xBest = ai20.findBestMoveSync(board, Player.X, Difficulty.HARD)
        assertEquals("X should find the 6-ply forced VCF starting at m11", cell('m', 11), xBest)
    }

    @Test
    fun `HARD AI blocks opponent LIVE_FOUR instead of playing useless spite dead-fours`() {
        val cfg20 = CaroRuleConfig(boardSize = 20, blockTwoEndsNoWin = true)
        val engine20 = VietnamCaroRuleEngine(cfg20)
        val ai20 = MinimaxCaroAI(
            config = cfg20,
            ruleEngine = engine20,
            dispatcher = Dispatchers.Default
        )
        val board = Array(20) { Array<Player?>(20) { null } }
        fun cell(colChar: Char, rowNum: Int) = Cell(20 - rowNum, colChar - 'a')

        // X threatens LIVE_FOUR at both l16 and h12 via i13-j14-k15
        board[cell('i', 13).row][cell('i', 13).col] = Player.X
        board[cell('j', 14).row][cell('j', 14).col] = Player.X
        board[cell('k', 15).row][cell('k', 15).col] = Player.X
        board[cell('l', 10).row][cell('l', 10).col] = Player.X

        // O has a useless spite DEAD_FOUR at n10 (k13-l12-m11-n10, blocked on top-left by j14=X)
        board[cell('k', 13).row][cell('k', 13).col] = Player.O
        board[cell('l', 12).row][cell('l', 12).col] = Player.O
        board[cell('m', 11).row][cell('m', 11).col] = Player.O

        val chosen = ai20.findBestMoveSync(board, Player.O, Difficulty.HARD)
        assertTrue(
            "AI must block X's LIVE_FOUR threat (h12 or l16) instead of playing spite dead-four n10, got $chosen",
            chosen == cell('h', 12) || chosen == cell('l', 16)
        )
    }

    @Test
    fun `experience book records losing moves and serializes cleanly`() {
        val book = InMemoryExperienceBook(boardSize = 20)
        val moves = listOf(
            Cell(10, 10) to Player.X, Cell(10, 11) to Player.O,
            Cell(9, 10) to Player.X, Cell(9, 11) to Player.O,
            Cell(8, 10) to Player.X, Cell(12, 12) to Player.O
        )
        book.recordGameOutcome(20, moves, aiPlayer = Player.O, winner = Player.X)
        assertTrue(book.learnedPositionCount() > 0)

        val serialized = book.serializeBiases()
        val restored = InMemoryExperienceBook(boardSize = 20)
        restored.loadBiases(serialized)
        assertEquals(book.learnedPositionCount(), restored.learnedPositionCount())
    }

    @Test
    fun `all difficulties should return a valid empty cell`() {
        val board = createEmptyBoard()
        board[7][7] = Player.X
        board[7][8] = Player.O
        board[8][7] = Player.X

        for (difficulty in Difficulty.entries) {
            val move = ai.findBestMoveSync(board, Player.O, difficulty)
            assertNotNull("Move should not be null for $difficulty", move)
            assertNull("Selected cell must be empty for $difficulty", board[move!!.row][move.col])
        }
    }

    @Test
    fun `suspend findBestMove executes on background dispatcher thread`() = runBlocking {
        val board = createEmptyBoard()
        board[7][7] = Player.X

        val callerThreadName = Thread.currentThread().name
        var executionThreadName: String? = null

        val testAi = MinimaxCaroAI(
            config = config,
            ruleEngine = ruleEngine,
            dispatcher = Dispatchers.Default,
            onSearchThreadObserved = { executionThreadName = it }
        )

        val move = testAi.findBestMove(board, Player.O, Difficulty.MEDIUM)
        assertNotNull(move)
        assertNotNull(executionThreadName)
        assertNotEquals(
            "AI must run on Dispatchers.Default, not caller thread",
            callerThreadName,
            executionThreadName
        )
    }
}
