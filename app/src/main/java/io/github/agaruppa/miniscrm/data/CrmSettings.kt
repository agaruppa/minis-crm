package io.github.agaruppa.miniscrm.data

import android.content.Context
import android.os.Build
import android.os.Environment
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.agaruppa.miniscrm.theme.MinisPalette
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.security.SecureRandom

private val Context.crmDataStore by preferencesDataStore(name = "minis_crm_settings")

data class CrmConfig(
    val backupDir: String,
    val updatesDir: String,
    val themeMode: String = "launcher",
    val cachedLauncherPalette: String = "",
    val fontScale: Float = 1.0f,
    val tabOrder: List<String> = DEFAULT_TAB_ORDER,
    val pinnedTabs: List<String> = emptyList(),
    val mcpEnabled: Boolean = false,
    val mcpPort: Int = DEFAULT_MCP_PORT,
    val mcpBindMode: String = BIND_ALL, // "all" (0.0.0.0: localhost + Tailscale/LAN) | "localhost" (127.0.0.1)
    val mcpAllowWrite: Boolean = true,
    val mcpToken: String = "",
    val lastBackupAt: String = "",
    val recentQueries: List<String> = emptyList(),
    val boardUrl: String = "",
    val boardTruck: String = "",
    val boardNotifyEnabled: Boolean = false,
    val boardNotifyHour: Int = 6,
    val boardNotifyMinute: Int = 30,
    val biometricLockEnabled: Boolean = false,
    val driveSyncEnabled: Boolean = false,
    val driveSyncMode: String = SYNC_MODE_FOLDER, // "folder" (Minis Sync / rclone) | "apps_script"
    val driveSyncFolder: String = "",
    val driveSyncUrl: String = "",
    val driveSyncToken: String = "",
    val driveSyncDeviceId: String = "",
    val driveSyncDeviceName: String = "",
    val driveSyncAttachments: Boolean = true,
    val driveLastSyncAt: String = "",
    val driveLastSyncSummary: String = "",
    val driveLastSyncError: String = "",
) {
    val bindHost: String
        get() = if (mcpBindMode == BIND_LOCALHOST) "127.0.0.1" else "0.0.0.0"

    val isDriveSyncConfigured: Boolean
        get() = if (driveSyncMode == SYNC_MODE_FOLDER) {
            driveSyncFolder.isNotBlank()
        } else {
            driveSyncUrl.isNotBlank() && driveSyncToken.isNotBlank()
        }

    companion object {
        const val DEFAULT_MCP_PORT = 8797
        const val BIND_ALL = "all"
        const val BIND_LOCALHOST = "localhost"
        const val SYNC_MODE_FOLDER = "folder"
        const val SYNC_MODE_APPS_SCRIPT = "apps_script"
        val DEFAULT_TAB_ORDER: List<String> = listOf("OBJECTS", "BOARD", "CLIENTS", "REPORTS", "MORE")

        fun normalizeTabList(raw: List<String>, validKeys: List<String> = DEFAULT_TAB_ORDER): List<String> {
            val validSet = validKeys.toSet()
            return raw.map { it.trim() }.filter { it in validSet }.distinct()
        }

        fun resolveEffectiveTabOrder(
            order: List<String>,
            pinned: List<String>,
            validKeys: List<String> = DEFAULT_TAB_ORDER,
        ): List<String> {
            val cleanPinned = normalizeTabList(pinned, validKeys)
            val pinnedSet = cleanPinned.toSet()
            val cleanOrder = normalizeTabList(order, validKeys)
            val orderedUnpinned = cleanOrder.filterNot { it in pinnedSet }
            val seen = pinnedSet + orderedUnpinned.toSet()
            val remaining = validKeys.filterNot { it in seen }
            return cleanPinned + orderedUnpinned + remaining
        }
    }
}

class CrmSettingsStore(private val context: Context) {

