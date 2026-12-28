package com.mwalczak.garden.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.R

/**
 * For the garden in full sun: more contrast, and everything larger (`MainActivity` sets the size). Colours are read from here
 * while drawing, so the change is seen at once.
 */
var outdoor by mutableStateOf(false)
const val OUTDOOR_SCALE = 1.15f

/** How many lines a short text such as a title or a label may take: larger letters must not cut it. */
val shortText @Composable get() = if (outdoor || LocalDensity.current.fontScale > 1.3f) 2 else 1

private fun colour(usual: Long, outdoors: Long) = Color(if (outdoor) outdoors else usual)

// The web app's colours. Only a light theme: the app is used outdoors, in full sun.
val Ink get() = colour(0xFF22301F, 0xFF000000)
val Muted get() = colour(0xFF5C6855, 0xFF2B3427)
/** Outdoors darker than cards, so that they, and the days of the calendar, have edges also in full sun. */
val Paper get() = colour(0xFFF4F1E6, 0xFFE6E9DF)
val Card get() = colour(0xFFFFFDF7, 0xFFFFFFFF)
val Line get() = colour(0xFFD9D5C3, 0xFF5E6557)
val Green get() = colour(0xFF24432F, 0xFF0B2E19)
val GreenSoft get() = colour(0xFFDFE8CF, 0xFFCBE3A6)
/** Marks plants that nobody has recognised; dark enough for white numbers. */
val Orange get() = colour(0xFFC75B00, 0xFF9C4300)
val Clay get() = colour(0xFFB5482A, 0xFF8A2608)
private val Outline get() = colour(0xFF9B9F8C, 0xFF20281D)
private val Raised get() = colour(0xFFEAE6D6, 0xFFD6D9CB)
private val ClaySoft get() = colour(0xFFF6DDD3, 0xFFFFCDB8)
private val OnClaySoft get() = colour(0xFF5A2312, 0xFF3A0E00)

private fun colors() = lightColorScheme(
    primary = Green, onPrimary = Color.White, primaryContainer = GreenSoft, onPrimaryContainer = Ink,
    secondary = Green, onSecondary = Color.White, secondaryContainer = GreenSoft, onSecondaryContainer = Ink,
    tertiary = Clay, onTertiary = Color.White, tertiaryContainer = ClaySoft, onTertiaryContainer = OnClaySoft,
    error = Clay, onError = Color.White, errorContainer = ClaySoft, onErrorContainer = OnClaySoft,
    background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink, surfaceVariant = Raised,
    onSurfaceVariant = Muted, outline = Outline, outlineVariant = Line, surfaceTint = Paper,
    surfaceContainerLowest = Card, surfaceContainerLow = Card, surfaceContainer = Card,
    surfaceContainerHigh = Card, surfaceContainerHighest = Raised,
    inverseSurface = Ink, inverseOnSurface = Paper, inversePrimary = Color(0xFFB9D59A),
)

private val Fraunces = FontFamily(Font(R.font.fraunces, FontWeight.SemiBold), Font(R.font.fraunces_bold, FontWeight.Bold))
private fun title(size: Int, line: Int, weight: FontWeight = FontWeight.SemiBold) = TextStyle(fontFamily = Fraunces, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

/**
 * Screens have titles in `headlineSmall` and sections in `titleLarge`. Names, subtitles and buttons are `titleMedium` and
 * `labelLarge`, what is read `bodyLarge`, and counts, dates and descriptions `bodyMedium`.
 */
private fun typography() = Typography().run {
    val action = titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    copy(
        displaySmall = title(38, 42, FontWeight.Bold), headlineSmall = title(24, 30, FontWeight.Bold), titleLarge = title(20, 26),
        titleMedium = action, titleSmall = action, labelLarge = action, bodySmall = bodyMedium,
    )
}

/** Between what belongs together, between things to touch, and between sections. */
val NEAR = 4.dp
val BESIDE = 8.dp
val APART = 24.dp

@Composable
fun GardenTheme(content: @Composable () -> Unit) {
    val colors = remember(outdoor) { colors() }
    MaterialTheme(
        colorScheme = colors,
        shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp)),
        typography = remember { typography() },
    ) {
        // Buttons take more room, so that a finger, also in a glove, doesn't touch the one beside.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (outdoor) 56.dp else 48.dp, content = content)
    }
}
