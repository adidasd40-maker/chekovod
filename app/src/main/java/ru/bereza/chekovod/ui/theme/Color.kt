package ru.bereza.chekovod.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Палитра по умолчанию: спокойный шалфейно-мятный зелёный с лавандовым
 * второстепенным и тёплым коралловым акцентом. Без чистого белого и чёрного —
 * поверхности всегда с лёгким оттенком основного тона.
 */
private val Sage40 = Color(0xFF3D6650)
private val Sage80 = Color(0xFFA3D1B4)
private val Sage90 = Color(0xFFC0ECCF)
private val Sage10 = Color(0xFF002114)
private val Sage30 = Color(0xFF24513A)

private val Lavender40 = Color(0xFF4F6354)
private val Lavender80 = Color(0xFFB6CCB9)
private val Lavender90 = Color(0xFFD2E8D6)
private val Lavender10 = Color(0xFF0C1F13)
private val Lavender30 = Color(0xFF374B3B)

private val Coral40 = Color(0xFF7E5347)
private val Coral80 = Color(0xFFFFB59F)
private val Coral90 = Color(0xFFFFDBD0)
private val Coral10 = Color(0xFF31120A)
private val Coral30 = Color(0xFF633B30)

val LightColors = lightColorScheme(
    primary = Sage40,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Sage90,
    onPrimaryContainer = Sage10,
    inversePrimary = Sage80,
    secondary = Lavender40,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Lavender90,
    onSecondaryContainer = Lavender10,
    tertiary = Coral40,
    onTertiary = Color.White,
    tertiaryContainer = Coral90,
    onTertiaryContainer = Coral10,
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF7FBF4),
    onBackground = Color(0xFF191D18),
    surface = Color(0xFFF7FBF4),
    onSurface = Color(0xFF191D18),
    surfaceVariant = Color(0xFFDCE5D9),
    onSurfaceVariant = Color(0xFF414941),
    surfaceTint = Sage40,
    outline = Color(0xFF717970),
    outlineVariant = Color(0xFFC0C9BF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F5EF),
    surfaceContainer = Color(0xFFEBF0E9),
    surfaceContainerHigh = Color(0xFFE5EAE2),
    surfaceContainerHighest = Color(0xFFDFE4DC)
)

val DarkColors = darkColorScheme(
    primary = Sage80,
    onPrimary = Sage10,
    primaryContainer = Sage30,
    onPrimaryContainer = Sage90,
    inversePrimary = Sage40,
    secondary = Lavender80,
    onSecondary = Lavender10,
    secondaryContainer = Lavender30,
    onSecondaryContainer = Lavender90,
    tertiary = Coral80,
    onTertiary = Coral10,
    tertiaryContainer = Coral30,
    onTertiaryContainer = Coral90,
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF0F140F),
    onBackground = Color(0xFFE0E4DC),
    surface = Color(0xFF0F140F),
    onSurface = Color(0xFFE0E4DC),
    surfaceVariant = Color(0xFF414941),
    onSurfaceVariant = Color(0xFFC0C9BF),
    surfaceTint = Sage80,
    outline = Color(0xFF8B938A),
    outlineVariant = Color(0xFF414941),
    surfaceContainerLowest = Color(0xFF0A0F0A),
    surfaceContainerLow = Color(0xFF171C17),
    surfaceContainer = Color(0xFF1B201B),
    surfaceContainerHigh = Color(0xFF262B25),
    surfaceContainerHighest = Color(0xFF313630)
)
