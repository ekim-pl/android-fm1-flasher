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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import org.jetbrains.compose.resources.painterResource
import pl.ekim.fm1_flasher.resources.Res
import pl.ekim.fm1_flasher.resources.ekim_logo

internal fun Modifier.ekimBackdrop(dark: Boolean) = drawWithCache {
    val teal = Brush.radialGradient(listOf(Color(if (dark) 0x0E27E5F2 else 0x2063DDEC), Color.Transparent),
        Offset.Zero, 340.dp.toPx())
    val pink = Brush.radialGradient(listOf(Color(if (dark) 0x10EF168D else 0x13ED61AC), Color.Transparent),
        Offset(size.width, 140.dp.toPx()), 300.dp.toPx())
    onDrawBehind {
        drawRect(teal)
        drawRect(pink)
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun PageHeader(
    title: String, backLabel: String, back: () -> Unit,
    subtitle: String? = null, actions: (@Composable () -> Unit)? = null,
) {
    androidx.compose.ui.backhandler.BackHandler(onBack = back)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        val stack = actions != null && maxWidth < 300.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(back) { Text("← $backLabel") }
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!stack) actions?.invoke()
            }
            if (stack) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { actions?.invoke() }
        }
    }
    HorizontalDivider()
}

@Composable
internal fun PageLayout(
    title: String, backLabel: String, back: () -> Unit,
    modifier: Modifier = Modifier, subtitle: String? = null,
    actions: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(title, backLabel, back, subtitle, actions)
        Column(Modifier.weight(1f).fillMaxWidth().then(modifier), content = content)
    }
}

@Composable
internal fun EkimHeader(name: String, settings: String, openLink: (String) -> Unit, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp).heightIn(min = 53.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BrandMark(34)
        Spacer(Modifier.width(8.dp))
        Text(buildAnnotatedString {
            append(name.substringBefore(' '))
            withStyle(SpanStyle(color = LocalEkim.current.green)) { append(" " + name.substringAfter(' ', "")) }
        }, Modifier.weight(1f), fontSize = 19.sp, letterSpacing = (-.8).sp, fontWeight = FontWeight.ExtraBold)
        if (androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.5f) {
            Image(painterResource(Res.drawable.ekim_logo), "Ekim",
                Modifier.width(55.dp).height(48.dp).clickable(role = Role.Button) {
                    openLink("https://ekim-pl.github.io/")
                })
            VerticalDivider(Modifier.padding(start = 14.dp).height(23.dp))
        }
        EkimIconButton(EkimIcon.Settings, settings, onClick = open)
    }
}

@Composable
internal fun BrandMark(size: Int) {
    Box(Modifier.size(size.dp).background(Color(0xFF101412), MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center) {
        EkimGlyph(EkimIcon.Wave, Color(0xFFCBEF77), size * 2 / 3)
    }
}

@Composable
internal fun EkimNavigation(tabs: List<LibraryTab>, selected: LibraryTab, wide: Boolean,
    language: String, onSelect: (LibraryTab) -> Unit) {
    val direct = tabs.filter { it in listOf(LibraryTab.CATALOG, LibraryTab.BANKS, LibraryTab.DEVICES, LibraryTab.TASKS, LibraryTab.FLASHER) }
    val extra = tabs - direct.toSet()
    val destinations = if (extra.isEmpty()) direct else direct + null
    var expanded by remember { mutableStateOf(false) }
    fun label(tab: LibraryTab?) = resolveCoreText(msg(when (tab) {
        LibraryTab.CATALOG -> "fleet_library"
        null -> "ekim_more"
        else -> tab.labelKey
    }), language)

    @Composable fun item(tab: LibraryTab?, modifier: Modifier) {
        val active = if (tab == null) selected in extra else tab == selected
        val palette = LocalEkim.current
        val color by animateColorAsState(if (active) palette.mint else Color.Transparent, tween(150))
        Box(modifier) {
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(color)
                .selectable(active, role = Role.Tab) {
                    if (tab == null) expanded = true else onSelect(tab)
                }.heightIn(min = 58.dp).padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                val ink = if (active) palette.green else MaterialTheme.colorScheme.onSurfaceVariant
                EkimGlyph(when (tab) {
                    LibraryTab.CATALOG -> EkimIcon.Library
                    LibraryTab.BANKS -> EkimIcon.Keyboard
                    LibraryTab.DEVICES, LibraryTab.FLASHER -> EkimIcon.Device
                    LibraryTab.TASKS -> EkimIcon.Tasks
                    else -> EkimIcon.More
                }, ink)
                Text(label(tab), color = ink, textAlign = TextAlign.Center, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium, fontSize = 11.sp)
            }
            if (tab == null) DropdownMenu(expanded, { expanded = false }) {
                extra.forEach { destination ->
                    DropdownMenuItem(text = { Text(label(destination)) },
                        onClick = { expanded = false; onSelect(destination) })
                }
            }
        }
    }
    val margin = if (wide) Modifier.padding(start = 10.dp).width(106.dp)
        else Modifier.padding(horizontal = if (destinations.size > 3) 10.dp else 18.dp, vertical = 8.dp).fillMaxWidth()
    Surface(margin, MaterialTheme.shapes.extraLarge, shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        if (wide) Column(Modifier.verticalScroll(rememberScrollState()).padding(6.dp)) {
            destinations.forEach { item(it, Modifier) }
        } else Row(Modifier.padding(6.dp)) {
            destinations.forEach { item(it, Modifier.weight(1f)) }
        }
    }
}
