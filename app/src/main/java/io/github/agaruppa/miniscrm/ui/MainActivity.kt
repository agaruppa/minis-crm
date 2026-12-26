package io.github.agaruppa.miniscrm.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.miniscrm.board.BoardNotificationScheduler
import io.github.agaruppa.miniscrm.db.CrmClient
import io.github.agaruppa.miniscrm.db.CrmContractor
import io.github.agaruppa.miniscrm.db.CrmObject
import io.github.agaruppa.miniscrm.db.CrmReport
import io.github.agaruppa.miniscrm.db.CrmTenant
import io.github.agaruppa.miniscrm.db.CrmWorkPlan
import io.github.agaruppa.miniscrm.theme.ThemeRules
import io.github.agaruppa.miniscrm.ui.theme.MinisCrmTheme
import io.github.agaruppa.miniscrm.update.FolderApkUpdater
import io.github.agaruppa.miniscrm.widget.CrmSearchWidgetProvider
import java.io.File

class MainActivity : ComponentActivity() {

    private val vm: CrmViewModel by viewModels()
    private val focusSearchTrigger = mutableIntStateOf(0)
    private var pendingFolderTarget: ((String) -> Unit)? = null
    private var pendingImportReplace: Boolean = true
    private var pendingAttachmentTarget: Pair<Long, String>? = null

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val path = uri?.let { treeUriToFilePath(it) } ?: return@registerForActivityResult
        pendingFolderTarget?.invoke(path)
        pendingFolderTarget = null
    }

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            vm.importFromUri(uri, pendingImportReplace)
        }
    }

    private val attachmentPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pendingAttachmentTarget ?: return@registerForActivityResult
        pendingAttachmentTarget = null
        if (uri != null) {
            vm.attachFileToObject(target.first, target.second, uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntentAction(intent)

        setContent {
            val cfg by vm.config.collectAsStateWithLifecycle()
            val ui by vm.ui.collectAsStateWithLifecycle()
            val launcherPalette by vm.launcherPalette.collectAsStateWithLifecycle()
            val mcpRunningPort by vm.mcpRunningPort.collectAsStateWithLifecycle()
            val mcpRunningBindHost by vm.mcpRunningBindHost.collectAsStateWithLifecycle()
            val mcpLastError by vm.mcpLastError.collectAsStateWithLifecycle()
            val mcpSuggestedPort by vm.mcpSuggestedPort.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val resolvedPalette = remember(cfg.themeMode, launcherPalette, systemDark) {
                ThemeRules.resolve(cfg.themeMode, launcherPalette, systemDark)
            }

            var showSettings by remember { mutableStateOf(false) }
            var activeEditor by remember { mutableStateOf<ActiveEditor?>(null) }
            var hasStorageAccess by remember { mutableStateOf(checkAllFilesAccess()) }

            LaunchedEffect(Unit) {
                vm.checkFolderUpdate(cfg.updatesDir, silent = true)
            }

            BackHandler(
                enabled = showSettings ||
                    ui.selectedReport != null ||
                    ui.selectedWorkPlan != null ||
                    ui.selectedObject != null ||
                    ui.selectedClient != null,
            ) {
                if (showSettings) {
                    showSettings = false
                } else {
                    vm.closeDetailStep()
                }
            }

            MinisCrmTheme(
                palette = resolvedPalette,
                textScalePercent = (cfg.fontScale * 100).toInt().coerceIn(85, 135),
            ) {
                activeEditor?.let { editor ->
                    EntityEditorDialog(
                        editor = editor,
                        onDismiss = { activeEditor = null },
                        onSaveClient = { vm.saveClient(it) },
                        onSaveObject = { vm.saveObject(it) },
                        onSaveReport = { vm.saveReport(it) },
                        onSaveTenant = { vm.saveTenant(it) },
                        onSaveContractor = { vm.saveContractor(it) },
                        onSaveWorkPlan = { vm.saveWorkPlan(it) },
                    )
                }

                when {
                    showSettings -> SettingsScreen(
                        config = cfg,
                        ui = ui,
                        mcpRunningPort = mcpRunningPort,
                        mcpRunningBindHost = mcpRunningBindHost,
                        mcpLastError = mcpLastError,
                        mcpSuggestedPort = mcpSuggestedPort,
                        hasStorageAccess = hasStorageAccess,
                        onBack = { showSettings = false },
                        onRequestStorageAccess = { requestAllFilesAccess() },
                        onMcpEnabledChange = vm::setMcpEnabled,
                        onMcpPortChange = vm::setMcpPort,
                        onPickFreeMcpPort = vm::pickFreeMcpPort,
                        onMcpBindModeChange = vm::setMcpBindMode,
                        onMcpAllowWriteChange = vm::setMcpAllowWrite,
                        onRegenerateMcpToken = vm::regenerateMcpToken,
                        onBoardUrlChange = vm::setBoardUrl,
                        onBoardTruckChange = vm::setBoardTruck,
                        onBoardNotifyChange = vm::setBoardNotify,
                        onTestBoardNotify = { vm.refreshBoard(showNotification = true) },
                        onBackupDirChange = vm::setBackupDir,
                        onPickBackupFolder = { pickFolder(vm::setBackupDir) },
                        onExportBackupNow = vm::exportBackupNow,
                        onPickImportFile = { replace ->
                            pendingImportReplace = replace
                            importPicker.launch(arrayOf("*/*"))
                        },
                        onImportFromPath = vm::importFromPath,
                        onThemeModeChange = vm::setThemeMode,
                        onFontScaleChange = vm::setFontScale,
                        onUpdatesDirChange = vm::setUpdatesDir,
                        onCheckUpdate = { vm.checkFolderUpdate(cfg.updatesDir, silent = false) },
                        onInstallUpdate = { cand -> installApk(cand.file) },
                        onCopyText = ::copyToClipboard,
                    )

                    ui.selectedReport != null -> ReportDetailScreen(
                        report = ui.selectedReport!!,
                        onBack = { vm.closeDetailStep() },
                        onEdit = { activeEditor = ActiveEditor.Report(it) },
                        onDelete = vm::deleteReport,
                    )

                    ui.selectedWorkPlan != null -> WorkPlanDetailScreen(
                        plan = ui.selectedWorkPlan!!,
                        onBack = { vm.closeDetailStep() },
                        onEdit = { activeEditor = ActiveEditor.WorkPlan(it) },
                        onDelete = vm::deleteWorkPlan,
                    )

                    ui.selectedObject != null -> ObjectDetailScreen(
                        detail = ui.selectedObject!!,
                        resolveFile = vm.repo::resolveAttachmentFile,
                        onBack = { vm.closeDetailStep() },
                        onEditObject = { activeEditor = ActiveEditor.Object(it) },
                        onDeleteObject = vm::deleteObject,
                        onOpenClient = vm::openClient,
                        onOpenReport = vm::openReport,
                        onNewReport = { objId, objName ->
                            activeEditor = ActiveEditor.Report(CrmReport(objectId = objId, objectName = objName))
                        },
                        onOpenWorkPlan = vm::openWorkPlan,
                        onNewWorkPlan = { objId, objName ->
                            activeEditor = ActiveEditor.WorkPlan(CrmWorkPlan(objectId = objId, objectName = objName))
                        },
                        onNewTenant = { objId, objName ->
                            activeEditor = ActiveEditor.Tenant(CrmTenant(objectId = objId, buildingName = objName))
                        },
                        onNewContractor = { objId, objName ->
                            activeEditor = ActiveEditor.Contractor(CrmContractor(company = "", objectId = objId, buildingName = objName))
                        },
                        onAddAttachment = { objId, objName ->
                            pendingAttachmentTarget = objId to objName
                            attachmentPicker.launch(arrayOf("image/*", "application/pdf", "*/*"))
                        },
                        onDeleteAttachment = vm::deleteAttachment,
                        onOpenExternalFile = ::openExternalFile,
                        onCallPhone = ::dialPhone,
                        onOpenMaps = ::openMaps,
                        onCopyText = ::copyToClipboard,
                    )

                    ui.selectedClient != null -> ClientDetailScreen(
                        detail = ui.selectedClient!!,
                        onBack = { vm.closeDetailStep() },
                        onEditClient = { activeEditor = ActiveEditor.Client(it) },
                        onDeleteClient = vm::deleteClient,
                        onOpenObject = vm::openObject,
                        onNewObjectForClient = { cid, cname ->
                            activeEditor = ActiveEditor.Object(CrmObject(name = "", clientId = cid, ownerName = cname))
                        },
                        onOpenReport = vm::openReport,
                        onCallPhone = ::dialPhone,
                        onOpenMaps = ::openMaps,
                    )

                    else -> HomeScreen(
                        config = cfg,
                        ui = ui,
                        mcpRunningPort = mcpRunningPort,
                        focusTrigger = focusSearchTrigger.intValue,
                        onQueryChange = vm::onQueryChange,
                        onSubmitSearch = vm::submitSearch,
                        onSelectTab = vm::selectTab,
                        onOpenObject = vm::openObject,
                        onOpenClient = vm::openClient,
                        onOpenReport = vm::openReport,
                        onOpenWorkPlan = vm::openWorkPlan,
                        onOpenSettings = {
                            hasStorageAccess = checkAllFilesAccess()
                            showSettings = true
                        },
                        onRefreshBoard = { vm.refreshBoard(showNotification = false) },
                        onNewObject = { preName, preAddr ->
                            activeEditor = ActiveEditor.Object(CrmObject(name = preName, address = preAddr))
                        },
                        onNewClient = {
                            activeEditor = ActiveEditor.Client(CrmClient(name = ""))
                        },
                        onNewReport = { objId, objName, ref ->
                            activeEditor = ActiveEditor.Report(CrmReport(objectId = objId, objectName = objName, ref = ref))
                        },
                        onNewWorkPlan = { objId, objName, wo ->
                            activeEditor = ActiveEditor.WorkPlan(CrmWorkPlan(objectId = objId, objectName = objName, workOrder = wo))
                        },
                        onClearBanner = vm::clearBanner,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentAction(intent)
    }

    private fun handleIntentAction(intent: Intent?) {
        when (intent?.action) {
            CrmSearchWidgetProvider.ACTION_QUICK_SEARCH -> focusSearchTrigger.intValue++
            BoardNotificationScheduler.ACTION_OPEN_BOARD -> {
                vm.selectTab(MainTab.BOARD)
                vm.refreshBoard(showNotification = false)
            }
        }
    }

    private fun dialPhone(phone: String) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phone)}"))
        runCatching { startActivity(intent) }
    }

    private fun openMaps(address: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(address)}"))
        runCatching { startActivity(intent) }
    }

    private fun openExternalFile(file: File, mime: String) {
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, "Нет приложения для открытия ${file.name}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, "$label скопирован", Toast.LENGTH_SHORT).show()
    }

    private fun pickFolder(onPicked: (String) -> Unit) {
        pendingFolderTarget = onPicked
        folderPicker.launch(null)
    }

    private fun treeUriToFilePath(treeUri: Uri): String? {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val parts = docId.split(":", limit = 2)
        if (parts.isEmpty()) return null
        val volume = parts[0]
        val rel = parts.getOrNull(1)?.trimStart('/') ?: ""
        return when {
            volume.equals("primary", ignoreCase = true) -> {
                val base = Environment.getExternalStorageDirectory().absolutePath
                if (rel.isEmpty()) base else "$base/$rel"
            }
            volume.equals("home", ignoreCase = true) -> {
                val base = File(Environment.getExternalStorageDirectory(), "Documents").absolutePath
                if (rel.isEmpty()) base else "$base/$rel"
            }
            else -> if (rel.isEmpty()) "/storage/$volume" else "/storage/$volume/$rel"
        }
    }

    private fun checkAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

    private fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:$packageName"),
            )
            runCatching { startActivity(intent) }.onFailure {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }

    private fun installApk(apkFile: File) {
        if (!FolderApkUpdater.canInstallPackages(this)) {
            FolderApkUpdater.openInstallPermissionSettings(this)
            return
        }
        FolderApkUpdater.launchInstall(this, apkFile)
    }
}
