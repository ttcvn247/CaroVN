package com.caro.vn.presentation.game

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.caro.vn.core.ui.CaroSoundManager
import com.caro.vn.core.ui.CaroVnTheme
import com.caro.vn.core.ui.LocalCaroBoardColors
import com.caro.vn.domain.model.Difficulty
import com.caro.vn.domain.model.Player
import com.caro.vn.domain.model.WinResult

private val TABLET_BREAKPOINT = 600.dp

@Composable
fun GameScreen(
    viewModel: GameViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val soundManager = remember { CaroSoundManager() }

    DisposableEffect(Unit) {
        onDispose { soundManager.release() }
    }

    LaunchedEffect(viewModel) {
        viewModel.soundEvents.collect { event ->
            when (event) {
                GameSoundEvent.PLACE_PIECE -> soundManager.playPlacePiece()
                GameSoundEvent.THREAT_WARNING -> soundManager.playThreatWarning()
                GameSoundEvent.GAME_OVER -> soundManager.playWin()
            }
        }
    }

    GameScreen(
        uiState = uiState,
        onIntent = viewModel::onIntent,
        modifier = modifier
    )
}

@Composable
fun GameScreen(
    uiState: GameUiState,
    onIntent: (GameIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val transformState = rememberBoardTransformState()
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !uiState.isDarkTheme
        }
    }

    CaroVnTheme(darkTheme = uiState.isDarkTheme) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (maxWidth >= TABLET_BREAKPOINT) {
                    TabletGameLayout(
                        uiState = uiState,
                        transformState = transformState,
                        onIntent = onIntent
                    )
                } else {
                    CompactGameLayout(
                        uiState = uiState,
                        transformState = transformState,
                        onIntent = onIntent
                    )
                }
            }
        }
    }
}

/**
 * Giao diện Tablet (2 cột): Trái là bàn cờ kèm toạ độ & thẻ Máy/Bạn, Phải là thẻ cài đặt & điều khiển nổi.
 */
