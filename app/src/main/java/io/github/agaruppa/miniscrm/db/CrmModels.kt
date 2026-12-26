package io.github.agaruppa.miniscrm.db

import org.json.JSONArray
import org.json.JSONObject

data class CrmClient(
    val id: Long = 0,
    val syncUid: String = "",
    val name: String,
    val phone: String = "",
    val address: String = "",
    val created: String = "",
    val notes: String = "",
    val updatedAt: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("sync_uid", syncUid)
        .put("name", name)
        .put("phone", phone)
        .put("address", address)
        .put("created", created)
        .put("notes", notes)
        .put("updated_at", updatedAt)
}

data class CrmObject(
    val id: Long = 0,
    val syncUid: String = "",
    val name: String,
    val clientId: Long? = null,
    val ownerName: String = "",
    val address: String = "",
    val created: String = "",
    val contact1Name: String = "",
    val contact1Phone: String = "",
    val contact2Name: String = "",
    val contact2Phone: String = "",
    val contact3Name: String = "",
    val contact3Phone: String = "",
    val roofSystem: String = "",
    val roofCondition: String = "",
    val accessDescription: String = "",
    val accessCode: String = "",
    val roofAccess: String = "",
    val lastVisit: String = "",
    val notes: String = "",
    val updatedAt: String = "",
) {
    val contacts: List<Pair<String, String>>
        get() = listOf(
            contact1Name to contact1Phone,
            contact2Name to contact2Phone,
            contact3Name to contact3Phone,
        ).filter { it.first.isNotBlank() || it.second.isNotBlank() }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("sync_uid", syncUid)
        .put("name", name)
        .put("client_id", clientId ?: JSONObject.NULL)
        .put("owner", ownerName)
        .put("address", address)
        .put("created", created)
        .put("contact_1_name", contact1Name)
        .put("contact_1_phone", contact1Phone)
        .put("contact_2_name", contact2Name)
        .put("contact_2_phone", contact2Phone)
        .put("contact_3_name", contact3Name)
        .put("contact_3_phone", contact3Phone)
        .put("roof_system", roofSystem)
        .put("roof_condition", roofCondition)
        .put("access_description", accessDescription)
        .put("access_code", accessCode)
        .put("roof_access", roofAccess)
        .put("last_visit", lastVisit)
        .put("notes", notes)
        .put("updated_at", updatedAt)
}

data class CrmReport(
    val id: Long = 0,
    val syncUid: String = "",
    val title: String = "",
    val objectId: Long? = null,
    val objectName: String = "",
    val clientId: Long? = null,
    val clientName: String = "",
    val date: String = "",
    val kind: String = "",
    val ref: String = "",
    val tenant: String = "",
    val unit: String = "",
    val status: String = "",
    val body: String = "",
    val updatedAt: String = "",
) {
    val displayTitle: String
        get() = title.ifBlank {
            listOfNotNull(
                date.takeIf { it.isNotBlank() },
                kind.takeIf { it.isNotBlank() },
                ref.takeIf { it.isNotBlank() },
                objectName.takeIf { it.isNotBlank() },
            ).joinToString(" · ").ifBlank { "Отчёт #$id" }
        }

    fun toJson(includeBody: Boolean = true): JSONObject = JSONObject()
        .put("id", id)
        .put("sync_uid", syncUid)
        .put("title", title)
        .put("object_id", objectId ?: JSONObject.NULL)
        .put("object", objectName)
        .put("client_id", clientId ?: JSONObject.NULL)
        .put("client", clientName)
        .put("date", date)
        .put("kind", kind)
        .put("ref", ref)
        .put("tenant", tenant)
        .put("unit", unit)
        .put("status", status)
        .apply {
            if (includeBody) put("body", body) else put("body_preview", body.take(240))
        }
        .put("updated_at", updatedAt)
}

