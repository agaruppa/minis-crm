package io.github.agaruppa.miniscrm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.agaruppa.miniscrm.BuildConfig
import io.github.agaruppa.miniscrm.data.CrmConfig
import io.github.agaruppa.miniscrm.mcp.CrmMcpServer
import io.github.agaruppa.miniscrm.update.FolderUpdateCandidate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    config: CrmConfig,
    ui: CrmUiState,
    mcpRunningPort: Int?,
    mcpRunningBindHost: String?,
    mcpLastError: String?,
    mcpSuggestedPort: Int?,
    hasStorageAccess: Boolean,
    onBack: () -> Unit,
    onRequestStorageAccess: () -> Unit,
    onMcpEnabledChange: (Boolean) -> Unit,
    onMcpPortChange: (Int) -> Unit,
    onPickFreeMcpPort: () -> Unit,
    onMcpBindModeChange: (String) -> Unit,
    onMcpAllowWriteChange: (Boolean) -> Unit,
    onRegenerateMcpToken: () -> Unit,
    onBoardUrlChange: (String) -> Unit,
    onBoardTruckChange: (String) -> Unit,
    onBoardNotifyChange: (Boolean, Int, Int) -> Unit,
    onTestBoardNotify: () -> Unit,
    onBackupDirChange: (String) -> Unit,
    onPickBackupFolder: () -> Unit,
    onExportBackupNow: () -> Unit,
    onPickImportFile: (replaceAll: Boolean) -> Unit,
    onImportFromPath: (String, Boolean) -> Unit,
    onThemeModeChange: (String) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onUpdatesDirChange: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: (FolderUpdateCandidate) -> Unit,
    onCopyText: (String, String) -> Unit,
) {
    var portInput by remember(config.mcpPort) { mutableStateOf(config.mcpPort.toString()) }
    var boardUrlInput by remember(config.boardUrl) { mutableStateOf(config.boardUrl) }
    var boardTruckInput by remember(config.boardTruck) { mutableStateOf(config.boardTruck) }
    var notifyTimeInput by remember(config.boardNotifyHour, config.boardNotifyMinute) {
        mutableStateOf("%02d:%02d".format(config.boardNotifyHour, config.boardNotifyMinute))
    }
    var backupDirInput by remember(config.backupDir) { mutableStateOf(config.backupDir) }
    var importPathInput by remember { mutableStateOf("") }
    var updatesDirInput by remember(config.updatesDir) { mutableStateOf(config.updatesDir) }
    var showToken by remember { mutableStateOf(false) }

    val reachableUrls = remember(mcpRunningPort, mcpRunningBindHost, config.mcpPort, config.bindHost) {
        CrmMcpServer.detectReachableUrls(
            port = mcpRunningPort ?: config.mcpPort,
            bindHost = mcpRunningBindHost ?: config.bindHost,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки Minis CRM") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. MCP Server
            item {
                SettingsCard("MCP-сервер для ИИ") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Включить MCP-сервер", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                if (mcpRunningPort != null) "Работает на ${mcpRunningBindHost ?: config.bindHost}:$mcpRunningPort"
                                else "Выключен",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (mcpRunningPort != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = config.mcpEnabled, onCheckedChange = onMcpEnabledChange)
                    }

                    if (mcpLastError != null) {
                        Text(
                            mcpLastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        if (mcpSuggestedPort != null) {
                            OutlinedButton(onClick = { onMcpPortChange(mcpSuggestedPort) }) {
                                Text("Переключиться на свободный порт $mcpSuggestedPort")
                            }
                        }
                    }

                    // Bind mode
                    Text("Доступ к серверу", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = config.mcpBindMode == CrmConfig.BIND_ALL,
                            onClick = { onMcpBindModeChange(CrmConfig.BIND_ALL) },
                            label = { Text("Локально + Tailscale/LAN") },
                        )
                        FilterChip(
                            selected = config.mcpBindMode == CrmConfig.BIND_LOCALHOST,
                            onClick = { onMcpBindModeChange(CrmConfig.BIND_LOCALHOST) },
                            label = { Text("Только 127.0.0.1") },
                        )
                    }

                    // Port + Free port finder
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                            label = { Text("Порт (1024–65535)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = {
                            portInput.toIntOrNull()?.takeIf { it in 1024..65535 }?.let(onMcpPortChange)
                        }) { Text("Применить") }
                        IconButton(onClick = onPickFreeMcpPort) {
                            Icon(Icons.Default.Refresh, contentDescription = "Подобрать свободный порт")
                        }
                    }

                    // Write access
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Полный доступ (чтение + запись)", style = MaterialTheme.typography.bodyMedium)
                            Text("ИИ может создавать и обновлять клиентов, объекты, отчёты и бэкапы", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = config.mcpAllowWrite, onCheckedChange = onMcpAllowWriteChange)
                    }

                    // Token & endpoints
                    val masked = if (showToken || config.mcpToken.length < 10) config.mcpToken else "${config.mcpToken.take(6)}••••${config.mcpToken.takeLast(4)}"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Bearer-токен", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(masked.ifBlank { "(создастся при запуске)" }, style = MaterialTheme.typography.bodySmall)
                        }
                        Row {
                            OutlinedButton(onClick = { showToken = !showToken }) { Text(if (showToken) "Скрыть" else "Показать") }
                            Spacer(Modifier.width(4.dp))
                            IconButton(onClick = { onCopyText("MCP-токен", config.mcpToken) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Копировать токен")
                            }
                        }
                    }

                    Text("Адреса подключения:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    reachableUrls.forEach { url ->
                        Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val primaryUrl = reachableUrls.firstOrNull { it.contains("100.") } ?: reachableUrls.first()
                            val snippet = """
                                {
                                  "mcpServers": {
                                    "minis-crm": {
                                      "serverUrl": "$primaryUrl",
                                      "headers": {
                                        "Authorization": "Bearer ${config.mcpToken}"
                                      }
                                    }
                                  }
                                }
                            """.trimIndent()
                            onCopyText("MCP JSON-конфиг", snippet)
                        }) { Text("Копировать конфиг") }

                        OutlinedButton(onClick = onRegenerateMcpToken) { Text("Новый токен") }
                    }
                }
            }

            // 2. Online Dispatch Board
            item {
                SettingsCard("Online Board (Google Sheets)") {
                    OutlinedTextField(
                        value = boardUrlInput,
                        onValueChange = { boardUrlInput = it },
                        label = { Text("Ссылка на Google Sheets") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = boardTruckInput,
                            onValueChange = { boardTruckInput = it },
                            label = { Text("Номер трака") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = {
                            onBoardUrlChange(boardUrlInput)
                            onBoardTruckChange(boardTruckInput)
                        }) { Text("Сохранить") }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Утреннее уведомление", style = MaterialTheme.typography.bodyMedium)
                            Text("Проверяет доску и присылает объекты для трака ${config.boardTruck}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = config.boardNotifyEnabled,
                            onCheckedChange = { enabled ->
                                val (h, m) = parseTimeOrDefault(notifyTimeInput, config.boardNotifyHour, config.boardNotifyMinute)
                                onBoardNotifyChange(enabled, h, m)
                            },
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = notifyTimeInput,
                            onValueChange = { notifyTimeInput = it },
                            label = { Text("Время (HH:MM)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = {
                            val (h, m) = parseTimeOrDefault(notifyTimeInput, config.boardNotifyHour, config.boardNotifyMinute)
                            onBoardNotifyChange(config.boardNotifyEnabled, h, m)
                        }) { Text("Задать") }
                        OutlinedButton(onClick = onTestBoardNotify) { Text("Тест") }
                    }
                }
            }

            // 3. Database, Backup & Import
            item {
                SettingsCard("База данных, экспорт и импорт") {
                    if (!hasStorageAccess) {
                        Button(onClick = onRequestStorageAccess) {
                            Text("Выдать доступ ко всем файлам (для бэкапов и импорта с SD)")
                        }
                    }

                    Text(
                        "Записей: ${ui.stats.clients} клиентов, ${ui.stats.objects} объектов, ${ui.stats.reports} отчётов, ${ui.stats.attachments} вложений",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (config.lastBackupAt.isNotBlank()) {
                        Text("Последний бэкап: ${config.lastBackupAt}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    OutlinedTextField(
                        value = backupDirInput,
                        onValueChange = { backupDirInput = it },
                        label = { Text("Папка бэкапов") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onBackupDirChange(backupDirInput) }) { Text("Сохранить путь") }
                        OutlinedButton(onClick = onPickBackupFolder) { Text("Выбрать папку") }
                    }

                    Button(onClick = onExportBackupNow, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Сделать полный бэкап (JSON + SQLite + files)")
                    }

                    Text("Импорт (crm-all.json или crm.sqlite):", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onPickImportFile(true) }, enabled = !ui.busy) {
                            Text("Импорт (заменить)")
                        }
                        OutlinedButton(onClick = { onPickImportFile(false) }, enabled = !ui.busy) {
                            Text("Импорт (слить)")
                        }
                    }

                    OutlinedTextField(
                        value = importPathInput,
                        onValueChange = { importPathInput = it },
                        label = { Text("Или путь к папке/файлу экспорта (с files/)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (importPathInput.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onImportFromPath(importPathInput, true) }) { Text("Загрузить с заменой") }
                            OutlinedButton(onClick = { onImportFromPath(importPathInput, false) }) { Text("Слить по пути") }
                        }
                    }
                }
            }

            // 4. Theme & Updates
            item {
                SettingsCard("Оформление и обновления") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("launcher" to "Launcher", "system" to "Система", "light" to "Светлая", "dark" to "Тёмная").forEach { (id, lbl) ->
                            FilterChip(
                                selected = config.themeMode == id,
                                onClick = { onThemeModeChange(id) },
                                label = { Text(lbl) },
                            )
                        }
                    }

                    Text("Масштаб шрифта: ${(config.fontScale * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = config.fontScale,
                        onValueChange = onFontScaleChange,
                        valueRange = 0.85f..1.35f,
                    )

                    OutlinedTextField(
                        value = updatesDirInput,
                        onValueChange = { updatesDirInput = it },
                        label = { Text("Папка обновлений APK") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onUpdatesDirChange(updatesDirInput) }) { Text("Сохранить") }
                        OutlinedButton(onClick = onCheckUpdate) { Text("Проверить обновления") }
                    }
                    ui.pendingUpdate?.let { cand ->
                        Button(onClick = { onInstallUpdate(cand) }) {
                            Text("Установить обновление ${cand.versionName}")
                        }
                    }
                    Text(
                        "Minis CRM v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · GPL-3.0-only",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

private fun parseTimeOrDefault(raw: String, fallbackH: Int, fallbackM: Int): Pair<Int, Int> {
    val parts = raw.trim().split(":")
    val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: fallbackH
    val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: fallbackM
    return h to m
}
