package pl.ekim.fm1_flasher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp

@Composable internal fun ColorDot(argb: Long) {
    Box(Modifier.size(12.dp).background(Color(argb), CircleShape)
        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun <T> ColorDropdown(
    label: String,
    selected: T,
    options: List<T>,
    name: (T) -> String,
    argb: (T) -> Long,
    enabled: Boolean,
    onSelect: (T) -> Unit
) {
    var expanded by remember(enabled) { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { expanded = true },
            enabled = enabled,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
        ) {
            ColorDot(argb(selected))
            Spacer(Modifier.width(8.dp))
            Text("$label: ${name(selected)}", modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(4.dp))
            ExposedDropdownMenuDefaults.TrailingIcon(expanded)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                val isSelected = option == selected
                DropdownMenuItem(
                    text = { Text(name(option)) },
                    leadingIcon = { ColorDot(argb(option)) },
                    trailingIcon = if (isSelected) ({ Text("✓") }) else null,
                    modifier = Modifier.semantics { this.selected = isSelected },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}
