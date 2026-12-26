package io.github.agaruppa.miniscrm.sync

import io.github.agaruppa.miniscrm.data.AttachmentExporter
import io.github.agaruppa.miniscrm.db.CrmRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class DriveSyncResult(
    val folderName: String,
    val peerDevicesMerged: Int,
    val recordsUpserted: Int,
    val recordsDeleted: Int,
    val filesDownloaded: Int,
    val filesUploaded: Int,
    val timestamp: String,
) {
    fun toSummaryText(): String {
        val parts = mutableListOf<String>()
        if (recordsUpserted > 0) parts += "+$recordsUpserted изм."
        if (recordsDeleted > 0) parts += "-$recordsDeleted уд."
        if (filesDownloaded > 0) parts += "↓$filesDownloaded файл."
        if (filesUploaded > 0) parts += "↑$filesUploaded файл."
        return if (parts.isEmpty()) "Актуально" else parts.joinToString(" · ")
    }

    fun toJson(): JSONObject = JSONObject()
        .put("folder_name", folderName)
        .put("peer_devices_merged", peerDevicesMerged)
        .put("records_upserted", recordsUpserted)
        .put("records_deleted", recordsDeleted)
        .put("files_downloaded", filesDownloaded)
        .put("files_uploaded", filesUploaded)
        .put("timestamp", timestamp)
        .put("summary", toSummaryText())
}

class DriveSyncEngine(
    private val repo: CrmRepository,
    private val transport: DriveSyncTransport = DriveSyncClient(),
) {
    private val syncMutex = Mutex()

    suspend fun testConnection(scriptUrl: String, token: String): Result<String> = runCatching {
        require(scriptUrl.isNotBlank()) { "Укажите URL веб-приложения Google Apps Script" }
        require(token.isNotBlank()) { "Укажите токен синхронизации" }
        transport.ping(scriptUrl.trim(), token.trim())
    }

    suspend fun syncNow(
        scriptUrl: String,
        token: String,
        deviceId: String,
        deviceName: String,
        syncAttachments: Boolean = true,
    ): Result<DriveSyncResult> = syncMutex.withLock {
        runCatching {
            val cleanUrl = scriptUrl.trim()
            val cleanToken = token.trim()
            require(cleanUrl.isNotBlank()) { "URL синхронизации не задан" }
            require(cleanToken.isNotBlank()) { "Токен синхронизации не задан" }
            require(deviceId.isNotBlank()) { "Device ID не задан" }

            // 1. List peer states and remote attachment files in the shared Drive folder
            val listing = transport.list(cleanUrl, cleanToken)

            // 2. Pull & merge every other device's state JSON
            var peersMerged = 0
            var totalUpserted = 0
            var totalDeleted = 0

            val peerStates = listing.states.filter { !it.deviceId.equals(deviceId, ignoreCase = true) }
            for (peer in peerStates) {
                val raw = transport.getState(cleanUrl, cleanToken, peer.fileId)
                if (raw.isBlank()) continue
                val peerJson = JSONObject(raw)
                val stats = repo.mergeRemoteSyncState(peerJson)
                totalUpserted += stats.upserted
                totalDeleted += stats.deleted
                peersMerged++
            }

            // 3. Sync attachment binary files (roof photos / PDFs)
            var downloaded = 0
            var uploaded = 0
            if (syncAttachments) {
                val remoteFilesByPath = listing.files.associateBy { it.path.lowercase() }
                val allAttachments = repo.listAttachments()
                AttachmentExporter.ensureNoMedia(repo.attachmentsRoot)

                for (att in allAttachments) {
                    val rel = att.relativePath.trim().trimStart('/').replace('\\', '/')
                    if (rel.isEmpty()) continue
                    val localFile = repo.resolveAttachmentFile(att)
                    val remote = remoteFilesByPath[rel.lowercase()]

                    if (!localFile.isFile && remote != null) {
                        val bytes = transport.downloadFile(cleanUrl, cleanToken, remote.fileId)
                        withContext(Dispatchers.IO) {
                            localFile.parentFile?.mkdirs()
                            localFile.writeBytes(bytes)
                        }
                        downloaded++
                    } else if (localFile.isFile && (remote == null || remote.size != localFile.length())) {
                        // Limit single file upload to 20 MB (Apps Script base64 JSON safety margin)
                        if (localFile.length() <= MAX_UPLOAD_BYTES) {
                            val bytes = withContext(Dispatchers.IO) { localFile.readBytes() }
                            transport.uploadFile(cleanUrl, cleanToken, rel, att.mimeType, bytes)
                            uploaded++
                        }
                    }
                }
            }

            // 4. Push our merged device state JSON back to the shared Drive folder
            val myState = repo.exportSyncStateJson(deviceId, deviceName)
            transport.putState(cleanUrl, cleanToken, deviceId, myState.toString())

            val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(ZoneId.systemDefault())
                .format(Instant.now())

            DriveSyncResult(
                folderName = listing.folderName.ifBlank { "Google Drive" },
                peerDevicesMerged = peersMerged,
                recordsUpserted = totalUpserted,
                recordsDeleted = totalDeleted,
                filesDownloaded = downloaded,
                filesUploaded = uploaded,
                timestamp = stamp,
            )
        }
    }

    companion object {
        const val MAX_UPLOAD_BYTES = 20L * 1024L * 1024L
    }
}
