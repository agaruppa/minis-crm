package io.github.agaruppa.miniscrm

import android.app.Application
import io.github.agaruppa.miniscrm.board.BoardNotificationScheduler
import io.github.agaruppa.miniscrm.board.DispatchBoardClient
import io.github.agaruppa.miniscrm.data.AttachmentExporter
import io.github.agaruppa.miniscrm.data.CrmConfig
import io.github.agaruppa.miniscrm.data.CrmSettingsStore
import io.github.agaruppa.miniscrm.db.CrmBackupManager
import io.github.agaruppa.miniscrm.db.CrmRepository
import io.github.agaruppa.miniscrm.mcp.CrmMcpService
import io.github.agaruppa.miniscrm.sync.DriveSyncEngine
import io.github.agaruppa.miniscrm.sync.DriveSyncResult
import io.github.agaruppa.miniscrm.sync.LocalFolderSyncTransport
import io.github.agaruppa.miniscrm.theme.ThemeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class App : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var settings: CrmSettingsStore
        private set
    lateinit var themeRepository: ThemeRepository
        private set
    lateinit var repository: CrmRepository
        private set
    lateinit var backupManager: CrmBackupManager
        private set
    lateinit var boardClient: DispatchBoardClient
        private set
    lateinit var driveSyncEngine: DriveSyncEngine
        private set
    lateinit var folderSyncEngine: DriveSyncEngine
        private set

    private val _syncInProgress = MutableStateFlow(false)
    val syncInProgress: StateFlow<Boolean> = _syncInProgress.asStateFlow()

    private var autoSyncJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        settings = CrmSettingsStore(this)
        themeRepository = ThemeRepository(this, settings, appScope).apply { start() }
        repository = CrmRepository(this)
        backupManager = CrmBackupManager(this.repository)
        boardClient = DispatchBoardClient(this, repository)
        driveSyncEngine = DriveSyncEngine(repository)
        folderSyncEngine = DriveSyncEngine(repository, LocalFolderSyncTransport())

        // Защита внутренней папки вложений от медиа-сканирования Android
        AttachmentExporter.ensureNoMedia(repository.attachmentsRoot)

        appScope.launch {
            val cfg = settings.config.first()
            settings.ensureMcpToken()
            settings.ensureDriveDeviceId()
            // Защита папки бэкапов от медиа-сканирования, если она уже существует
            if (cfg.backupDir.isNotBlank()) {
                val backupDir = File(cfg.backupDir)
                if (backupDir.isDirectory) {
                    AttachmentExporter.ensureNoMedia(backupDir)
                }
            }
            if (cfg.mcpEnabled) {
                runCatching { CrmMcpService.start(this@App) }
            }
            if (cfg.boardNotifyEnabled && cfg.boardUrl.isNotBlank()) {
                runCatching {
                    BoardNotificationScheduler.scheduleNext(this@App, cfg.boardNotifyHour, cfg.boardNotifyMinute)
                }
            }
        }

        // Автосинхронизация с debounce 3.5 сек после любых локальных правок (включая правки ИИ через MCP)
        appScope.launch {
            repository.localMutationVersion.drop(1).collect {
                autoSyncJob?.cancel()
                autoSyncJob = appScope.launch {
                    delay(3_500)
                    val cfg = settings.config.first()
                    if (cfg.driveSyncEnabled && cfg.isDriveSyncConfigured) {
                        runDriveSync()
                    }
                }
            }
        }
    }

    suspend fun runDriveSync(): Result<DriveSyncResult> {
        val cfg = settings.config.first()
        if (!cfg.isDriveSyncConfigured) {
            return Result.failure(IllegalStateException("Синхронизация Drive не настроена"))
        }
        val deviceId = cfg.driveSyncDeviceId.ifBlank { settings.ensureDriveDeviceId() }
        _syncInProgress.value = true
        return try {
            val res = if (cfg.driveSyncMode == CrmConfig.SYNC_MODE_FOLDER) {
                folderSyncEngine.syncNow(
                    scriptUrl = cfg.driveSyncFolder,
                    token = "local",
                    deviceId = deviceId,
                    deviceName = cfg.driveSyncDeviceName,
                    syncAttachments = cfg.driveSyncAttachments,
                )
            } else {
                driveSyncEngine.syncNow(
                    scriptUrl = cfg.driveSyncUrl,
                    token = cfg.driveSyncToken,
                    deviceId = deviceId,
                    deviceName = cfg.driveSyncDeviceName,
                    syncAttachments = cfg.driveSyncAttachments,
                )
            }
            res.onSuccess { r ->
                settings.recordDriveSyncSuccess(r.timestamp, r.toSummaryText())
            }.onFailure { e ->
                settings.recordDriveSyncError(e.message ?: "Ошибка синхронизации")
            }
            res
        } finally {
            _syncInProgress.value = false
        }
    }
}
