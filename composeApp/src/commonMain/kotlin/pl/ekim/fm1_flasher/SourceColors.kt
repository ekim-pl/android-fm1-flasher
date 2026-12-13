package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

@Composable internal fun SourceColorPicker(sourceId: String, selected: SourceColor?, language: String, enabled: Boolean, select: (SourceColor?) -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    ColorDropdown(
        label = t("source_color"),
        selected = selected,
        options = listOf(null) + SourceColor.entries,
        name = { t(it?.labelKey ?: "source_color_auto") },
        argb = { (it ?: SourceColor.defaultFor(sourceId)).argb },
        enabled = enabled,
        onSelect = select
    )
    Text(t("source_color_help"), style = MaterialTheme.typography.bodySmall)
}

internal fun AppSnapshot.sourceLabel(entry: CatalogEntry): String = if (entry.sourceId == CatalogSource.LOCAL) resolveCoreText(msg("user_file"), language.substringBefore('-'))
    else catalog?.source(entry)?.name ?: if (entry.sourceId == CatalogSource.HUB) CatalogSource.hub.name else entry.sourceId

internal fun AppSnapshot.offerLabel(entry: CatalogEntry): String {
    val locale = language.substringBefore('-')
    val name = title(entry, locale)
    val label = "$name · ${entry.version}"
    return if (downloads.any { it.entry.key != entry.key && it.entry.version == entry.version && title(it.entry, locale) == name })
        "$label · ${sourceLabel(entry)} · ${entry.sha256.take(8)}" else label
}

@Composable internal fun SourceBadge(entry: CatalogEntry, state: AppSnapshot) {
    val name = state.sourceLabel(entry)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ColorDot((state.sourceColors[entry.sourceId] ?: SourceColor.defaultFor(entry.sourceId)).argb)
        Text(name, style = MaterialTheme.typography.labelMedium)
    }
}
