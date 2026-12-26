package io.github.agaruppa.miniscrm.sync

import io.github.agaruppa.miniscrm.data.AttachmentExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/**
 * Транспорт синхронизации через локальную папку (например /storage/emulated/0/Minis/crm-sync),
 * которую синхронизирует с расшаренным Google Drive приложение Minis Sync (rclone).
 */
class LocalFolderSyncTransport : DriveSyncTransport {

    override suspend fun ping(scriptUrl: String, token: String): String = withContext(Dispatchers.IO) {
        val root = File(scriptUrl.trim()).apply { mkdirs() }
        require(root.isDirectory && root.canWrite()) {
            "Папка синхронизации недоступна для записи: ${root.absolutePath}"
        }
        AttachmentExporter.ensureNoMedia(root)
        root.name
    }

    override suspend fun list(scriptUrl: String, token: String): RemoteListing = withContext(Dispatchers.IO) {
        val root = File(scriptUrl.trim()).apply { mkdirs() }
        AttachmentExporter.ensureNoMedia(root)
        val syncDir = File(root, "sync").apply { mkdirs() }
        val filesDir = File(root, "files").apply { mkdirs() }
        AttachmentExporter.ensureNoMedia(filesDir)

        val states = syncDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("device_") && it.name.endsWith(".json") }
            ?.map { f ->
                val devId = f.name.removePrefix("device_").removeSuffix(".json")
                RemoteStateDescriptor(
                    fileId = f.absolutePath,
                    name = f.name,
                    deviceId = devId,
                    updatedAt = Instant.ofEpochMilli(f.lastModified()).toString(),
                    size = f.length(),
                )
            }
            ?: emptyList()

        val files = ArrayList<RemoteFileDescriptor>()
        filesDir.walkTopDown().forEach { f ->
            if (f.isFile && f.name != AttachmentExporter.NOMEDIA_FILE) {
                val rel = f.relativeTo(filesDir).path.replace('\\', '/')
                files += RemoteFileDescriptor(
                    fileId = f.absolutePath,
                    path = rel,
                    size = f.length(),
                    updatedAt = Instant.ofEpochMilli(f.lastModified()).toString(),
                )
            }
        }

        RemoteListing(
            folderName = root.name,
            states = states,
            files = files,
        )
    }

    override suspend fun getState(scriptUrl: String, token: String, fileId: String): String =
        withContext(Dispatchers.IO) {
            val f = File(fileId)
            if (f.isFile) f.readText(Charsets.UTF_8) else ""
        }

    override suspend fun putState(scriptUrl: String, token: String, deviceId: String, content: String) {
        withContext(Dispatchers.IO) {
            val root = File(scriptUrl.trim()).apply { mkdirs() }
            val syncDir = File(root, "sync").apply { mkdirs() }
            val safeId = deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "").take(48)
            File(syncDir, "device_$safeId.json").writeText(content, Charsets.UTF_8)
            File(syncDir, "latest-merged.json").writeText(content, Charsets.UTF_8)
        }
    }

    override suspend fun uploadFile(
        scriptUrl: String,
        token: String,
        relativePath: String,
        mimeType: String,
        bytes: ByteArray,
    ) {
        withContext(Dispatchers.IO) {
            val filesDir = File(File(scriptUrl.trim()), "files").apply { mkdirs() }
            val target = File(filesDir, relativePath.trimStart('/'))
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
        }
    }

    override suspend fun downloadFile(scriptUrl: String, token: String, fileId: String): ByteArray =
        withContext(Dispatchers.IO) {
            File(fileId).readBytes()
        }
}
