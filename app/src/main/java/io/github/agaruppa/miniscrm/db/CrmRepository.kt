package io.github.agaruppa.miniscrm.db

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.github.agaruppa.miniscrm.data.AttachmentExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

data class SyncMergeStats(
    val upserted: Int = 0,
    val deleted: Int = 0,
) {
    val totalChanges: Int get() = upserted + deleted
}

class CrmRepository(
    private val context: Context,
    private val helper: CrmDatabaseHelper = CrmDatabaseHelper(context),
) {
    private val lock = Any()
    private val _dataVersion = MutableStateFlow(0L)
    val dataVersion: StateFlow<Long> = _dataVersion.asStateFlow()

    private val _localMutationVersion = MutableStateFlow(0L)
    val localMutationVersion: StateFlow<Long> = _localMutationVersion.asStateFlow()

    val attachmentsRoot: File by lazy {
        File(context.filesDir, "attachments").apply {
            mkdirs()
            AttachmentExporter.ensureNoMedia(this)
        }
    }

    val databaseFile: File
        get() = context.getDatabasePath(helper.databaseName)

    fun resolveAttachmentFile(att: CrmAttachment): File =
        File(attachmentsRoot, att.relativePath.trimStart('/'))

    private fun bumpVersion(isLocalMutation: Boolean = true) {
        _dataVersion.value = _dataVersion.value + 1
        if (isLocalMutation) {
            _localMutationVersion.value = _localMutationVersion.value + 1
        }
    }

    private fun nowIso(): String = Instant.now().toString()

    private fun newUid(): String = UUID.randomUUID().toString()

    private fun recordTombstoneLocked(db: SQLiteDatabase, entityType: String, syncUid: String, deletedAt: String = nowIso()) {
        val uid = syncUid.trim()
        if (uid.isEmpty()) return
        db.insertWithOnConflict(
            "sync_tombstones",
            null,
            ContentValues().apply {
                put("entity_type", entityType)
                put("sync_uid", uid)
                put("deleted_at", deletedAt)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun clearTombstoneLocked(db: SQLiteDatabase, entityType: String, syncUid: String) {
        val uid = syncUid.trim()
        if (uid.isEmpty()) return
        db.delete("sync_tombstones", "entity_type = ? AND sync_uid = ?", arrayOf(entityType, uid))
    }

    private fun todayIso(): String = LocalDate.now().toString()

    // ---------- STATS ----------

    suspend fun getStats(): CrmStats = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.readableDatabase
            CrmStats(
                clients = countTable(db, "clients"),
                objects = countTable(db, "objects"),
                reports = countTable(db, "reports"),
                tenants = countTable(db, "tenants"),
                contractors = countTable(db, "contractors"),
                workPlans = countTable(db, "work_plans"),
                attachments = countTable(db, "attachments"),
            )
        }
    }

    private fun countTable(db: SQLiteDatabase, table: String): Int =
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    // ---------- CLIENTS ----------

    suspend fun listClients(query: String = "", limit: Int = 500): List<CrmClient> =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val db = helper.readableDatabase
                val q = query.trim()
                val cursor = if (q.isEmpty()) {
                    db.rawQuery("SELECT * FROM clients ORDER BY name COLLATE NOCASE ASC LIMIT ?", arrayOf(limit.toString()))
                } else {
                    val like = "%$q%"
                    db.rawQuery(
                        "SELECT * FROM clients WHERE name LIKE ? OR phone LIKE ? OR address LIKE ? OR notes LIKE ? ORDER BY name COLLATE NOCASE ASC LIMIT ?",
                        arrayOf(like, like, like, like, limit.toString()),
                    )
                }
                cursor.use { readClients(it) }
            }
        }

    suspend fun getClient(id: Long): CrmClient? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            helper.readableDatabase.rawQuery("SELECT * FROM clients WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readClient(it) else null }
        }
    }

    suspend fun findClientByName(name: String): CrmClient? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            findClientByNameLocked(helper.readableDatabase, name)
        }
    }

    private fun findClientByNameLocked(db: SQLiteDatabase, name: String): CrmClient? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return db.rawQuery("SELECT * FROM clients WHERE name = ? COLLATE NOCASE LIMIT 1", arrayOf(trimmed))
            .use { if (it.moveToFirst()) readClient(it) else null }
    }

    suspend fun getClientDetail(id: Long): ClientDetail? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.readableDatabase
            val client = db.rawQuery("SELECT * FROM clients WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readClient(it) else null } ?: return@withContext null
            val objects = db.rawQuery(
                "SELECT * FROM objects WHERE client_id = ? OR owner_name = ? COLLATE NOCASE ORDER BY last_visit DESC, name COLLATE NOCASE ASC",
                arrayOf(id.toString(), client.name),
            ).use { readObjects(it) }
            val reports = db.rawQuery(
                "SELECT * FROM reports WHERE client_id = ? OR client_name = ? COLLATE NOCASE ORDER BY date DESC, id DESC",
                arrayOf(id.toString(), client.name),
            ).use { readReports(it) }
            val tenants = db.rawQuery(
                "SELECT * FROM tenants WHERE client_id = ? OR client_name = ? COLLATE NOCASE ORDER BY name COLLATE NOCASE ASC",
                arrayOf(id.toString(), client.name),
            ).use { readTenants(it) }
            ClientDetail(client, objects, reports, tenants)
        }
    }

    suspend fun upsertClient(client: CrmClient): CrmClient = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val name = client.name.trim()
            require(name.isNotEmpty()) { "Client name is required" }
            val now = nowIso()
            val existing = if (client.id > 0) {
                db.rawQuery("SELECT * FROM clients WHERE id = ?", arrayOf(client.id.toString()))
                    .use { if (it.moveToFirst()) readClient(it) else null }
            } else {
                findClientByNameLocked(db, name)
            }
            val uid = client.syncUid.trim().ifBlank { existing?.syncUid?.ifBlank { newUid() } ?: newUid() }
            val cv = ContentValues().apply {
                put("sync_uid", uid)
                put("name", name)
                put("phone", client.phone.trim())
                put("address", client.address.trim())
                put("created", client.created.trim().ifBlank { existing?.created?.ifBlank { todayIso() } ?: todayIso() })
                put("notes", client.notes.trim())
                put("updated_at", now)
            }
            clearTombstoneLocked(db, "client", uid)
            val id = if (existing != null) {
                db.update("clients", cv, "id = ?", arrayOf(existing.id.toString()))
                if (!existing.name.equals(name, ignoreCase = false)) {
                    val updObj = ContentValues().put("owner_name", name)
                    db.update("objects", ContentValues().apply { put("owner_name", name) }, "client_id = ?", arrayOf(existing.id.toString()))
                    db.update("reports", ContentValues().apply { put("client_name", name) }, "client_id = ?", arrayOf(existing.id.toString()))
                    db.update("tenants", ContentValues().apply { put("client_name", name) }, "client_id = ?", arrayOf(existing.id.toString()))
                    @Suppress("UNUSED_EXPRESSION")
                    updObj
                }
                existing.id
            } else {
                db.insertOrThrow("clients", null, cv)
            }
            val saved = db.rawQuery("SELECT * FROM clients WHERE id = ?", arrayOf(id.toString()))
                .use { it.moveToFirst(); readClient(it) }
            indexClientLocked(db, saved)
            bumpVersion()
            saved
        }
    }

    suspend fun deleteClient(id: Long): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val existing = db.rawQuery("SELECT * FROM clients WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readClient(it) else null }
            val rows = db.delete("clients", "id = ?", arrayOf(id.toString()))
            removeFtsLocked(db, CrmEntityType.CLIENT, id)
            if (rows > 0) {
                existing?.let { recordTombstoneLocked(db, "client", it.syncUid) }
                bumpVersion()
            }
            rows > 0
        }
    }

    // ---------- OBJECTS ----------

    suspend fun listObjects(clientId: Long? = null, query: String = "", limit: Int = 500): List<CrmObject> =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val db = helper.readableDatabase
                val where = mutableListOf<String>()
                val args = mutableListOf<String>()
                if (clientId != null) {
                    where += "client_id = ?"
                    args += clientId.toString()
                }
                val q = query.trim()
                if (q.isNotEmpty()) {
                    val like = "%$q%"
                    where += "(name LIKE ? OR owner_name LIKE ? OR address LIKE ? OR roof_system LIKE ? OR access_code LIKE ? OR notes LIKE ?)"
                    repeat(6) { args += like }
                }
                val clause = if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")
                args += limit.toString()
                db.rawQuery(
                    "SELECT * FROM objects $clause ORDER BY CASE WHEN last_visit = '' THEN 1 ELSE 0 END, last_visit DESC, name COLLATE NOCASE ASC LIMIT ?",
                    args.toTypedArray(),
                ).use { readObjects(it) }
            }
        }

    suspend fun getObject(id: Long): CrmObject? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            helper.readableDatabase.rawQuery("SELECT * FROM objects WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readObject(it) else null }
        }
    }

    suspend fun findObjectByName(name: String): CrmObject? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            findObjectByNameLocked(helper.readableDatabase, name)
        }
    }

    private fun findObjectByNameLocked(db: SQLiteDatabase, name: String): CrmObject? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return db.rawQuery("SELECT * FROM objects WHERE name = ? COLLATE NOCASE LIMIT 1", arrayOf(trimmed))
            .use { if (it.moveToFirst()) readObject(it) else null }
    }

    suspend fun getObjectDetail(id: Long): ObjectDetail? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.readableDatabase
            val obj = db.rawQuery("SELECT * FROM objects WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readObject(it) else null } ?: return@withContext null
            val client = obj.clientId?.let { cid ->
                db.rawQuery("SELECT * FROM clients WHERE id = ?", arrayOf(cid.toString()))
                    .use { if (it.moveToFirst()) readClient(it) else null }
            } ?: findClientByNameLocked(db, obj.ownerName)
            val reports = db.rawQuery(
                "SELECT * FROM reports WHERE object_id = ? OR object_name = ? COLLATE NOCASE ORDER BY date DESC, id DESC",
                arrayOf(id.toString(), obj.name),
            ).use { readReports(it) }
            val tenants = db.rawQuery(
                "SELECT * FROM tenants WHERE object_id = ? OR building_name = ? COLLATE NOCASE ORDER BY unit COLLATE NOCASE ASC, name COLLATE NOCASE ASC",
                arrayOf(id.toString(), obj.name),
            ).use { readTenants(it) }
            val contractors = db.rawQuery(
                "SELECT * FROM contractors WHERE object_id = ? OR building_name = ? COLLATE NOCASE ORDER BY company COLLATE NOCASE ASC",
                arrayOf(id.toString(), obj.name),
            ).use { readContractors(it) }
            val workPlans = db.rawQuery(
                "SELECT * FROM work_plans WHERE object_id = ? OR object_name = ? COLLATE NOCASE ORDER BY id DESC",
                arrayOf(id.toString(), obj.name),
            ).use { readWorkPlans(it) }
            val attachments = db.rawQuery(
                "SELECT * FROM attachments WHERE object_id = ? OR object_name = ? COLLATE NOCASE ORDER BY id DESC",
                arrayOf(id.toString(), obj.name),
            ).use { readAttachments(it) }

            ObjectDetail(obj, client, reports, tenants, contractors, workPlans, attachments)
        }
    }

    suspend fun upsertObject(obj: CrmObject): CrmObject = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val name = obj.name.trim()
            require(name.isNotEmpty()) { "Object name is required" }
            val now = nowIso()
            val existing = if (obj.id > 0) {
                db.rawQuery("SELECT * FROM objects WHERE id = ?", arrayOf(obj.id.toString()))
                    .use { if (it.moveToFirst()) readObject(it) else null }
            } else {
                findObjectByNameLocked(db, name)
            }

            var resolvedClientId = obj.clientId
            var resolvedOwnerName = obj.ownerName.trim()
            if (resolvedClientId != null) {
                val c = db.rawQuery("SELECT * FROM clients WHERE id = ?", arrayOf(resolvedClientId.toString()))
                    .use { if (it.moveToFirst()) readClient(it) else null }
                if (c != null) resolvedOwnerName = c.name else resolvedClientId = null
            } else if (resolvedOwnerName.isNotEmpty()) {
                val c = findClientByNameLocked(db, resolvedOwnerName)
                if (c != null) {
                    resolvedClientId = c.id
                    resolvedOwnerName = c.name
                }
            }

            val uid = obj.syncUid.trim().ifBlank { existing?.syncUid?.ifBlank { newUid() } ?: newUid() }
            val cv = ContentValues().apply {
                put("sync_uid", uid)
                put("name", name)
                if (resolvedClientId != null) put("client_id", resolvedClientId) else putNull("client_id")
                put("owner_name", resolvedOwnerName)
                put("address", obj.address.trim())
                put("created", obj.created.trim().ifBlank { existing?.created?.ifBlank { todayIso() } ?: todayIso() })
                put("contact_1_name", obj.contact1Name.trim())
                put("contact_1_phone", obj.contact1Phone.trim())
                put("contact_2_name", obj.contact2Name.trim())
                put("contact_2_phone", obj.contact2Phone.trim())
                put("contact_3_name", obj.contact3Name.trim())
                put("contact_3_phone", obj.contact3Phone.trim())
                put("roof_system", obj.roofSystem.trim())
                put("roof_condition", obj.roofCondition.trim())
                put("access_description", obj.accessDescription.trim())
                put("access_code", obj.accessCode.trim())
                put("roof_access", obj.roofAccess.trim())
                put("last_visit", obj.lastVisit.trim())
                put("notes", obj.notes.trim())
                put("updated_at", now)
            }
            clearTombstoneLocked(db, "object", uid)

            val id = if (existing != null) {
                db.update("objects", cv, "id = ?", arrayOf(existing.id.toString()))
                if (!existing.name.equals(name, ignoreCase = false)) {
                    db.update("reports", ContentValues().apply { put("object_name", name) }, "object_id = ?", arrayOf(existing.id.toString()))
                    db.update("tenants", ContentValues().apply { put("building_name", name) }, "object_id = ?", arrayOf(existing.id.toString()))
                    db.update("contractors", ContentValues().apply { put("building_name", name) }, "object_id = ?", arrayOf(existing.id.toString()))
                    db.update("work_plans", ContentValues().apply { put("object_name", name) }, "object_id = ?", arrayOf(existing.id.toString()))
                    db.update("attachments", ContentValues().apply { put("object_name", name) }, "object_id = ?", arrayOf(existing.id.toString()))
                }
                existing.id
            } else {
                db.insertOrThrow("objects", null, cv)
            }
            val saved = db.rawQuery("SELECT * FROM objects WHERE id = ?", arrayOf(id.toString()))
                .use { it.moveToFirst(); readObject(it) }
            indexObjectLocked(db, saved)
            bumpVersion()
            saved
        }
    }

    suspend fun deleteObject(id: Long): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val existing = db.rawQuery("SELECT * FROM objects WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readObject(it) else null }
            val cascadedAttachments = db.rawQuery("SELECT * FROM attachments WHERE object_id = ?", arrayOf(id.toString()))
                .use { readAttachments(it) }
            val rows = db.delete("objects", "id = ?", arrayOf(id.toString()))
            removeFtsLocked(db, CrmEntityType.OBJECT, id)
            if (rows > 0) {
                val now = nowIso()
                existing?.let { recordTombstoneLocked(db, "object", it.syncUid, now) }
                cascadedAttachments.forEach { recordTombstoneLocked(db, "attachment", it.syncUid, now) }
                bumpVersion()
            }
            rows > 0
        }
    }

    // ---------- REPORTS ----------

    suspend fun listReports(
        objectId: Long? = null,
        clientId: Long? = null,
        status: String = "",
        limit: Int = 500,
    ): List<CrmReport> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.readableDatabase
            val where = mutableListOf<String>()
            val args = mutableListOf<String>()
            if (objectId != null) {
                where += "object_id = ?"
                args += objectId.toString()
            }
            if (clientId != null) {
                where += "client_id = ?"
                args += clientId.toString()
            }
            if (status.isNotBlank()) {
                where += "status = ? COLLATE NOCASE"
                args += status.trim()
            }
            val clause = if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")
            args += limit.toString()
            db.rawQuery("SELECT * FROM reports $clause ORDER BY date DESC, id DESC LIMIT ?", args.toTypedArray())
                .use { readReports(it) }
        }
    }

    suspend fun getReport(id: Long): CrmReport? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            helper.readableDatabase.rawQuery("SELECT * FROM reports WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readReport(it) else null }
        }
    }

    suspend fun upsertReport(report: CrmReport, updateObjectLastVisit: Boolean = true): CrmReport =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val db = helper.writableDatabase
                val now = nowIso()

                var objId = report.objectId
                var objName = report.objectName.trim()
                var clientId = report.clientId
                var clientName = report.clientName.trim()

                val resolvedObj = when {
                    objId != null -> db.rawQuery("SELECT * FROM objects WHERE id = ?", arrayOf(objId.toString()))
                        .use { if (it.moveToFirst()) readObject(it) else null }
                    objName.isNotEmpty() -> findObjectByNameLocked(db, objName)
                    else -> null
                }
                if (resolvedObj != null) {
                    objId = resolvedObj.id
                    objName = resolvedObj.name
                    if (clientId == null && resolvedObj.clientId != null) clientId = resolvedObj.clientId
                    if (clientName.isEmpty() && resolvedObj.ownerName.isNotEmpty()) clientName = resolvedObj.ownerName
                }

                if (clientId == null && clientName.isNotEmpty()) {
                    val c = findClientByNameLocked(db, clientName)
                    if (c != null) {
                        clientId = c.id
                        clientName = c.name
                    }
                }

                val existingReport = if (report.id > 0) {
                    db.rawQuery("SELECT * FROM reports WHERE id = ?", arrayOf(report.id.toString()))
                        .use { if (it.moveToFirst()) readReport(it) else null }
                } else null
                val uid = report.syncUid.trim().ifBlank { existingReport?.syncUid?.ifBlank { newUid() } ?: newUid() }
                val reportDate = report.date.trim().ifBlank { todayIso() }
                val cv = ContentValues().apply {
                    put("sync_uid", uid)
                    put("title", report.title.trim())
                    if (objId != null) put("object_id", objId) else putNull("object_id")
                    put("object_name", objName)
                    if (clientId != null) put("client_id", clientId) else putNull("client_id")
                    put("client_name", clientName)
                    put("date", reportDate)
                    put("kind", report.kind.trim())
                    put("ref", report.ref.trim())
                    put("tenant", report.tenant.trim())
                    put("unit", report.unit.trim())
                    put("status", report.status.trim())
                    put("body", report.body.trim())
                    put("updated_at", now)
                }
                clearTombstoneLocked(db, "report", uid)

                val id = if (report.id > 0) {
                    db.update("reports", cv, "id = ?", arrayOf(report.id.toString()))
                    report.id
                } else {
                    db.insertOrThrow("reports", null, cv)
                }

                if (updateObjectLastVisit && resolvedObj != null && reportDate > resolvedObj.lastVisit) {
                    db.update(
                        "objects",
                        ContentValues().apply {
                            put("last_visit", reportDate)
                            put("updated_at", now)
                        },
                        "id = ?",
                        arrayOf(resolvedObj.id.toString()),
                    )
                }

                val saved = db.rawQuery("SELECT * FROM reports WHERE id = ?", arrayOf(id.toString()))
                    .use { it.moveToFirst(); readReport(it) }
                indexReportLocked(db, saved)
                bumpVersion()
                saved
            }
        }

    suspend fun deleteReport(id: Long): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val existing = db.rawQuery("SELECT * FROM reports WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readReport(it) else null }
            val rows = db.delete("reports", "id = ?", arrayOf(id.toString()))
            removeFtsLocked(db, CrmEntityType.REPORT, id)
            if (rows > 0) {
                existing?.let { recordTombstoneLocked(db, "report", it.syncUid) }
                bumpVersion()
            }
            rows > 0
        }
    }

    // ---------- TENANTS ----------

    suspend fun listTenants(objectId: Long? = null, limit: Int = 500): List<CrmTenant> =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val db = helper.readableDatabase
                val cursor = if (objectId != null) {
                    db.rawQuery(
                        "SELECT * FROM tenants WHERE object_id = ? ORDER BY unit COLLATE NOCASE ASC, name COLLATE NOCASE ASC LIMIT ?",
                        arrayOf(objectId.toString(), limit.toString()),
                    )
                } else {
                    db.rawQuery(
                        "SELECT * FROM tenants ORDER BY building_name COLLATE NOCASE ASC, unit COLLATE NOCASE ASC LIMIT ?",
                        arrayOf(limit.toString()),
                    )
                }
                cursor.use { readTenants(it) }
            }
        }

    suspend fun upsertTenant(tenant: CrmTenant): CrmTenant = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val now = nowIso()
            var objId = tenant.objectId
            var building = tenant.buildingName.trim()
            var clientId = tenant.clientId
            var clientName = tenant.clientName.trim()

            val resolvedObj = when {
                objId != null -> db.rawQuery("SELECT * FROM objects WHERE id = ?", arrayOf(objId.toString()))
                    .use { if (it.moveToFirst()) readObject(it) else null }
                building.isNotEmpty() -> findObjectByNameLocked(db, building)
                else -> null
            }
            if (resolvedObj != null) {
                objId = resolvedObj.id
                building = resolvedObj.name
                if (clientId == null) clientId = resolvedObj.clientId
                if (clientName.isEmpty()) clientName = resolvedObj.ownerName
            }
            if (clientId == null && clientName.isNotEmpty()) {
                findClientByNameLocked(db, clientName)?.let {
                    clientId = it.id
                    clientName = it.name
                }
            }

            val existingTenant = if (tenant.id > 0) {
                db.rawQuery("SELECT * FROM tenants WHERE id = ?", arrayOf(tenant.id.toString()))
                    .use { if (it.moveToFirst()) readTenant(it) else null }
            } else null
            val uid = tenant.syncUid.trim().ifBlank { existingTenant?.syncUid?.ifBlank { newUid() } ?: newUid() }
            val cv = ContentValues().apply {
                put("sync_uid", uid)
                put("name", tenant.name.trim())
                if (objId != null) put("object_id", objId) else putNull("object_id")
                put("building_name", building)
                if (clientId != null) put("client_id", clientId) else putNull("client_id")
                put("client_name", clientName)
                put("unit", tenant.unit.trim())
                put("contact_name", tenant.contactName.trim())
                put("contact_phone", tenant.contactPhone.trim())
                put("contact_email", tenant.contactEmail.trim())
                put("notes", tenant.notes.trim())
                put("created", tenant.created.trim().ifBlank { todayIso() })
                put("updated_at", now)
            }
            clearTombstoneLocked(db, "tenant", uid)
            val id = if (tenant.id > 0) {
                db.update("tenants", cv, "id = ?", arrayOf(tenant.id.toString()))
                tenant.id
            } else {
                db.insertOrThrow("tenants", null, cv)
            }
            val saved = db.rawQuery("SELECT * FROM tenants WHERE id = ?", arrayOf(id.toString()))
                .use { it.moveToFirst(); readTenant(it) }
            indexTenantLocked(db, saved)
            bumpVersion()
            saved
        }
    }

    suspend fun deleteTenant(id: Long): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val existing = db.rawQuery("SELECT * FROM tenants WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readTenant(it) else null }
            val rows = db.delete("tenants", "id = ?", arrayOf(id.toString()))
            removeFtsLocked(db, CrmEntityType.TENANT, id)
            if (rows > 0) {
                existing?.let { recordTombstoneLocked(db, "tenant", it.syncUid) }
                bumpVersion()
            }
            rows > 0
        }
    }

    // ---------- CONTRACTORS ----------

    suspend fun listContractors(objectId: Long? = null, limit: Int = 500): List<CrmContractor> =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val db = helper.readableDatabase
                val cursor = if (objectId != null) {
                    db.rawQuery(
                        "SELECT * FROM contractors WHERE object_id = ? ORDER BY company COLLATE NOCASE ASC LIMIT ?",
                        arrayOf(objectId.toString(), limit.toString()),
                    )
                } else {
                    db.rawQuery(
                        "SELECT * FROM contractors ORDER BY company COLLATE NOCASE ASC LIMIT ?",
                        arrayOf(limit.toString()),
                    )
                }
                cursor.use { readContractors(it) }
            }
        }

    suspend fun upsertContractor(contractor: CrmContractor): CrmContractor = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val company = contractor.company.trim()
            require(company.isNotEmpty()) { "Contractor company is required" }
            val now = nowIso()

            var objId = contractor.objectId
            var building = contractor.buildingName.trim()
            val resolvedObj = when {
                objId != null -> db.rawQuery("SELECT * FROM objects WHERE id = ?", arrayOf(objId.toString()))
                    .use { if (it.moveToFirst()) readObject(it) else null }
                building.isNotEmpty() -> findObjectByNameLocked(db, building)
                else -> null
            }
            if (resolvedObj != null) {
                objId = resolvedObj.id
                building = resolvedObj.name
            }

            val existingContractor = if (contractor.id > 0) {
                db.rawQuery("SELECT * FROM contractors WHERE id = ?", arrayOf(contractor.id.toString()))
                    .use { if (it.moveToFirst()) readContractor(it) else null }
            } else null
            val uid = contractor.syncUid.trim().ifBlank { existingContractor?.syncUid?.ifBlank { newUid() } ?: newUid() }
            val cv = ContentValues().apply {
                put("sync_uid", uid)
                put("company", company)
                put("role", contractor.role.trim())
                if (objId != null) put("object_id", objId) else putNull("object_id")
                put("building_name", building)
                put("phone", contractor.phone.trim())
                put("email", contractor.email.trim())
                put("notes", contractor.notes.trim())
                put("updated_at", now)
            }
            clearTombstoneLocked(db, "contractor", uid)
            val id = if (contractor.id > 0) {
                db.update("contractors", cv, "id = ?", arrayOf(contractor.id.toString()))
                contractor.id
            } else {
                db.insertOrThrow("contractors", null, cv)
            }
            val saved = db.rawQuery("SELECT * FROM contractors WHERE id = ?", arrayOf(id.toString()))
                .use { it.moveToFirst(); readContractor(it) }
            indexContractorLocked(db, saved)
            bumpVersion()
            saved
        }
    }

    suspend fun deleteContractor(id: Long): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val existing = db.rawQuery("SELECT * FROM contractors WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readContractor(it) else null }
            val rows = db.delete("contractors", "id = ?", arrayOf(id.toString()))
            removeFtsLocked(db, CrmEntityType.CONTRACTOR, id)
            if (rows > 0) {
                existing?.let { recordTombstoneLocked(db, "contractor", it.syncUid) }
                bumpVersion()
            }
            rows > 0
        }
    }

    // ---------- WORK PLANS ----------

    suspend fun listWorkPlans(objectId: Long? = null, limit: Int = 500): List<CrmWorkPlan> =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val db = helper.readableDatabase
                val cursor = if (objectId != null) {
                    db.rawQuery(
                        "SELECT * FROM work_plans WHERE object_id = ? ORDER BY id DESC LIMIT ?",
                        arrayOf(objectId.toString(), limit.toString()),
                    )
                } else {
                    db.rawQuery("SELECT * FROM work_plans ORDER BY id DESC LIMIT ?", arrayOf(limit.toString()))
                }
                cursor.use { readWorkPlans(it) }
            }
        }

    suspend fun getWorkPlan(id: Long): CrmWorkPlan? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            helper.readableDatabase.rawQuery("SELECT * FROM work_plans WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readWorkPlan(it) else null }
        }
    }

    suspend fun upsertWorkPlan(plan: CrmWorkPlan): CrmWorkPlan = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val now = nowIso()

            var objId = plan.objectId
            var objName = plan.objectName.trim()
            val resolvedObj = when {
                objId != null -> db.rawQuery("SELECT * FROM objects WHERE id = ?", arrayOf(objId.toString()))
                    .use { if (it.moveToFirst()) readObject(it) else null }
                objName.isNotEmpty() -> findObjectByNameLocked(db, objName)
                else -> null
            }
            if (resolvedObj != null) {
                objId = resolvedObj.id
                objName = resolvedObj.name
            }

            val existingPlan = if (plan.id > 0) {
                db.rawQuery("SELECT * FROM work_plans WHERE id = ?", arrayOf(plan.id.toString()))
                    .use { if (it.moveToFirst()) readWorkPlan(it) else null }
            } else null
            val uid = plan.syncUid.trim().ifBlank { existingPlan?.syncUid?.ifBlank { newUid() } ?: newUid() }
            val cv = ContentValues().apply {
                put("sync_uid", uid)
                put("title", plan.title.trim())
                if (objId != null) put("object_id", objId) else putNull("object_id")
                put("object_name", objName)
                put("work_order", plan.workOrder.trim())
                put("body", plan.body.trim())
                put("updated_at", now)
            }
            clearTombstoneLocked(db, "work_plan", uid)
            val id = if (plan.id > 0) {
                db.update("work_plans", cv, "id = ?", arrayOf(plan.id.toString()))
                plan.id
            } else {
                db.insertOrThrow("work_plans", null, cv)
            }
            val saved = db.rawQuery("SELECT * FROM work_plans WHERE id = ?", arrayOf(id.toString()))
                .use { it.moveToFirst(); readWorkPlan(it) }
            indexWorkPlanLocked(db, saved)
            bumpVersion()
            saved
        }
    }

    suspend fun deleteWorkPlan(id: Long): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val existing = db.rawQuery("SELECT * FROM work_plans WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readWorkPlan(it) else null }
            val rows = db.delete("work_plans", "id = ?", arrayOf(id.toString()))
            removeFtsLocked(db, CrmEntityType.WORK_PLAN, id)
            if (rows > 0) {
                existing?.let { recordTombstoneLocked(db, "work_plan", it.syncUid) }
                bumpVersion()
            }
            rows > 0
        }
    }

    // ---------- ATTACHMENTS ----------

    suspend fun listAttachments(objectId: Long? = null): List<CrmAttachment> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.readableDatabase
            val cursor = if (objectId != null) {
                db.rawQuery("SELECT * FROM attachments WHERE object_id = ? ORDER BY id DESC", arrayOf(objectId.toString()))
            } else {
                db.rawQuery("SELECT * FROM attachments ORDER BY id DESC", null)
            }
            cursor.use { readAttachments(it) }
        }
    }

    suspend fun addAttachment(att: CrmAttachment): CrmAttachment = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            var objId = att.objectId
            var objName = att.objectName.trim()
            if (objId == null && objName.isNotEmpty()) {
                findObjectByNameLocked(db, objName)?.let {
                    objId = it.id
                    objName = it.name
                }
            }
            val uid = att.syncUid.trim().ifBlank { newUid() }
            val cv = ContentValues().apply {
                put("sync_uid", uid)
                if (objId != null) put("object_id", objId) else putNull("object_id")
                put("object_name", objName)
                if (att.reportId != null) put("report_id", att.reportId) else putNull("report_id")
                put("file_name", att.fileName.trim())
                put("relative_path", att.relativePath.trim().trimStart('/'))
                put("mime_type", att.mimeType.trim())
                put("size_bytes", att.sizeBytes)
                put("notes", att.notes.trim())
                put("created_at", att.createdAt.ifBlank { nowIso() })
            }
            clearTombstoneLocked(db, "attachment", uid)
            val id = db.insertOrThrow("attachments", null, cv)
            val saved = db.rawQuery("SELECT * FROM attachments WHERE id = ?", arrayOf(id.toString()))
                .use { it.moveToFirst(); readAttachment(it) }
            bumpVersion()
            saved
        }
    }

    suspend fun deleteAttachment(id: Long, deleteFile: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            val existing = db.rawQuery("SELECT * FROM attachments WHERE id = ?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) readAttachment(it) else null }
            val rows = db.delete("attachments", "id = ?", arrayOf(id.toString()))
            if (deleteFile && existing != null) {
                runCatching { resolveAttachmentFile(existing).delete() }
            }
            if (rows > 0) {
                existing?.let { recordTombstoneLocked(db, "attachment", it.syncUid) }
                bumpVersion()
            }
            rows > 0
        }
    }

    // ---------- FULL-TEXT SEARCH (FTS4 + LIKE FALLBACK) ----------

    suspend fun search(
        query: String,
        types: Set<CrmEntityType> = emptySet(),
        limit: Int = 30,
    ): List<SearchHit> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val q = query.trim()
            if (q.isEmpty()) return@withContext emptyList()
            val db = helper.readableDatabase

            val typeClause = if (types.isEmpty()) {
                ""
            } else {
                " AND entity_type IN (${types.joinToString(",") { "'${it.wire}'" }})"
            }

            // 1. Try FTS4 MATCH with prefix tokens
            val ftsTokens = q.split(Regex("[\\s,;:()\"']+"))
                .map { it.replace(Regex("[^\\p{L}\\p{N}_-]"), "") }
                .filter { it.isNotEmpty() }

            val hits = LinkedHashMap<String, SearchHit>()
            if (ftsTokens.isNotEmpty()) {
                val matchExpr = ftsTokens.joinToString(" ") { "$it*" }
                runCatching {
                    db.rawQuery(
                        "SELECT entity_type, entity_id, title, subtitle, content FROM crm_fts WHERE crm_fts MATCH ?$typeClause LIMIT ?",
                        arrayOf(matchExpr, limit.toString()),
                    ).use { c ->
                        while (c.moveToNext()) {
                            val hit = cursorToHit(c, q) ?: continue
                            hits["${hit.type.wire}:${hit.entityId}"] = hit
                        }
                    }
                }
            }

            // 2. Fallback LIKE (covers phone numbers, codes like #1234, substrings)
            if (hits.size < limit) {
                val like = "%$q%"
                db.rawQuery(
                    "SELECT entity_type, entity_id, title, subtitle, content FROM crm_fts WHERE (title LIKE ? OR subtitle LIKE ? OR content LIKE ?)$typeClause LIMIT ?",
                    arrayOf(like, like, like, limit.toString()),
                ).use { c ->
                    while (c.moveToNext() && hits.size < limit) {
                        val hit = cursorToHit(c, q) ?: continue
                        hits.putIfAbsent("${hit.type.wire}:${hit.entityId}", hit)
                    }
                }
            }

            hits.values.toList()
        }
    }

    private fun cursorToHit(c: Cursor, query: String): SearchHit? {
        val type = CrmEntityType.fromWire(c.getString(0)) ?: return null
        val entityId = c.getString(1).toLongOrNull() ?: return null
        val title = c.getString(2).orEmpty()
        val subtitle = c.getString(3).orEmpty()
        val content = c.getString(4).orEmpty()
        return SearchHit(
            type = type,
            entityId = entityId,
            title = title,
            subtitle = subtitle,
            snippet = makeSnippet(content, query),
        )
    }

    private fun makeSnippet(text: String, query: String): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= 160) return clean
        val idx = clean.indexOf(query, ignoreCase = true)
        if (idx < 0) return clean.take(160) + "…"
        val start = (idx - 50).coerceAtLeast(0)
        val end = (idx + query.length + 90).coerceAtMost(clean.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < clean.length) "…" else ""
        return prefix + clean.substring(start, end).trim() + suffix
    }

    // ---------- BULK / FTS MAINTENANCE ----------

    suspend fun clearAllData() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                db.delete("attachments", null, null)
                db.delete("work_plans", null, null)
                db.delete("contractors", null, null)
                db.delete("tenants", null, null)
                db.delete("reports", null, null)
                db.delete("objects", null, null)
                db.delete("clients", null, null)
                db.delete("sync_tombstones", null, null)
                db.delete("crm_fts", null, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            bumpVersion()
        }
    }

    suspend fun rebuildFtsIndex() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                db.delete("crm_fts", null, null)
                db.rawQuery("SELECT * FROM clients", null).use { readClients(it) }.forEach { indexClientLocked(db, it) }
                db.rawQuery("SELECT * FROM objects", null).use { readObjects(it) }.forEach { indexObjectLocked(db, it) }
                db.rawQuery("SELECT * FROM reports", null).use { readReports(it) }.forEach { indexReportLocked(db, it) }
                db.rawQuery("SELECT * FROM tenants", null).use { readTenants(it) }.forEach { indexTenantLocked(db, it) }
                db.rawQuery("SELECT * FROM contractors", null).use { readContractors(it) }.forEach { indexContractorLocked(db, it) }
                db.rawQuery("SELECT * FROM work_plans", null).use { readWorkPlans(it) }.forEach { indexWorkPlanLocked(db, it) }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun checkpointForBackup() {
        synchronized(lock) {
            runCatching {
                helper.writableDatabase.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { it.moveToFirst() }
            }
        }
    }

    private fun removeFtsLocked(db: SQLiteDatabase, type: CrmEntityType, id: Long) {
        db.delete("crm_fts", "entity_type = ? AND entity_id = ?", arrayOf(type.wire, id.toString()))
    }

    private fun putFtsLocked(db: SQLiteDatabase, type: CrmEntityType, id: Long, title: String, subtitle: String, content: String) {
        removeFtsLocked(db, type, id)
        db.insert(
            "crm_fts",
            null,
            ContentValues().apply {
                put("entity_type", type.wire)
                put("entity_id", id.toString())
                put("title", title)
                put("subtitle", subtitle)
                put("content", content)
            },
        )
    }

    private fun indexClientLocked(db: SQLiteDatabase, c: CrmClient) {
        putFtsLocked(
            db,
            CrmEntityType.CLIENT,
            c.id,
            c.name,
            listOf(c.phone, c.address).filter { it.isNotBlank() }.joinToString(" · "),
            listOf(c.name, c.phone, c.address, c.notes).filter { it.isNotBlank() }.joinToString("\n"),
        )
    }

    private fun indexObjectLocked(db: SQLiteDatabase, o: CrmObject) {
        putFtsLocked(
            db,
            CrmEntityType.OBJECT,
            o.id,
            o.name,
            listOf(o.ownerName, o.address).filter { it.isNotBlank() }.joinToString(" · "),
            listOf(
                o.name, o.ownerName, o.address,
                o.contact1Name, o.contact1Phone,
                o.contact2Name, o.contact2Phone,
                o.contact3Name, o.contact3Phone,
                o.roofSystem, o.roofCondition,
                o.accessDescription, o.accessCode, o.roofAccess,
                o.notes,
            ).filter { it.isNotBlank() }.joinToString("\n"),
        )
    }

    private fun indexReportLocked(db: SQLiteDatabase, r: CrmReport) {
        putFtsLocked(
            db,
            CrmEntityType.REPORT,
            r.id,
            r.displayTitle,
            listOf(r.objectName, r.clientName, r.status).filter { it.isNotBlank() }.joinToString(" · "),
            listOf(r.title, r.objectName, r.clientName, r.date, r.kind, r.ref, r.tenant, r.unit, r.status, r.body)
                .filter { it.isNotBlank() }.joinToString("\n"),
        )
    }

    private fun indexTenantLocked(db: SQLiteDatabase, t: CrmTenant) {
        putFtsLocked(
            db,
            CrmEntityType.TENANT,
            t.id,
            t.displayName,
            listOf(t.buildingName, t.unit.takeIf { it.isNotBlank() }?.let { "Unit $it" }).filterNotNull().filter { it.isNotBlank() }.joinToString(" · "),
            listOf(t.name, t.buildingName, t.clientName, t.unit, t.contactName, t.contactPhone, t.contactEmail, t.notes)
                .filter { it.isNotBlank() }.joinToString("\n"),
        )
    }

    private fun indexContractorLocked(db: SQLiteDatabase, c: CrmContractor) {
        putFtsLocked(
            db,
            CrmEntityType.CONTRACTOR,
            c.id,
            c.company,
            listOf(c.role, c.buildingName).filter { it.isNotBlank() }.joinToString(" · "),
            listOf(c.company, c.role, c.buildingName, c.phone, c.email, c.notes)
                .filter { it.isNotBlank() }.joinToString("\n"),
        )
    }

    private fun indexWorkPlanLocked(db: SQLiteDatabase, w: CrmWorkPlan) {
        putFtsLocked(
            db,
            CrmEntityType.WORK_PLAN,
            w.id,
            w.displayTitle,
            listOf(w.objectName, w.workOrder.takeIf { it.isNotBlank() }?.let { "WO $it" }).filterNotNull().filter { it.isNotBlank() }.joinToString(" · "),
            listOf(w.title, w.objectName, w.workOrder, w.body).filter { it.isNotBlank() }.joinToString("\n"),
        )
    }

    // ---------- CURSOR READERS ----------

    private fun Cursor.str(col: String): String {
        val i = getColumnIndex(col)
        return if (i >= 0 && !isNull(i)) getString(i) else ""
    }

    private fun Cursor.lng(col: String): Long {
        val i = getColumnIndex(col)
        return if (i >= 0 && !isNull(i)) getLong(i) else 0L
    }

    private fun Cursor.lngOrNull(col: String): Long? {
        val i = getColumnIndex(col)
        return if (i >= 0 && !isNull(i)) getLong(i) else null
    }

    private fun readClient(c: Cursor) = CrmClient(
        id = c.lng("id"),
        syncUid = c.str("sync_uid"),
        name = c.str("name"),
        phone = c.str("phone"),
        address = c.str("address"),
        created = c.str("created"),
        notes = c.str("notes"),
        updatedAt = c.str("updated_at"),
    )

    private fun readClients(c: Cursor): List<CrmClient> {
        val out = ArrayList<CrmClient>(c.count)
        while (c.moveToNext()) out += readClient(c)
        return out
    }

    private fun readObject(c: Cursor) = CrmObject(
        id = c.lng("id"),
        syncUid = c.str("sync_uid"),
        name = c.str("name"),
        clientId = c.lngOrNull("client_id"),
        ownerName = c.str("owner_name"),
        address = c.str("address"),
        created = c.str("created"),
        contact1Name = c.str("contact_1_name"),
        contact1Phone = c.str("contact_1_phone"),
        contact2Name = c.str("contact_2_name"),
        contact2Phone = c.str("contact_2_phone"),
        contact3Name = c.str("contact_3_name"),
        contact3Phone = c.str("contact_3_phone"),
        roofSystem = c.str("roof_system"),
        roofCondition = c.str("roof_condition"),
        accessDescription = c.str("access_description"),
        accessCode = c.str("access_code"),
        roofAccess = c.str("roof_access"),
        lastVisit = c.str("last_visit"),
        notes = c.str("notes"),
        updatedAt = c.str("updated_at"),
    )

    private fun readObjects(c: Cursor): List<CrmObject> {
        val out = ArrayList<CrmObject>(c.count)
        while (c.moveToNext()) out += readObject(c)
        return out
    }

    private fun readReport(c: Cursor) = CrmReport(
        id = c.lng("id"),
        syncUid = c.str("sync_uid"),
        title = c.str("title"),
        objectId = c.lngOrNull("object_id"),
        objectName = c.str("object_name"),
        clientId = c.lngOrNull("client_id"),
        clientName = c.str("client_name"),
        date = c.str("date"),
        kind = c.str("kind"),
        ref = c.str("ref"),
        tenant = c.str("tenant"),
        unit = c.str("unit"),
        status = c.str("status"),
        body = c.str("body"),
        updatedAt = c.str("updated_at"),
    )

    private fun readReports(c: Cursor): List<CrmReport> {
        val out = ArrayList<CrmReport>(c.count)
        while (c.moveToNext()) out += readReport(c)
        return out
    }

    private fun readTenant(c: Cursor) = CrmTenant(
        id = c.lng("id"),
        syncUid = c.str("sync_uid"),
        name = c.str("name"),
        objectId = c.lngOrNull("object_id"),
        buildingName = c.str("building_name"),
        clientId = c.lngOrNull("client_id"),
        clientName = c.str("client_name"),
        unit = c.str("unit"),
        contactName = c.str("contact_name"),
        contactPhone = c.str("contact_phone"),
        contactEmail = c.str("contact_email"),
        notes = c.str("notes"),
        created = c.str("created"),
        updatedAt = c.str("updated_at"),
    )

    private fun readTenants(c: Cursor): List<CrmTenant> {
        val out = ArrayList<CrmTenant>(c.count)
        while (c.moveToNext()) out += readTenant(c)
        return out
    }

    private fun readContractor(c: Cursor) = CrmContractor(
        id = c.lng("id"),
        syncUid = c.str("sync_uid"),
        company = c.str("company"),
        role = c.str("role"),
        objectId = c.lngOrNull("object_id"),
        buildingName = c.str("building_name"),
        phone = c.str("phone"),
        email = c.str("email"),
        notes = c.str("notes"),
        updatedAt = c.str("updated_at"),
    )

    private fun readContractors(c: Cursor): List<CrmContractor> {
        val out = ArrayList<CrmContractor>(c.count)
        while (c.moveToNext()) out += readContractor(c)
        return out
    }

    private fun readWorkPlan(c: Cursor) = CrmWorkPlan(
        id = c.lng("id"),
        syncUid = c.str("sync_uid"),
        title = c.str("title"),
        objectId = c.lngOrNull("object_id"),
        objectName = c.str("object_name"),
        workOrder = c.str("work_order"),
        body = c.str("body"),
        updatedAt = c.str("updated_at"),
    )

    private fun readWorkPlans(c: Cursor): List<CrmWorkPlan> {
        val out = ArrayList<CrmWorkPlan>(c.count)
        while (c.moveToNext()) out += readWorkPlan(c)
        return out
    }

    private fun readAttachment(c: Cursor) = CrmAttachment(
        id = c.lng("id"),
        syncUid = c.str("sync_uid"),
        objectId = c.lngOrNull("object_id"),
        objectName = c.str("object_name"),
        reportId = c.lngOrNull("report_id"),
        fileName = c.str("file_name"),
        relativePath = c.str("relative_path"),
        mimeType = c.str("mime_type"),
        sizeBytes = c.lng("size_bytes"),
        notes = c.str("notes"),
        createdAt = c.str("created_at"),
    )

    private fun readAttachments(c: Cursor): List<CrmAttachment> {
        val out = ArrayList<CrmAttachment>(c.count)
        while (c.moveToNext()) out += readAttachment(c)
        return out
    }

    // ---------- MULTI-USER SYNC EXPORT & LWW MERGE ----------

    suspend fun exportSyncStateJson(deviceId: String, deviceName: String): JSONObject = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.readableDatabase
            val clients = db.rawQuery("SELECT * FROM clients", null).use { readClients(it) }
            val objects = db.rawQuery("SELECT * FROM objects", null).use { readObjects(it) }
            val reports = db.rawQuery("SELECT * FROM reports", null).use { readReports(it) }
            val tenants = db.rawQuery("SELECT * FROM tenants", null).use { readTenants(it) }
            val contractors = db.rawQuery("SELECT * FROM contractors", null).use { readContractors(it) }
            val workPlans = db.rawQuery("SELECT * FROM work_plans", null).use { readWorkPlans(it) }
            val attachments = db.rawQuery("SELECT * FROM attachments", null).use { readAttachments(it) }
            val tombstones = readTombstonesLocked(db)

            val clientUidById = clients.associate { it.id to it.syncUid }
            val objectUidById = objects.associate { it.id to it.syncUid }
            val reportUidById = reports.associate { it.id to it.syncUid }

            JSONObject()
                .put("format", "minis-crm-sync-v1")
                .put("device_id", deviceId)
                .put("device_name", deviceName)
                .put("exported_at", nowIso())
                .put("clients", JSONArray(clients.map { it.toJson() }))
                .put(
                    "objects",
                    JSONArray(
                        objects.map { o ->
                            o.toJson().put("client_sync_uid", o.clientId?.let { clientUidById[it] } ?: "")
                        },
                    ),
                )
                .put(
                    "reports",
                    JSONArray(
                        reports.map { r ->
                            r.toJson(includeBody = true)
                                .put("object_sync_uid", r.objectId?.let { objectUidById[it] } ?: "")
                                .put("client_sync_uid", r.clientId?.let { clientUidById[it] } ?: "")
                        },
                    ),
                )
                .put(
                    "tenants",
                    JSONArray(
                        tenants.map { t ->
                            t.toJson()
                                .put("object_sync_uid", t.objectId?.let { objectUidById[it] } ?: "")
                                .put("client_sync_uid", t.clientId?.let { clientUidById[it] } ?: "")
                        },
                    ),
                )
                .put(
                    "contractors",
                    JSONArray(
                        contractors.map { c ->
                            c.toJson().put("object_sync_uid", c.objectId?.let { objectUidById[it] } ?: "")
                        },
                    ),
                )
                .put(
                    "work_plans",
                    JSONArray(
                        workPlans.map { w ->
                            w.toJson(includeBody = true)
                                .put("object_sync_uid", w.objectId?.let { objectUidById[it] } ?: "")
                        },
                    ),
                )
                .put(
                    "attachments",
                    JSONArray(
                        attachments.map { a ->
                            a.toJson()
                                .put("object_sync_uid", a.objectId?.let { objectUidById[it] } ?: "")
                                .put("report_sync_uid", a.reportId?.let { reportUidById[it] } ?: "")
                        },
                    ),
                )
                .put("tombstones", JSONArray(tombstones.map { it.toJson() }))
        }
    }

    suspend fun mergeRemoteSyncState(remoteRoot: JSONObject): SyncMergeStats = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = helper.writableDatabase
            var upserted = 0
            var deleted = 0
            val filesToDelete = ArrayList<File>()

            db.beginTransaction()
            try {
                // 1. Merge tombstones
                val tombstones = HashMap<Pair<String, String>, String>()
                for (t in readTombstonesLocked(db)) {
                    tombstones[t.entityType to t.syncUid] = t.deletedAt
                }
                remoteRoot.optJSONArray("tombstones")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val type = o.optString("entity_type", "").trim()
                        val uid = o.optString("sync_uid", "").trim()
                        val delAt = o.optString("deleted_at", "").trim()
                        if (type.isEmpty() || uid.isEmpty() || delAt.isEmpty()) continue
                        val key = type to uid
                        val existingDel = tombstones[key]
                        if (existingDel == null || compareIso(delAt, existingDel) > 0) {
                            tombstones[key] = delAt
                            recordTombstoneLocked(db, type, uid, delAt)
                        }
                    }
                }

                fun isKilledByTombstone(type: String, uid: String, updatedAt: String): Boolean {
                    val delAt = tombstones[type to uid] ?: return false
                    return compareIso(delAt, updatedAt) >= 0
                }

                // 2. Clients
                remoteRoot.optJSONArray("clients")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val name = o.optString("name", "").trim()
                        if (name.isEmpty()) continue
                        val uid = o.optString("sync_uid", "").trim()
                            .ifBlank { CrmDatabaseHelper.deterministicSyncUid("client:${name.lowercase()}") }
                        val remoteUpdated = o.optString("updated_at", "").trim()
                        if (isKilledByTombstone("client", uid, remoteUpdated)) continue

                        val local = findClientBySyncUidLocked(db, uid) ?: findClientByNameLocked(db, name)
                        if (local != null && compareIso(local.updatedAt, remoteUpdated) >= 0) continue

                        val cv = ContentValues().apply {
                            put("sync_uid", uid)
                            put("name", name)
                            put("phone", o.optString("phone", "").trim())
                            put("address", o.optString("address", "").trim())
                            put("created", o.optString("created", "").trim().ifBlank { local?.created ?: todayIso() })
                            put("notes", o.optString("notes", "").trim())
                            put("updated_at", remoteUpdated.ifBlank { nowIso() })
                        }
                        if (local != null) {
                            db.update("clients", cv, "id = ?", arrayOf(local.id.toString()))
                        } else {
                            db.insertOrThrow("clients", null, cv)
                        }
                        upserted++
                    }
                }

                // 3. Objects
                remoteRoot.optJSONArray("objects")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val name = o.optString("name", "").trim()
                        if (name.isEmpty()) continue
                        val uid = o.optString("sync_uid", "").trim()
                            .ifBlank { CrmDatabaseHelper.deterministicSyncUid("object:${name.lowercase()}") }
                        val remoteUpdated = o.optString("updated_at", "").trim()
                        if (isKilledByTombstone("object", uid, remoteUpdated)) continue

                        val local = findObjectBySyncUidLocked(db, uid) ?: findObjectByNameLocked(db, name)
                        if (local != null && compareIso(local.updatedAt, remoteUpdated) >= 0) continue

                        val clientUid = o.optString("client_sync_uid", "").trim()
                        val ownerNameRaw = o.optString("owner", o.optString("owner_name", "")).trim()
                        val resolvedClient = (if (clientUid.isNotEmpty()) findClientBySyncUidLocked(db, clientUid) else null)
                            ?: findClientByNameLocked(db, ownerNameRaw)

                        val cv = ContentValues().apply {
                            put("sync_uid", uid)
                            put("name", name)
                            if (resolvedClient != null) put("client_id", resolvedClient.id) else putNull("client_id")
                            put("owner_name", resolvedClient?.name ?: ownerNameRaw)
                            put("address", o.optString("address", "").trim())
                            put("created", o.optString("created", "").trim().ifBlank { local?.created ?: todayIso() })
                            put("contact_1_name", o.optString("contact_1_name", "").trim())
                            put("contact_1_phone", o.optString("contact_1_phone", "").trim())
                            put("contact_2_name", o.optString("contact_2_name", "").trim())
                            put("contact_2_phone", o.optString("contact_2_phone", "").trim())
                            put("contact_3_name", o.optString("contact_3_name", "").trim())
                            put("contact_3_phone", o.optString("contact_3_phone", "").trim())
                            put("roof_system", o.optString("roof_system", "").trim())
                            put("roof_condition", o.optString("roof_condition", "").trim())
                            put("access_description", o.optString("access_description", "").trim())
                            put("access_code", o.optString("access_code", "").trim())
                            put("roof_access", o.optString("roof_access", "").trim())
                            put("last_visit", o.optString("last_visit", "").trim())
                            put("notes", o.optString("notes", "").trim())
                            put("updated_at", remoteUpdated.ifBlank { nowIso() })
                        }
                        if (local != null) {
                            db.update("objects", cv, "id = ?", arrayOf(local.id.toString()))
                        } else {
                            db.insertOrThrow("objects", null, cv)
                        }
                        upserted++
                    }
                }

                // 4. Reports
                remoteRoot.optJSONArray("reports")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val uid = o.optString("sync_uid", "").trim()
                        if (uid.isEmpty()) continue
                        val remoteUpdated = o.optString("updated_at", "").trim()
                        if (isKilledByTombstone("report", uid, remoteUpdated)) continue

                        val local = findReportBySyncUidLocked(db, uid)
                        if (local != null && compareIso(local.updatedAt, remoteUpdated) >= 0) continue

                        val objUid = o.optString("object_sync_uid", "").trim()
                        val objNameRaw = o.optString("object", o.optString("object_name", "")).trim()
                        val resolvedObj = (if (objUid.isNotEmpty()) findObjectBySyncUidLocked(db, objUid) else null)
                            ?: findObjectByNameLocked(db, objNameRaw)

                        val clientUid = o.optString("client_sync_uid", "").trim()
                        val clientNameRaw = o.optString("client", o.optString("client_name", "")).trim()
                        val resolvedClient = (if (clientUid.isNotEmpty()) findClientBySyncUidLocked(db, clientUid) else null)
                            ?: findClientByNameLocked(db, clientNameRaw)

                        val cv = ContentValues().apply {
                            put("sync_uid", uid)
                            put("title", o.optString("title", "").trim())
                            if (resolvedObj != null) put("object_id", resolvedObj.id) else putNull("object_id")
                            put("object_name", resolvedObj?.name ?: objNameRaw)
                            if (resolvedClient != null) put("client_id", resolvedClient.id) else putNull("client_id")
                            put("client_name", resolvedClient?.name ?: clientNameRaw)
                            put("date", o.optString("date", "").trim())
                            put("kind", o.optString("kind", "").trim())
                            put("ref", o.optString("ref", "").trim())
                            put("tenant", o.optString("tenant", "").trim())
                            put("unit", o.optString("unit", "").trim())
                            put("status", o.optString("status", "").trim())
                            put("body", o.optString("body", "").trim())
                            put("updated_at", remoteUpdated.ifBlank { nowIso() })
                        }
                        if (local != null) {
                            db.update("reports", cv, "id = ?", arrayOf(local.id.toString()))
                        } else {
                            db.insertOrThrow("reports", null, cv)
                        }
                        upserted++
                    }
                }

                // 5. Tenants
                remoteRoot.optJSONArray("tenants")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val uid = o.optString("sync_uid", "").trim()
                        if (uid.isEmpty()) continue
                        val remoteUpdated = o.optString("updated_at", "").trim()
                        if (isKilledByTombstone("tenant", uid, remoteUpdated)) continue

                        val local = findTenantBySyncUidLocked(db, uid)
                        if (local != null && compareIso(local.updatedAt, remoteUpdated) >= 0) continue

                        val objUid = o.optString("object_sync_uid", "").trim()
                        val buildingRaw = o.optString("building", o.optString("building_name", "")).trim()
                        val resolvedObj = (if (objUid.isNotEmpty()) findObjectBySyncUidLocked(db, objUid) else null)
                            ?: findObjectByNameLocked(db, buildingRaw)

                        val clientUid = o.optString("client_sync_uid", "").trim()
                        val clientNameRaw = o.optString("client", o.optString("client_name", "")).trim()
                        val resolvedClient = (if (clientUid.isNotEmpty()) findClientBySyncUidLocked(db, clientUid) else null)
                            ?: findClientByNameLocked(db, clientNameRaw)

                        val cv = ContentValues().apply {
                            put("sync_uid", uid)
                            put("name", o.optString("name", "").trim())
                            if (resolvedObj != null) put("object_id", resolvedObj.id) else putNull("object_id")
                            put("building_name", resolvedObj?.name ?: buildingRaw)
                            if (resolvedClient != null) put("client_id", resolvedClient.id) else putNull("client_id")
                            put("client_name", resolvedClient?.name ?: clientNameRaw)
                            put("unit", o.optString("unit", "").trim())
                            put("contact_name", o.optString("contact_name", "").trim())
                            put("contact_phone", o.optString("contact_phone", "").trim())
                            put("contact_email", o.optString("contact_email", "").trim())
                            put("notes", o.optString("notes", "").trim())
                            put("created", o.optString("created", "").trim().ifBlank { todayIso() })
                            put("updated_at", remoteUpdated.ifBlank { nowIso() })
                        }
                        if (local != null) {
                            db.update("tenants", cv, "id = ?", arrayOf(local.id.toString()))
                        } else {
                            db.insertOrThrow("tenants", null, cv)
                        }
                        upserted++
                    }
                }

                // 6. Contractors
                remoteRoot.optJSONArray("contractors")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val uid = o.optString("sync_uid", "").trim()
                        val company = o.optString("company", "").trim()
                        if (uid.isEmpty() || company.isEmpty()) continue
                        val remoteUpdated = o.optString("updated_at", "").trim()
                        if (isKilledByTombstone("contractor", uid, remoteUpdated)) continue

                        val local = findContractorBySyncUidLocked(db, uid)
                        if (local != null && compareIso(local.updatedAt, remoteUpdated) >= 0) continue

                        val objUid = o.optString("object_sync_uid", "").trim()
                        val buildingRaw = o.optString("building", o.optString("building_name", "")).trim()
                        val resolvedObj = (if (objUid.isNotEmpty()) findObjectBySyncUidLocked(db, objUid) else null)
                            ?: findObjectByNameLocked(db, buildingRaw)

                        val cv = ContentValues().apply {
                            put("sync_uid", uid)
                            put("company", company)
                            put("role", o.optString("role", "").trim())
                            if (resolvedObj != null) put("object_id", resolvedObj.id) else putNull("object_id")
                            put("building_name", resolvedObj?.name ?: buildingRaw)
                            put("phone", o.optString("phone", "").trim())
                            put("email", o.optString("email", "").trim())
                            put("notes", o.optString("notes", "").trim())
                            put("updated_at", remoteUpdated.ifBlank { nowIso() })
                        }
                        if (local != null) {
                            db.update("contractors", cv, "id = ?", arrayOf(local.id.toString()))
                        } else {
                            db.insertOrThrow("contractors", null, cv)
                        }
                        upserted++
                    }
                }

                // 7. Work plans
                remoteRoot.optJSONArray("work_plans")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val uid = o.optString("sync_uid", "").trim()
                        if (uid.isEmpty()) continue
                        val remoteUpdated = o.optString("updated_at", "").trim()
                        if (isKilledByTombstone("work_plan", uid, remoteUpdated)) continue

                        val local = findWorkPlanBySyncUidLocked(db, uid)
                        if (local != null && compareIso(local.updatedAt, remoteUpdated) >= 0) continue

                        val objUid = o.optString("object_sync_uid", "").trim()
                        val objNameRaw = o.optString("object", o.optString("object_name", "")).trim()
                        val resolvedObj = (if (objUid.isNotEmpty()) findObjectBySyncUidLocked(db, objUid) else null)
                            ?: findObjectByNameLocked(db, objNameRaw)

                        val cv = ContentValues().apply {
                            put("sync_uid", uid)
                            put("title", o.optString("title", "").trim())
                            if (resolvedObj != null) put("object_id", resolvedObj.id) else putNull("object_id")
                            put("object_name", resolvedObj?.name ?: objNameRaw)
                            put("work_order", o.optString("work_order", "").trim())
                            put("body", o.optString("body", "").trim())
                            put("updated_at", remoteUpdated.ifBlank { nowIso() })
                        }
                        if (local != null) {
                            db.update("work_plans", cv, "id = ?", arrayOf(local.id.toString()))
                        } else {
                            db.insertOrThrow("work_plans", null, cv)
                        }
                        upserted++
                    }
                }

                // 8. Attachments
                remoteRoot.optJSONArray("attachments")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val relPath = o.optString("relative_path", "").trim().trimStart('/')
                        val fileName = o.optString("file_name", "").trim()
                        if (relPath.isEmpty() || fileName.isEmpty()) continue
                        val uid = o.optString("sync_uid", "").trim()
                            .ifBlank { CrmDatabaseHelper.deterministicSyncUid("attachment:${relPath.lowercase()}") }
                        val remoteCreated = o.optString("created_at", "").trim()
                        if (isKilledByTombstone("attachment", uid, remoteCreated)) continue

                        val local = findAttachmentBySyncUidLocked(db, uid)
                            ?: findAttachmentByPathLocked(db, relPath)
                        if (local != null && compareIso(local.createdAt, remoteCreated) >= 0) continue

                        val objUid = o.optString("object_sync_uid", "").trim()
                        val objNameRaw = o.optString("object", o.optString("object_name", "")).trim()
                        val resolvedObj = (if (objUid.isNotEmpty()) findObjectBySyncUidLocked(db, objUid) else null)
                            ?: findObjectByNameLocked(db, objNameRaw)

                        val repUid = o.optString("report_sync_uid", "").trim()
                        val resolvedRep = if (repUid.isNotEmpty()) findReportBySyncUidLocked(db, repUid) else null

                        val cv = ContentValues().apply {
                            put("sync_uid", uid)
                            if (resolvedObj != null) put("object_id", resolvedObj.id) else putNull("object_id")
                            put("object_name", resolvedObj?.name ?: objNameRaw)
                            if (resolvedRep != null) put("report_id", resolvedRep.id) else putNull("report_id")
                            put("file_name", fileName)
                            put("relative_path", relPath)
                            put("mime_type", o.optString("mime_type", "").trim())
                            put("size_bytes", o.optLong("size_bytes", 0L))
                            put("notes", o.optString("notes", "").trim())
                            put("created_at", remoteCreated.ifBlank { nowIso() })
                        }
                        if (local != null) {
                            db.update("attachments", cv, "id = ?", arrayOf(local.id.toString()))
                        } else {
                            db.insertOrThrow("attachments", null, cv)
                        }
                        upserted++
                    }
                }

                // 9. Apply tombstones to local rows (delete if tombstone is newer than row)
                for ((key, delAt) in tombstones) {
                    val (type, uid) = key
                    when (type) {
                        "client" -> findClientBySyncUidLocked(db, uid)?.let { row ->
                            if (compareIso(delAt, row.updatedAt) > 0) {
                                db.delete("clients", "id = ?", arrayOf(row.id.toString()))
                                deleted++
                            }
                        }
                        "object" -> findObjectBySyncUidLocked(db, uid)?.let { row ->
                            if (compareIso(delAt, row.updatedAt) > 0) {
                                db.delete("objects", "id = ?", arrayOf(row.id.toString()))
                                deleted++
                            }
                        }
                        "report" -> findReportBySyncUidLocked(db, uid)?.let { row ->
                            if (compareIso(delAt, row.updatedAt) > 0) {
                                db.delete("reports", "id = ?", arrayOf(row.id.toString()))
                                deleted++
                            }
                        }
                        "tenant" -> findTenantBySyncUidLocked(db, uid)?.let { row ->
                            if (compareIso(delAt, row.updatedAt) > 0) {
                                db.delete("tenants", "id = ?", arrayOf(row.id.toString()))
                                deleted++
                            }
                        }
                        "contractor" -> findContractorBySyncUidLocked(db, uid)?.let { row ->
                            if (compareIso(delAt, row.updatedAt) > 0) {
                                db.delete("contractors", "id = ?", arrayOf(row.id.toString()))
                                deleted++
                            }
                        }
                        "work_plan" -> findWorkPlanBySyncUidLocked(db, uid)?.let { row ->
                            if (compareIso(delAt, row.updatedAt) > 0) {
                                db.delete("work_plans", "id = ?", arrayOf(row.id.toString()))
                                deleted++
                            }
                        }
                        "attachment" -> findAttachmentBySyncUidLocked(db, uid)?.let { row ->
                            if (compareIso(delAt, row.createdAt) > 0) {
                                db.delete("attachments", "id = ?", arrayOf(row.id.toString()))
                                filesToDelete += resolveAttachmentFile(row)
                                deleted++
                            }
                        }
                    }
                }

                if (upserted > 0 || deleted > 0) {
                    db.delete("crm_fts", null, null)
                    db.rawQuery("SELECT * FROM clients", null).use { readClients(it) }.forEach { indexClientLocked(db, it) }
                    db.rawQuery("SELECT * FROM objects", null).use { readObjects(it) }.forEach { indexObjectLocked(db, it) }
                    db.rawQuery("SELECT * FROM reports", null).use { readReports(it) }.forEach { indexReportLocked(db, it) }
                    db.rawQuery("SELECT * FROM tenants", null).use { readTenants(it) }.forEach { indexTenantLocked(db, it) }
                    db.rawQuery("SELECT * FROM contractors", null).use { readContractors(it) }.forEach { indexContractorLocked(db, it) }
                    db.rawQuery("SELECT * FROM work_plans", null).use { readWorkPlans(it) }.forEach { indexWorkPlanLocked(db, it) }
                }

                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            filesToDelete.forEach { runCatching { it.delete() } }
            if (upserted > 0 || deleted > 0) {
                bumpVersion(isLocalMutation = false)
            }
            SyncMergeStats(upserted = upserted, deleted = deleted)
        }
    }

    private fun readTombstonesLocked(db: SQLiteDatabase): List<SyncTombstone> {
        val out = ArrayList<SyncTombstone>()
        db.rawQuery("SELECT entity_type, sync_uid, deleted_at FROM sync_tombstones", null).use { c ->
            while (c.moveToNext()) {
                out += SyncTombstone(
                    entityType = c.getString(0).orEmpty(),
                    syncUid = c.getString(1).orEmpty(),
                    deletedAt = c.getString(2).orEmpty(),
                )
            }
        }
        return out
    }

    private fun findClientBySyncUidLocked(db: SQLiteDatabase, uid: String): CrmClient? =
        db.rawQuery("SELECT * FROM clients WHERE sync_uid = ? LIMIT 1", arrayOf(uid))
            .use { if (it.moveToFirst()) readClient(it) else null }

    private fun findObjectBySyncUidLocked(db: SQLiteDatabase, uid: String): CrmObject? =
        db.rawQuery("SELECT * FROM objects WHERE sync_uid = ? LIMIT 1", arrayOf(uid))
            .use { if (it.moveToFirst()) readObject(it) else null }

    private fun findReportBySyncUidLocked(db: SQLiteDatabase, uid: String): CrmReport? =
        db.rawQuery("SELECT * FROM reports WHERE sync_uid = ? LIMIT 1", arrayOf(uid))
            .use { if (it.moveToFirst()) readReport(it) else null }

    private fun findTenantBySyncUidLocked(db: SQLiteDatabase, uid: String): CrmTenant? =
        db.rawQuery("SELECT * FROM tenants WHERE sync_uid = ? LIMIT 1", arrayOf(uid))
            .use { if (it.moveToFirst()) readTenant(it) else null }

    private fun findContractorBySyncUidLocked(db: SQLiteDatabase, uid: String): CrmContractor? =
        db.rawQuery("SELECT * FROM contractors WHERE sync_uid = ? LIMIT 1", arrayOf(uid))
            .use { if (it.moveToFirst()) readContractor(it) else null }

    private fun findWorkPlanBySyncUidLocked(db: SQLiteDatabase, uid: String): CrmWorkPlan? =
        db.rawQuery("SELECT * FROM work_plans WHERE sync_uid = ? LIMIT 1", arrayOf(uid))
            .use { if (it.moveToFirst()) readWorkPlan(it) else null }

    private fun findAttachmentBySyncUidLocked(db: SQLiteDatabase, uid: String): CrmAttachment? =
        db.rawQuery("SELECT * FROM attachments WHERE sync_uid = ? LIMIT 1", arrayOf(uid))
            .use { if (it.moveToFirst()) readAttachment(it) else null }

    private fun findAttachmentByPathLocked(db: SQLiteDatabase, relPath: String): CrmAttachment? =
        db.rawQuery("SELECT * FROM attachments WHERE relative_path = ? COLLATE NOCASE LIMIT 1", arrayOf(relPath))
            .use { if (it.moveToFirst()) readAttachment(it) else null }

    private fun compareIso(a: String, b: String): Int {
        val ta = parseIsoMillis(a)
        val tb = parseIsoMillis(b)
        if (ta != null && tb != null) return ta.compareTo(tb)
        return a.compareTo(b)
    }

    private fun parseIsoMillis(ts: String): Long? {
        val t = ts.trim()
        if (t.isEmpty()) return null
        return runCatching { Instant.parse(t).toEpochMilli() }.getOrNull()
            ?: runCatching {
                LocalDateTime.parse(t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
    }
}
