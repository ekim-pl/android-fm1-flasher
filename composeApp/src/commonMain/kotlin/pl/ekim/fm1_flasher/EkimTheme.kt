package pl.ekim.fm1_flasher

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal class EkimPalette(val dark: Boolean) {
    val lime = Color(if (dark) 0xFFCBEF77 else 0xFFD3F98A)
    val green = Color(if (dark) 0xFFCBEF77 else 0xFF3C6508)
    val mint = Color(if (dark) 0xFF263222 else 0xFFE1F4D0)
    val cyan = Color(if (dark) 0xFF27E5F2 else 0xFF006C80)
    val pink = Color(if (dark) 0xFFFF519E else 0xFFD21672)
    val warning = Color(if (dark) 0xFFFFCE90 else 0xFF794611)
    val amber = Color(if (dark) 0xFF2A221C else 0xFFFFF2DF)
    private val foreground = Color(if (dark) 0xFFF4F1E9 else 0xFF121722)
    private val canvas = Color(if (dark) 0xFF090A0F else 0xFFF4F6FB)
    private val panel = Color(if (dark) 0xFF141720 else 0xFFFFFFFF)
    private val subtle = Color(if (dark) 0xFF202431 else 0xFFEDF1F7)
    private val muted = Color(if (dark) 0xFFA9AFBF else 0xFF576075)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = green, onPrimary = if (dark) Color(0xFF19210F) else Color.White,
        primaryContainer = mint, onPrimaryContainer = green,
        secondary = cyan, onSecondary = if (dark) canvas else Color.White,
        secondaryContainer = mint, onSecondaryContainer = green,
        tertiary = pink, onTertiary = if (dark) canvas else Color.White,
        background = canvas, onBackground = foreground,
        surface = panel, onSurface = foreground, surfaceTint = Color.Transparent,
        surfaceVariant = subtle, onSurfaceVariant = muted,
        surfaceContainerLowest = canvas, surfaceContainerLow = panel,
        surfaceContainer = panel, surfaceContainerHigh = subtle, surfaceContainerHighest = subtle,
        surfaceBright = panel, surfaceDim = canvas, outline = muted,
        outlineVariant = Color(if (dark) 0xFF292D39 else 0xFFDCE1EC),
        inverseSurface = foreground, inverseOnSurface = canvas, inversePrimary = mint,
    )
}

internal val LocalEkim = staticCompositionLocalOf { EkimPalette(false) }

@Composable
internal fun EkimTheme(appearance: String, language: String, content: @Composable () -> Unit) {
    val dark = appearance == "DARK" || (appearance == "SYSTEM" && isSystemInDarkTheme())
    val palette = remember(dark) { EkimPalette(dark) }
    CompositionLocalProvider(LocalEkim provides palette) {
        MaterialTheme(
            colorScheme = palette.scheme, typography = ekimTypography(chinese = language.startsWith("zh")),
            shapes = Shapes(
                extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(19.dp),
                extraLarge = RoundedCornerShape(22.dp)
            ), content = content
        )
    }
}