@Composable
private fun TabletGameLayout(
    uiState: GameUiState,
    transformState: BoardTransformState,
    onIntent: (GameIntent) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Top
    ) {
        // Cột trái: Thanh đối đầu [Máy] <-> [Bạn] phía trên -> Bàn cờ 15x15 tối đa không gian
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayerBadgeHeader(
                    player = uiState.aiPlayer,
                    name = "Máy",
                    isActiveTurn = uiState.isPlaying && uiState.currentTurn == uiState.aiPlayer,
                    isThinking = uiState.isAiThinking,
                    alignEnd = false
                )

                PlayerBadgeHeader(
                    player = uiState.humanPlayer,
                    name = "Bạn",
                    isActiveTurn = uiState.isPlaying && uiState.currentTurn == uiState.humanPlayer,
                    isThinking = false,
                    alignEnd = true
                )
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val leftoverPerSide = (maxWidth - maxHeight) / 2f - 10.dp
                val showSideHistory = leftoverPerSide >= 68.dp
                val sideColumnWidth = leftoverPerSide.coerceIn(78.dp, 108.dp)

                val indexedMoves = uiState.moveHistory.mapIndexed { idx, record ->
                    IndexedMove(
                        moveNumber = idx + 1,
                        record = record,
                        isLatestOverall = idx == uiState.moveHistory.lastIndex
                    )
                }
                val aiMoves = indexedMoves.filter { it.record.player == uiState.aiPlayer }
                val humanMoves = indexedMoves.filter { it.record.player == uiState.humanPlayer }

                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showSideHistory) {
                        SideMoveHistoryColumn(
                            moves = aiMoves,
                            player = uiState.aiPlayer,
                            boardSize = uiState.boardSize,
                            modifier = Modifier
                                .width(sideColumnWidth)
                                .fillMaxHeight()
                        )
                    }

                    CaroBoardWithCoordinates(
                        board = uiState.board,
                        boardSize = uiState.boardSize,
                        lastMove = uiState.lastMove,
                        winningCells = uiState.winningCells,
                        transformState = transformState,
                        onCellTap = { cell -> onIntent(GameIntent.TapCell(cell)) },
                        hintCell = uiState.hintCell,
                        isHapticEnabled = uiState.isHapticEnabled,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )

                    if (showSideHistory) {
                        SideMoveHistoryColumn(
                            moves = humanMoves,
                            player = uiState.humanPlayer,
                            boardSize = uiState.boardSize,
                            modifier = Modifier
                                .width(sideColumnWidth)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }

        // Cột phải: Bento 2 thẻ đồng bộ — cố định mép dưới không bị tràn trên máy thật
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(min = 284.dp, max = 340.dp)
                .fillMaxHeight()
        ) {
            val containerMinHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = containerMinHeight)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    ControlPanelCard(
                        uiState = uiState,
                        onStartGame = {
                            transformState.reset()
                            onIntent(GameIntent.StartGame)
                        },
                        onResetGame = {
                            transformState.reset()
                            onIntent(GameIntent.NewGame)
                        },
                        onIntent = onIntent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    )

                    MatchStatusPanel(
                        uiState = uiState,
                        isZoomed = transformState.isZoomed,
                        onResetZoom = { transformState.reset() },
                        onToggleSound = { onIntent(GameIntent.ToggleSound) },
                        onToggleHaptic = { onIntent(GameIntent.ToggleHaptic) },
                        onToggleTheme = { onIntent(GameIntent.ToggleTheme) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/**
 * Giao diện Điện thoại (1 cột dọc): giữ đầy đủ tính năng chọn luật, chọn quân, độ khó và toạ độ bàn cờ.
 */
@Composable
private fun CompactGameLayout(
    uiState: GameUiState,
    transformState: BoardTransformState,
    onIntent: (GameIntent) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Cờ Caro VN",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (transformState.isZoomed) {
                    TextButton(onClick = { transformState.reset() }) {
                        Text("1x")
                    }
                }
                SoundToggleIconButton(
                    isEnabled = uiState.isSoundEnabled,
                    onClick = { onIntent(GameIntent.ToggleSound) },
                    buttonSize = 36.dp
                )
                HapticToggleIconButton(
                    isEnabled = uiState.isHapticEnabled,
                    onClick = { onIntent(GameIntent.ToggleHaptic) },
                    buttonSize = 36.dp
                )
                ThemeToggleIconButton(
                    isDarkTheme = uiState.isDarkTheme,
                    onClick = { onIntent(GameIntent.ToggleTheme) },
                    buttonSize = 36.dp
                )
            }
        }

        // 2. Thanh trạng thái
        GameStatusCard(uiState = uiState, modifier = Modifier.fillMaxWidth())

        // 3. Hàng chọn nhanh: Luật + Quân + Đồng hồ + Độ khó (khoá khi đang trong ván)
        val settingsEnabled = !uiState.isPlaying
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SelectableOptionPill(
                label = if (uiState.blockTwoEndsNoWin) "Chặn 2 đầu" else "Tự do",
                selected = true,
                enabled = settingsEnabled,
                onClick = { onIntent(GameIntent.SelectRule(!uiState.blockTwoEndsNoWin)) },
                modifier = Modifier.weight(1.1f)
            )
            SelectableOptionPill(
                label = "Cầm ${uiState.humanPlayer.name}",
                selected = true,
                enabled = settingsEnabled,
                onClick = { onIntent(GameIntent.SelectHumanSide(uiState.humanPlayer.opponent())) },
                modifier = Modifier.weight(0.85f)
            )
            SelectableOptionPill(
                label = if (uiState.turnTimerOption == TurnTimerOption.OFF) "Timer" else uiState.turnTimerOption.label,
                selected = uiState.turnTimerOption != TurnTimerOption.OFF,
                enabled = settingsEnabled,
                onClick = {
                    val entries = TurnTimerOption.entries
                    val next = entries[(entries.indexOf(uiState.turnTimerOption) + 1) % entries.size]
                    onIntent(GameIntent.SelectTurnTimer(next))
                },
                modifier = Modifier.weight(0.85f)
            )
            Difficulty.entries.forEach { level ->
                SelectableOptionPill(
                    label = level.shortLabel(),
                    selected = uiState.difficulty == level,
                    enabled = settingsEnabled,
                    onClick = { onIntent(GameIntent.SelectDifficulty(level)) },
                    modifier = Modifier.weight(0.75f)
                )
            }
        }

        // 4. Bàn cờ kèm toạ độ
        CaroBoardWithCoordinates(
            board = uiState.board,
            boardSize = uiState.boardSize,
            lastMove = uiState.lastMove,
            winningCells = uiState.winningCells,
            transformState = transformState,
            onCellTap = { cell -> onIntent(GameIntent.TapCell(cell)) },
            hintCell = uiState.hintCell,
            isHapticEnabled = uiState.isHapticEnabled,
            axisGutter = 22.dp,
            coordinateFontSize = 10.sp,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )

        // 5. Nút Gợi ý / Đi lại / Ván mới / Bắt đầu
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            HintActionButton(
                enabled = uiState.canRequestHint,
                isCalculating = uiState.isCalculatingHint,
                onClick = { onIntent(GameIntent.RequestHint) },
                modifier = Modifier.weight(0.9f)
            )
            OutlinedButton(
                onClick = { onIntent(GameIntent.Undo) },
                enabled = uiState.canUndo,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(0.95f)
            ) {
                Text("Đi lại", maxLines = 1)
            }
            if (uiState.isPlaying) {
                OutlinedButton(
                    onClick = {
                        transformState.reset()
                        onIntent(GameIntent.NewGame)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(0.95f)
                ) {
                    Text("Ván mới", maxLines = 1)
                }
            }
            Button(
                onClick = {
                    transformState.reset()
                    onIntent(GameIntent.StartGame)
                },
                enabled = !uiState.isPlaying,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1.1f)
            ) {
                Text(
                    text = when {
                        uiState.isPlaying -> "Đang chơi"
                        uiState.isGameOver -> "Chơi lại"
                        else -> "Bắt đầu"
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ControlPanelCard(
    uiState: GameUiState,
    onStartGame: () -> Unit,
    onResetGame: () -> Unit,
    onIntent: (GameIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val boardColors = LocalCaroBoardColors.current
    val settingsEnabled = !uiState.isPlaying

    val panelShape = RoundedCornerShape(18.dp)

    Surface(
        modifier = modifier.shadow(
            elevation = 10.dp,
            shape = panelShape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = 0.08f),
            spotColor = Color.Black.copy(alpha = 0.14f)
        ),
        shape = panelShape,
        color = boardColors.panelCardBackground,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 1. LUẬT
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SectionLabel("LUẬT")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SelectableOptionPill(
                        label = "Chặn hai đầu",
                        selected = uiState.blockTwoEndsNoWin,
                        enabled = settingsEnabled,
                        onClick = { onIntent(GameIntent.SelectRule(true)) },
                        modifier = Modifier.weight(1f)
                    )
                    SelectableOptionPill(
                        label = "Tự do",
                        selected = !uiState.blockTwoEndsNoWin,
                        enabled = settingsEnabled,
                        onClick = { onIntent(GameIntent.SelectRule(false)) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = if (uiState.blockTwoEndsNoWin) {
                        "Chặn hai đầu: 5 quân bị chặn 2 đầu không thắng."
                    } else {
                        "Tự do: đủ 5 quân liên tiếp theo mọi hướng là thắng."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 14.sp,
                    maxLines = 2
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            // 2. BẠN CẦM
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SectionLabel("BẠN CẦM")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SelectableOptionPill(
                        label = "X (đi trước)",
                        selected = uiState.humanPlayer == Player.X,
                        enabled = settingsEnabled,
                        onClick = { onIntent(GameIntent.SelectHumanSide(Player.X)) },
                        modifier = Modifier.weight(1.3f)
                    )
                    SelectableOptionPill(
                        label = "O",
                        selected = uiState.humanPlayer == Player.O,
                        enabled = settingsEnabled,
                        onClick = { onIntent(GameIntent.SelectHumanSide(Player.O)) },
                        modifier = Modifier.weight(0.9f)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            // 3. MỨC
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SectionLabel("MỨC")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Difficulty.entries.forEach { level ->
                        SelectableOptionPill(
                            label = level.shortLabel(),
                            selected = uiState.difficulty == level,
                            enabled = settingsEnabled,
                            onClick = { onIntent(GameIntent.SelectDifficulty(level)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            // 4. ĐỒNG HỒ MỖI NƯỚC
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SectionLabel("ĐỒNG HỒ")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TurnTimerOption.entries.forEach { option ->
                        SelectableOptionPill(
                            label = option.label,
                            selected = uiState.turnTimerOption == option,
                            enabled = settingsEnabled,
                            onClick = { onIntent(GameIntent.SelectTurnTimer(option)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            // 5. Hành động: BẮT ĐẦU (disable khi đang chơi) + Gợi ý / Đi lại / Ván mới
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onStartGame,
                    enabled = !uiState.isPlaying,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White,
                        disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.32f),
                        disabledContentColor = Color.White.copy(alpha = 0.85f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                ) {
                    Text(
                        text = when {
                            uiState.isPlaying -> "ĐANG CHƠI"
                            uiState.isGameOver -> "CHƠI LẠI"
                            else -> "BẮT ĐẦU"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HintActionButton(
                        enabled = uiState.canRequestHint,
                        isCalculating = uiState.isCalculatingHint,
                        onClick = { onIntent(GameIntent.RequestHint) },
                        modifier = Modifier
                            .weight(1.05f)
                            .height(36.dp)
                    )

                    Surface(
                        onClick = { onIntent(GameIntent.Undo) },
                        enabled = uiState.canUndo,
                        shape = RoundedCornerShape(10.dp),
                        color = boardColors.optionUnselectedBg,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .weight(0.95f)
                            .height(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Đi lại",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                color = if (uiState.canUndo) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                }
                            )
                        }
                    }

                    Surface(
                        onClick = onResetGame,
                        enabled = uiState.isGameStarted,
                        shape = RoundedCornerShape(10.dp),
                        color = boardColors.optionUnselectedBg,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Ván mới",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                color = if (uiState.isGameStarted) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SelectableOptionPill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val boardColors = LocalCaroBoardColors.current
    val backgroundColor = if (selected) boardColors.optionSelectedBg else boardColors.optionUnselectedBg
    val borderColor = if (selected) {
        boardColors.optionSelectedBorder
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(32.dp),
        shape = RoundedCornerShape(10.dp),
        color = backgroundColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PlayerBadgeHeader(
    player: Player,
    name: String,
    isActiveTurn: Boolean,
    isThinking: Boolean,
    alignEnd: Boolean,
    modifier: Modifier = Modifier
) {
    val boardColors = LocalCaroBoardColors.current
    val pieceColor = if (player == Player.X) boardColors.pieceX else boardColors.pieceO

    val badge: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.size(32.dp),
            shape = RoundedCornerShape(9.dp),
            color = boardColors.panelCardBackground,
            border = BorderStroke(
                width = if (isActiveTurn) 1.5.dp else 1.dp,
                color = if (isActiveTurn) pieceColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            ),
            shadowElevation = if (isActiveTurn) 2.dp else 0.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = player.name,
                    color = pieceColor,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    maxLines = 1
                )
            }
        }
    }

    val statusDot: @Composable () -> Unit = {
        if (isThinking) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = pieceColor
            )
            Text(
                text = "đang nghĩ...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        } else if (isActiveTurn) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(pieceColor)
            )
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (alignEnd) {
            statusDot()
            Text(
                text = name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1
            )
            badge()
        } else {
            badge()
            Text(
                text = name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1
            )
            statusDot()
        }
    }
}

@Composable
private fun MatchStatusPanel(
    uiState: GameUiState,
    isZoomed: Boolean,
    onResetZoom: () -> Unit,
    onToggleSound: () -> Unit,
    onToggleHaptic: () -> Unit,
    onToggleTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    val boardColors = LocalCaroBoardColors.current
    val panelShape = RoundedCornerShape(18.dp)

    val accentColor = when {
        !uiState.isGameStarted -> MaterialTheme.colorScheme.onSurfaceVariant
        uiState.winResult is WinResult.Win -> {
            if (uiState.winResult.winner == Player.X) boardColors.pieceX else boardColors.pieceO
        }
        uiState.winResult is WinResult.Draw -> MaterialTheme.colorScheme.onSurfaceVariant
        uiState.currentTurn == Player.X -> boardColors.pieceX
        else -> boardColors.pieceO
    }

    val badgeSymbol = when {
        !uiState.isGameStarted -> uiState.humanPlayer.name
        uiState.winResult is WinResult.Win -> uiState.winResult.winner.name
        uiState.winResult is WinResult.Draw -> "="
        else -> uiState.currentTurn.name
    }

    val headline = when {
        !uiState.isGameStarted -> "Sẵn sàng thi đấu"
        uiState.isTimeoutLoss -> "Hết giờ! Máy thắng!"
        uiState.winResult is WinResult.Win -> {
            if (uiState.winResult.winner == uiState.humanPlayer) "Bạn thắng!" else "Máy thắng!"
        }
        uiState.winResult is WinResult.Draw -> "Hoà cờ!"
        uiState.isAiThinking -> "Máy đang nghĩ..."
        uiState.currentTurn == uiState.humanPlayer -> "Lượt của bạn"
        else -> "Lượt của Máy"
    }

    val subtitle = when {
        !uiState.isGameStarted -> "Chọn luật rồi nhấn Bắt đầu"
        uiState.isTimeoutLoss -> "Quá ${uiState.turnTimerOption.seconds ?: 0}s cho lượt đi"
        uiState.winResult is WinResult.Win -> if (uiState.winResult.winner == uiState.humanPlayer) {
            if (uiState.blockTwoEndsNoWin) "5 quân không bị chặn 2 đầu" else "Đủ 5 quân liên tiếp"
        } else {
            "Nhấn Chơi lại để đấu tiếp"
        }
        uiState.winResult is WinResult.Draw -> "Bàn cờ đã đầy"
        uiState.isAiThinking -> "Đang tính nước đi tối ưu"
        uiState.currentTurn == uiState.humanPlayer -> "Chạm ô trống để đi ${uiState.humanPlayer.name}"
        else -> "Chờ Máy đi ${uiState.aiPlayer.name}"
    }

    val lastMoveCoord = uiState.lastMove?.let { cell ->
        "${'a' + cell.col}${uiState.boardSize - cell.row}"
    } ?: "—"

    val statePillLabel = when {
        !uiState.isGameStarted -> "SẴN SÀNG"
        uiState.isGameOver -> "KẾT THÚC"
        else -> "ĐANG ĐẤU"
    }

    val timerSeconds = uiState.remainingTurnSeconds
    val showTimerPill = uiState.turnTimerOption != TurnTimerOption.OFF && timerSeconds != null
    val isUrgentTimer = (timerSeconds ?: Int.MAX_VALUE) <= 10 && uiState.isPlaying

    Surface(
        modifier = modifier.shadow(
            elevation = 10.dp,
            shape = panelShape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = 0.08f),
            spotColor = Color.Black.copy(alpha = 0.14f)
        ),
        shape = panelShape,
        color = boardColors.panelCardBackground,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Hàng trên cùng: nhãn trạng thái + đồng hồ đếm ngược + cụm công tắc Âm thanh / Rung / Sáng-Tối
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Text(
                        text = statePillLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    if (showTimerPill) {
                        val timerColor = if (isUrgentTimer) boardColors.pieceX else MaterialTheme.colorScheme.onSurface
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isUrgentTimer) {
                                boardColors.pieceX.copy(alpha = 0.14f)
                            } else {
                                boardColors.optionUnselectedBg
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isUrgentTimer) boardColors.pieceX else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                            )
                        ) {
                            Text(
                                text = "${timerSeconds}s",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = timerColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isZoomed) {
                        Surface(
                            onClick = onResetZoom,
                            shape = RoundedCornerShape(8.dp),
                            color = boardColors.optionUnselectedBg,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                Text(
                                    text = "1x",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    SoundToggleIconButton(
                        isEnabled = uiState.isSoundEnabled,
                        onClick = onToggleSound,
                        buttonSize = 32.dp
                    )
                    HapticToggleIconButton(
                        isEnabled = uiState.isHapticEnabled,
                        onClick = onToggleHaptic,
                        buttonSize = 32.dp
                    )
                    ThemeToggleIconButton(
                        isDarkTheme = uiState.isDarkTheme,
                        onClick = onToggleTheme,
                        buttonSize = 32.dp
                    )
                }
            }

            // Khối trạng thái chính: biểu tượng quân cờ + 1 dòng tiêu đề + 1 dòng phụ gọn
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = accentColor.copy(alpha = if (uiState.isGameOver) 0.10f else 0.06f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = if (uiState.isGameOver) 0.30f else 0.16f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = boardColors.panelCardBackground,
                        border = BorderStroke(1.5.dp, accentColor)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (uiState.isAiThinking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = accentColor
                                )
                            } else {
                                Text(
                                    text = badgeSymbol,
                                    color = accentColor,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 16.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 2 ô chỉ số gọn: SỐ NƯỚC & NƯỚC CUỐI / AI MODEL
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MiniStatTile(
                    label = "SỐ NƯỚC",
                    value = uiState.moveHistory.size.toString(),
                    modifier = Modifier.weight(1f)
                )
                MiniStatTile(
                    label = "NƯỚC CUỐI",
                    value = lastMoveCoord,
                    modifier = Modifier.weight(1f)
                )
                MiniStatTile(
                    label = "AI MODEL",
                    value = uiState.aiModelVersion ?: "Core",
                    accentValueColor = if (uiState.aiModelVersion != null) Color(0xFF059669) else null,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private data class IndexedMove(
    val moveNumber: Int,
    val record: MoveRecord,
    val isLatestOverall: Boolean
)

@Composable
private fun SideMoveHistoryColumn(
    moves: List<IndexedMove>,
    player: Player,
    boardSize: Int,
    modifier: Modifier = Modifier
) {
    val boardColors = LocalCaroBoardColors.current
    val pieceColor = if (player == Player.X) boardColors.pieceX else boardColors.pieceO
    val listState = rememberLazyListState()

    LaunchedEffect(moves.size) {
        if (moves.isNotEmpty()) {
            listState.animateScrollToItem(moves.lastIndex)
        }
    }

    // Neo khung ở phía trên và chừa 28.dp đáy khớp trục a..y; làm tròn chiều cao theo đúng bội số nguyên của số thẻ để không bao giờ thò đuôi bước trước
    BoxWithConstraints(
        modifier = modifier.padding(bottom = 28.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        val itemHeight = 32.dp
        val itemSpacing = 6.dp
        val verticalBreathing = 10.dp

        val maxViewportHeight = (maxHeight - verticalBreathing * 2).coerceAtLeast(itemHeight)
        val maxWholeItems = ((maxViewportHeight + itemSpacing) / (itemHeight + itemSpacing))
            .toInt()
            .coerceAtLeast(1)
        val visibleItems = minOf(moves.size, maxWholeItems)
        val snappedViewportHeight = if (visibleItems > 0) {
            itemHeight * visibleItems + itemSpacing * (visibleItems - 1)
        } else {
            0.dp
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(),
            shape = RoundedCornerShape(14.dp),
            color = boardColors.panelCardBackground.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f))
        ) {
            if (moves.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "—",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        maxLines = 1
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(0.dp),
                    verticalArrangement = Arrangement.spacedBy(itemSpacing),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 7.dp, vertical = verticalBreathing)
                        .height(snappedViewportHeight)
                ) {
                    items(
                        items = moves,
                        key = { it.moveNumber }
                    ) { item ->
                        val coord = "${'a' + item.record.cell.col}${boardSize - item.record.cell.row}"
                        val bgColor = if (item.isLatestOverall) {
                            pieceColor.copy(alpha = 0.14f)
                        } else {
                            boardColors.optionUnselectedBg
                        }
                        val borderColor = if (item.isLatestOverall) {
                            pieceColor
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(itemHeight),
                            shape = RoundedCornerShape(10.dp),
                            color = bgColor,
                            border = BorderStroke(if (item.isLatestOverall) 1.5.dp else 1.dp, borderColor)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.moveNumber.toString(),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = coord,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (item.isLatestOverall) pieceColor else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accentValueColor: Color? = null
) {
    val boardColors = LocalCaroBoardColors.current

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = boardColors.optionUnselectedBg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accentValueColor ?: MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GameStatusCard(
    uiState: GameUiState,
    modifier: Modifier = Modifier
) {
    val boardColors = LocalCaroBoardColors.current
    val indicatorColor = when {
        uiState.winResult is WinResult.Win -> {
            if (uiState.winResult.winner == Player.X) boardColors.pieceX else boardColors.pieceO
        }
        uiState.currentTurn == Player.X -> boardColors.pieceX
        else -> boardColors.pieceO
    }

    val statusText = when {
        !uiState.isGameStarted -> "Nhấn Bắt đầu để chơi"
        uiState.isTimeoutLoss -> "Hết giờ! Máy thắng!"
        uiState.winResult is WinResult.Win -> {
            if (uiState.winResult.winner == uiState.humanPlayer) "Bạn thắng!" else "Máy thắng!"
        }
        uiState.winResult is WinResult.Draw -> "Hoà cờ!"
        uiState.isAiThinking -> "Máy đang nghĩ..."
        uiState.currentTurn == uiState.humanPlayer -> "Chạm ô để đi ${uiState.humanPlayer.name}"
        else -> "Lượt của Máy (${uiState.aiPlayer.name})"
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = boardColors.panelCardBackground,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                if (uiState.isAiThinking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = indicatorColor
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(indicatorColor)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))
            val timerSuffix = if (uiState.turnTimerOption != TurnTimerOption.OFF && uiState.remainingTurnSeconds != null) {
                "${uiState.remainingTurnSeconds}s · "
            } else {
                ""
            }
            Text(
                text = "${timerSuffix}Nước: ${uiState.moveHistory.size}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HintActionButton(
    enabled: Boolean,
    isCalculating: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val boardColors = LocalCaroBoardColors.current
    val hintAccent = Color(0xFF059669)
    val contentColor = if (enabled || isCalculating) {
        hintAccent
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = if (enabled) hintAccent.copy(alpha = 0.10f) else boardColors.optionUnselectedBg,
        border = BorderStroke(
            1.dp,
            if (enabled) hintAccent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
        ) {
            if (isCalculating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = hintAccent
                )
            } else {
                Canvas(modifier = Modifier.size(16.dp)) {
                    val strokeW = 1.6.dp.toPx()
                    val cx = size.width / 2f
                    val bulbRadius = size.minDimension * 0.28f
                    val bulbCy = size.height * 0.38f
                    // Bóng đèn gợi ý
                    drawCircle(
                        color = contentColor,
                        radius = bulbRadius,
                        center = Offset(cx, bulbCy),
                        style = Stroke(width = strokeW)
                    )
                    // Đui đèn
                    drawLine(
                        color = contentColor,
                        start = Offset(cx - bulbRadius * 0.55f, bulbCy + bulbRadius + 2.dp.toPx()),
                        end = Offset(cx + bulbRadius * 0.55f, bulbCy + bulbRadius + 2.dp.toPx()),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = contentColor,
                        start = Offset(cx - bulbRadius * 0.38f, size.height * 0.88f),
                        end = Offset(cx + bulbRadius * 0.38f, size.height * 0.88f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
            Text(
                text = "Gợi ý",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SoundToggleIconButton(
    isEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: androidx.compose.ui.unit.Dp = 34.dp
) {
    val boardColors = LocalCaroBoardColors.current
    val iconColor = if (isEnabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }
    val label = if (isEnabled) "Tắt âm thanh" else "Bật âm thanh"

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = boardColors.optionUnselectedBg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier
            .size(buttonSize)
            .semantics {
                contentDescription = label
                role = Role.Button
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(16.dp)) {
                val strokeW = 1.6.dp.toPx()
                val speaker = Path().apply {
                    moveTo(size.width * 0.12f, size.height * 0.36f)
                    lineTo(size.width * 0.34f, size.height * 0.36f)
                    lineTo(size.width * 0.56f, size.height * 0.16f)
                    lineTo(size.width * 0.56f, size.height * 0.84f)
                    lineTo(size.width * 0.34f, size.height * 0.64f)
                    lineTo(size.width * 0.12f, size.height * 0.64f)
                    close()
                }
                drawPath(
                    path = speaker,
                    color = iconColor,
                    style = Stroke(width = strokeW, join = StrokeJoin.Round)
                )
                if (isEnabled) {
                    drawArc(
                        color = iconColor,
                        startAngle = -45f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.52f, size.height * 0.28f),
                        size = Size(size.width * 0.30f, size.height * 0.44f),
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                } else {
                    drawLine(
                        color = iconColor,
                        start = Offset(size.width * 0.68f, size.height * 0.32f),
                        end = Offset(size.width * 0.92f, size.height * 0.68f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = iconColor,
                        start = Offset(size.width * 0.92f, size.height * 0.32f),
                        end = Offset(size.width * 0.68f, size.height * 0.68f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun HapticToggleIconButton(
    isEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: androidx.compose.ui.unit.Dp = 34.dp
) {
    val boardColors = LocalCaroBoardColors.current
    val iconColor = if (isEnabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }
    val label = if (isEnabled) "Tắt rung" else "Bật rung"

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = boardColors.optionUnselectedBg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier
            .size(buttonSize)
            .semantics {
                contentDescription = label
                role = Role.Button
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(16.dp)) {
                val strokeW = 1.6.dp.toPx()
                // Thân máy ở giữa
                drawRoundRect(
                    color = iconColor,
                    topLeft = Offset(size.width * 0.30f, size.height * 0.14f),
                    size = Size(size.width * 0.40f, size.height * 0.72f),
                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
                    style = Stroke(width = strokeW)
                )
                if (isEnabled) {
                    // 2 vạch sóng rung 2 bên
                    drawLine(
                        color = iconColor,
                        start = Offset(size.width * 0.12f, size.height * 0.28f),
                        end = Offset(size.width * 0.12f, size.height * 0.72f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = iconColor,
                        start = Offset(size.width * 0.88f, size.height * 0.28f),
                        end = Offset(size.width * 0.88f, size.height * 0.72f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                } else {
                    // Gạch chéo khi tắt rung
                    drawLine(
                        color = iconColor,
                        start = Offset(size.width * 0.14f, size.height * 0.86f),
                        end = Offset(size.width * 0.86f, size.height * 0.14f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeToggleIconButton(
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: androidx.compose.ui.unit.Dp = 40.dp
) {
    val boardColors = LocalCaroBoardColors.current
    val iconColor = MaterialTheme.colorScheme.onSurface
    val label = if (isDarkTheme) "Chuyển giao diện sáng" else "Chuyển giao diện tối"

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = boardColors.optionUnselectedBg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier
            .size(buttonSize)
            .semantics {
                contentDescription = label
                role = Role.Button
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(18.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
                if (isDarkTheme) {
                    // Biểu tượng Mặt trời (chuyển sang Sáng)
                    val sunRadius = size.minDimension * 0.22f
                    drawCircle(
                        color = iconColor,
                        radius = sunRadius,
                        center = center,
                        style = stroke
                    )
                    val rayStart = size.minDimension * 0.34f
                    val rayEnd = size.minDimension * 0.46f
                    for (i in 0 until 8) {
                        val angle = i * (PI / 4.0)
                        val cosA = cos(angle).toFloat()
                        val sinA = sin(angle).toFloat()
                        drawLine(
                            color = iconColor,
                            start = Offset(center.x + rayStart * cosA, center.y + rayStart * sinA),
                            end = Offset(center.x + rayEnd * cosA, center.y + rayEnd * sinA),
                            strokeWidth = 1.7.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                } else {
                    // Biểu tượng Mặt trăng khuyết (chuyển sang Tối)
                    val moonRadius = size.minDimension * 0.36f
                    drawCircle(
                        color = iconColor,
                        radius = moonRadius,
                        center = center
                    )
                    drawCircle(
                        color = boardColors.optionUnselectedBg,
                        radius = moonRadius * 0.85f,
                        center = Offset(
                            x = center.x + moonRadius * 0.45f,
                            y = center.y - moonRadius * 0.35f
                        )
                    )
                }
            }
        }
    }
}

private fun Difficulty.shortLabel(): String = when (this) {
    Difficulty.EASY -> "Dễ"
    Difficulty.MEDIUM -> "Vừa"
    Difficulty.HARD -> "Khó"
}
