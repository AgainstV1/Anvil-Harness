package ai.anvil.room.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** macOS window greys, traffic lights and accent. */
object Mac {
    val Red = Color(0xFFFF5F57)
    val Yellow = Color(0xFFFEBC2E)
    val Green = Color(0xFF28C840)
    val Blue = Color(0xFF007AFF)
    val BlueDark = Color(0xFF0A84FF)
}

private val LightScheme = lightColorScheme(
    primary = Mac.Blue,
    onPrimary = Color.White,
    secondary = Color(0xFF34C759),
    background = Color(0xFFECECEC),
    onBackground = Color(0xFF1D1D1F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1D1D1F),
    surfaceVariant = Color(0xFFE9E9EB),
    onSurfaceVariant = Color(0xFF6E6E73),
    outline = Color(0xFFD9D9DE),
    error = Color(0xFFFF3B30),
)

private val DarkScheme = darkColorScheme(
    primary = Mac.BlueDark,
    onPrimary = Color.White,
    secondary = Color(0xFF30D158),
    background = Color(0xFF1C1C1E),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF2C2C2E),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF3A3A3C),
    onSurfaceVariant = Color(0xFF98989D),
    outline = Color(0xFF48484A),
    error = Color(0xFFFF453A),
)

/** Tighter than Material default, closer to the system font on macOS. */
private val MacType = Typography(
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3f).sp),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1f).sp),
    titleSmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, letterSpacing = (-0.1f).sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
)

@Composable
fun AnvilRoomTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = MacType,
        content = content,
    )
}

fun parseHex(hex: String): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(Mac.Blue)

val BotPalette = listOf(
    "#007AFF", "#FF3B30", "#34C759", "#FF9500",
    "#AF52DE", "#5856D6", "#00C7BE", "#8E8E93",
)
