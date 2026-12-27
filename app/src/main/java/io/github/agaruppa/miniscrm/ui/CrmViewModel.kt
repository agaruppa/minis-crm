package io.github.agaruppa.miniscrm.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.agaruppa.miniscrm.App
import io.github.agaruppa.miniscrm.board.BoardNotificationScheduler
import io.github.agaruppa.miniscrm.board.DispatchBoardSnapshot
import io.github.agaruppa.miniscrm.data.AttachmentExporter
import io.github.agaruppa.miniscrm.data.CrmConfig
import io.github.agaruppa.miniscrm.db.ClientDetail
import io.github.agaruppa.miniscrm.db.CrmAttachment
import io.github.agaruppa.miniscrm.db.CrmBackupManager
import io.github.agaruppa.miniscrm.db.CrmClient
import io.github.agaruppa.miniscrm.db.CrmContractor
import io.github.agaruppa.miniscrm.db.CrmObject
import io.github.agaruppa.miniscrm.db.CrmReport
import io.github.agaruppa.miniscrm.db.CrmStats
import io.github.agaruppa.miniscrm.db.CrmTenant
import io.github.agaruppa.miniscrm.db.CrmWorkPlan
import io.github.agaruppa.miniscrm.db.ObjectDetail
import io.github.agaruppa.miniscrm.db.SearchHit
import io.github.agaruppa.miniscrm.mcp.CrmMcpServer
import io.github.agaruppa.miniscrm.mcp.CrmMcpService
import io.github.agaruppa.miniscrm.theme.MinisPalette
import io.github.agaruppa.miniscrm.update.FolderApkUpdater
import io.github.agaruppa.miniscrm.update.FolderUpdateCandidate
import io.github.agaruppa.miniscrm.widget.CrmSearchWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class MainTab(val label: String) {
    OBJECTS("Объекты"),
    BOARD("Доска"),
    CLIENTS("Клиенты"),
    REPORTS("Отчёты"),
    MORE("Ещё");

    companion object {
        fun fromKey(key: String): MainTab? = entries.firstOrNull { it.name == key }

        fun resolveOrder(orderKeys: List<String>, pinnedKeys: List<String>): List<MainTab> {
            val allKeys = entries.map { it.name }
            return CrmConfig.resolveEffectiveTabOrder(orderKeys, pinnedKeys, allKeys)
                .mapNotNull(::fromKey)
        }

        fun resolvePinned(pinnedKeys: List<String>): List<MainTab> {
            val allKeys = entries.map { it.name }
            return CrmConfig.normalizeTabList(pinnedKeys, allKeys)
                .mapNotNull(::fromKey)
        }
    }
}

data class CrmUiState(
    val selectedTab: MainTab = MainTab.OBJECTS,
    val query: String = "",
    val searchHits: List<SearchHit> = emptyList(),
    val stats: CrmStats = CrmStats(),
    val objects: List<CrmObject> = emptyList(),
    val clients: List<CrmClient> = emptyList(),
    val reports: List<CrmReport> = emptyList(),
    val tenants: List<CrmTenant> = emptyList(),
    val contractors: List<CrmContractor> = emptyList(),
    val workPlans: List<CrmWorkPlan> = emptyList(),
    val selectedObject: ObjectDetail? = null,
    val selectedClient: ClientDetail? = null,
    val selectedReport: CrmReport? = null,
    val selectedWorkPlan: CrmWorkPlan? = null,
    val board: DispatchBoardSnapshot? = null,
    val boardLoading: Boolean = false,
    val boardError: String? = null,
    val pendingUpdate: FolderUpdateCandidate? = null,
    val statusBanner: String? = null,
    val busy: Boolean = false,
)

class CrmViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as App
    val repo = app.repository
    private val settings = app.settings
    private val backupManager = app.backupManager
    private val boardClient = app.boardClient

    val config: StateFlow<CrmConfig> = settings.config.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CrmConfig(
            backupDir = settings.defaultBackupDir,
            updatesDir = settings.defaultUpdatesDir,
        ),
    )

    val launcherPalette: StateFlow<MinisPalette?> = app.themeRepository.launcherPalette
    val syncInProgress: StateFlow<Boolean> = app.syncInProgress
    val mcpRunningPort: StateFlow<Int?> = CrmMcpService.runningPort
    val mcpRunningBindHost: StateFlow<String?> = CrmMcpService.runningBindHost
    val mcpLastError: StateFlow<String?> = CrmMcpService.lastError
    val mcpSuggestedPort: StateFlow<Int?> = CrmMcpService.suggestedPort

    private val _ui = MutableStateFlow(CrmUiState())
    val ui: StateFlow<CrmUiState> = _ui.asStateFlow()

    private var searchJob: Job? = null
    private var tabManuallySelected = false

    init {
        viewModelScope.launch {
            val initialCfg = settings.config.first()
            if (!tabManuallySelected) {
                val firstTab = MainTab.resolveOrder(initialCfg.tabOrder, initialCfg.pinnedTabs).firstOrNull()
                if (firstTab != null) {
                    _ui.update { it.copy(selectedTab = firstTab) }
                    if (firstTab == MainTab.BOARD && _ui.value.board == null) {
                        refreshBoard()
                    }
                }
            }
        }
        viewModelScope.launch {
            repo.dataVersion.collect {
                reloadLists()
            }
        }
        viewModelScope.launch {
            val cached = boardClient.loadCached()
            if (cached != null) {
                _ui.update { it.copy(board = cached) }
            }
        }
    }

    fun selectTab(tab: MainTab) {
        tabManuallySelected = true
        _ui.update { it.copy(selectedTab = tab) }
        if (tab == MainTab.BOARD && _ui.value.board == null) {
            refreshBoard()
        }
    }

    fun toggleTabPin(tab: MainTab) {
        viewModelScope.launch {
            val cfg = settings.config.first()
            val pinned = MainTab.resolvePinned(cfg.pinnedTabs).toMutableList()
            val effective = MainTab.resolveOrder(cfg.tabOrder, cfg.pinnedTabs)
            val unpinned = effective.filterNot { it in pinned }.toMutableList()

            if (tab in pinned) {
                pinned.remove(tab)
                unpinned.add(0, tab)
            } else {
                unpinned.remove(tab)
                pinned.add(tab)
            }
            settings.setTabLayout(
                order = (pinned + unpinned).map { it.name },
                pinned = pinned.map { it.name },
            )
        }
    }

    fun moveTab(tab: MainTab, delta: Int) {
        if (delta == 0) return
        viewModelScope.launch {
            val cfg = settings.config.first()
            val pinned = MainTab.resolvePinned(cfg.pinnedTabs).toMutableList()
            val effective = MainTab.resolveOrder(cfg.tabOrder, cfg.pinnedTabs)
            val unpinned = effective.filterNot { it in pinned }.toMutableList()

            val targetList = if (tab in pinned) pinned else unpinned
            val index = targetList.indexOf(tab)
            if (index < 0) return@launch
            val newIndex = (index + delta).coerceIn(0, targetList.lastIndex)
            if (newIndex == index) return@launch
            targetList.removeAt(index)
            targetList.add(newIndex, tab)

            settings.setTabLayout(
                order = (pinned + unpinned).map { it.name },
                pinned = pinned.map { it.name },
            )
        }
    }

    fun resetTabLayout() {
        viewModelScope.launch {
            settings.resetTabLayout()
        }
    }

    fun clearBanner() {
        _ui.update { it.copy(statusBanner = null) }
    }

    fun onQueryChange(q: String) {
        _ui.update { it.copy(query = q) }
        searchJob?.cancel()
        if (q.isBlank()) {
            _ui.update { it.copy(searchHits = emptyList()) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(140)
            val hits = repo.search(q, limit = 40)
            _ui.update { it.copy(searchHits = hits) }
        }
    }

    fun submitSearch(q: String) {
        viewModelScope.launch {
            settings.pushRecentQuery(q)
            val hits = repo.search(q, limit = 50)
            _ui.update { it.copy(query = q, searchHits = hits) }
        }
    }

    fun reloadLists() {
        viewModelScope.launch {
            val stats = repo.getStats()
            val objects = repo.listObjects()
            val clients = repo.listClients()
            val reports = repo.listReports()
            val tenants = repo.listTenants()
            val contractors = repo.listContractors()
            val workPlans = repo.listWorkPlans()

            val curObjId = _ui.value.selectedObject?.obj?.id
            val curClientId = _ui.value.selectedClient?.client?.id
            val curReportId = _ui.value.selectedReport?.id
            val curPlanId = _ui.value.selectedWorkPlan?.id

            val refreshedObj = curObjId?.let { repo.getObjectDetail(it) }
            val refreshedClient = curClientId?.let { repo.getClientDetail(it) }
            val refreshedReport = curReportId?.let { repo.getReport(it) }
            val refreshedPlan = curPlanId?.let { repo.getWorkPlan(it) }
            val refreshedHits = _ui.value.query.takeIf { it.isNotBlank() }?.let { repo.search(it, limit = 40) } ?: emptyList()

            _ui.update {
                it.copy(
                    stats = stats,
                    objects = objects,
                    clients = clients,
                    reports = reports,
                    tenants = tenants,
                    contractors = contractors,
                    workPlans = workPlans,
                    selectedObject = refreshedObj,
                    selectedClient = refreshedClient,
                    selectedReport = refreshedReport,
                    selectedWorkPlan = refreshedPlan,
                    searchHits = refreshedHits,
                )
            }
            runCatching { CrmSearchWidgetProvider.updateAll(app, stats.objects) }
        }
    }

    // ---------- NAVIGATION ----------

    fun openObject(id: Long) {
        viewModelScope.launch {
            val detail = repo.getObjectDetail(id) ?: return@launch
            _ui.update { it.copy(selectedObject = detail, selectedClient = null, selectedReport = null, selectedWorkPlan = null) }
        }
    }

    fun openClient(id: Long) {
        viewModelScope.launch {
            val detail = repo.getClientDetail(id) ?: return@launch
            _ui.update { it.copy(selectedClient = detail, selectedObject = null, selectedReport = null, selectedWorkPlan = null) }
        }
    }

    fun openReport(id: Long) {
        viewModelScope.launch {
            val r = repo.getReport(id) ?: return@launch
            _ui.update { it.copy(selectedReport = r) }
        }
    }

    fun openWorkPlan(id: Long) {
        viewModelScope.launch {
            val w = repo.getWorkPlan(id) ?: return@launch
            _ui.update { it.copy(selectedWorkPlan = w) }
        }
    }

    fun closeDetailStep(): Boolean {
        val cur = _ui.value
        return when {
            cur.selectedReport != null -> {
                _ui.update { it.copy(selectedReport = null) }
                true
            }
            cur.selectedWorkPlan != null -> {
                _ui.update { it.copy(selectedWorkPlan = null) }
                true
            }
            cur.selectedObject != null -> {
                _ui.update { it.copy(selectedObject = null) }
                true
            }
            cur.selectedClient != null -> {
                _ui.update { it.copy(selectedClient = null) }
                true
            }
            else -> false
        }
    }

    // ---------- CRUD ----------

    fun saveClient(client: CrmClient, onDone: ((CrmClient) -> Unit)? = null) {
        viewModelScope.launch {
            runCatching { repo.upsertClient(client) }
                .onSuccess { saved ->
                    _ui.update { it.copy(statusBanner = "Клиент сохранён: ${saved.name}") }
                    onDone?.invoke(saved)
                }
                .onFailure { e -> _ui.update { it.copy(statusBanner = "Ошибка: ${e.message}") } }
        }
    }

    fun deleteClient(id: Long) {
        viewModelScope.launch {
            repo.deleteClient(id)
            _ui.update { it.copy(selectedClient = null, statusBanner = "Клиент удалён") }
        }
    }

    fun saveObject(obj: CrmObject, onDone: ((CrmObject) -> Unit)? = null) {
        viewModelScope.launch {
            runCatching { repo.upsertObject(obj) }
                .onSuccess { saved ->
                    _ui.update { it.copy(statusBanner = "Объект сохранён: ${saved.name}") }
                    onDone?.invoke(saved)
                }
                .onFailure { e -> _ui.update { it.copy(statusBanner = "Ошибка: ${e.message}") } }
        }
    }

    fun deleteObject(id: Long) {
        viewModelScope.launch {
            repo.deleteObject(id)
            _ui.update { it.copy(selectedObject = null, statusBanner = "Объект удалён") }
        }
    }

    fun saveReport(report: CrmReport) {
        viewModelScope.launch {
            runCatching { repo.upsertReport(report, updateObjectLastVisit = true) }
                .onSuccess { saved ->
                    _ui.update { it.copy(statusBanner = "Отчёт сохранён: ${saved.displayTitle}") }
                }
                .onFailure { e -> _ui.update { it.copy(statusBanner = "Ошибка: ${e.message}") } }
        }
    }

    fun deleteReport(id: Long) {
        viewModelScope.launch {
            repo.deleteReport(id)
            _ui.update { it.copy(selectedReport = null, statusBanner = "Отчёт удалён") }
        }
    }

    fun saveTenant(tenant: CrmTenant) {
        viewModelScope.launch {
            runCatching { repo.upsertTenant(tenant) }
                .onSuccess { _ui.update { it.copy(statusBanner = "Арендатор сохранён") } }
                .onFailure { e -> _ui.update { it.copy(statusBanner = "Ошибка: ${e.message}") } }
        }
    }

    fun deleteTenant(id: Long) {
        viewModelScope.launch {
            repo.deleteTenant(id)
            _ui.update { it.copy(statusBanner = "Арендатор удалён") }
        }
    }

    fun saveContractor(contractor: CrmContractor) {
        viewModelScope.launch {
            runCatching { repo.upsertContractor(contractor) }
                .onSuccess { _ui.update { it.copy(statusBanner = "Подрядчик сохранён") } }
                .onFailure { e -> _ui.update { it.copy(statusBanner = "Ошибка: ${e.message}") } }
        }
    }

    fun deleteContractor(id: Long) {
        viewModelScope.launch {
            repo.deleteContractor(id)
            _ui.update { it.copy(statusBanner = "Подрядчик удалён") }
        }
    }

    fun saveWorkPlan(plan: CrmWorkPlan) {
        viewModelScope.launch {
            runCatching { repo.upsertWorkPlan(plan) }
                .onSuccess { _ui.update { it.copy(statusBanner = "План работ сохранён") } }
                .onFailure { e -> _ui.update { it.copy(statusBanner = "Ошибка: ${e.message}") } }
        }
    }

    fun deleteWorkPlan(id: Long) {
        viewModelScope.launch {
            repo.deleteWorkPlan(id)
            _ui.update { it.copy(selectedWorkPlan = null, statusBanner = "План работ удалён") }
        }
    }

    fun attachFileToObject(objectId: Long, objectName: String, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val fileName = resolveFileName(uri) ?: "attachment_${System.currentTimeMillis()}"
                    val safeObjDir = objectName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "object_$objectId" }
                    val relPath = "Objects/$safeObjDir/$fileName"
                    val target = File(repo.attachmentsRoot, relPath)
                    target.parentFile?.mkdirs()
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Не удалось прочитать файл")
                    val mime = app.contentResolver.getType(uri) ?: CrmBackupManager.guessMimeType(fileName)
                    repo.addAttachment(
                        CrmAttachment(
                            objectId = objectId,
                            objectName = objectName,
                            fileName = fileName,
                            relativePath = relPath,
                            mimeType = mime,
                            sizeBytes = target.length(),
                        ),
                    )
                }
            }.onSuccess {
                _ui.update { it.copy(statusBanner = "Вложение добавлено: ${it.selectedObject?.obj?.name ?: ""}") }
            }.onFailure { e ->
                _ui.update { it.copy(statusBanner = "Ошибка вложения: ${e.message}") }
            }
        }
    }

    fun deleteAttachment(id: Long) {
        viewModelScope.launch {
            repo.deleteAttachment(id, deleteFile = true)
            _ui.update { it.copy(statusBanner = "Вложение удалено") }
        }
    }

    fun downloadAttachment(att: CrmAttachment) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val src = repo.resolveAttachmentFile(att)
                    AttachmentExporter.exportCopyToDevice(
                        context = app,
                        sourceFile = src,
                        fileName = att.fileName,
                        mimeType = att.mimeType,
                        isImage = att.isImage,
                    )
                }
            }.onSuccess { savedPath ->
                _ui.update { it.copy(statusBanner = "Копия сохранена: $savedPath (оригинал остался в CRM)") }
            }.onFailure { e ->
                _ui.update { it.copy(statusBanner = "Ошибка скачивания: ${e.message}") }
            }
        }
    }

    private fun resolveFileName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    // ---------- ONLINE BOARD ----------

    fun refreshBoard(showNotification: Boolean = false) {
        viewModelScope.launch {
            val cfg = settings.config.first()
            _ui.update { it.copy(boardLoading = true, boardError = null) }
            boardClient.fetchAndMatch(cfg.boardUrl, cfg.boardTruck)
                .onSuccess { snap ->
                    _ui.update { it.copy(board = snap, boardLoading = false, boardError = null) }
                    if (showNotification) {
                        BoardNotificationScheduler.showBoardNotification(app, snap)
                        _ui.update { it.copy(statusBanner = "Уведомление отправлено") }
                    }
                }
                .onFailure { err ->
                    _ui.update { it.copy(boardLoading = false, boardError = err.message ?: "Ошибка загрузки доски") }
                }
        }
    }

    fun setBoardUrl(url: String) {
        viewModelScope.launch { settings.setBoardUrl(url) }
    }

    fun setBoardTruck(truck: String) {
        viewModelScope.launch { settings.setBoardTruck(truck) }
    }

    fun setBoardNotify(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch {
            settings.setBoardNotify(enabled, hour, minute)
            if (enabled) {
                BoardNotificationScheduler.scheduleNext(app, hour, minute)
            } else {
                BoardNotificationScheduler.cancel(app)
            }
        }
    }

    // ---------- BACKUP / IMPORT ----------

    fun exportBackupNow() {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            val cfg = settings.config.first()
            runCatching { backupManager.exportBackup(cfg.backupDir) }
                .onSuccess { summary ->
                    settings.setLastBackupAt(summary.timestamp)
                    _ui.update {
                        it.copy(
                            busy = false,
                            statusBanner = "Бэкап сохранён: ${summary.dirPath} (файлов: ${summary.filesCopied})",
                        )
                    }
                }
                .onFailure { e ->
                    _ui.update { it.copy(busy = false, statusBanner = "Ошибка бэкапа: ${e.message}") }
                }
        }
    }

    fun importFromUri(uri: Uri, replaceAll: Boolean) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val name = resolveFileName(uri) ?: "import.json"
                    val tempFile = File(app.cacheDir, "import_${System.currentTimeMillis()}_$name")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        tempFile.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("Не удалось открыть выбранный файл")
                    try {
                        if (name.endsWith(".sqlite", true) || name.endsWith(".db", true)) {
                            backupManager.importFromSqliteFile(tempFile, replaceAll)
                        } else {
                            backupManager.importFromJsonFile(tempFile, replaceAll)
                        }
                    } finally {
                        tempFile.delete()
                    }
                }
            }.onSuccess { sum ->
                _ui.update {
                    it.copy(
                        busy = false,
                        statusBanner = "Импортировано: ${sum.clients} кл., ${sum.objects} объ., ${sum.reports} отч.",
                    )
                }
            }.onFailure { e ->
                _ui.update { it.copy(busy = false, statusBanner = "Ошибка импорта: ${e.message}") }
            }
        }
    }

    fun importFromPath(path: String, replaceAll: Boolean) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            runCatching {
                val f = File(path.trim())
                val target = when {
                    f.isFile -> f
                    f.isDirectory && File(f, "crm-all.json").isFile -> File(f, "crm-all.json")
                    f.isDirectory && File(f, "crm.sqlite").isFile -> File(f, "crm.sqlite")
                    else -> error("Не найден crm-all.json или crm.sqlite по пути $path")
                }
                if (target.name.endsWith(".sqlite", true) || target.name.endsWith(".db", true)) {
                    backupManager.importFromSqliteFile(target, replaceAll)
                } else {
                    backupManager.importFromJsonFile(target, replaceAll)
                }
            }.onSuccess { sum ->
                _ui.update {
                    it.copy(
                        busy = false,
                        statusBanner = "Импорт завершён: ${sum.clients} кл., ${sum.objects} объ., ${sum.reports} отч., ${sum.filesCopied} файлов",
                    )
                }
            }.onFailure { e ->
                _ui.update { it.copy(busy = false, statusBanner = "Ошибка импорта: ${e.message}") }
            }
        }
    }

    // ---------- SETTINGS & MCP ----------

    fun setBackupDir(path: String) {
        viewModelScope.launch { settings.setBackupDir(path) }
    }

    fun setUpdatesDir(path: String) {
        viewModelScope.launch { settings.setUpdatesDir(path) }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    fun setFontScale(scale: Float) {
        viewModelScope.launch { settings.setFontScale(scale) }
    }

    fun setMcpEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settings.setMcpEnabled(enabled)
            if (enabled) {
                settings.ensureMcpToken()
                CrmMcpService.start(app)
            } else {
                CrmMcpService.stop(app)
            }
        }
    }

    fun setMcpPort(port: Int) {
        viewModelScope.launch {
            settings.setMcpPort(port)
            if (settings.config.first().mcpEnabled) {
                CrmMcpService.start(app)
            }
        }
    }

    fun pickFreeMcpPort() {
        viewModelScope.launch {
            val cfg = settings.config.first()
            val free = withContext(Dispatchers.IO) {
                CrmMcpServer.findFreePort(cfg.mcpPort + 1, cfg.bindHost)
            }
            settings.setMcpPort(free)
            if (cfg.mcpEnabled) {
                CrmMcpService.start(app)
            }
            _ui.update { it.copy(statusBanner = "Выбран свободный порт: $free") }
        }
    }

    fun setMcpBindMode(mode: String) {
        viewModelScope.launch {
            settings.setMcpBindMode(mode)
            if (settings.config.first().mcpEnabled) {
                CrmMcpService.start(app)
            }
        }
    }

    fun setMcpAllowWrite(allow: Boolean) {
        viewModelScope.launch { settings.setMcpAllowWrite(allow) }
    }

    fun regenerateMcpToken() {
        viewModelScope.launch {
            settings.regenerateMcpToken()
            if (settings.config.first().mcpEnabled) {
                CrmMcpService.start(app)
            }
            _ui.update { it.copy(statusBanner = "Токен MCP обновлён") }
        }
    }

    fun checkFolderUpdate(updatesDir: String, silent: Boolean = true) {
        viewModelScope.launch {
            val cand = FolderApkUpdater.findUpdate(app, updatesDir)
            _ui.update {
                it.copy(
                    pendingUpdate = cand,
                    statusBanner = if (!silent && cand == null) "Обновлений в папке не найдено" else it.statusBanner,
                )
            }
        }
    }

    // ---------- SECURITY & DRIVE SYNC ----------

    fun setBiometricLockEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setBiometricLockEnabled(enabled) }
    }

    fun setDriveSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settings.setDriveSyncEnabled(enabled)
            if (enabled) {
                val cfg = settings.config.first()
                if (cfg.isDriveSyncConfigured) {
                    syncDriveNow(silent = true)
                }
            }
        }
    }

    fun setDriveSyncUrl(url: String) {
        viewModelScope.launch { settings.setDriveSyncUrl(url) }
    }

    fun setDriveSyncMode(mode: String) {
        viewModelScope.launch { settings.setDriveSyncMode(mode) }
    }

    fun setDriveSyncFolder(path: String) {
        viewModelScope.launch { settings.setDriveSyncFolder(path) }
    }

    fun setDriveSyncToken(token: String) {
        viewModelScope.launch { settings.setDriveSyncToken(token) }
    }

    fun generateDriveSyncToken(): String = settings.generateSyncToken()

    fun setDriveSyncDeviceName(name: String) {
        viewModelScope.launch { settings.setDriveSyncDeviceName(name) }
    }

    fun setDriveSyncAttachments(enabled: Boolean) {
        viewModelScope.launch { settings.setDriveSyncAttachments(enabled) }
    }

    fun testDriveSyncConnection() {
        viewModelScope.launch {
            val cfg = settings.config.first()
            _ui.update { it.copy(busy = true) }
            val result = if (cfg.driveSyncMode == CrmConfig.SYNC_MODE_FOLDER) {
                app.folderSyncEngine.testConnection(cfg.driveSyncFolder, "local")
            } else {
                app.driveSyncEngine.testConnection(cfg.driveSyncUrl, cfg.driveSyncToken)
            }
            result
                .onSuccess { folderName ->
                    _ui.update {
                        it.copy(
                            busy = false,
                            statusBanner = "Подключено к папке синхронизации: $folderName",
                        )
                    }
                }
                .onFailure { e ->
                    _ui.update {
                        it.copy(
                            busy = false,
                            statusBanner = "Ошибка подключения: ${e.message}",
                        )
                    }
                }
        }
    }

    fun syncDriveNow(silent: Boolean = false) {
        viewModelScope.launch {
            val cfg = settings.config.first()
            if (!cfg.isDriveSyncConfigured) {
                if (!silent) {
                    _ui.update { it.copy(statusBanner = "Сначала укажите URL скрипта и токен в настройках Drive") }
                }
                return@launch
            }
            app.runDriveSync()
                .onSuccess { res ->
                    if (!silent || res.recordsUpserted > 0 || res.recordsDeleted > 0 || res.filesDownloaded > 0) {
                        _ui.update { it.copy(statusBanner = "Drive синхронизирован: ${res.toSummaryText()}") }
                    }
                }
                .onFailure { e ->
                    if (!silent) {
                        _ui.update { it.copy(statusBanner = "Ошибка синхронизации Drive: ${e.message}") }
                    }
                }
        }
    }
}
