package pl.ekim.fm1_flasher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

@Composable
internal fun FirmwarePoster(entry: CatalogEntry, image: ImageBitmap?) {
    Surface(Modifier.fillMaxWidth().heightIn(max = 320.dp).aspectRatio(16f / 9f),
        shape = MaterialTheme.shapes.large, color = Color(0xFF112333)) {
        if (image != null) {
            Image(image, entry.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            // A stable local pattern identifies the package even without an approved artwork URL.
            Box(Modifier.fillMaxSize()) {
                Canvas(Modifier.matchParentSize()) {
                    drawRect(Brush.linearGradient(listOf(Color(0xFF15202E), Color(0xFF15524F))))
                    val step = size.width / 64f
                    val mid = size.height * 0.44f
                    entry.sha256.take(64).forEachIndexed { index, digit ->
                        val half = size.height * (0.025f + (digit.digitToIntOrNull(16) ?: 0) * 0.015f)
                        val x = (index + 0.5f) * step
                        drawLine(Color(0xFF7FDFCD), Offset(x, mid - half), Offset(x, mid + half),
                            strokeWidth = step * 0.48f, cap = StrokeCap.Round)
                    }
                }
                Text(entry.product.substringBefore('_'), Modifier.align(Alignment.BottomStart).padding(16.dp),
                    color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
