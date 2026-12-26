package io.github.agaruppa.miniscrm

import android.app.Application
import io.github.agaruppa.miniscrm.board.BoardNotificationScheduler
import io.github.agaruppa.miniscrm.board.DispatchBoardClient
import io.github.agaruppa.miniscrm.data.CrmSettingsStore
import io.github.agaruppa.miniscrm.db.CrmBackupManager
import io.github.agaruppa.miniscrm.db.CrmRepository
import io.github.agaruppa.miniscrm.mcp.CrmMcpService
import io.github.agaruppa.miniscrm.theme.ThemeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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

    override fun onCreate() {
        super.onCreate()
        settings = CrmSettingsStore(this)
        themeRepository = ThemeRepository(this, settings, appScope).apply { start() }
        repository = CrmRepository(this)
        backupManager = CrmBackupManager(this.repository)
        boardClient = DispatchBoardClient(this, repository)

        appScope.launch {
            val cfg = settings.config.first()
            settings.ensureMcpToken()
            if (cfg.mcpEnabled) {
                runCatching { CrmMcpService.start(this@App) }
            }
            if (cfg.boardNotifyEnabled && cfg.boardUrl.isNotBlank()) {
                runCatching {
                    BoardNotificationScheduler.scheduleNext(this@App, cfg.boardNotifyHour, cfg.boardNotifyMinute)
                }
            }
        }
    }
}
