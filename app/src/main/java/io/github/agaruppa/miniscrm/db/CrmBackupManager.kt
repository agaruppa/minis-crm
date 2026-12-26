package io.github.agaruppa.miniscrm.db

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.github.agaruppa.miniscrm.data.AttachmentExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Экспорт / бэкап и импорт базы Minis CRM.
 * Поддерживает:
 * - экспорт в выбранную папку (snapshot + latest/): `crm-all.json`, `crm.sqlite`, `files/`
 * - импорт из `crm-all.json` (формат экспорта Obsidian или собственный бэкап) + соседняя папка `files/`
 * - импорт из `crm.sqlite`
 */
class CrmBackupManager(private val repo: CrmRepository) {

    suspend fun exportBackup(backupRootDirPath: String): BackupSummary = withContext(Dispatchers.IO) {
        val rootDir = File(backupRootDirPath).apply { mkdirs() }
        AttachmentExporter.ensureNoMedia(rootDir)
        val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")
            .withZone(ZoneId.systemDefault())
            .format(Instant.now())
        val snapshotDir = File(rootDir, "backup-$stamp").apply { mkdirs() }
        val latestDir = File(rootDir, "latest").apply { mkdirs() }
        AttachmentExporter.ensureNoMedia(snapshotDir)
        AttachmentExporter.ensureNoMedia(latestDir)

        val payload = buildFullExportJson()
        val jsonText = payload.toString(2)
        val snapshotJson = File(snapshotDir, "crm-all.json").apply { writeText(jsonText, Charsets.UTF_8) }
        File(latestDir, "crm-all.json").writeText(jsonText, Charsets.UTF_8)

        repo.checkpointForBackup()
        val dbFile = repo.databaseFile
        val snapshotDb = File(snapshotDir, "crm.sqlite")
        if (dbFile.isFile) {
            dbFile.copyTo(snapshotDb, overwrite = true)
            dbFile.copyTo(File(latestDir, "crm.sqlite"), overwrite = true)
        }

        val filesCopied = copyDirectoryFiles(repo.attachmentsRoot, File(snapshotDir, "files"))
        copyDirectoryFiles(repo.attachmentsRoot, File(latestDir, "files"))

        BackupSummary(
            dirPath = snapshotDir.absolutePath,
            jsonPath = snapshotJson.absolutePath,
            sqlitePath = snapshotDb.absolutePath,
            filesCopied = filesCopied,
            timestamp = stamp,
        )
    }

    suspend fun buildFullExportJson(): JSONObject {
        val clients = repo.listClients(limit = 10_000)
        val objects = repo.listObjects(limit = 10_000)
        val reports = repo.listReports(limit = 10_000)
        val tenants = repo.listTenants(limit = 10_000)
        val contractors = repo.listContractors(limit = 10_000)
        val workPlans = repo.listWorkPlans(limit = 10_000)
        val attachments = repo.listAttachments()

        return JSONObject()
            .put("format", "minis-crm-v1")
            .put("exported_at", Instant.now().toString())
            .put("clients", JSONArray(clients.map { it.toJson() }))
            .put("objects", JSONArray(objects.map { it.toJson() }))
            .put("reports", JSONArray(reports.map { it.toJson(includeBody = true) }))
            .put("tenants", JSONArray(tenants.map { it.toJson() }))
            .put("contractors", JSONArray(contractors.map { it.toJson() }))
            .put("work_plans", JSONArray(workPlans.map { it.toJson(includeBody = true) }))
            .put("attachments", JSONArray(attachments.map { it.toJson() }))
    }

    suspend fun importFromJsonFile(jsonFile: File, replaceAll: Boolean = true): ImportSummary =
        withContext(Dispatchers.IO) {
            require(jsonFile.isFile) { "File not found: ${jsonFile.absolutePath}" }
            val text = jsonFile.readText(Charsets.UTF_8)
            val filesDir = File(jsonFile.parentFile, "files").takeIf { it.isDirectory }
            importFromJsonString(text, filesDir, replaceAll)
        }

