package com.caro.vn.presentation.game

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.caro.vn.core.ui.CaroFontFamily
import com.caro.vn.core.ui.LocalCaroBoardColors
import com.caro.vn.domain.model.Cell
import com.caro.vn.domain.model.Player
import kotlin.math.min

@Stable
class BoardTransformState(
    val minScale: Float = 1f,
    val maxScale: Float = 4f
) {
    var scale by mutableFloatStateOf(1f)
        private set
    var offsetX by mutableFloatStateOf(0f)
        private set
    var offsetY by mutableFloatStateOf(0f)
        private set

    val isZoomed: Boolean
        get() = scale > 1.01f

    fun applyTransform(
        centroid: Offset,
        pan: Offset,
        zoom: Float,
        canvasSizePx: Float
    ) {
        if (canvasSizePx <= 0f) return
        val oldScale = scale
        val newScale = (oldScale * zoom).coerceIn(minScale, maxScale)
        val scaleRatio = newScale / oldScale

        val rawOffsetX = centroid.x - (centroid.x - offsetX) * scaleRatio + pan.x
        val rawOffsetY = centroid.y - (centroid.y - offsetY) * scaleRatio + pan.y

        val minOffset = canvasSizePx - canvasSizePx * newScale
        scale = newScale
        offsetX = rawOffsetX.coerceIn(minOffset, 0f)
        offsetY = rawOffsetY.coerceIn(minOffset, 0f)
    }

    fun clampToBounds(canvasSizePx: Float) {
        if (canvasSizePx <= 0f) return
        val minOffset = canvasSizePx - canvasSizePx * scale
        offsetX = offsetX.coerceIn(minOffset, 0f)
        offsetY = offsetY.coerceIn(minOffset, 0f)
    }

    fun reset() {
        scale = 1f
        offsetX = 0f
        offsetY = 0f
    }

    fun screenToCell(
        tapOffset: Offset,
        canvasSizePx: Float,
        boardSize: Int
    ): Cell? {
        if (canvasSizePx <= 0f || boardSize <= 0) return null
        val boardX = (tapOffset.x - offsetX) / scale
        val boardY = (tapOffset.y - offsetY) / scale
        val cellSize = canvasSizePx / boardSize
        val col = (boardX / cellSize).toInt()
        val row = (boardY / cellSize).toInt()
        return if (row in 0 until boardSize && col in 0 until boardSize) {
            Cell(row, col)
        } else {
            null
        }
    }
}

@Composable
fun rememberBoardTransformState(
    minScale: Float = 1f,
    maxScale: Float = 4f
): BoardTransformState {
    return remember(minScale, maxScale) {
        BoardTransformState(minScale = minScale, maxScale = maxScale)
    }
}

