package com.mwalczak.garden.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.R

// The web app's colours. Only a light theme: the app is used outdoors, in full sun.
val Ink = Color(0xFF22301F)
val Muted = Color(0xFF5C6855)
val Paper = Color(0xFFF4F1E6)
val Card = Color(0xFFFFFDF7)
val Line = Color(0xFFD9D5C3)
val Green = Color(0xFF24432F)
val GreenSoft = Color(0xFFDFE8CF)
val Clay = Color(0xFFB5482A)

private val colors = lightColorScheme(
    primary = Green, onPrimary = Color.White, primaryContainer = GreenSoft, onPrimaryContainer = Ink,
    secondary = Green, onSecondary = Color.White, secondaryContainer = GreenSoft, onSecondaryContainer = Ink,
    tertiary = Clay, onTertiary = Color.White, tertiaryContainer = Color(0xFFF6DDD3), onTertiaryContainer = Color(0xFF5A2312),
    error = Clay, onError = Color.White, errorContainer = Color(0xFFF6DDD3), onErrorContainer = Color(0xFF5A2312),
    background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink, surfaceVariant = Color(0xFFEAE6D6),
    onSurfaceVariant = Muted, outline = Color(0xFF9B9F8C), outlineVariant = Line, surfaceTint = Paper,
    surfaceContainerLowest = Card, surfaceContainerLow = Card, surfaceContainer = Card,
    surfaceContainerHigh = Card, surfaceContainerHighest = Color(0xFFEAE6D6),
    inverseSurface = Ink, inverseOnSurface = Paper, inversePrimary = Color(0xFFB9D59A),
)

private val Fraunces = FontFamily(Font(R.font.fraunces, FontWeight.SemiBold))
private fun title(size: Int, line: Int) =
    TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = line.sp)

@Composable
fun GardenTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = colors,
    shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp)),
    typography = Typography().run {
        copy(
            displaySmall = title(38, 42), headlineMedium = title(28, 32), headlineSmall = title(24, 28),
            titleLarge = title(21, 26),
        )
    },
    content = content,
)
