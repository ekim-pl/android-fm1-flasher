package pl.ekim.fm1_flasher

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun AppUpdateNotice(update: AppUpdate, language: String, enabled: Boolean,
    modifier: Modifier = Modifier, open: () -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val palette = LocalEkim.current
    val scheme = MaterialTheme.colorScheme
    val channel = when (update.channel) {
        AppUpdateChannel.FDROID -> "F-Droid"
        AppUpdateChannel.NIGHTLY -> t("ekim_nightly")
    }
    val version = listOfNotNull(update.version?.takeIf { it.isNotBlank() }, channel).joinToString(" · ")
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = scheme.surface,
        border = BorderStroke(1.dp, palette.cyan.copy(alpha = .26f)), shadowElevation = 3.dp) {
        BoxWithConstraints(Modifier.background(Brush.horizontalGradient(listOf(
            palette.cyan.copy(alpha = .10f), Color.Transparent, palette.lime.copy(alpha = .09f)
        ))).padding(10.dp)) {
            val showIcon = maxWidth >= 300.dp * LocalDensity.current.fontScale
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (showIcon) {
                    Box(Modifier.size(36.dp).background(palette.cyan.copy(alpha = .12f), CircleShape),
                        contentAlignment = Alignment.Center) {
                        EkimGlyph(EkimIcon.Update, palette.cyan)
                    }
                }
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(t("ekim_update"), style = MaterialTheme.typography.labelLarge)
                    Text(version, style = MaterialTheme.typography.labelMedium, color = palette.cyan)
                }
                FilledIconButton(open, Modifier.size(48.dp), enabled = enabled,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = palette.lime, contentColor = Color(0xFF19210F))) {
                    Box(Modifier.semantics { contentDescription = t(update.channel.openKey) }) {
                        EkimGlyph(EkimIcon.External, sizeDp = 23)
                    }
                }
            }
        }
    }
}