    private object Keys {
        val BACKUP_DIR = stringPreferencesKey("backup_dir")
        val UPDATES_DIR = stringPreferencesKey("updates_dir")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LAUNCHER_PALETTE = stringPreferencesKey("launcher_palette")
        val FONT_SCALE = floatPreferencesKey("font_scale")
        val TAB_ORDER = stringPreferencesKey("tab_order")
        val PINNED_TABS = stringPreferencesKey("pinned_tabs")
        val MCP_ENABLED = booleanPreferencesKey("mcp_enabled")
        val MCP_PORT = intPreferencesKey("mcp_port")
        val MCP_BIND_MODE = stringPreferencesKey("mcp_bind_mode")
        val MCP_ALLOW_WRITE = booleanPreferencesKey("mcp_allow_write")
        val MCP_TOKEN = stringPreferencesKey("mcp_token")
        val LAST_BACKUP_AT = stringPreferencesKey("last_backup_at")
        val RECENT_QUERIES = stringPreferencesKey("recent_queries")
        val BOARD_URL = stringPreferencesKey("board_url")
        val BOARD_TRUCK = stringPreferencesKey("board_truck")
        val BOARD_NOTIFY_ENABLED = booleanPreferencesKey("board_notify_enabled")
        val BOARD_NOTIFY_HOUR = intPreferencesKey("board_notify_hour")
        val BOARD_NOTIFY_MINUTE = intPreferencesKey("board_notify_minute")
        val BIOMETRIC_LOCK_ENABLED = booleanPreferencesKey("biometric_lock_enabled")
        val DRIVE_SYNC_ENABLED = booleanPreferencesKey("drive_sync_enabled")
        val DRIVE_SYNC_MODE = stringPreferencesKey("drive_sync_mode")
        val DRIVE_SYNC_FOLDER = stringPreferencesKey("drive_sync_folder")
        val DRIVE_SYNC_URL = stringPreferencesKey("drive_sync_url")
        val DRIVE_SYNC_TOKEN = stringPreferencesKey("drive_sync_token")
        val DRIVE_SYNC_DEVICE_ID = stringPreferencesKey("drive_sync_device_id")
        val DRIVE_SYNC_DEVICE_NAME = stringPreferencesKey("drive_sync_device_name")
        val DRIVE_SYNC_ATTACHMENTS = booleanPreferencesKey("drive_sync_attachments")
        val DRIVE_LAST_SYNC_AT = stringPreferencesKey("drive_last_sync_at")
        val DRIVE_LAST_SYNC_SUMMARY = stringPreferencesKey("drive_last_sync_summary")
        val DRIVE_LAST_SYNC_ERROR = stringPreferencesKey("drive_last_sync_error")
    }

    val defaultBackupDir: String by lazy {
        File(Environment.getExternalStorageDirectory(), "Minis/crm-backups").absolutePath
    }

    val defaultUpdatesDir: String by lazy {
        File(Environment.getExternalStorageDirectory(), "Minis/updates").absolutePath
    }

    val defaultSyncFolder: String by lazy {
        File(Environment.getExternalStorageDirectory(), "Minis/crm-sync").absolutePath
    }

    val config: Flow<CrmConfig> = context.crmDataStore.data.map { p -> toConfig(p) }