data class CrmTenant(
    val id: Long = 0,
    val syncUid: String = "",
    val name: String = "",
    val objectId: Long? = null,
    val buildingName: String = "",
    val clientId: Long? = null,
    val clientName: String = "",
    val unit: String = "",
    val contactName: String = "",
    val contactPhone: String = "",
    val contactEmail: String = "",
    val notes: String = "",
    val created: String = "",
    val updatedAt: String = "",
) {
    val displayName: String
        get() = name.ifBlank { contactName.ifBlank { "Unit ${unit.ifBlank { "#$id" }}" } }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("sync_uid", syncUid)
        .put("name", name)
        .put("object_id", objectId ?: JSONObject.NULL)
        .put("building", buildingName)
        .put("client_id", clientId ?: JSONObject.NULL)
        .put("client", clientName)
        .put("unit", unit)
        .put("contact_name", contactName)
        .put("contact_phone", contactPhone)
        .put("contact_email", contactEmail)
        .put("notes", notes)
        .put("created", created)
        .put("updated_at", updatedAt)
}

data class CrmContractor(
    val id: Long = 0,
    val syncUid: String = "",
    val company: String,
    val role: String = "",
    val objectId: Long? = null,
    val buildingName: String = "",
    val phone: String = "",
    val email: String = "",
    val notes: String = "",
    val updatedAt: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("sync_uid", syncUid)
        .put("company", company)
        .put("role", role)
        .put("object_id", objectId ?: JSONObject.NULL)
        .put("building", buildingName)
        .put("phone", phone)
        .put("email", email)
        .put("notes", notes)
        .put("updated_at", updatedAt)
}

data class CrmWorkPlan(
    val id: Long = 0,
    val syncUid: String = "",
    val title: String = "",
    val objectId: Long? = null,
    val objectName: String = "",
    val workOrder: String = "",
    val body: String = "",
    val updatedAt: String = "",
) {
    val displayTitle: String
        get() = title.ifBlank {
            listOfNotNull(
                objectName.takeIf { it.isNotBlank() },
                workOrder.takeIf { it.isNotBlank() }?.let { "WO $it" },
            ).joinToString(" · ").ifBlank { "План работ #$id" }
        }

    fun toJson(includeBody: Boolean = true): JSONObject = JSONObject()
        .put("id", id)
        .put("sync_uid", syncUid)
        .put("title", title)
        .put("object_id", objectId ?: JSONObject.NULL)
        .put("object", objectName)
        .put("work_order", workOrder)
        .apply {
            if (includeBody) put("body", body) else put("body_preview", body.take(240))
        }
        .put("updated_at", updatedAt)
}

data class CrmAttachment(
    val id: Long = 0,
    val syncUid: String = "",
    val objectId: Long? = null,
    val objectName: String = "",
    val reportId: Long? = null,
    val fileName: String,
    val relativePath: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0,
    val notes: String = "",
    val createdAt: String = "",
) {
    val isImage: Boolean
        get() = mimeType.startsWith("image/", ignoreCase = true) ||
            fileName.lowercase().let {
                it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") || it.endsWith(".webp")
            }

    val isPdf: Boolean
        get() = mimeType.equals("application/pdf", ignoreCase = true) ||
            fileName.lowercase().endsWith(".pdf")

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("sync_uid", syncUid)
        .put("object_id", objectId ?: JSONObject.NULL)
        .put("object", objectName)
        .put("report_id", reportId ?: JSONObject.NULL)
        .put("file_name", fileName)
        .put("relative_path", relativePath)
        .put("mime_type", mimeType)
        .put("size_bytes", sizeBytes)
        .put("notes", notes)
        .put("created_at", createdAt)
}

data class SyncTombstone(
    val entityType: String,
    val syncUid: String,
    val deletedAt: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("entity_type", entityType)
        .put("sync_uid", syncUid)
        .put("deleted_at", deletedAt)
}

enum class CrmEntityType(val wire: String, val labelRu: String) {
    OBJECT("object", "Объект"),
    CLIENT("client", "Клиент"),
    REPORT("report", "Отчёт"),
    TENANT("tenant", "Арендатор"),
    CONTRACTOR("contractor", "Подрядчик"),
    WORK_PLAN("work_plan", "План работ");

    companion object {
        fun fromWire(v: String): CrmEntityType? = entries.firstOrNull { it.wire.equals(v, ignoreCase = true) }
    }
}

data class SearchHit(
    val type: CrmEntityType,
    val entityId: Long,
    val title: String,
    val subtitle: String,
    val snippet: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("type", type.wire)
        .put("id", entityId)
        .put("title", title)
        .put("subtitle", subtitle)
        .put("snippet", snippet)
}

data class ObjectDetail(
    val obj: CrmObject,
    val client: CrmClient?,
    val reports: List<CrmReport>,
    val tenants: List<CrmTenant>,
    val contractors: List<CrmContractor>,
    val workPlans: List<CrmWorkPlan>,
    val attachments: List<CrmAttachment>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("object", obj.toJson())
        .put("client", client?.toJson() ?: JSONObject.NULL)
        .put("reports", JSONArray(reports.map { it.toJson(includeBody = true) }))
        .put("tenants", JSONArray(tenants.map { it.toJson() }))
        .put("contractors", JSONArray(contractors.map { it.toJson() }))
        .put("work_plans", JSONArray(workPlans.map { it.toJson(includeBody = true) }))
        .put("attachments", JSONArray(attachments.map { it.toJson() }))
}

data class ClientDetail(
    val client: CrmClient,
    val objects: List<CrmObject>,
    val reports: List<CrmReport>,
    val tenants: List<CrmTenant>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("client", client.toJson())
        .put("objects", JSONArray(objects.map { it.toJson() }))
        .put("reports", JSONArray(reports.map { it.toJson(includeBody = false) }))
        .put("tenants", JSONArray(tenants.map { it.toJson() }))
}

data class CrmStats(
    val clients: Int = 0,
    val objects: Int = 0,
    val reports: Int = 0,
    val tenants: Int = 0,
    val contractors: Int = 0,
    val workPlans: Int = 0,
    val attachments: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("clients", clients)
        .put("objects", objects)
        .put("reports", reports)
        .put("tenants", tenants)
        .put("contractors", contractors)
        .put("work_plans", workPlans)
        .put("attachments", attachments)
}

data class ImportSummary(
    val clients: Int,
    val objects: Int,
    val reports: Int,
    val tenants: Int,
    val contractors: Int,
    val workPlans: Int,
    val attachments: Int,
    val filesCopied: Int,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("clients", clients)
        .put("objects", objects)
        .put("reports", reports)
        .put("tenants", tenants)
        .put("contractors", contractors)
        .put("work_plans", workPlans)
        .put("attachments", attachments)
        .put("files_copied", filesCopied)
}

data class BackupSummary(
    val dirPath: String,
    val jsonPath: String,
    val sqlitePath: String,
    val filesCopied: Int,
    val timestamp: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("dir", dirPath)
        .put("json", jsonPath)
        .put("sqlite", sqlitePath)
        .put("files_copied", filesCopied)
        .put("timestamp", timestamp)
}