@Composable
fun CaroBoardWithCoordinates(
    board: List<List<Player?>>,
    boardSize: Int,
    lastMove: Cell?,
    winningCells: List<Cell>,
    transformState: BoardTransformState = rememberBoardTransformState(),
    onCellTap: (Cell) -> Unit,
    modifier: Modifier = Modifier,
    hintCell: Cell? = null,
    isHapticEnabled: Boolean = true,
    showCoordinates: Boolean = true,
    axisGutter: Dp = 28.dp,
    coordinateFontSize: TextUnit = 13.sp
) {
    val boardColors = LocalCaroBoardColors.current
    val axisAlpha = if (transformState.isZoomed) 0.2f else 1f

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val gutter = if (showCoordinates) axisGutter else 0.dp
        val availWidth = (maxWidth - gutter).coerceAtLeast(120.dp)
        val availHeight = (maxHeight - gutter).coerceAtLeast(120.dp)
        val boardSide = minOf(availWidth, availHeight)

        Column(horizontalAlignment = Alignment.Start) {
            Row(verticalAlignment = Alignment.Top) {
                if (showCoordinates) {
                    Column(
                        modifier = Modifier
                            .width(gutter)
                            .height(boardSide)
                            .alpha(axisAlpha),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        for (row in 0 until boardSize) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = (boardSize - row).toString(),
                                    fontFamily = CaroFontFamily,
                                    fontSize = coordinateFontSize,
                                    fontWeight = FontWeight.SemiBold,
                                    color = boardColors.coordinateLabel,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                BoardCanvas(
                    board = board,
                    boardSize = boardSize,
                    lastMove = lastMove,
                    winningCells = winningCells,
                    transformState = transformState,
                    onCellTap = onCellTap,
                    hintCell = hintCell,
                    isHapticEnabled = isHapticEnabled,
                    modifier = Modifier.size(boardSide)
                )
            }

            if (showCoordinates) {
                Row(
                    modifier = Modifier
                        .padding(start = gutter)
                        .width(boardSide)
                        .height(gutter)
                        .alpha(axisAlpha),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (col in 0 until boardSize) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ('a' + col).toString(),
                                fontFamily = CaroFontFamily,
                                fontSize = coordinateFontSize,
                                fontWeight = FontWeight.SemiBold,
                                color = boardColors.coordinateLabel,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BoardCanvas(
    board: List<List<Player?>>,
    boardSize: Int,
    lastMove: Cell?,
    winningCells: List<Cell>,
    transformState: BoardTransformState = rememberBoardTransformState(),
    onCellTap: (Cell) -> Unit,
    modifier: Modifier = Modifier,
    hintCell: Cell? = null,
    isHapticEnabled: Boolean = true
) {
    val boardColors = LocalCaroBoardColors.current
    val haptic = LocalHapticFeedback.current
    val currentOnCellTap by rememberUpdatedState(onCellTap)
    val currentHapticEnabled by rememberUpdatedState(isHapticEnabled)
    var canvasSidePx by remember { mutableFloatStateOf(0f) }

    val hintPulse = if (hintCell != null) {
        val infiniteTransition = rememberInfiniteTransition(label = "hintPulse")
        val pulse by infiniteTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 700),
                repeatMode = RepeatMode.Reverse
            ),
            label = "hintAlpha"
        )
        pulse
    } else {
        0f
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clipToBounds()
            .onSizeChanged { intSize ->
                canvasSidePx = min(intSize.width, intSize.height).toFloat()
                transformState.clampToBounds(canvasSidePx)
            }
            .pointerInput(boardSize, transformState) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    transformState.applyTransform(
                        centroid = centroid,
                        pan = pan,
                        zoom = zoom,
                        canvasSizePx = canvasSidePx
                    )
                }
            }
            .pointerInput(boardSize, transformState) {
                detectTapGestures { tapOffset ->
                    val cell = transformState.screenToCell(
                        tapOffset = tapOffset,
                        canvasSizePx = canvasSidePx,
                        boardSize = boardSize
                    )
                    if (cell != null) {
                        if (currentHapticEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        currentOnCellTap(cell)
                    }
                }
            }
            .drawWithCache {
                // Lớp tĩnh: tạo sẵn Path lưới bàn cờ, chỉ tính lại khi size hoặc boardSize thay đổi
                val boardSide = min(size.width, size.height)
                val cellSize = boardSide / boardSize
                val gridPath = Path().apply {
                    for (i in 0..boardSize) {
                        val pos = i * cellSize
                        moveTo(pos, 0f)
                        lineTo(pos, boardSide)
                        moveTo(0f, pos)
                        lineTo(boardSide, pos)
                    }
                }
                val starPoints = computeStarPoints(boardSize)
                val gridStrokeWidth = (cellSize * 0.04f).coerceAtLeast(1f)
                val pieceStrokeWidth = (cellSize * 0.135f).coerceAtLeast(2f)

                onDrawBehind {
                    drawRect(color = boardColors.boardBackground)

                    withTransform({
                        translate(left = transformState.offsetX, top = transformState.offsetY)
                        scale(
                            scaleX = transformState.scale,
                            scaleY = transformState.scale,
                            pivot = Offset.Zero
                        )
                    }) {
                        // 1. Vẽ lưới bàn cờ tĩnh đã cache
                        drawPath(
                            path = gridPath,
                            color = boardColors.gridLine,
                            style = Stroke(width = gridStrokeWidth)
                        )

                        // Điểm sao (hoshi) hỗ trợ định hướng thị giác
                        val starRadius = (cellSize * 0.1f).coerceAtLeast(2.5f)
                        for ((r, c) in starPoints) {
                            drawCircle(
                                color = boardColors.gridLine,
                                radius = starRadius,
                                center = Offset(
                                    x = (c + 0.5f) * cellSize,
                                    y = (r + 0.5f) * cellSize
                                )
                            )
                        }

                        // 2. Highlight nước đi cuối cùng (#FFE082 alpha 0.45 + viền mảnh)
                        if (lastMove != null) {
                            val topLeft = Offset(
                                x = lastMove.col * cellSize,
                                y = lastMove.row * cellSize
                            )
                            val cellRectSize = Size(cellSize, cellSize)
                            drawRect(
                                color = boardColors.lastMoveFill,
                                topLeft = topLeft,
                                size = cellRectSize
                            )
                            drawRect(
                                color = boardColors.lastMoveBorder,
                                topLeft = topLeft,
                                size = cellRectSize,
                                style = Stroke(width = gridStrokeWidth * 1.6f)
                            )
                        }

                        // 2.5. Vòng sáng nhấp nháy gợi ý nước đi (Hint)
                        if (hintCell != null &&
                            hintCell.row in 0 until boardSize &&
                            hintCell.col in 0 until boardSize &&
                            board[hintCell.row][hintCell.col] == null
                        ) {
                            val hintColor = Color(0xFF10B981)
                            val center = Offset(
                                x = (hintCell.col + 0.5f) * cellSize,
                                y = (hintCell.row + 0.5f) * cellSize
                            )
                            drawRect(
                                color = hintColor.copy(alpha = 0.14f + 0.18f * hintPulse),
                                topLeft = Offset(hintCell.col * cellSize, hintCell.row * cellSize),
                                size = Size(cellSize, cellSize)
                            )
                            drawCircle(
                                color = hintColor.copy(alpha = 0.35f * hintPulse),
                                radius = cellSize * (0.36f + 0.08f * hintPulse),
                                center = center
                            )
                            drawCircle(
                                color = hintColor.copy(alpha = 0.55f + 0.45f * hintPulse),
                                radius = cellSize * 0.30f,
                                center = center,
                                style = Stroke(width = (cellSize * 0.10f).coerceAtLeast(2f))
                            )
                        }

                        // 3. Vẽ toàn bộ quân X và O
                        for (r in 0 until boardSize) {
                            val rowCells = board[r]
                            for (c in 0 until boardSize) {
                                val player = rowCells[c] ?: continue
                                val pieceColor = if (player == Player.X) {
                                    boardColors.pieceX
                                } else {
                                    boardColors.pieceO
                                }
                                drawPiece(
                                    player = player,
                                    row = r,
                                    col = c,
                                    cellSize = cellSize,
                                    color = pieceColor,
                                    strokeWidth = pieceStrokeWidth
                                )
                            }
                        }

                        // 4. Đường gạch phát sáng nối tâm chuỗi quân thắng
                        if (winningCells.size >= 2) {
                            val first = winningCells.first()
                            val last = winningCells.last()
                            val startCenter = Offset(
                                x = (first.col + 0.5f) * cellSize,
                                y = (first.row + 0.5f) * cellSize
                            )
                            val endCenter = Offset(
                                x = (last.col + 0.5f) * cellSize,
                                y = (last.row + 0.5f) * cellSize
                            )
                            drawLine(
                                color = boardColors.winningLineGlow.copy(alpha = 0.5f),
                                start = startCenter,
                                end = endCenter,
                                strokeWidth = cellSize * 0.34f,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = boardColors.winningLineCore,
                                start = startCenter,
                                end = endCenter,
                                strokeWidth = cellSize * 0.13f,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }
            .fillMaxSize()
    )
}

private fun DrawScope.drawPiece(
    player: Player,
    row: Int,
    col: Int,
    cellSize: Float,
    color: Color,
    strokeWidth: Float
) {
    val padding = cellSize * 0.22f
    val left = col * cellSize + padding
    val top = row * cellSize + padding
    val right = (col + 1) * cellSize - padding
    val bottom = (row + 1) * cellSize - padding

    when (player) {
        Player.X -> {
            drawLine(
                color = color,
                start = Offset(left, top),
                end = Offset(right, bottom),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
            drawLine(
                color = color,
                start = Offset(right, top),
                end = Offset(left, bottom),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }
        Player.O -> {
            val radius = (cellSize - padding * 2f) / 2f
            drawCircle(
                color = color,
                radius = radius,
                center = Offset(
                    x = (col + 0.5f) * cellSize,
                    y = (row + 0.5f) * cellSize
                ),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
    }
}

private fun computeStarPoints(boardSize: Int): List<Pair<Int, Int>> {
    val mid = boardSize / 2
    return when {
        boardSize >= 21 -> {
            val edge = 4
            val far = boardSize - 5
            listOf(
                edge to edge, edge to mid, edge to far,
                mid to edge, mid to mid, mid to far,
                far to edge, far to mid, far to far
            )
        }
        boardSize >= 15 && boardSize % 2 == 0 -> {
            val edge = 3
            val far = boardSize - 4
            listOf(
                edge to edge,
                edge to far,
                far to edge,
                far to far
            )
        }
        boardSize >= 15 -> listOf(
            3 to 3,
            3 to (boardSize - 4),
            mid to mid,
            (boardSize - 4) to 3,
            (boardSize - 4) to (boardSize - 4)
        )
        else -> listOf(mid to mid)
    }
}