    private fun toConfig(p: Preferences): CrmConfig = CrmConfig(
        backupDir = p[Keys.BACKUP_DIR]?.takeIf { it.isNotBlank() } ?: defaultBackupDir,
        updatesDir = p[Keys.UPDATES_DIR]?.takeIf { it.isNotBlank() } ?: defaultUpdatesDir,
        themeMode = p[Keys.THEME_MODE] ?: "launcher",
        cachedLauncherPalette = p[Keys.LAUNCHER_PALETTE] ?: "",
        fontScale = (p[Keys.FONT_SCALE] ?: 1.0f).coerceIn(0.8f, 1.5f),
        tabOrder = p[Keys.TAB_ORDER]
            ?.split(",")
            ?.let { CrmConfig.resolveEffectiveTabOrder(it, emptyList()) }
            ?: CrmConfig.DEFAULT_TAB_ORDER,
        pinnedTabs = p[Keys.PINNED_TABS]
            ?.split(",")
            ?.let { CrmConfig.normalizeTabList(it) }
            ?: emptyList(),
        mcpEnabled = p[Keys.MCP_ENABLED] ?: false,
        mcpPort = (p[Keys.MCP_PORT] ?: CrmConfig.DEFAULT_MCP_PORT).coerceIn(1024, 65535),
        mcpBindMode = p[Keys.MCP_BIND_MODE]?.takeIf {
            it == CrmConfig.BIND_ALL || it == CrmConfig.BIND_LOCALHOST
        } ?: CrmConfig.BIND_ALL,
        mcpAllowWrite = p[Keys.MCP_ALLOW_WRITE] ?: true,
        mcpToken = p[Keys.MCP_TOKEN] ?: "",
        lastBackupAt = p[Keys.LAST_BACKUP_AT] ?: "",
        recentQueries = p[Keys.RECENT_QUERIES]
            ?.split("\n")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList(),
        boardUrl = p[Keys.BOARD_URL] ?: "",
        boardTruck = p[Keys.BOARD_TRUCK] ?: "",
        boardNotifyEnabled = p[Keys.BOARD_NOTIFY_ENABLED] ?: false,
        boardNotifyHour = (p[Keys.BOARD_NOTIFY_HOUR] ?: 6).coerceIn(0, 23),
        boardNotifyMinute = (p[Keys.BOARD_NOTIFY_MINUTE] ?: 30).coerceIn(0, 59),
        biometricLockEnabled = p[Keys.BIOMETRIC_LOCK_ENABLED] ?: false,
        driveSyncEnabled = p[Keys.DRIVE_SYNC_ENABLED] ?: false,
        driveSyncMode = p[Keys.DRIVE_SYNC_MODE]?.takeIf {
            it == CrmConfig.SYNC_MODE_FOLDER || it == CrmConfig.SYNC_MODE_APPS_SCRIPT
        } ?: CrmConfig.SYNC_MODE_FOLDER,
        driveSyncFolder = p[Keys.DRIVE_SYNC_FOLDER]?.takeIf { it.isNotBlank() } ?: defaultSyncFolder,
        driveSyncUrl = p[Keys.DRIVE_SYNC_URL] ?: "",
        driveSyncToken = p[Keys.DRIVE_SYNC_TOKEN] ?: "",
        driveSyncDeviceId = p[Keys.DRIVE_SYNC_DEVICE_ID] ?: "",
        driveSyncDeviceName = p[Keys.DRIVE_SYNC_DEVICE_NAME]?.takeIf { it.isNotBlank() } ?: defaultDeviceName(),
        driveSyncAttachments = p[Keys.DRIVE_SYNC_ATTACHMENTS] ?: true,
        driveLastSyncAt = p[Keys.DRIVE_LAST_SYNC_AT] ?: "",
        driveLastSyncSummary = p[Keys.DRIVE_LAST_SYNC_SUMMARY] ?: "",
        driveLastSyncError = p[Keys.DRIVE_LAST_SYNC_ERROR] ?: "",
    )

    private fun defaultDeviceName(): String =
        Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"

    suspend fun setBackupDir(path: String) {
        context.crmDataStore.edit { it[Keys.BACKUP_DIR] = path.trim() }
    }

    suspend fun setUpdatesDir(path: String) {
        context.crmDataStore.edit { it[Keys.UPDATES_DIR] = path.trim() }
    }

