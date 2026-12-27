package io.github.agaruppa.miniscrm.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.agaruppa.miniscrm.BuildConfig
import io.github.agaruppa.miniscrm.data.CrmConfig
import io.github.agaruppa.miniscrm.mcp.CrmMcpServer
import io.github.agaruppa.miniscrm.sync.DriveSyncScript
import io.github.agaruppa.miniscrm.ui.settings.MinisBottomSheet
import io.github.agaruppa.miniscrm.ui.settings.PickerOptionRow
import io.github.agaruppa.miniscrm.ui.settings.SectionHeader
import io.github.agaruppa.miniscrm.ui.settings.SettingsAction
import io.github.agaruppa.miniscrm.ui.settings.SettingsCategoryRow
import io.github.agaruppa.miniscrm.ui.settings.SettingsFooter
import io.github.agaruppa.miniscrm.ui.settings.SettingsSliderRow
import io.github.agaruppa.miniscrm.ui.settings.SettingsToggle
import io.github.agaruppa.miniscrm.ui.settings.SettingsTopBar
import io.github.agaruppa.miniscrm.update.FolderUpdateCandidate

private enum class CrmSettingsCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
) {
    APPEARANCE(
        title = "Оформление",
        subtitle = "Тема оформления, масштаб шрифта",
        icon = Icons.Filled.Palette,
    ),
    SYNC(
        title = "Синхронизация Drive",
        subtitle = "Общая папка Google Drive, автосинк с другим пользователем",
        icon = Icons.Filled.CloudSync,
    ),
    SECURITY(
        title = "Безопасность",
        subtitle = "Защита отпечатком пальца, скрытие фото от галереи",
        icon = Icons.Filled.Fingerprint,
    ),
    BOARD(
        title = "Online Board",
        subtitle = "Google Sheets, номер трака, утренние уведомления",
        icon = Icons.Filled.Dashboard,
    ),
    MCP(
        title = "MCP-сервер",
        subtitle = "Доступ для ИИ, порт, режим сети и токен",
        icon = Icons.Filled.Hub,
    ),
    BACKUP(
        title = "База данных и бэкап",
        subtitle = "Статистика, резервное копирование, импорт",
        icon = Icons.Filled.Backup,
    ),
    UPDATES(
        title = "Обновления",
        subtitle = "Самообновление из папки, версия приложения",
        icon = Icons.Filled.SystemUpdate,
    ),
}

private val CRM_THEME_MODES = listOf(
    "launcher" to "Как в Minis Launcher",
    "system" to "Системная",
    "light" to "Светлая",
    "dark" to "Тёмная",
)

private fun crmThemeLabel(mode: String): String =
    CRM_THEME_MODES.firstOrNull { it.first == mode }?.second ?: "Системная"

private fun bindModeLabel(mode: String): String = when (mode) {
    CrmConfig.BIND_LOCALHOST -> "Только 127.0.0.1"
    else -> "Локально + Tailscale/LAN"
}

