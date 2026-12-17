package com.hippo.ehviewer.desktop.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val EhTeal = Color(0xFF009688)
val EhTealDark = Color(0xFF00796B)
val EhPurple = Color(0xFFE040FB)

private val LightColors = lightColorScheme(
    primary = EhTeal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB2DFDB),
    onPrimaryContainer = Color(0xFF00251A),
    secondary = EhPurple,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF3E5F5),
    onSecondaryContainer = Color(0xFF3E0026),
    tertiary = EhTealDark,
    background = Color(0xFFFAFAFA),
    onBackground = Color(0xFF1C1B1F),
    surface = Color.White,
    onSurface = Color(0xFF1C1B1F),
    surfaceVariant = Color(0xFFF5F5F5),
    onSurfaceVariant = Color(0xFF49454F),
    outline = Color(0xFFD5D5D5),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF80CBC4),
    onPrimary = Color(0xFF00332E),
    primaryContainer = Color(0xFF00504A),
    onPrimaryContainer = Color(0xFFA7F2E9),
    secondary = Color(0xFFF0A6FF),
    onSecondary = Color(0xFF3E0026),
    secondaryContainer = Color(0xFF5A2D5F),
    onSecondaryContainer = Color(0xFFFFD7FF),
    tertiary = Color(0xFF80CBC4),
    background = Color(0xFF323232),
    onBackground = Color(0xFFE6E1E5),
    surface = Color(0xFF323232),
    onSurface = Color(0xFFE6E1E5),
    surfaceVariant = Color(0xFF3D3D3D),
    onSurfaceVariant = Color(0xFFCAC4D0),
    outline = Color(0xFF8A8A8A),
    error = Color(0xFFF2B8B5),
)

private val EhShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun EhViewerTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = EhShapes,
        content = content,
    )
}