    suspend fun importFromJsonString(
        rawJson: String,
        sourceFilesDir: File? = null,
        replaceAll: Boolean = true,
    ): ImportSummary = withContext(Dispatchers.IO) {
        val root = JSONObject(rawJson)
        if (replaceAll) {
            repo.clearAllData()
        }

        var clientsCount = 0
        var objectsCount = 0
        var reportsCount = 0
        var tenantsCount = 0
        var contractorsCount = 0
        var workPlansCount = 0
        var attachmentsCount = 0
        var filesCopied = 0

        root.optJSONArray("clients")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.firstStr("name", "title").trim()
                if (name.isEmpty()) continue
                repo.upsertClient(
                    CrmClient(
                        name = name,
                        phone = o.firstStr("phone"),
                        address = o.firstStr("address"),
                        created = o.firstStr("created"),
                        notes = o.firstStr("notes", "body"),
                    ),
                )
                clientsCount++
            }
        }

        root.optJSONArray("objects")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.firstStr("name", "title").trim()
                if (name.isEmpty()) continue
                val (c1n, c1p) = o.contactPair(1)
                val (c2n, c2p) = o.contactPair(2)
                val (c3n, c3p) = o.contactPair(3)
                repo.upsertObject(
                    CrmObject(
                        name = name,
                        ownerName = cleanWikiLink(o.firstStr("owner", "owner_name", "client")),
                        address = o.firstStr("address"),
                        created = o.firstStr("created"),
                        contact1Name = c1n,
                        contact1Phone = c1p,
                        contact2Name = c2n,
                        contact2Phone = c2p,
                        contact3Name = c3n,
                        contact3Phone = c3p,
                        roofSystem = o.firstStr("roof_system"),
                        roofCondition = o.firstStr("roof_condition"),
                        accessDescription = o.firstStr("access_description"),
                        accessCode = o.firstStr("access_code"),
                        roofAccess = o.firstStr("roof_access"),
                        lastVisit = o.firstStr("last_visit"),
                        notes = o.firstStr("notes", "body"),
                    ),
                )
                objectsCount++
            }
        }

        root.optJSONArray("reports")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                repo.upsertReport(
                    CrmReport(
                        title = o.firstStr("title", "name"),
                        objectName = cleanWikiLink(o.firstStr("object", "object_name", "building")),
                        clientName = cleanWikiLink(o.firstStr("client", "client_name")),
                        date = o.firstStr("date"),
                        kind = o.firstStr("kind", "type"),
                        ref = o.firstStr("ref", "work_order"),
                        tenant = cleanWikiLink(o.firstStr("tenant")),
                        unit = o.firstStr("unit"),
                        status = o.firstStr("status"),
                        body = o.firstStr("body", "notes", "content"),
                    ),
                    updateObjectLastVisit = false,
                )
                reportsCount++
            }
        }

        root.optJSONArray("tenants")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                repo.upsertTenant(
                    CrmTenant(
                        name = o.firstStr("name", "title"),
                        buildingName = cleanWikiLink(o.firstStr("building", "building_name", "object")),
                        clientName = cleanWikiLink(o.firstStr("client", "client_name")),
                        unit = o.firstStr("unit"),
                        contactName = o.firstStr("contact_name", "contact"),
                        contactPhone = o.firstStr("contact_phone", "phone"),
                        contactEmail = o.firstStr("contact_email", "email"),
                        notes = o.firstStr("notes", "body"),
                        created = o.firstStr("created"),
                    ),
                )
                tenantsCount++
            }
        }

        root.optJSONArray("contractors")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val company = o.firstStr("company", "name", "title").trim()
                if (company.isEmpty()) continue
                repo.upsertContractor(
                    CrmContractor(
                        company = company,
                        role = o.firstStr("role"),
                        buildingName = cleanWikiLink(o.firstStr("building", "building_name", "object")),
                        phone = o.firstStr("phone"),
                        email = o.firstStr("email"),
                        notes = o.firstStr("notes", "body"),
                    ),
                )
                contractorsCount++
            }
        }

        root.optJSONArray("work_plans")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                repo.upsertWorkPlan(
                    CrmWorkPlan(
                        title = o.firstStr("title", "name"),
                        objectName = cleanWikiLink(o.firstStr("object", "object_name", "building")),
                        workOrder = o.firstStr("work_order", "ref"),
                        body = o.firstStr("body", "notes", "content"),
                    ),
                )
                workPlansCount++
            }
        }

        if (sourceFilesDir != null && sourceFilesDir.isDirectory) {
            filesCopied = copyDirectoryFiles(sourceFilesDir, repo.attachmentsRoot)
        }

        root.optJSONArray("attachments")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val relRaw = o.firstStr("relative_path", "path", "file", "file_path")
                    .removePrefix("files/")
                    .trimStart('/')
                val fileName = o.firstStr("file_name", "name").ifBlank { File(relRaw).name }
                if (fileName.isBlank()) continue
                val rel = relRaw.ifBlank { fileName }
                val localFile = File(repo.attachmentsRoot, rel)
                val size = o.optLong("size_bytes", localFile.takeIf { it.isFile }?.length() ?: 0L)
                repo.addAttachment(
                    CrmAttachment(
                        objectName = cleanWikiLink(o.firstStr("object", "object_name", "building")),
                        fileName = fileName,
                        relativePath = rel,
                        mimeType = o.firstStr("mime_type", "mime").ifBlank { guessMimeType(fileName) },
                        sizeBytes = size,
                        notes = o.firstStr("notes"),
                    ),
                )
                attachmentsCount++
            }
        }

        repo.rebuildFtsIndex()
        ImportSummary(
            clients = clientsCount,
            objects = objectsCount,
            reports = reportsCount,
            tenants = tenantsCount,
            contractors = contractorsCount,
            workPlans = workPlansCount,
            attachments = attachmentsCount,
            filesCopied = filesCopied,
        )
    }

    suspend fun importFromSqliteFile(sqliteFile: File, replaceAll: Boolean = true): ImportSummary =
        withContext(Dispatchers.IO) {
            require(sqliteFile.isFile) { "SQLite file not found: ${sqliteFile.absolutePath}" }
            val extDb = SQLiteDatabase.openDatabase(sqliteFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val root = JSONObject()
            extDb.use { db ->
                for (table in listOf("clients", "objects", "reports", "tenants", "contractors", "work_plans", "attachments")) {
                    if (tableExists(db, table)) {
                        root.put(table, dumpTableToJson(db, table))
                    }
                }
            }
            val filesDir = File(sqliteFile.parentFile, "files").takeIf { it.isDirectory }
            importFromJsonString(root.toString(), filesDir, replaceAll)
        }

    private fun tableExists(db: SQLiteDatabase, name: String): Boolean =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name))
            .use { it.moveToFirst() }

    private fun dumpTableToJson(db: SQLiteDatabase, table: String): JSONArray {
        val arr = JSONArray()
        db.rawQuery("SELECT * FROM $table", null).use { c ->
            val cols = c.columnNames
            while (c.moveToNext()) {
                val obj = JSONObject()
                for (i in cols.indices) {
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> obj.put(cols[i], "")
                        Cursor.FIELD_TYPE_INTEGER -> obj.put(cols[i], c.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> obj.put(cols[i], c.getDouble(i))
                        Cursor.FIELD_TYPE_STRING -> obj.put(cols[i], c.getString(i))
                        else -> Unit
                    }
                }
                arr.put(obj)
            }
        }
        return arr
    }

    private fun copyDirectoryFiles(srcDir: File, dstDir: File): Int {
        if (!srcDir.isDirectory) return 0
        var count = 0
        srcDir.walkTopDown().forEach { f ->
            if (f.isFile && f.name != AttachmentExporter.NOMEDIA_FILE) {
                val rel = f.relativeTo(srcDir).path
                val target = File(dstDir, rel)
                target.parentFile?.mkdirs()
                f.copyTo(target, overwrite = true)
                count++
            }
        }
        AttachmentExporter.ensureNoMedia(dstDir)
        return count
    }

    private fun JSONObject.firstStr(vararg keys: String): String {
        for (k in keys) {
            if (has(k) && !isNull(k)) {
                val v = optString(k, "")
                if (v.isNotBlank()) return v
            }
        }
        return ""
    }

    private fun JSONObject.contactPair(index: Int): Pair<String, String> {
        val nested = optJSONObject("contact_$index")
        if (nested != null) {
            return nested.firstStr("name") to nested.firstStr("phone")
        }
        return firstStr("contact_${index}_name") to firstStr("contact_${index}_phone")
    }

    private fun cleanWikiLink(raw: String): String {
        val t = raw.trim()
        if (t.startsWith("[[") && t.endsWith("]]")) {
            return t.removePrefix("[[").removeSuffix("]]").substringBefore('|').trim()
        }
        return t
    }

    companion object {
        fun guessMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }
    }
}
