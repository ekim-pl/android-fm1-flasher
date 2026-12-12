package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.FontWeight

@Composable
internal fun DeviceSummaryCard(title: String, status: String, detail: String?, showFm1: Boolean,
    onClick: (() -> Unit)? = null, connected: Boolean = false) {
    val tap = if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, Color(0xFF101621), shadowElevation = 6.dp) {
        BoxWithConstraints(Modifier.then(tap).drawWithCache {
            val cyan = Brush.radialGradient(listOf(Color(0x4A00DCE5), Color.Transparent),
                Offset(size.width * .64f, size.height * .68f), 147.dp.toPx())
            val pink = Brush.radialGradient(listOf(Color(0x65E8218F), Color.Transparent),
                Offset(size.width, size.height / 2), 126.dp.toPx())
            val grid = 16.dp.toPx()
            onDrawBehind {
                drawRect(cyan)
                drawRect(pink)
                val line = Color(0x0BACDBFF)
                repeat((size.width / grid).toInt()) { drawLine(line, Offset(it * grid, 0f), Offset(it * grid, size.height)) }
                repeat((size.height / grid).toInt()) { drawLine(line, Offset(0f, it * grid), Offset(size.width, it * grid)) }
            }
        }) {
            val art = showFm1 && maxWidth >= 280.dp && androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.5f
            Row(Modifier.fillMaxWidth().heightIn(min = if (art) 117.dp else 76.dp)
                .padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text((if (connected) "●  " else "") + status.uppercase(),
                        color = if (connected) Color(0xFFCBEF77) else Color(0xFF27E5F2),
                        style = MaterialTheme.typography.labelSmall)
                    Text(title, color = Color(0xFFF4F1E9), style = MaterialTheme.typography.titleLarge)
                    if (!detail.isNullOrBlank()) Text(detail, color = Color(0xFFC3CCDB), style = MaterialTheme.typography.bodySmall)
                }
                if (art) Instrument(Modifier.width(minOf(151.dp, this@BoxWithConstraints.maxWidth * .38f)).aspectRatio(1.89f).rotate(-7f))
                else EkimGlyph(if (onClick == null) EkimIcon.Device else EkimIcon.Right, Color.White)
            }
        }
    }
}

// Original front-panel drawing in a 150 × 80 coordinate system.
@Composable
private fun Instrument(modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width / 150, pivot = Offset.Zero) {
            val edge = CornerRadius(8f)
            val black = Color(0xFF111116)
            val steel = Color(0xFF565560)
            drawRoundRect(black, Offset(0f, 3f), Size(150f, 80f), edge)
            drawRoundRect(Brush.linearGradient(listOf(steel, Color(0xFF26242C)), end = Offset(150f, 80f)),
                size = Size(150f, 80f), cornerRadius = edge)
            drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF27E5F2), steel, Color(0xFFEF168D)), endX = 150f),
                size = Size(150f, 80f), cornerRadius = edge, style = Stroke(.8f))
            fun key(x: Float, y: Float, w: Float, h: Float) {
                drawRoundRect(black, Offset(x, y), Size(w, h), CornerRadius(2f))
                drawRoundRect(Color(0xFF383740), Offset(x + .8f, y + .8f), Size(w - 1.6f, h - 2f), CornerRadius(2f))
                drawLine(Color.LightGray, Offset(x + w * .4f, y + h / 2), Offset(x + w * .6f, y + h / 2), .6f)
            }
            for (x in listOf(10f, 25f, 81f, 100f, 119f, 138f)) {
                val y = if (x < 32f) 12f else 10f
                drawCircle(black, 4.7f, Offset(x, y))
                drawCircle(steel, 3.2f, Offset(x, y - .7f))
                drawLine(Color.White, Offset(x, y), Offset(x, y - 3f), .7f)
            }
            drawRoundRect(black, Offset(35f, 5f), Size(36f, 32f), CornerRadius(4f))
            drawRoundRect(Color(0xFFB7DFEE), Offset(39f, 9f), Size(28f, 23f), CornerRadius(2f))
            repeat(5) { drawLine(steel, Offset(41f, 12f + it * 4), Offset(63f - (it % 3) * 3, 12f + it * 4), 1.2f) }
            repeat(2) { row ->
                repeat(2) { key(5f + it * 14, 21f + row * 9, 12f, 7f) }
                repeat(5) { key(75f + it * 14, 19f + row * 10, 12f, 8f) }
                repeat(13) { key(5f + it * 10.85f, 42f + row * 17, 9.5f, 15f) }
            }
        }
    }
}