@Composable
fun SettingsScreen(
    config: CrmConfig,
    ui: CrmUiState,
    mcpRunningPort: Int?,
    mcpRunningBindHost: String?,
    mcpLastError: String?,
    mcpSuggestedPort: Int?,
    syncInProgress: Boolean,
    canUseBiometrics: Boolean,
    hasStorageAccess: Boolean,
    onBack: () -> Unit,
    onRequestStorageAccess: () -> Unit,
    onBiometricLockChange: (Boolean) -> Unit,
    onDriveSyncEnabledChange: (Boolean) -> Unit,
    onDriveSyncModeChange: (String) -> Unit,
    onDriveSyncFolderChange: (String) -> Unit,
    onPickDriveSyncFolder: () -> Unit,
    onDriveSyncUrlChange: (String) -> Unit,
    onDriveSyncTokenChange: (String) -> Unit,
    onGenerateDriveSyncToken: () -> String,
    onDriveSyncDeviceNameChange: (String) -> Unit,
    onDriveSyncAttachmentsChange: (Boolean) -> Unit,
    onTestDriveSyncConnection: () -> Unit,
    onSyncDriveNow: () -> Unit,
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
    onToggleTabPin: (MainTab) -> Unit,
    onMoveTab: (MainTab, Int) -> Unit,
    onResetTabLayout: () -> Unit,
    onUpdatesDirChange: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: (FolderUpdateCandidate) -> Unit,
    onCopyText: (String, String) -> Unit,
) {
    var selectedCategory by rememberSaveable { mutableStateOf<CrmSettingsCategory?>(null) }
    BackHandler(enabled = selectedCategory != null) {
        selectedCategory = null
    }

    // Bottom sheets
    var showThemeSheet by remember { mutableStateOf(false) }
    var showTabOrderSheet by remember { mutableStateOf(false) }
    var showBindModeSheet by remember { mutableStateOf(false) }
    var showMcpPortSheet by remember { mutableStateOf(false) }
    var showMcpTokenSheet by remember { mutableStateOf(false) }
    var showBoardUrlSheet by remember { mutableStateOf(false) }
    var showBoardTruckSheet by remember { mutableStateOf(false) }
    var showNotifyTimeSheet by remember { mutableStateOf(false) }
    var showBackupDirSheet by remember { mutableStateOf(false) }
    var showImportFileSheet by remember { mutableStateOf(false) }
    var showImportPathSheet by remember { mutableStateOf(false) }
    var showUpdatesDirSheet by remember { mutableStateOf(false) }
    var showDriveUrlSheet by remember { mutableStateOf(false) }
    var showDriveModeSheet by remember { mutableStateOf(false) }
    var showDriveFolderSheet by remember { mutableStateOf(false) }
    var showDriveTokenSheet by remember { mutableStateOf(false) }
    var showDriveDeviceNameSheet by remember { mutableStateOf(false) }
    var showDriveScriptSheet by remember { mutableStateOf(false) }

    val reachableUrls = remember(mcpRunningPort, mcpRunningBindHost, config.mcpPort, config.bindHost) {
        CrmMcpServer.detectReachableUrls(
            port = mcpRunningPort ?: config.mcpPort,
            bindHost = mcpRunningBindHost ?: config.bindHost,
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            SettingsTopBar(
                title = selectedCategory?.title ?: "Настройки",
                onBack = {
                    if (selectedCategory != null) {
                        selectedCategory = null
                    } else {
                        onBack()
                    }
                },
                modifier = Modifier.padding(start = 12.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
            )

            AnimatedContent(
                targetState = selectedCategory,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                transitionSpec = {
                    val enteringSubScreen = initialState == null && targetState != null
                    val offsetSpec = tween<IntOffset>(durationMillis = 200)
                    val fadeSpec = tween<Float>(durationMillis = 200)
                    if (enteringSubScreen) {
                        (slideInHorizontally(offsetSpec) { it / 4 } + fadeIn(fadeSpec)) togetherWith
                            (slideOutHorizontally(offsetSpec) { -it / 4 } + fadeOut(fadeSpec))
                    } else {
                        (slideInHorizontally(offsetSpec) { -it / 4 } + fadeIn(fadeSpec)) togetherWith
                            (slideOutHorizontally(offsetSpec) { it / 4 } + fadeOut(fadeSpec))
                    }
                },
                label = "crm_settings_category",
            ) { category ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    when (category) {
                        null -> {
                            CrmSettingsCategory.entries.forEach { cat ->
                                val attention = when (cat) {
                                    CrmSettingsCategory.SYNC -> config.driveSyncEnabled && config.driveLastSyncError.isNotBlank()
                                    CrmSettingsCategory.MCP -> mcpLastError != null
                                    CrmSettingsCategory.BACKUP -> !hasStorageAccess
                                    CrmSettingsCategory.UPDATES -> ui.pendingUpdate != null
                                    else -> false
                                }
                                SettingsCategoryRow(
                                    icon = cat.icon,
                                    title = cat.title,
                                    subtitle = cat.subtitle,
                                    showAttentionDot = attention,
                                    onClick = { selectedCategory = cat },
                                )
                            }
                            SettingsFooter(
                                appName = "Minis CRM",
                                versionLabel = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                repoUrl = "https://github.com/agaruppa/minis-crm",
                            )
                        }

                        CrmSettingsCategory.APPEARANCE -> {
                            SectionHeader("Внешний вид")
                            SettingsAction(
                                title = "Тема оформления",
                                subtitle = crmThemeLabel(config.themeMode),
                                onClick = { showThemeSheet = true },
                            )
                            Spacer(Modifier.height(12.dp))
                            SectionHeader("Главный экран")
                            SettingsAction(
                                title = "Вкладки и порядок",
                                subtitle = formatTabOrderSummary(config.tabOrder, config.pinnedTabs),
                                onClick = { showTabOrderSheet = true },
                            )
                            Spacer(Modifier.height(12.dp))
                            SectionHeader("Типографика")
                            SettingsSliderRow(
                                title = "Масштаб шрифта",
                                valueLabel = "${(config.fontScale * 100).toInt()}%",
                                value = config.fontScale,
                                onValueChange = onFontScaleChange,
                                valueRange = 0.85f..1.35f,
                            )
                        }

                        CrmSettingsCategory.SYNC -> {
                            SectionHeader("Сквозная синхронизация")
                            SettingsToggle(
                                title = "Автосинхронизация Drive",
                                subtitle = "При открытии приложения и после правок (включая MCP)",
                                checked = config.driveSyncEnabled,
                                onCheckedChange = onDriveSyncEnabledChange,
                            )
                            val syncStatusSubtitle = when {
                                syncInProgress -> "Синхронизация выполняется…"
                                config.driveLastSyncError.isNotBlank() -> "Ошибка: ${config.driveLastSyncError}"
                                config.driveLastSyncAt.isNotBlank() -> "${config.driveLastSyncAt} · ${config.driveLastSyncSummary.ifBlank { "OK" }}"
                                else -> "Ещё не выполнялась"
                            }
                            SettingsAction(
                                title = "Синхронизировать сейчас",
                                subtitle = syncStatusSubtitle,
                                titleColor = if (config.driveLastSyncError.isNotBlank() && !syncInProgress) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                enabled = !syncInProgress && config.isDriveSyncConfigured,
                                onClick = onSyncDriveNow,
                            )

                            Spacer(Modifier.height(12.dp))
                            SectionHeader("Способ синхронизации")
                            SettingsAction(
                                title = "Режим",
                                subtitle = if (config.driveSyncMode == CrmConfig.SYNC_MODE_FOLDER) {
                                    "Через папку (Minis Sync / rclone)"
                                } else {
                                    "Google Apps Script (мост)"
                                },
                                onClick = { showDriveModeSheet = true },
                            )
                            if (config.driveSyncMode == CrmConfig.SYNC_MODE_FOLDER) {
                                SettingsAction(
                                    title = "Папка синхронизации",
                                    subtitle = config.driveSyncFolder.ifBlank { "Не задана" },
                                    onClick = { showDriveFolderSheet = true },
                                )
                            } else {
                                SettingsAction(
                                    title = "URL скрипта Google Drive",
                                    subtitle = config.driveSyncUrl.ifBlank { "Не задан (нажмите, чтобы вставить Web App URL)" },
                                    onClick = { showDriveUrlSheet = true },
                                )
                                SettingsAction(
                                    title = "Токен доступа (общий)",
                                    subtitle = if (config.driveSyncToken.isBlank()) {
                                        "Не задан"
                                    } else {
                                        "••••${config.driveSyncToken.takeLast(6)} (нажмите для настройки)"
                                    },
                                    onClick = { showDriveTokenSheet = true },
                                )
                            }
                            SettingsAction(
                                title = "Имя устройства",
                                subtitle = config.driveSyncDeviceName.ifBlank { "Android" },
                                onClick = { showDriveDeviceNameSheet = true },
                            )
                            SettingsToggle(
                                title = "Синхронизировать фото крыш и PDF",
                                subtitle = "Двусторонняя передача вложений в папку files/",
                                checked = config.driveSyncAttachments,
                                onCheckedChange = onDriveSyncAttachmentsChange,
                            )
                            SettingsAction(
                                title = "Проверить подключение",
                                subtitle = "Проверить доступ к папке синхронизации",
                                enabled = !ui.busy && config.isDriveSyncConfigured,
                                onClick = onTestDriveSyncConnection,
                            )

                            if (config.driveSyncMode == CrmConfig.SYNC_MODE_APPS_SCRIPT) {
                                Spacer(Modifier.height(12.dp))
                                SectionHeader("Настройка моста Google Apps Script")
                                SettingsAction(
                                    title = "Скрипт Code.gs и инструкция",
                                    subtitle = "Одноразовая настройка общей папки Drive за 2 минуты",
                                    onClick = { showDriveScriptSheet = true },
                                )
                            }
                        }

                        CrmSettingsCategory.SECURITY -> {
                            SectionHeader("Защита входа")
                            SettingsToggle(
                                title = "Вход по отпечатку пальца",
                                subtitle = if (canUseBiometrics) {
                                    "Запрашивать отпечаток при запуске и возврате. MCP-сервер для ИИ продолжает работать без ограничений."
                                } else {
                                    "На устройстве не настроен отпечаток пальца или PIN-код экрана"
                                },
                                checked = config.biometricLockEnabled,
                                onCheckedChange = onBiometricLockChange,
                            )

                            Spacer(Modifier.height(12.dp))
                            SectionHeader("Конфиденциальность файлов")
                            Text(
                                text = "Папка вложений и папка бэкапов защищены файлом .nomedia — фото крыш не попадают в общую галерею Android. При скачивании копия сохраняется в Pictures/MinisCRM, а оригинал остаётся в приложении.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }

                        CrmSettingsCategory.BOARD -> {
                            SectionHeader("Доска диспетчера (Google Sheets)")
                            SettingsAction(
                                title = "Ссылка на таблицу",
                                subtitle = config.boardUrl.ifBlank { "Не задана" },
                                onClick = { showBoardUrlSheet = true },
                            )
                            SettingsAction(
                                title = "Номер трака",
                                subtitle = config.boardTruck.ifBlank { "Не задан" },
                                onClick = { showBoardTruckSheet = true },
                            )
                            Spacer(Modifier.height(12.dp))
                            SectionHeader("Утреннее уведомление")
                            SettingsToggle(
                                title = "Проверять доску утром",
                                subtitle = "Присылать объекты для трака ${config.boardTruck}",
                                checked = config.boardNotifyEnabled,
                                onCheckedChange = { enabled ->
                                    onBoardNotifyChange(enabled, config.boardNotifyHour, config.boardNotifyMinute)
                                },
                            )
                            SettingsAction(
                                title = "Время проверки",
                                subtitle = "%02d:%02d".format(config.boardNotifyHour, config.boardNotifyMinute),
                                onClick = { showNotifyTimeSheet = true },
                            )
                            SettingsAction(
                                title = "Отправить тестовое уведомление",
                                subtitle = "Проверить доску и показать уведомление сейчас",
                                onClick = onTestBoardNotify,
                            )
                        }

                        CrmSettingsCategory.MCP -> {
                            SectionHeader("Сервер")
                            SettingsToggle(
                                title = "Включить MCP-сервер",
                                subtitle = if (mcpRunningPort != null) {
                                    "Работает на ${mcpRunningBindHost ?: config.bindHost}:$mcpRunningPort"
                                } else {
                                    "Выключен"
                                },
                                subtitleColor = if (mcpRunningPort != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                checked = config.mcpEnabled,
                                onCheckedChange = onMcpEnabledChange,
                            )
                            if (mcpLastError != null) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = mcpLastError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                        if (mcpSuggestedPort != null) {
                                            OutlinedButton(onClick = { onMcpPortChange(mcpSuggestedPort) }) {
                                                Text("Переключиться на свободный порт $mcpSuggestedPort")
                                            }
                                        }
                                    }
                                }
                            }
                            SettingsAction(
                                title = "Доступ к серверу",
                                subtitle = bindModeLabel(config.mcpBindMode),
                                onClick = { showBindModeSheet = true },
                            )
                            SettingsAction(
                                title = "Порт",
                                subtitle = config.mcpPort.toString(),
                                onClick = { showMcpPortSheet = true },
                            )
                            SettingsToggle(
                                title = "Полный доступ (чтение + запись)",
                                subtitle = "ИИ может создавать и обновлять клиентов, объекты, отчёты и бэкапы",
                                checked = config.mcpAllowWrite,
                                onCheckedChange = onMcpAllowWriteChange,
                            )

                            Spacer(Modifier.height(12.dp))
                            SectionHeader("Подключение и токен")
                            val masked = if (config.mcpToken.length < 10) {
                                config.mcpToken.ifBlank { "(создастся при запуске)" }
                            } else {
                                "${config.mcpToken.take(6)}••••${config.mcpToken.takeLast(4)}"
                            }
                            SettingsAction(
                                title = "Bearer-токен и адреса",
                                subtitle = masked,
                                onClick = { showMcpTokenSheet = true },
                            )
                            val primaryUrl = reachableUrls.firstOrNull { it.contains("100.") }
                                ?: reachableUrls.firstOrNull().orEmpty()
                            SettingsAction(
                                title = "Скопировать JSON-конфиг",
                                subtitle = primaryUrl.ifBlank { "Скопировать конфигурацию для MCP-клиента" },
                                onClick = {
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
                                },
                            )
                            SettingsAction(
                                title = "Сгенерировать новый токен",
                                subtitle = "Заменить текущий Bearer-токен",
                                onClick = onRegenerateMcpToken,
                            )
                        }

                        CrmSettingsCategory.BACKUP -> {
                            if (!hasStorageAccess) {
                                SettingsAction(
                                    title = "Выдать доступ ко всем файлам",
                                    subtitle = "Требуется для бэкапов и импорта с SD-карты",
                                    titleColor = MaterialTheme.colorScheme.error,
                                    onClick = onRequestStorageAccess,
                                )
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                            SectionHeader("Состояние базы")
                            Text(
                                text = "${ui.stats.clients} клиентов · ${ui.stats.objects} объектов · ${ui.stats.reports} отчётов · ${ui.stats.attachments} вложений",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                            if (config.lastBackupAt.isNotBlank()) {
                                Text(
                                    text = "Последний бэкап: ${config.lastBackupAt}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }

                            Spacer(Modifier.height(12.dp))
                            SectionHeader("Резервное копирование")
                            SettingsAction(
                                title = "Папка бэкапов",
                                subtitle = config.backupDir.ifBlank { "Не задана" },
                                onClick = { showBackupDirSheet = true },
                            )
                            SettingsAction(
                                title = "Сделать полный бэкап сейчас",
                                subtitle = "Сохранить JSON + SQLite + вложения files/",
                                enabled = !ui.busy,
                                onClick = onExportBackupNow,
                            )

                            Spacer(Modifier.height(12.dp))
                            SectionHeader("Импорт данных")
                            SettingsAction(
                                title = "Импорт из файла",
                                subtitle = "Выбрать crm-all.json или crm.sqlite",
                                enabled = !ui.busy,
                                onClick = { showImportFileSheet = true },
                            )
                            SettingsAction(
                                title = "Импорт по пути",
                                subtitle = "Загрузить папку или файл экспорта вместе с files/",
                                enabled = !ui.busy,
                                onClick = { showImportPathSheet = true },
                            )
                        }

                        CrmSettingsCategory.UPDATES -> {
                            SectionHeader("Самообновление из папки")
                            SettingsAction(
                                title = "Папка обновлений APK",
                                subtitle = config.updatesDir.ifBlank { "Не задана" },
                                onClick = { showUpdatesDirSheet = true },
                            )
                            SettingsAction(
                                title = "Проверить обновления",
                                subtitle = "Текущая версия: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                onClick = onCheckUpdate,
                            )
                            ui.pendingUpdate?.let { cand ->
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                                SettingsAction(
                                    title = "Установить обновление ${cand.versionName}",
                                    subtitle = "Нажмите для запуска установки APK",
                                    titleColor = MaterialTheme.colorScheme.primary,
                                    onClick = { onInstallUpdate(cand) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // --- Bottom Sheets ---

    if (showThemeSheet) {
        MinisBottomSheet(
            title = "Тема оформления",
            onDismiss = { showThemeSheet = false },
        ) {
            CRM_THEME_MODES.forEach { (id, label) ->
                PickerOptionRow(
                    title = label,
                    selected = config.themeMode == id,
                    onClick = {
                        onThemeModeChange(id)
                        showThemeSheet = false
                    },
                )
            }
        }
    }

    if (showTabOrderSheet) {
        TabOrderSheet(
            tabOrder = config.tabOrder,
            pinnedTabs = config.pinnedTabs,
            onTogglePin = onToggleTabPin,
            onMove = onMoveTab,
            onReset = onResetTabLayout,
            onDismiss = { showTabOrderSheet = false },
        )
    }

    if (showBindModeSheet) {
        MinisBottomSheet(
            title = "Доступ к MCP-серверу",
            onDismiss = { showBindModeSheet = false },
        ) {
            PickerOptionRow(
                title = "Локально + Tailscale/LAN",
                subtitle = "Доступ с этого устройства и из локальной / VPN-сети",
                selected = config.mcpBindMode == CrmConfig.BIND_ALL,
                onClick = {
                    onMcpBindModeChange(CrmConfig.BIND_ALL)
                    showBindModeSheet = false
                },
            )
            PickerOptionRow(
                title = "Только 127.0.0.1",
                subtitle = "Только локальные клиенты на этом телефоне",
                selected = config.mcpBindMode == CrmConfig.BIND_LOCALHOST,
                onClick = {
                    onMcpBindModeChange(CrmConfig.BIND_LOCALHOST)
                    showBindModeSheet = false
                },
            )
        }
    }

    if (showMcpPortSheet) {
        var portInput by remember(config.mcpPort) { mutableStateOf(config.mcpPort.toString()) }
        MinisBottomSheet(
            title = "Порт MCP-сервера",
            subtitle = "Диапазон 1024–65535",
            onDismiss = { showMcpPortSheet = false },
        ) {
            OutlinedTextField(
                value = portInput,
                onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                label = { Text("Порт") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onPickFreeMcpPort()
                        showMcpPortSheet = false
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Свободный порт") }
                Button(
                    onClick = {
                        portInput.toIntOrNull()?.takeIf { it in 1024..65535 }?.let(onMcpPortChange)
                        showMcpPortSheet = false
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Применить") }
            }
        }
    }

    if (showMcpTokenSheet) {
        var reveal by remember { mutableStateOf(false) }
        val shownToken = if (reveal || config.mcpToken.length < 10) {
            config.mcpToken.ifBlank { "(создастся при запуске)" }
        } else {
            "${config.mcpToken.take(6)}••••${config.mcpToken.takeLast(4)}"
        }
        MinisBottomSheet(
            title = "Bearer-токен и адреса",
            onDismiss = { showMcpTokenSheet = false },
        ) {
            SectionHeader("Bearer-токен")
            Text(
                text = shownToken,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { reveal = !reveal },
                    modifier = Modifier.weight(1f),
                ) { Text(if (reveal) "Скрыть" else "Показать") }
                Button(
                    onClick = {
                        onCopyText("MCP-токен", config.mcpToken)
                        showMcpTokenSheet = false
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Копировать") }
            }
            Spacer(Modifier.height(14.dp))
            SectionHeader("Адреса подключения")
            reachableUrls.forEach { url ->
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }

    if (showBoardUrlSheet) {
        var urlInput by remember(config.boardUrl) { mutableStateOf(config.boardUrl) }
        MinisBottomSheet(
            title = "Ссылка на Google Sheets",
            onDismiss = { showBoardUrlSheet = false },
        ) {
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text("URL таблицы") },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    onBoardUrlChange(urlInput)
                    showBoardUrlSheet = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Сохранить") }
        }
    }

    if (showBoardTruckSheet) {
        var truckInput by remember(config.boardTruck) { mutableStateOf(config.boardTruck) }
        MinisBottomSheet(
            title = "Номер трака",
            onDismiss = { showBoardTruckSheet = false },
        ) {
            OutlinedTextField(
                value = truckInput,
                onValueChange = { truckInput = it },
                label = { Text("Номер трака") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    onBoardTruckChange(truckInput)
                    showBoardTruckSheet = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Сохранить") }
        }
    }

    if (showNotifyTimeSheet) {
        var timeInput by remember(config.boardNotifyHour, config.boardNotifyMinute) {
            mutableStateOf("%02d:%02d".format(config.boardNotifyHour, config.boardNotifyMinute))
        }
        MinisBottomSheet(
            title = "Время проверки доски",
            subtitle = "Формат HH:MM (24-часовой)",
            onDismiss = { showNotifyTimeSheet = false },
        ) {
            OutlinedTextField(
                value = timeInput,
                onValueChange = { timeInput = it },
                label = { Text("Время (HH:MM)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    val (h, m) = parseTimeOrDefault(timeInput, config.boardNotifyHour, config.boardNotifyMinute)
                    onBoardNotifyChange(config.boardNotifyEnabled, h, m)
                    showNotifyTimeSheet = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Сохранить") }
        }
    }

    if (showBackupDirSheet) {
        var dirInput by remember(config.backupDir) { mutableStateOf(config.backupDir) }
        MinisBottomSheet(
            title = "Папка бэкапов",
            onDismiss = { showBackupDirSheet = false },
        ) {
            OutlinedTextField(
                value = dirInput,
                onValueChange = { dirInput = it },
                label = { Text("Путь к папке") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        showBackupDirSheet = false
                        onPickBackupFolder()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Выбрать папку") }
                Button(
                    onClick = {
                        onBackupDirChange(dirInput)
                        showBackupDirSheet = false
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Сохранить") }
            }
        }
    }

    if (showImportFileSheet) {
        MinisBottomSheet(
            title = "Импорт из файла",
            subtitle = "Выберите режим для crm-all.json или crm.sqlite",
            onDismiss = { showImportFileSheet = false },
        ) {
            PickerOptionRow(
                title = "Заменить все данные",
                subtitle = "Очистить текущую базу и загрузить из файла",
                selected = false,
                onClick = {
                    showImportFileSheet = false
                    onPickImportFile(true)
                },
            )
            PickerOptionRow(
                title = "Слить с текущими",
                subtitle = "Добавить и обновить записи без удаления существующих",
                selected = false,
                onClick = {
                    showImportFileSheet = false
                    onPickImportFile(false)
                },
            )
        }
    }

    if (showImportPathSheet) {
        var pathInput by remember { mutableStateOf("") }
        MinisBottomSheet(
            title = "Импорт по пути",
            subtitle = "Путь к папке экспорта или файлу (подхватит соседнюю files/)",
            onDismiss = { showImportPathSheet = false },
        ) {
            OutlinedTextField(
                value = pathInput,
                onValueChange = { pathInput = it },
                label = { Text("Путь к папке/файлу") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        if (pathInput.isNotBlank()) {
                            onImportFromPath(pathInput, false)
                            showImportPathSheet = false
                        }
                    },
                    enabled = pathInput.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text("Слить") }
                Button(
                    onClick = {
                        if (pathInput.isNotBlank()) {
                            onImportFromPath(pathInput, true)
                            showImportPathSheet = false
                        }
                    },
                    enabled = pathInput.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text("Заменить") }
            }
        }
    }

    if (showUpdatesDirSheet) {
        var dirInput by remember(config.updatesDir) { mutableStateOf(config.updatesDir) }
        MinisBottomSheet(
            title = "Папка обновлений APK",
            onDismiss = { showUpdatesDirSheet = false },
        ) {
            OutlinedTextField(
                value = dirInput,
                onValueChange = { dirInput = it },
                label = { Text("Путь к папке") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    onUpdatesDirChange(dirInput)
                    showUpdatesDirSheet = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Сохранить") }
        }
    }

    if (showDriveModeSheet) {
        MinisBottomSheet(
            title = "Способ синхронизации",
            onDismiss = { showDriveModeSheet = false },
        ) {
            PickerOptionRow(
                title = "Через папку (Minis Sync / rclone)",
                subtitle = "CRM сливает файлы в локальной папке, а Minis Sync синхронизирует её с Google Drive",
                selected = config.driveSyncMode == CrmConfig.SYNC_MODE_FOLDER,
                onClick = {
                    onDriveSyncModeChange(CrmConfig.SYNC_MODE_FOLDER)
                    showDriveModeSheet = false
                },
            )
            PickerOptionRow(
                title = "Google Apps Script (мост)",
                subtitle = "Прямой обмен по HTTPS через свой скрипт Code.gs",
                selected = config.driveSyncMode == CrmConfig.SYNC_MODE_APPS_SCRIPT,
                onClick = {
                    onDriveSyncModeChange(CrmConfig.SYNC_MODE_APPS_SCRIPT)
                    showDriveModeSheet = false
                },
            )
        }
    }

    if (showDriveFolderSheet) {
        var folderInput by remember(config.driveSyncFolder) { mutableStateOf(config.driveSyncFolder) }
        MinisBottomSheet(
            title = "Папка синхронизации CRM",
            onDismiss = { showDriveFolderSheet = false },
        ) {
            Text(
                text = "Укажите ту же папку, которая настроена в Minis Sync (по умолчанию Minis/crm-sync).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = folderInput,
                onValueChange = { folderInput = it },
                label = { Text("Путь к папке") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        showDriveFolderSheet = false
                        onPickDriveSyncFolder()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Выбрать") }
                Button(
                    onClick = {
                        onDriveSyncFolderChange(folderInput)
                        showDriveFolderSheet = false
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Сохранить") }
            }
        }
    }

    if (showDriveUrlSheet) {
        var urlInput by remember(config.driveSyncUrl) { mutableStateOf(config.driveSyncUrl) }
        MinisBottomSheet(
            title = "URL скрипта Google Drive",
            onDismiss = { showDriveUrlSheet = false },
        ) {
            Text(
                text = "Вставьте Web App URL, полученный после развёртывания Code.gs (https://script.google.com/macros/s/.../exec).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text("Web App URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    onDriveSyncUrlChange(urlInput)
                    showDriveUrlSheet = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Сохранить") }
        }
    }

    if (showDriveTokenSheet) {
        var tokenInput by remember(config.driveSyncToken) { mutableStateOf(config.driveSyncToken) }
        MinisBottomSheet(
            title = "Токен синхронизации Drive",
            onDismiss = { showDriveTokenSheet = false },
        ) {
            Text(
                text = "Одинаковый секретный токен вводится в Code.gs (SYNC_TOKEN) и на обоих телефонах.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                label = { Text("Секретный токен") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { tokenInput = onGenerateDriveSyncToken() },
                    modifier = Modifier.weight(1f),
                ) { Text("Сгенерировать") }
                OutlinedButton(
                    onClick = { onCopyText("Токен Drive", tokenInput) },
                    enabled = tokenInput.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text("Копировать") }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    onDriveSyncTokenChange(tokenInput)
                    showDriveTokenSheet = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Сохранить") }
        }
    }

    if (showDriveDeviceNameSheet) {
        var nameInput by remember(config.driveSyncDeviceName) { mutableStateOf(config.driveSyncDeviceName) }
        MinisBottomSheet(
            title = "Имя устройства",
            onDismiss = { showDriveDeviceNameSheet = false },
        ) {
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = { Text("Например: Телефон Андрея") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    onDriveSyncDeviceNameChange(nameInput)
                    showDriveDeviceNameSheet = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Сохранить") }
        }
    }

    if (showDriveScriptSheet) {
        MinisBottomSheet(
            title = "Скрипт Google Drive (Code.gs)",
            onDismiss = { showDriveScriptSheet = false },
        ) {
            Text(
                text = DriveSyncScript.SETUP_GUIDE_RU.trim(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    onCopyText("Скрипт Code.gs", DriveSyncScript.APPS_SCRIPT_SOURCE)
                    showDriveScriptSheet = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Скопировать код Code.gs") }
        }
    }
}

private fun parseTimeOrDefault(raw: String, fallbackH: Int, fallbackM: Int): Pair<Int, Int> {
    val parts = raw.trim().split(":")
    val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: fallbackH
    val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: fallbackM
    return h to m
}
