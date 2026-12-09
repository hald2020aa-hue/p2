package io.github.hald2020aa.mdm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.hald2020aa.mdm.core.ThemeStyle

/** The colours of the two design pictures. */
data class Palette(
    val background: Color,
    val card: Color,
    val cardTop: Color,
    val border: Color,
    val glow: Boolean,
    val cyan: Color = Color(0xFF14E4FF),
    val purple: Color = Color(0xFFB44CFF),
    val green: Color = Color(0xFF1FE65C),
    val red: Color = Color(0xFFFF4D6A),
    val yellow: Color = Color(0xFFFFC81A),
    val text: Color = Color(0xFFF2F6FF),
    val dim: Color = Color(0xFF9FAEC7),
    val track: Color = Color(0xFF222E45),
)

val LocalPalette = staticCompositionLocalOf {
    Palette(Color(0xFF05070F), Color(0xFF0B1220), Color(0xFF131D31), Color(0xFF233654), true)
}

@Composable
fun MdmTheme(style: ThemeStyle, glow: Boolean, content: @Composable () -> Unit) {
    val p = when (style) {
        ThemeStyle.NEON -> Palette(Color(0xFF05070F), Color(0xFF0B1220), Color(0xFF131D31), Color(0xFF233654), glow)
        ThemeStyle.AMOLED -> Palette(Color(0xFF000000), Color(0xFF050912), Color(0xFF0A111F), Color(0xFF1B2B46), glow)
    }
    // Every Material component (dialogs, menus, switches, pickers) takes the same colours.
    val scheme = darkColorScheme(
        primary = p.cyan, onPrimary = Color(0xFF00141A),
        primaryContainer = Color(0xFF0B3A4A), onPrimaryContainer = p.cyan,
        secondary = p.purple, onSecondary = Color.White,
        secondaryContainer = Color(0xFF2C1648), onSecondaryContainer = Color(0xFFE9CCFF),
        tertiary = p.green, onTertiary = Color.Black,
        tertiaryContainer = Color(0xFF2C1648), onTertiaryContainer = Color(0xFFE9CCFF),
        error = p.red, onError = Color.White,
        background = p.background, onBackground = p.text,
        surface = p.card, onSurface = p.text,
        surfaceVariant = p.cardTop, onSurfaceVariant = p.dim,
        surfaceContainerLowest = p.background, surfaceContainerLow = p.card,
        surfaceContainer = p.card, surfaceContainerHigh = p.cardTop, surfaceContainerHighest = p.cardTop,
        outline = p.border, outlineVariant = p.border,
    )
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp),
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, shapes = shapes) {
            // Without a surface, text would default to black on the dark background.
            Surface(Modifier.fillMaxSize(), color = p.background, contentColor = p.text, content = content)
        }
    }
}
