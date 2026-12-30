package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
internal fun EkimCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(modifier.fillMaxWidth().shadow(4.dp, shape, ambientColor = Color.Black.copy(.14f),
        spotColor = Color.Black.copy(.22f)), shape, colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun PrimaryAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    val fill = Brush.linearGradient(listOf(Color(0xFFD9FA95), Color(0xFFBFED66)))
    val background = if (enabled) Modifier.background(fill, shape) else Modifier
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 55.dp).then(background), enabled,
        shape = shape, colors = ButtonDefaults.buttonColors(Color.Transparent, Color(0xFF131E09))) {
        Text(label, Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(10.dp))
        EkimGlyph(EkimIcon.Arrow)
    }
}

internal enum class NoticeTone { Info, Success, Warning, Error }

@Composable
internal fun StatusNotice(text: String, tone: NoticeTone) {
    val palette = LocalEkim.current
    val colors = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        NoticeTone.Info -> colors.surfaceVariant to colors.onSurface
        NoticeTone.Success -> palette.mint to palette.green
        NoticeTone.Warning -> palette.amber to palette.warning
        NoticeTone.Error -> colors.errorContainer to colors.onErrorContainer
    }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.small, bg, fg) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            EkimGlyph(when (tone) {
                NoticeTone.Success -> EkimIcon.Check
                NoticeTone.Info -> EkimIcon.Info
                else -> EkimIcon.Warning
            })
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// Keep routine catalog refresh messages in the library. Errors and operation results stay visible.
internal fun AppSnapshot.operationStatus(language: String): String? =
    when ((status as? AppText.Resource)?.key) {
        "catalog_checked", "loading_catalog", "library_ready" -> null
        else -> resolveCoreText(status, language)
    }

@Composable
internal fun OperationProgress(busy: Boolean, progress: Int = -1) {
    if (progress >= 0) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
    else if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
}

// A short status should not take focus as an independent scrolling area.
@Composable
internal fun OperationStatus(text: String?) {
    if (text.isNullOrBlank()) return
    var overflow by remember(text, androidx.compose.ui.platform.LocalDensity.current) { mutableStateOf(false) }
    val scroll = if (overflow) Modifier.verticalScroll(rememberScrollState()) else Modifier
    Text(text, Modifier.fillMaxWidth().heightIn(max = 80.dp).then(scroll).padding(horizontal = 16.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall, onTextLayout = { if (it.didOverflowHeight) overflow = true })
}

@Composable
internal fun LibraryHeading(title: String, visible: Int, total: Int, description: String) {
    val palette = LocalEkim.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.align(Alignment.CenterVertically).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge)
        Surface(Modifier.align(Alignment.CenterVertically).clearAndSetSemantics { contentDescription = description },
            shape = androidx.compose.foundation.shape.CircleShape, color = palette.mint, contentColor = palette.green) {
            Text(if (visible == total) visible.toString() else "$visible / $total",
                Modifier.padding(horizontal = 11.dp, vertical = 5.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}
