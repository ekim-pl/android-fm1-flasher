package pl.ekim.fm1_flasher

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.Font
import pl.ekim.fm1_flasher.resources.Res
import pl.ekim.fm1_flasher.resources.inter

@Composable
internal fun ekimTypography(chinese: Boolean = false): Typography {
    @Composable fun face(weight: Int) = Font(
        Res.font.inter, weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight))
    )
    val family = FontFamily(face(450), face(500), face(620), face(720), face(730), face(740), face(750), face(780))
    fun style(size: Int, line: Int, weight: Int, spacing: Float = 0f) = TextStyle(
        fontFamily = family, fontSize = size.sp, lineHeight = line.sp,
        fontWeight = FontWeight(weight), letterSpacing = if (chinese) 0.sp else spacing.sp
    )
    return Typography(
        headlineLarge = style(39, 44, 780, -1.45f),
        headlineMedium = style(37, 42, 780, -1.45f),
        headlineSmall = style(24, 30, 750, -.7f),
        titleLarge = style(22, 27, 750, -.7f),
        titleMedium = style(18, 23, 750, -.6f),
        titleSmall = style(16, 21, 730, -.45f),
        bodyLarge = style(16, 23, 450),
        bodyMedium = style(14, 20, 450),
        bodySmall = style(12, 17, 500),
        labelLarge = style(15, 20, 740),
        labelMedium = style(12, 17, 620),
        labelSmall = style(10, 14, 720, 1.3f)
    )
}
