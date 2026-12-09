@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@file:Suppress("FunctionName")

package com.metrolist.shared.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.utils.DragScrollableColumn
import com.metrolist.shared.utils.AppLogLevel
import com.metrolist.shared.utils.AppLogStore

@Composable
internal fun SettingsUiRegistryBuilder.registerAppLogSettings() {
    val settings = Settings.shared
    LaunchedEffect(settings.inAppLoggingEnabled, settings.verboseDebugLogging) {
        AppLogStore.enabled = settings.inAppLoggingEnabled
        AppLogStore.verboseDebug = settings.verboseDebugLogging
    }
    page(
        id = SettingsPageId.APP_LOGS,
        title = "Logs & Diagnostics",
        subtitle = "View, filter, and copy live app, sync, and playback logs",
        icon = MetrolistIcons.Outlined.Info,
        tone = SettingsTone.BLUE,
    ) {
        group("loggingControls", "Log Capture") {
            switch(
                id = "inAppLoggingEnabled",
                title = "Enable in-app log capture",
                description = "Keep a live in-memory log of playback, downloads, YouTube sync, and errors",
                checked = settings.inAppLoggingEnabled,
            ) { enabled ->
                settings.inAppLoggingEnabled = enabled
                AppLogStore.enabled = enabled
            }
            switch(
                id = "verboseDebugLogging",
                title = "Verbose debug logging",
                description = "Also capture detailed DEBUG messages (helpful when troubleshooting)",
                checked = settings.verboseDebugLogging,
                enabled = settings.inAppLoggingEnabled,
            ) { verbose ->
                settings.verboseDebugLogging = verbose
                AppLogStore.verboseDebug = verbose
            }
        }
        group("liveViewer", "Live Logs") {
            custom(
                id = "appLogViewer",
                title = "Live App Logs",
                description = "Filter by level or tag, copy logs, or clear the buffer",
            ) {
                AppLogViewerSection()
            }
        }
    }
}

@Composable
private fun AppLogViewerSection() {
    val entries by AppLogStore.entries.collectAsState()
    var selectedLevel by remember { mutableStateOf<AppLogLevel?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var copiedNotice by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current

    val errorCount = remember(entries) { entries.count { it.level == AppLogLevel.ERROR } }
    val warnCount = remember(entries) { entries.count { it.level == AppLogLevel.WARN } }
    val infoCount = remember(entries) { entries.count { it.level == AppLogLevel.INFO } }
    val debugCount = remember(entries) { entries.count { it.level == AppLogLevel.DEBUG } }

    val filtered =
        remember(entries, selectedLevel, searchQuery) {
            val trimmed = searchQuery.trim()
            entries.asReversed().filter { entry ->
                val matchesLevel = selectedLevel == null || entry.level == selectedLevel
                val matchesQuery =
                    trimmed.isEmpty() ||
                        entry.tag.contains(trimmed, ignoreCase = true) ||
                        entry.message.contains(trimmed, ignoreCase = true) ||
                        (entry.throwable?.contains(trimmed, ignoreCase = true) == true)
                matchesLevel && matchesQuery
            }
        }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = selectedLevel == null,
                onClick = { selectedLevel = null },
                label = { Text("All (${entries.size})") },
            )
            FilterChip(
                selected = selectedLevel == AppLogLevel.ERROR,
                onClick = { selectedLevel = if (selectedLevel == AppLogLevel.ERROR) null else AppLogLevel.ERROR },
                label = { Text("Errors ($errorCount)") },
            )
            FilterChip(
                selected = selectedLevel == AppLogLevel.WARN,
                onClick = { selectedLevel = if (selectedLevel == AppLogLevel.WARN) null else AppLogLevel.WARN },
                label = { Text("Warnings ($warnCount)") },
            )
            FilterChip(
                selected = selectedLevel == AppLogLevel.INFO,
                onClick = { selectedLevel = if (selectedLevel == AppLogLevel.INFO) null else AppLogLevel.INFO },
                label = { Text("Info ($infoCount)") },
            )
            FilterChip(
                selected = selectedLevel == AppLogLevel.DEBUG,
                onClick = { selectedLevel = if (selectedLevel == AppLogLevel.DEBUG) null else AppLogLevel.DEBUG },
                label = { Text("Debug ($debugCount)") },
            )
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            placeholder = { Text("Filter by tag or message (e.g. Sync, Download, Player)") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = {
                    val text = AppLogStore.exportText(selectedLevel, searchQuery)
                    clipboard.setText(AnnotatedString(text))
                    copiedNotice = "Copied ${filtered.size} log entries to clipboard"
                },
                enabled = filtered.isNotEmpty(),
            ) {
                Icon(MetrolistIcons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Copy Logs")
            }
            FilledTonalIconButton(
                onClick = {
                    AppLogStore.clear()
                    copiedNotice = "Cleared logs"
                },
                enabled = entries.isNotEmpty(),
                colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(MetrolistIcons.Default.Delete, contentDescription = "Clear logs")
            }
        }

        copiedNotice?.let { notice ->
            Text(
                text = notice,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0E1014),
        ) {
            DragScrollableColumn(
                modifier = Modifier.fillMaxWidth().height(360.dp),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            text = "No matching logs yet. Play a song, sync, or enable verbose debug logging.",
                            color = Color(0xFF9AA0A6),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                } else {
                    items(filtered.take(300), key = { it.id }) { entry ->
                        val lineColor =
                            when (entry.level) {
                                AppLogLevel.ERROR -> Color(0xFFFF6B6B)
                                AppLogLevel.WARN -> Color(0xFFFFC145)
                                AppLogLevel.INFO -> Color(0xFF7BDFF2)
                                AppLogLevel.DEBUG -> Color(0xFFBDC1C6)
                            }
                        Text(
                            text = entry.formatLine(),
                            color = lineColor,
                            style =
                                MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = if (entry.level == AppLogLevel.ERROR) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                        )
                    }
                }
            }
        }
    }
}
