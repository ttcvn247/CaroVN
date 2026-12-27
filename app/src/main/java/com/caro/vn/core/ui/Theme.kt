package com.caro.vn.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

val CaroFontFamily = FontFamily.SansSerif

private val DefaultTypography = Typography()

val CaroTypography = Typography(
    displayLarge = DefaultTypography.displayLarge.copy(fontFamily = CaroFontFamily),
    displayMedium = DefaultTypography.displayMedium.copy(fontFamily = CaroFontFamily),
    displaySmall = DefaultTypography.displaySmall.copy(fontFamily = CaroFontFamily),
    headlineLarge = DefaultTypography.headlineLarge.copy(fontFamily = CaroFontFamily),
    headlineMedium = DefaultTypography.headlineMedium.copy(fontFamily = CaroFontFamily),
    headlineSmall = DefaultTypography.headlineSmall.copy(fontFamily = CaroFontFamily),
    titleLarge = DefaultTypography.titleLarge.copy(fontFamily = CaroFontFamily),
    titleMedium = DefaultTypography.titleMedium.copy(fontFamily = CaroFontFamily),
    titleSmall = DefaultTypography.titleSmall.copy(fontFamily = CaroFontFamily),
    bodyLarge = DefaultTypography.bodyLarge.copy(fontFamily = CaroFontFamily),
    bodyMedium = DefaultTypography.bodyMedium.copy(fontFamily = CaroFontFamily),
    bodySmall = DefaultTypography.bodySmall.copy(fontFamily = CaroFontFamily),
    labelLarge = DefaultTypography.labelLarge.copy(fontFamily = CaroFontFamily),
    labelMedium = DefaultTypography.labelMedium.copy(fontFamily = CaroFontFamily),
    labelSmall = DefaultTypography.labelSmall.copy(fontFamily = CaroFontFamily)
)

// Light Mode (Mặc định - Bàn gỗ/Giấy kẻ)
val LightBoardBackground = Color(0xFFF7F3E8)
val LightSurface = Color(0xFFEDE6D4)
val LightGridLine = Color(0xFFC7BFA6)
val LightPieceX = Color(0xFFE53935)
val LightPieceO = Color(0xFF1E88E5)
val LightOnBackground = Color(0xFF231F1A)
val LightOnSurfaceVariant = Color(0xFF5D5648)

// Dark Mode (Minimal Dark)
val DarkBoardBackground = Color(0xFF0F1117)
val DarkSurface = Color(0xFF181B24)
val DarkGridLine = Color(0xFF2A2F3D)
val DarkPieceX = Color(0xFFFF5252)
val DarkPieceO = Color(0xFF448AFF)
val DarkOnBackground = Color(0xFFECEFF4)
val DarkOnSurfaceVariant = Color(0xFFA0A8B8)

// Highlight & Win Line
val LastMoveHighlight = Color(0xFFFFE082)
val LastMoveBorder = Color(0xFFFBC02D)
val WinningLineGlow = Color(0xFFFFD54F)
val WinningLineCore = Color(0xFFFFF8E1)

@Immutable
data class CaroBoardColors(
    val boardBackground: Color,
    val boardCardBackground: Color,
    val panelCardBackground: Color,
    val optionUnselectedBg: Color,
    val optionSelectedBg: Color,
    val optionSelectedBorder: Color,
    val coordinateLabel: Color,
    val gridLine: Color,
    val pieceX: Color,
    val pieceO: Color,
    val lastMoveFill: Color,
    val lastMoveBorder: Color,
    val winningLineGlow: Color,
    val winningLineCore: Color
)

val LightCaroBoardColors = CaroBoardColors(
    boardBackground = Color(0xFFFAF7F0),
    boardCardBackground = Color(0xFFFCFBF7),
    panelCardBackground = Color(0xFFFFFFFF),
    optionUnselectedBg = Color(0xFFF3F1EC),
    optionSelectedBg = Color(0xFFFDECEC),
    optionSelectedBorder = Color(0xFFE53935),
    coordinateLabel = Color(0xFF5D6673),
    gridLine = LightGridLine,
    pieceX = LightPieceX,
    pieceO = LightPieceO,
    lastMoveFill = LastMoveHighlight.copy(alpha = 0.45f),
    lastMoveBorder = LastMoveBorder,
    winningLineGlow = WinningLineGlow,
    winningLineCore = WinningLineCore
)

val DarkCaroBoardColors = CaroBoardColors(
    boardBackground = DarkBoardBackground,
    boardCardBackground = DarkSurface,
    panelCardBackground = DarkSurface,
    optionUnselectedBg = Color(0xFF222736),
    optionSelectedBg = Color(0xFF3A1F24),
    optionSelectedBorder = DarkPieceX,
    coordinateLabel = Color(0xFFA8B1C2),
    gridLine = DarkGridLine,
    pieceX = DarkPieceX,
    pieceO = DarkPieceO,
    lastMoveFill = LastMoveHighlight.copy(alpha = 0.45f),
    lastMoveBorder = LastMoveBorder,
    winningLineGlow = WinningLineGlow,
    winningLineCore = WinningLineCore
)

val LocalCaroBoardColors = staticCompositionLocalOf { LightCaroBoardColors }

private val CaroLightColorScheme = lightColorScheme(
    primary = LightPieceX,
    secondary = LightPieceO,
    background = LightBoardBackground,
    surface = LightSurface,
    surfaceVariant = Color(0xFFE4DCC7),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = LightOnBackground,
    onSurface = LightOnBackground,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightGridLine
)

private val CaroDarkColorScheme = darkColorScheme(
    primary = DarkPieceX,
    secondary = DarkPieceO,
    background = DarkBoardBackground,
    surface = DarkSurface,
    surfaceVariant = Color(0xFF222736),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = DarkOnBackground,
    onSurface = DarkOnBackground,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkGridLine
)

@Composable
fun CaroVnTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) CaroDarkColorScheme else CaroLightColorScheme
    val boardColors = if (darkTheme) DarkCaroBoardColors else LightCaroBoardColors

    CompositionLocalProvider(LocalCaroBoardColors provides boardColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CaroTypography,
            content = content
        )
    }
}
