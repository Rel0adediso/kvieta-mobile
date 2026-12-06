package com.kvieta.companion.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Match the desktop LightTheme and DarkTheme resource dictionaries.
private val Light = lightColorScheme(
    primary = Color(0xFF4E5A35), onPrimary = Color(0xFFF6F5EC),
    primaryContainer = Color(0xFFCDD3B4), onPrimaryContainer = Color(0xFF22231D),
    background = Color(0xFFF0EEE6), onBackground = Color(0xFF22231D),
    surface = Color(0xFFFFFEF8), onSurface = Color(0xFF22231D),
    surfaceVariant = Color(0xFFE3DFD5), onSurfaceVariant = Color(0xFF505248),
    secondary = Color(0xFF4E6B3E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFC8D0AB), onSecondaryContainer = Color(0xFF22231D),
    tertiary = Color(0xFF795821), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE4D5B6), onTertiaryContainer = Color(0xFF573C16),
    error = Color(0xFF973F3F), outline = Color(0xFF777A6C), outlineVariant = Color(0xFFBDBCB0),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFFEF8),
    surfaceContainer = Color(0xFFF7F5EC), surfaceContainerHigh = Color(0xFFF0EEE6),
    surfaceContainerHighest = Color(0xFFE3DFD5),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFB4BC82), onPrimary = Color(0xFF202217),
    primaryContainer = Color(0xFF343725), onPrimaryContainer = Color(0xFFF1EEE3),
    background = Color(0xFF171813), onBackground = Color(0xFFF1EEE3),
    surface = Color(0xFF1F201A), onSurface = Color(0xFFF1EEE3),
    surfaceVariant = Color(0xFF282A23), onSurfaceVariant = Color(0xFFB0AC9F),
    secondary = Color(0xFF9ABC80), onSecondary = Color(0xFF202217),
    secondaryContainer = Color(0xFF303326), onSecondaryContainer = Color(0xFFF1EEE3),
    tertiary = Color(0xFFD4B06B), onTertiary = Color(0xFF282015),
    tertiaryContainer = Color(0xFF382F20), onTertiaryContainer = Color(0xFFE4D5B6),
    error = Color(0xFFD98080), outline = Color(0xFF7D806F), outlineVariant = Color(0xFF3B3E32),
    surfaceContainerLowest = Color(0xFF171813), surfaceContainerLow = Color(0xFF1B1C17),
    surfaceContainer = Color(0xFF1F201A), surfaceContainerHigh = Color(0xFF282920),
    surfaceContainerHighest = Color(0xFF2B2D24),
)

@Composable
fun KvietaTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light,
        shapes = Shapes(small = RoundedCornerShape(7.dp), medium = RoundedCornerShape(9.dp), large = RoundedCornerShape(14.dp),
            extraLarge = RoundedCornerShape(18.dp)),
        typography = Typography(
            headlineLarge = TextStyle(fontSize = 36.sp, lineHeight = 41.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.25).sp),
            titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.3).sp),
            bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
            labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
            labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
        ), content = content)
}
