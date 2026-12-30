package pl.ekim.fm1_flasher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp

internal enum class EkimIcon(data: String) {
    Bell("M5 10a7 7 0 0 1 14 0v4l2 3H3l2-3Z M10 20a2 2 0 0 0 4 0"),
    Update("M12 17V7M7 12L12 7L17 12M22 12A10 10 0 1 1 12 2M17 3L21 3L21 7"),
    External("M5 19L19 5M6 5H19V18"),
    Keyboard("M3 4H21Q22 4 22 5V19Q22 20 21 20H3Q2 20 2 19V5Q2 4 3 4Z M7 4V20 M12 4V20 M17 4V20 M6 4V12H8V4 M16 4V12H18V4"),
    Settings("M9 5V3H15V5L18 7L20 6L23 11L21 12V15L22 16L19 21L17 20L14.5 21V23H9.5V21L7 20L5 21L2 16L3.5 15V12L1.5 11L4.5 6L6.5 7Z M15.5 13A3.5 3.5 0 1 1 8.5 13A3.5 3.5 0 1 1 15.5 13"),
    Wave("M1 16V8H5.4V16H9.8V8H14.2V16H18.6V8H23"),
    Search("M18 10.5A7.5 7.5 0 1 1 3 10.5A7.5 7.5 0 1 1 18 10.5M16 16L21 21"),
    Filter("M3 7H8M12 7H21M3 17H13M17 17H21M12 7A2.5 2.5 0 1 1 7 7A2.5 2.5 0 1 1 12 7M17 17A2.5 2.5 0 1 1 12 17A2.5 2.5 0 1 1 17 17"),
    Right("M9 6L15 12L9 18"),
    Arrow("M4 12H20M13 5L20 12L13 19"),
    Check("M5 12L10 17L19 7"),
    Confirm("M22 12A10 10 0 1 1 2 12A10 10 0 1 1 22 12M7.5 12L10.5 15L16.5 9"),
    Library("M3 4H7V20H3ZM11 4V20M15 5L19 4L22 19L18 20Z"),
    Device("M4 4H20Q22 4 22 6V18Q22 20 20 20H4Q2 20 2 18V6Q2 4 4 4ZM6 9H8M12 9H12.2M17 9H17.2M7 15V20M12 15V20M17 15V20"),
    Tasks("M3 6L5 8L8 4M12 6H21M3 12L5 14L8 10M12 12H21M3 18L5 20L8 16M12 18H21"),
    Download("M12 3V15M7 10L12 15L17 10M4 16V19Q4 21 6 21H18Q20 21 20 19V16"),
    Export("M12 15V3M7 8L12 3L17 8M4 16V19Q4 21 6 21H18Q20 21 20 19V16"),
    Edit("M4 16L16 4Q17 3 18 4L20 6Q21 7 20 8L8 20L3 21ZM14 6L18 10"),
    Delete("M4 6H20M9 6V3H15V6M6 6L7 21H17L18 6M10 10V17M14 10V17"),
    Heart("M12 21L4 13C-3 5 7 0 12 7C17 0 27 5 20 13Z"),
    Warning("M10.3 4Q12 1 13.7 4L22 18Q23 21 20 21H4Q1 21 2 18ZM12 9V13M12 16.8V17"),
    Sort("M8 20V4M4 8L8 4L12 8M16 4V20M12 16L16 20L20 16"),
    Info("M22 12A10 10 0 1 1 2 12A10 10 0 1 1 22 12M12 11V16M12 7V7.3"),
    Refresh("M20 5V11H14M20 11A8 8 0 1 0 19 16"),
    More("M4 12h1m6 0h1m6 0h1"),
    Close("M6 6L18 18M6 18L18 6");

    val path = PathParser().parsePathString(data).toPath()
}

@Composable
internal fun EkimGlyph(icon: EkimIcon, tint: Color = LocalContentColor.current, sizeDp: Int = 21, filled: Boolean = false) {
    Canvas(Modifier.size(sizeDp.dp)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            val width = if (icon == EkimIcon.Wave) 2.4f else 1.75f
            drawPath(icon.path, tint, style = if (filled) Fill else Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun EkimIconButton(icon: EkimIcon, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, Modifier.semantics { text = AnnotatedString(label) }, enabled = enabled) {
        if (icon == EkimIcon.Download && enabled) {
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    EkimGlyph(icon, LocalEkim.current.cyan, 18)
                }
            }
        } else EkimGlyph(icon)
    }
}

@Composable
internal fun FavoriteButton(liked: Boolean, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconToggleButton(liked, { onClick() }, Modifier.semantics { contentDescription = label }, enabled = enabled) {
        EkimGlyph(EkimIcon.Heart, if (liked) LocalEkim.current.pink else MaterialTheme.colorScheme.onSurfaceVariant, 16, liked)
    }
}
