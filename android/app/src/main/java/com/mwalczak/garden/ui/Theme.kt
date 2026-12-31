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

// Only a light theme: the app is used outdoors, in full sun.
val Ink get() = colour(0xFF203C30, 0xFF000000)
val Muted get() = colour(0xFF58685D, 0xFF2B3427)
/** Outdoors darker than cards, so that they, and the days of the calendar, have edges also in full sun. */
val Paper get() = colour(0xFFF8F6EC, 0xFFE6E9DF)
val Card get() = colour(0xFFFFFEFA, 0xFFFFFFFF)
val Line get() = colour(0xFFD5DACD, 0xFF5E6557)
val Green get() = colour(0xFF204933, 0xFF0B2E19)
val GreenSoft get() = colour(0xFFE2EBD5, 0xFFCBE3A6)
/** What happens in the sky, such as an eclipse. */
val Lavender get() = colour(0xFFE6DFF4, 0xFFD2C5EE)
val SkyColor get() = colour(0xFF7A5BA8, 0xFF4B2C7D)
/** Which stage of the season a crop is: before the main one, the main one, after it. */
val Butter get() = colour(0xFFE9CF6B, 0xFFC79A00)
val Rose get() = colour(0xFFE5A9B4, 0xFFB8405A)
val Sky get() = colour(0xFF9CC3E0, 0xFF2F75A8)
/** Marks plants that nobody has recognised, and a bed that is taken; dark enough for white numbers. */
val Orange get() = colour(0xFFC75B00, 0xFF9C4300)
/** What is free; next to `Orange` lighter than `Green`. */
val Leaf get() = colour(0xFF4F9A58, 0xFF2A7434)
val Clay get() = colour(0xFFA65531, 0xFF8A2608)
private val Outline get() = colour(0xFF868D7E, 0xFF20281D)
private val Raised get() = colour(0xFFECEADC, 0xFFD6D9CB)
private val ClaySoft get() = colour(0xFFF6DDD3, 0xFFFFCDB8)
private val OnClaySoft get() = colour(0xFF5A2312, 0xFF3A0E00)

private fun colors() = lightColorScheme(
    primary = Green, onPrimary = Card, primaryContainer = GreenSoft, onPrimaryContainer = Ink,
    secondary = Green, onSecondary = Card, secondaryContainer = GreenSoft, onSecondaryContainer = Ink,
    tertiary = Clay, onTertiary = Card, tertiaryContainer = ClaySoft, onTertiaryContainer = OnClaySoft,
    error = Clay, onError = Card, errorContainer = ClaySoft, onErrorContainer = OnClaySoft,
    background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink, surfaceVariant = Raised,
    onSurfaceVariant = Muted, outline = Outline, outlineVariant = Outline, surfaceTint = Paper,
    surfaceContainerLowest = Card, surfaceContainerLow = Card, surfaceContainer = Card,
    surfaceContainerHigh = Card, surfaceContainerHighest = Raised,
    inverseSurface = Ink, inverseOnSurface = Paper, inversePrimary = Color(0xFFB9D59A),
)

private val Lora = FontFamily(Font(R.font.lora_bold, FontWeight.Bold))
private val Inter = FontFamily(Font(R.font.inter, FontWeight.Normal), Font(R.font.inter_bold, FontWeight.Bold))
private fun title(size: Int, line: Int) = TextStyle(fontFamily = Lora, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = line.sp)
private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = Inter, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

/**
 * Screens have titles in `headlineSmall` and sections in `titleLarge`. Names and subtitles are `titleMedium`, buttons and chips
 * `labelLarge`, the tabs at the bottom `labelMedium`, what is read `bodyLarge`, and counts, dates and descriptions `bodyMedium`.
 */
private fun typography(): Typography {
    val name = text(16, 22, FontWeight.Bold)
    val about = text(14, 20)
    val tab = text(12, 16, FontWeight.Bold)
    val section = title(20, 26)
    val screen = title(24, 30)
    val large = title(38, 44)
    return Typography(
        displayLarge = large, displayMedium = large, displaySmall = large, headlineLarge = screen, headlineMedium = screen, headlineSmall = screen, titleLarge = section, titleMedium = name, titleSmall = name,
        bodyLarge = text(16, 24), bodyMedium = about, bodySmall = about, labelLarge = text(14, 20, FontWeight.Bold), labelMedium = tab, labelSmall = tab,
    )
}

/** Between lines about one thing, within a group, between groups, and between sections. */
val NEAR = 4.dp
val BESIDE = 8.dp
val GROUPS = 16.dp
val APART = 24.dp

@Composable
fun GardenTheme(content: @Composable () -> Unit) {
    val colors = remember(outdoor) { colors() }
    MaterialTheme(
        colorScheme = colors,
        // Pictures and what is touched in text; fields, menus and messages; cards.
        shapes = Shapes(extraSmall = RoundedCornerShape(12.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp)),
        typography = remember { typography() },
    ) {
        // Buttons take more room, so that a finger, also in a glove, doesn't touch the one beside.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (outdoor) 56.dp else 48.dp, content = content)
    }
}
