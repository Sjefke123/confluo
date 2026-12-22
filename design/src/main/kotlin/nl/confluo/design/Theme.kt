package nl.confluo.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class Accent(val id: String, val label: String, val light: Color, val dark: Color)

val accents = listOf(
    Accent("emerald", "Smaragd", Color(0xFF047857), Color(0xFF34D399)),
    Accent("ocean", "Oceaan", Color(0xFF1D4ED8), Color(0xFF60A5FA)),
    Accent("violet", "Violet", Color(0xFF6D28D9), Color(0xFFA78BFA)),
    Accent("rose", "Roos", Color(0xFFBE123C), Color(0xFFFB7185)),
    Accent("amber", "Amber", Color(0xFFB45309), Color(0xFFFBBF24)),
)

data class Look(val compact: Boolean = false, val bubbles: String = "rounded", val animations: Boolean = true)

val LocalLook = staticCompositionLocalOf { Look() }

@Composable
fun ConfluoTheme(theme: String, accent: String, fontScale: Float, look: Look, content: @Composable () -> Unit) {
    val dark = when (theme) {
        "light" -> false
        "dark", "amoled" -> true
        else -> isSystemInDarkTheme()
    }
    val a = accents.firstOrNull { it.id == accent } ?: accents[0]
    val colors = if (dark) {
        val base = if (theme == "amoled") Color.Black else Color(0xFF0E1113)
        val card = if (theme == "amoled") Color(0xFF0C0C0D) else Color(0xFF181C1F)
        darkColorScheme(
            primary = a.dark, onPrimary = Color(0xFF06140F), primaryContainer = a.dark.copy(alpha = 0.22f), onPrimaryContainer = Color(0xFFF4F7F6),
            secondaryContainer = a.dark.copy(alpha = 0.18f), onSecondaryContainer = Color(0xFFF4F7F6), secondary = a.dark, tertiary = a.dark,
            background = base, onBackground = Color(0xFFF1F3F4), surface = base, onSurface = Color(0xFFF1F3F4),
            surfaceVariant = card, onSurfaceVariant = Color(0xFF9CA6AC), surfaceContainerLowest = base, surfaceContainerLow = card,
            surfaceContainer = card, surfaceContainerHigh = card, surfaceContainerHighest = Color(0xFF23282C),
            outline = Color(0xFF3A4146), outlineVariant = Color(0xFF23282C),
        )
    } else {
        lightColorScheme(
            primary = a.light, onPrimary = Color.White, primaryContainer = a.light.copy(alpha = 0.14f), onPrimaryContainer = Color(0xFF101416),
            secondaryContainer = a.light.copy(alpha = 0.12f), onSecondaryContainer = Color(0xFF101416), secondary = a.light, tertiary = a.light,
            background = Color(0xFFF5F7F8), onBackground = Color(0xFF12171A), surface = Color(0xFFF5F7F8), onSurface = Color(0xFF12171A),
            surfaceVariant = Color(0xFFE9EDEF), onSurfaceVariant = Color(0xFF58646B), surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
            surfaceContainerHighest = Color(0xFFE9EDEF), outline = Color(0xFFB7C0C5), outlineVariant = Color(0xFFDDE3E6),
        )
    }
    val t = Typography()
    fun TextStyle.tight(weight: FontWeight) = copy(fontWeight = weight, letterSpacing = (-0.3).sp)
    val type = t.copy(
        headlineLarge = t.headlineLarge.tight(FontWeight.Bold), headlineMedium = t.headlineMedium.tight(FontWeight.Bold),
        headlineSmall = t.headlineSmall.tight(FontWeight.Bold), titleLarge = t.titleLarge.tight(FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * fontScale), LocalLook provides look) {
        MaterialTheme(
            colorScheme = colors, typography = type,
            shapes = Shapes(RoundedCornerShape(8.dp), RoundedCornerShape(14.dp), RoundedCornerShape(20.dp), RoundedCornerShape(26.dp), RoundedCornerShape(32.dp)),
            content = content,
        )
    }
}