    suspend fun setThemeMode(mode: String) {
        context.crmDataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun saveLauncherPalette(palette: MinisPalette) {
        context.crmDataStore.edit { it[Keys.LAUNCHER_PALETTE] = palette.encode() }
    }

    suspend fun setFontScale(scale: Float) {
        context.crmDataStore.edit { it[Keys.FONT_SCALE] = scale.coerceIn(0.8f, 1.5f) }
    }

    suspend fun setTabLayout(order: List<String>, pinned: List<String>) {
        val cleanPinned = CrmConfig.normalizeTabList(pinned)
        val cleanOrder = CrmConfig.resolveEffectiveTabOrder(order, cleanPinned)
        context.crmDataStore.edit {
            it[Keys.TAB_ORDER] = cleanOrder.joinToString(",")
            it[Keys.PINNED_TABS] = cleanPinned.joinToString(",")
        }
    }

    suspend fun resetTabLayout() {
        context.crmDataStore.edit {
            it.remove(Keys.TAB_ORDER)
            it.remove(Keys.PINNED_TABS)
        }
    }

    suspend fun setMcpEnabled(enabled: Boolean) {
        context.crmDataStore.edit { it[Keys.MCP_ENABLED] = enabled }
    }

    suspend fun setMcpPort(port: Int) {
        context.crmDataStore.edit { it[Keys.MCP_PORT] = port.coerceIn(1024, 65535) }
    }

    suspend fun setMcpBindMode(mode: String) {
        val valid = if (mode == CrmConfig.BIND_LOCALHOST) CrmConfig.BIND_LOCALHOST else CrmConfig.BIND_ALL
        context.crmDataStore.edit { it[Keys.MCP_BIND_MODE] = valid }
    }

    suspend fun setMcpAllowWrite(allow: Boolean) {
        context.crmDataStore.edit { it[Keys.MCP_ALLOW_WRITE] = allow }
    }

    suspend fun setLastBackupAt(timestamp: String) {
        context.crmDataStore.edit { it[Keys.LAST_BACKUP_AT] = timestamp }
    }

    suspend fun ensureMcpToken(): String {
        var result = ""
        context.crmDataStore.edit { prefs ->
            val existing = prefs[Keys.MCP_TOKEN].orEmpty()
            result = if (existing.length >= 16) existing else generateToken()
            prefs[Keys.MCP_TOKEN] = result
        }
        return result
    }

    suspend fun regenerateMcpToken(): String {
        val fresh = generateToken()
        context.crmDataStore.edit { it[Keys.MCP_TOKEN] = fresh }
        return fresh
    }

    private fun generateToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    suspend fun pushRecentQuery(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        context.crmDataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_QUERIES]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.equals(q, ignoreCase = true) }
                ?: emptyList()
            val updated = (listOf(q) + current).take(12)
            prefs[Keys.RECENT_QUERIES] = updated.joinToString("\n")
        }
    }

    suspend fun clearRecentQueries() {
        context.crmDataStore.edit { it.remove(Keys.RECENT_QUERIES) }
    }

    suspend fun setBoardUrl(url: String) {
        context.crmDataStore.edit { it[Keys.BOARD_URL] = url.trim() }
    }

    suspend fun setBoardTruck(truck: String) {
        context.crmDataStore.edit { it[Keys.BOARD_TRUCK] = truck.trim() }
    }

    suspend fun setBoardNotify(enabled: Boolean, hour: Int, minute: Int) {
        context.crmDataStore.edit {
            it[Keys.BOARD_NOTIFY_ENABLED] = enabled
            it[Keys.BOARD_NOTIFY_HOUR] = hour.coerceIn(0, 23)
            it[Keys.BOARD_NOTIFY_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setBiometricLockEnabled(enabled: Boolean) {
        context.crmDataStore.edit { it[Keys.BIOMETRIC_LOCK_ENABLED] = enabled }
    }

    suspend fun setDriveSyncEnabled(enabled: Boolean) {
        context.crmDataStore.edit { it[Keys.DRIVE_SYNC_ENABLED] = enabled }
    }

    suspend fun setDriveSyncMode(mode: String) {
        val valid = if (mode == CrmConfig.SYNC_MODE_APPS_SCRIPT) CrmConfig.SYNC_MODE_APPS_SCRIPT else CrmConfig.SYNC_MODE_FOLDER
        context.crmDataStore.edit { it[Keys.DRIVE_SYNC_MODE] = valid }
    }

    suspend fun setDriveSyncFolder(path: String) {
        context.crmDataStore.edit { it[Keys.DRIVE_SYNC_FOLDER] = path.trim() }
    }

    suspend fun setDriveSyncUrl(url: String) {
        context.crmDataStore.edit { it[Keys.DRIVE_SYNC_URL] = url.trim() }
    }

    suspend fun setDriveSyncToken(token: String) {
        context.crmDataStore.edit { it[Keys.DRIVE_SYNC_TOKEN] = token.trim() }
    }

    suspend fun setDriveSyncDeviceName(name: String) {
        context.crmDataStore.edit { it[Keys.DRIVE_SYNC_DEVICE_NAME] = name.trim() }
    }

    suspend fun setDriveSyncAttachments(enabled: Boolean) {
        context.crmDataStore.edit { it[Keys.DRIVE_SYNC_ATTACHMENTS] = enabled }
    }

    suspend fun ensureDriveDeviceId(): String {
        var result = ""
        context.crmDataStore.edit { prefs ->
            val existing = prefs[Keys.DRIVE_SYNC_DEVICE_ID].orEmpty()
            result = if (existing.length >= 8) existing else generateShortId()
            prefs[Keys.DRIVE_SYNC_DEVICE_ID] = result
        }
        return result
    }

    fun generateSyncToken(): String = generateToken()

    suspend fun recordDriveSyncSuccess(timestamp: String, summary: String) {
        context.crmDataStore.edit {
            it[Keys.DRIVE_LAST_SYNC_AT] = timestamp
            it[Keys.DRIVE_LAST_SYNC_SUMMARY] = summary
            it[Keys.DRIVE_LAST_SYNC_ERROR] = ""
        }
    }

    suspend fun recordDriveSyncError(error: String) {
        context.crmDataStore.edit {
            it[Keys.DRIVE_LAST_SYNC_ERROR] = error.take(300)
        }
    }

    private fun generateShortId(): String {
        val bytes = ByteArray(8)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
