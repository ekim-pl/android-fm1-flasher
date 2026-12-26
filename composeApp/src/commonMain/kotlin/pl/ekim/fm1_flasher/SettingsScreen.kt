package pl.ekim.fm1_flasher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun SettingsPage(
    title: String, backLabel: String, back: () -> Unit,
    scroll: ScrollState? = rememberScrollState(), busy: Boolean = false, status: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(back) { Text("← $backLabel") }
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() })
        }
        HorizontalDivider()
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        OperationStatus(status)
        Column(Modifier.weight(1f).fillMaxWidth().then(if (scroll != null) Modifier.verticalScroll(scroll) else Modifier).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().then(if (scroll == null) Modifier.fillMaxHeight() else Modifier).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
        }
    }
}

@Composable internal fun SettingsScreen(
    state: AppSnapshot, language: String, scroll: ScrollState, send: (AppAction) -> Unit,
    back: () -> Unit, sources: () -> Unit, privacy: () -> Unit,
    confirm: (AppAction, AppText) -> Unit, navigate: (LibraryTab) -> Unit,
) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val pinned = state.jobs.any { it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) }
    SettingsPage(t("settings"), t("back"), back, scroll, state.busy, resolveCoreText(state.status, language)) {
        SettingsCard(t("settings_interface")) {
            val languages = listOf("pl" to "Polski", "en" to "English", "zh" to "简体中文", "ja" to "日本語")
            val themes = listOf("SYSTEM" to t("system_default"), "LIGHT" to t("theme_light"), "DARK" to t("theme_dark"))
            val currentLanguage = languages.firstOrNull { it.first == language } ?: languages[1]
            val currentTheme = themes.firstOrNull { it.first == state.appearance } ?: themes.first()
            Choice(t("language_title"), currentLanguage.second, languages,
                { send(AppAction(AppActionKind.LANGUAGE, it)) }, selectedId = currentLanguage.first)
            Choice(t("appearance_title"), currentTheme.second, themes,
                { send(AppAction(AppActionKind.APPEARANCE, it)) }, selectedId = currentTheme.first)
        }
        if (state.analyticsAvailable) AnalyticsSettingsCard(state, language, send, privacy)
        SettingsCard(t("settings_library")) {
            SettingSwitch(t("offline_mode"), state.offline, !state.busy) { send(AppAction(AppActionKind.OFFLINE, it.toString())) }
            if (!state.sourceManagementAvailable || state.catalog?.sources?.isNotEmpty() == true) OutlinedButton(sources, Modifier.fillMaxWidth()) { Text(t("catalog_sources")) }
            OutlinedButton({ confirm(AppAction(AppActionKind.CLEAR_DOWNLOADS), msg("downloads_clear_confirm", state.downloads.size)) },
                modifier = Modifier.fillMaxWidth(), enabled = !state.busy && !pinned) { Text(t("downloads_clear")) }
            if (pinned) Text(t("fleet_package_pinned"), style = MaterialTheme.typography.bodySmall)
        }
        if (state.fleetAvailable) SettingsCard(t("history_title")) {
            val current = flashHistoryRetentionPeriods.find { it.millis == state.historyRetentionMillis }
            Choice(t("history_retention"), current?.let { resolveCoreText(it.label, language) }
                ?: checkNotNull(state.historyRetentionMillis).milliseconds.toString(),
                flashHistoryRetentionPeriods.map { it.id to resolveCoreText(it.label, language) },
                { send(AppAction(AppActionKind.HISTORY_RETENTION, it)) }, enabled = !state.busy)
            FilledTonalButton({ confirm(AppAction(AppActionKind.HISTORY_CLEAR), msg("history_clear_confirm")) },
                modifier = Modifier.fillMaxWidth(), enabled = !state.busy) { Text(t("history_clear")) }
            Text(t("history_help"), style = MaterialTheme.typography.bodySmall)
        }
        SettingsCard(t("experimental_features")) {
            SettingSwitch(t("experimental_features"), state.experimental, !state.busy) { send(AppAction(AppActionKind.EXPERIMENTAL, it.toString())) }
            Text(t(if (state.usbRecovery) "experimental_help" else "ios_experimental_help"), style = MaterialTheme.typography.bodySmall)
            if (state.experimental) {
                if (state.fleetAvailable) {
                    if (state.usbRecovery) OutlinedButton({ navigate(LibraryTab.FLASHER) }, Modifier.fillMaxWidth()) { Text(t("device_tools")) }
                    OutlinedButton({ navigate(LibraryTab.LOGGER) }, Modifier.fillMaxWidth()) { Text(t("tab_logger")) }
                }
                HorizontalDivider()
                Text(t("operation_log_title"), style = MaterialTheme.typography.titleMedium)
                Text(t("operation_log_help"), style = MaterialTheme.typography.bodySmall)
                Choice(t("log_retention"), resolveCoreText(state.operationLogRetention.label, language),
                    OperationLog.RETENTION_PERIODS.map { it.id to resolveCoreText(it.label, language) },
                    { send(AppAction(AppActionKind.LOG_RETENTION, it)) }, enabled = !state.busy)
                FilledTonalButton({ confirm(AppAction(AppActionKind.LOG_CLEAR), msg("operation_log_clear_confirm")) },
                    modifier = Modifier.fillMaxWidth(), enabled = !state.busy) { Text(t("operation_log_clear")) }
                Text(t("log_retention_help"), style = MaterialTheme.typography.bodySmall)
                OutlinedButton({ send(AppAction(AppActionKind.LOG_EXPORT)) }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy) { Text(t("operation_log_export")) }
            }
        }
        SettingsCard(t("settings_app")) {
            if (state.fleetAvailable) OutlinedButton({ navigate(LibraryTab.ABOUT) }, Modifier.fillMaxWidth()) { Text(t("tab_about")) }
            OutlinedButton(privacy, Modifier.fillMaxWidth()) { Text(t("privacy_title")) }
            state.appBuild?.let { Text(t("about_version", it.version), style = MaterialTheme.typography.bodySmall) }
            state.appUpdate?.let { update ->
                val canCheck = !state.offline && !state.busy && !state.queueRunning && !state.flashing
                if (update.status == AppUpdateStatus.AVAILABLE && !state.offline) {
                    AppUpdateNotice(update, language, canCheck) { send(AppAction(AppActionKind.APP_UPDATE_OPEN)) }
                } else {
                    Text(t(update.channel.labelKey), style = MaterialTheme.typography.bodySmall)
                    if (state.offline) Text(t("app_update_offline"), style = MaterialTheme.typography.bodySmall)
                    else update.status?.let { status ->
                        Text(t(status.labelKey, update.version.orEmpty()), style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedButton({ send(AppAction(AppActionKind.APP_UPDATE_CHECK)) },
                    Modifier.fillMaxWidth(), enabled = canCheck && update.status != AppUpdateStatus.CHECKING) {
                    Text(t("app_update_check"))
                }
                if (update.channel == AppUpdateChannel.FDROID) {
                    TextButton({ send(AppAction(AppActionKind.APP_UPDATE_ADD_REPO)) }, enabled = canCheck) {
                        Text(t("app_update_add_repo"))
                    }
                }
            }
        }
    }
}

@Composable internal fun SettingsCard(title: String?, content: @Composable ColumnScope.() -> Unit) {
    EkimCard {
        if (title != null) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        content()
    }
}

@Composable internal fun SettingOptions(title: String, selected: String, choices: List<Pair<String, String>>, enabled: Boolean = true, change: (String) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    choices.forEach { (id, label) ->
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected == id, enabled = enabled, onClick = { change(id) }, role = Role.RadioButton).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected == id, onClick = null, enabled = enabled)
            Text(label, Modifier.padding(start = 12.dp))
        }
    }
}

@Composable internal fun SettingSwitch(title: String, selected: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(selected, enabled = enabled, role = Role.Switch, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium)
        Switch(selected, onCheckedChange = null, enabled = enabled)
    }
}

@Composable internal fun AnalyticsSettingsCard(state: AppSnapshot, language: String, send: (AppAction) -> Unit, privacy: () -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    SettingsCard(t("analytics_title")) {
        Text(t("analytics_notice"), style = MaterialTheme.typography.bodySmall)
        SettingSwitch(t("analytics_enabled"), state.analyticsPreference != AnalyticsPreference.DISABLED, true) {
            send(AppAction(AppActionKind.ANALYTICS_PREFERENCE, if (it) "ENABLED" else "DISABLED"))
        }
        if (state.offline) Text(t("analytics_offline"), style = MaterialTheme.typography.bodySmall)
        TextButton(privacy) { Text(t("privacy_title")) }
    }
}
