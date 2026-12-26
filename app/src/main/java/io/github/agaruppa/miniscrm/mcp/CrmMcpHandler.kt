package io.github.agaruppa.miniscrm.mcp

import android.content.Context
import io.github.agaruppa.miniscrm.BuildConfig
import io.github.agaruppa.miniscrm.board.DispatchBoardClient
import io.github.agaruppa.miniscrm.data.CrmSettingsStore
import io.github.agaruppa.miniscrm.db.CrmAttachment
import io.github.agaruppa.miniscrm.db.CrmBackupManager
import io.github.agaruppa.miniscrm.db.CrmClient
import io.github.agaruppa.miniscrm.db.CrmContractor
import io.github.agaruppa.miniscrm.db.CrmEntityType
import io.github.agaruppa.miniscrm.db.CrmObject
import io.github.agaruppa.miniscrm.db.CrmReport
import io.github.agaruppa.miniscrm.db.CrmRepository
import io.github.agaruppa.miniscrm.db.CrmTenant
import io.github.agaruppa.miniscrm.db.CrmWorkPlan
import io.github.agaruppa.miniscrm.sync.DriveSyncResult
import io.github.agaruppa.miniscrm.widget.CrmSearchWidgetProvider
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Обработчик протокола MCP (JSON-RPC 2.0, Streamable HTTP) для Minis CRM.
 * Даёт AI-агентам полный доступ к поиску, чтению, созданию, обновлению и бэкапу базы CRM.
 */
class CrmMcpHandler(
    private val context: Context,
    private val settings: CrmSettingsStore,
    private val repo: CrmRepository,
    private val backupManager: CrmBackupManager,
    private val boardClient: DispatchBoardClient? = null,
    private val driveSyncRunner: (suspend () -> Result<DriveSyncResult>)? = null,
) {
    companion object {
        const val PROTOCOL_VERSION = "2024-11-05"

        fun toolDefinitionsJson(): JSONArray {
            val arr = JSONArray()
            fun addTool(
                name: String,
                desc: String,
                props: JSONObject = JSONObject(),
                required: List<String> = emptyList(),
            ) {
                val schema = JSONObject()
                    .put("type", "object")
                    .put("properties", props)
                if (required.isNotEmpty()) {
                    schema.put("required", JSONArray(required))
                }
                arr.put(
                    JSONObject()
                        .put("name", name)
                        .put("description", desc)
                        .put("inputSchema", schema),
                )
            }

            fun prop(type: String, desc: String) = JSONObject().put("type", type).put("description", desc)

            // --- Read & Search ---
            addTool("crm_status", "Статус Minis CRM: версия, количество записей по всем таблицам, настройки MCP и последний бэкап.")
            addTool(
                "crm_search",
                "Полнотекстовый поиск по всей CRM (клиенты, объекты, адреса, коды доступа, отчёты, арендаторы, подрядчики, планы работ).",
                JSONObject()
                    .put("query", prop("string", "Поисковый запрос"))
                    .put("types", prop("string", "Опциональный фильтр типов через запятую: object,client,report,tenant,contractor,work_plan"))
                    .put("limit", prop("integer", "Максимум результатов (по умолчанию 25, до 100)")),
                listOf("query"),
            )
            addTool(
                "crm_list_clients",
                "Список клиентов (опционально с фильтром по тексту).",
                JSONObject()
                    .put("query", prop("string", "Фильтр по имени/телефону/адресу"))
                    .put("limit", prop("integer", "Лимит (по умолчанию 100)")),
            )
            addTool(
                "crm_list_objects",
                "Список зданий/объектов (отсортированы по дате последнего визита).",
                JSONObject()
                    .put("client", prop("string", "Опциональное имя клиента для фильтра"))
                    .put("client_id", prop("integer", "Опциональный ID клиента"))
                    .put("query", prop("string", "Фильтр по названию/адресу/крыше"))
                    .put("limit", prop("integer", "Лимит (по умолчанию 100)")),
            )
            addTool(
                "crm_list_reports",
                "Список отчётов по объектам (от новых к старым).",
                JSONObject()
                    .put("object", prop("string", "Опциональное имя объекта"))
                    .put("object_id", prop("integer", "Опциональный ID объекта"))
                    .put("client", prop("string", "Опциональное имя клиента"))
                    .put("status", prop("string", "Опциональный фильтр по статусу"))
                    .put("include_body", prop("boolean", "Включать полный текст body (по умолчанию false)"))
                    .put("limit", prop("integer", "Лимит (по умолчанию 50)")),
            )
            addTool(
                "crm_list_tenants",
                "Список арендаторов (всех или по конкретному зданию).",
                JSONObject()
                    .put("object", prop("string", "Имя здания"))
                    .put("object_id", prop("integer", "ID здания")),
            )
            addTool(
                "crm_list_contractors",
                "Список подрядчиков (всех или по конкретному зданию).",
                JSONObject()
                    .put("object", prop("string", "Имя здания"))
                    .put("object_id", prop("integer", "ID здания")),
            )
            addTool(
                "crm_list_work_plans",
                "Список планов работ (всех или по конкретному объекту).",
                JSONObject()
                    .put("object", prop("string", "Имя объекта"))
                    .put("object_id", prop("integer", "ID объекта"))
                    .put("include_body", prop("boolean", "Включать полный текст body (по умолчанию true)")),
            )
            addTool(
                "crm_get_object",
                "Получить полную карточку объекта: данные здания, клиента, контакты, отчёты, арендаторы, подрядчики, планы работ и вложения.",
                JSONObject()
                    .put("id", prop("integer", "ID объекта"))
                    .put("name", prop("string", "Точное имя объекта (если не передан id)")),
            )
            addTool(
                "crm_get_client",
                "Получить полную карточку клиента с его объектами, отчётами и арендаторами.",
                JSONObject()
                    .put("id", prop("integer", "ID клиента"))
                    .put("name", prop("string", "Точное имя клиента (если не передан id)")),
            )
            addTool(
                "crm_get_report",
                "Прочитать полный отчёт по ID.",
                JSONObject().put("id", prop("integer", "ID отчёта")),
                listOf("id"),
            )
            addTool(
                "crm_get_work_plan",
                "Прочитать полный план работ по ID.",
                JSONObject().put("id", prop("integer", "ID плана работ")),
                listOf("id"),
            )

            // --- Write / Manage ---
            addTool(
                "crm_upsert_client",
                "Создать нового клиента или обновить существующего (по id или name). Непереданные поля при обновлении сохраняются.",
                JSONObject()
                    .put("id", prop("integer", "ID существующего клиента (для обновления)"))
                    .put("name", prop("string", "Имя/компания клиента"))
                    .put("phone", prop("string", "Телефон"))
                    .put("address", prop("string", "Адрес"))
                    .put("created", prop("string", "Дата создания YYYY-MM-DD"))
                    .put("notes", prop("string", "Заметки")),
            )
            addTool(
                "crm_upsert_object",
                "Создать новый объект/здание или обновить существующий (по id или name). Непереданные поля при обновлении сохраняются.",
                JSONObject()
                    .put("id", prop("integer", "ID существующего объекта"))
                    .put("name", prop("string", "Название объекта/здания"))
                    .put("owner", prop("string", "Имя клиента-владельца"))
                    .put("client_id", prop("integer", "ID клиента-владельца"))
                    .put("address", prop("string", "Адрес объекта"))
                    .put("contact_1_name", prop("string", "Контакт 1: имя"))
                    .put("contact_1_phone", prop("string", "Контакт 1: телефон"))
                    .put("contact_2_name", prop("string", "Контакт 2: имя"))
                    .put("contact_2_phone", prop("string", "Контакт 2: телефон"))
                    .put("contact_3_name", prop("string", "Контакт 3: имя"))
                    .put("contact_3_phone", prop("string", "Контакт 3: телефон"))
                    .put("roof_system", prop("string", "Кровельная система"))
                    .put("roof_condition", prop("string", "Состояние крыши"))
                    .put("access_description", prop("string", "Описание доступа"))
                    .put("access_code", prop("string", "Код доступа"))
                    .put("roof_access", prop("string", "Как попасть на крышу / парковка"))
                    .put("last_visit", prop("string", "Дата последнего визита YYYY-MM-DD"))
                    .put("notes", prop("string", "Заметки")),
            )
            addTool(
                "crm_upsert_report",
                "Создать новый отчёт по объекту или обновить существующий (по id). Автоматически обновляет last_visit объекта.",
                JSONObject()
                    .put("id", prop("integer", "ID существующего отчёта (если обновление)"))
                    .put("title", prop("string", "Заголовок отчёта"))
                    .put("object", prop("string", "Название объекта"))
                    .put("object_id", prop("integer", "ID объекта"))
                    .put("client", prop("string", "Имя клиента (подставится от объекта, если пусто)"))
                    .put("date", prop("string", "Дата YYYY-MM-DD (по умолчанию сегодня)"))
                    .put("kind", prop("string", "Тип отчёта (inspection, leak, repair, maintenance и т.д.)"))
                    .put("ref", prop("string", "Номер наряда / work order / ref"))
                    .put("tenant", prop("string", "Арендатор"))
                    .put("unit", prop("string", "Юнит / помещение"))
                    .put("status", prop("string", "Статус (open, done, follow-up и т.д.)"))
                    .put("body", prop("string", "Полный текст отчёта (Markdown)")),
            )
            addTool(
                "crm_upsert_tenant",
                "Создать или обновить арендатора здания.",
                JSONObject()
                    .put("id", prop("integer", "ID арендатора (если обновление)"))
                    .put("name", prop("string", "Название арендатора"))
                    .put("building", prop("string", "Название здания/объекта"))
                    .put("object_id", prop("integer", "ID здания"))
                    .put("client", prop("string", "Клиент"))
                    .put("unit", prop("string", "Юнит"))
                    .put("contact_name", prop("string", "Контактное лицо"))
                    .put("contact_phone", prop("string", "Телефон"))
                    .put("contact_email", prop("string", "Email"))
                    .put("notes", prop("string", "Заметки")),
            )
            addTool(
                "crm_upsert_contractor",
                "Создать или обновить подрядчика.",
                JSONObject()
                    .put("id", prop("integer", "ID подрядчика (если обновление)"))
                    .put("company", prop("string", "Название компании"))
                    .put("role", prop("string", "Роль / специализация"))
                    .put("building", prop("string", "Название здания"))
                    .put("object_id", prop("integer", "ID здания"))
                    .put("phone", prop("string", "Телефон"))
                    .put("email", prop("string", "Email"))
                    .put("notes", prop("string", "Заметки")),
            )
            addTool(
                "crm_upsert_work_plan",
                "Создать или обновить план работ по объекту.",
                JSONObject()
                    .put("id", prop("integer", "ID плана работ (если обновление)"))
                    .put("title", prop("string", "Заголовок плана"))
                    .put("object", prop("string", "Название объекта"))
                    .put("object_id", prop("integer", "ID объекта"))
                    .put("work_order", prop("string", "Номер наряда (например 26-1210)"))
                    .put("body", prop("string", "Текст плана работ (Markdown)")),
            )
            addTool(
                "crm_delete_entity",
                "Удалить запись по типу и ID.",
                JSONObject()
                    .put("type", prop("string", "Тип: client, object, report, tenant, contractor, work_plan, attachment"))
                    .put("id", prop("integer", "ID записи")),
                listOf("type", "id"),
            )
            addTool(
                "crm_export_backup",
                "Сделать полный бэкап базы (crm-all.json + crm.sqlite + files/) в папку бэкапов.",
                JSONObject()
                    .put("dir", prop("string", "Опциональный путь к папке бэкапов (по умолчанию из настроек)")),
            )
            addTool(
                "crm_import_backup",
                "Импортировать базу из файла crm-all.json или crm.sqlite.",
                JSONObject()
                    .put("path", prop("string", "Абсолютный путь к crm-all.json или crm.sqlite"))
                    .put("replace_all", prop("boolean", "Заменить текущую базу целиком (по умолчанию false — слияние)")),
                listOf("path"),
            )
            addTool(
                "crm_board_today",
                "Получить расписание с online dispatch board (Google Sheets): дату, задания для выбранного трака, номера нарядов, адреса/объекты и их совпадения в CRM.",
                JSONObject()
                    .put("refresh", prop("boolean", "Скачать свежие данные с Google Sheets (по умолчанию true)"))
                    .put("truck", prop("string", "Номер трака (по умолчанию из настроек)"))
                    .put("include_all_crews", prop("boolean", "Включить все бригады доски (по умолчанию false)")),
            )
            addTool(
                "crm_update_settings",
                "Изменить настройки Minis CRM: папку бэкапов и папку обновлений. Пути должны быть абсолютными (начинаться с /); отсутствующие каталоги создаются автоматически. Возвращает текущие настройки и статистику.",
                JSONObject()
                    .put("backup_dir", prop("string", "Абсолютный путь к папке бэкапов (например /storage/emulated/0/Minis/crm-backups)"))
                    .put("updates_dir", prop("string", "Абсолютный путь к папке обновлений APK")),
            )
            addTool(
                "crm_add_attachment",
                "Добавить вложение к объекту (например карту крыши или PDF): файл с устройства копируется в папку вложений приложения и записывается в базу. Объект задаётся по object_id или точному object_name; source_path должен быть абсолютным путём к существующему читаемому файлу.",
                JSONObject()
                    .put("object_id", prop("integer", "ID объекта (можно числом или строкой с числом)"))
                    .put("object_name", prop("string", "Точное имя объекта (если не передан object_id)"))
                    .put("source_path", prop("string", "Абсолютный путь к файлу на устройстве (например /storage/emulated/0/MyCRM/roof-maps/xxx.jpg)"))
                    .put("file_name", prop("string", "Имя файла в приложении (по умолчанию — имя исходного файла)"))
                    .put("notes", prop("string", "Заметка к вложению")),
                listOf("source_path"),
            )
            addTool(
                "crm_board_update_settings",
                "Обновить ссылку на online dispatch board или номер трака.",
                JSONObject()
                    .put("url", prop("string", "Новая ссылка Google Sheets на online board"))
                    .put("truck", prop("string", "Номер трака")),
            )
            addTool(
                "crm_sync_drive",
                "Запустить сквозную синхронизацию базы и вложений с общей папкой Google Drive или получить статус последней синхронизации.",
                JSONObject()
                    .put("run", prop("boolean", "Выполнить синхронизацию сейчас (по умолчанию true; false — только статус)")),
            )
            return arr
        }
    }

    suspend fun handleJsonRpc(rawBody: String): String {
        val req = runCatching { JSONObject(rawBody) }.getOrNull()
            ?: return jsonRpcError(JSONObject.NULL, -32700, "Parse error").toString()

        val id: Any = if (req.has("id")) req.get("id") else JSONObject.NULL
        val method = req.optString("method", "")
        val params = req.optJSONObject("params") ?: JSONObject()

        return when (method) {
            "initialize" -> {
                val result = JSONObject()
                    .put("protocolVersion", PROTOCOL_VERSION)
                    .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
                    .put(
                        "serverInfo",
                        JSONObject()
                            .put("name", "minis-crm")
                            .put("version", BuildConfig.VERSION_NAME),
                    )
                jsonRpcResult(id, result).toString()
            }

            "notifications/initialized", "initialized" -> jsonRpcResult(id, JSONObject()).toString()
            "ping" -> jsonRpcResult(id, JSONObject()).toString()
            "tools/list" -> jsonRpcResult(id, JSONObject().put("tools", toolDefinitionsJson())).toString()

            "tools/call" -> {
                val toolName = params.optString("name", "")
                val args = params.optJSONObject("arguments") ?: JSONObject()
                val (payload, isError) = runCatching { executeTool(toolName, args) to false }
                    .getOrElse { err ->
                        JSONObject().put("error", err.message ?: err.javaClass.simpleName) to true
                    }
                val content = JSONArray().put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", payload.toString(2)),
                )
                val result = JSONObject()
                    .put("content", content)
                    .put("isError", isError)
                jsonRpcResult(id, result).toString()
            }

            else -> jsonRpcError(id, -32601, "Method not found: $method").toString()
        }
    }

    private suspend fun requireWriteAllowed() {
        val cfg = settings.config.first()
        if (!cfg.mcpAllowWrite) {
            error("MCP is currently in read-only mode. Enable write access in Minis CRM settings.")
        }
    }

    private suspend fun refreshWidgetSafe() {
        runCatching {
            val stats = repo.getStats()
            CrmSearchWidgetProvider.updateAll(context, stats.objects)
        }
    }

    private suspend fun executeTool(name: String, args: JSONObject): JSONObject = when (name) {
        "crm_status" -> {
            val cfg = settings.config.first()
            val stats = repo.getStats()
            JSONObject()
                .put("app", "Minis CRM")
                .put("package", context.packageName)
                .put("version", BuildConfig.VERSION_NAME)
                .put("mcp_port", cfg.mcpPort)
                .put("mcp_bind", cfg.bindHost)
                .put("mcp_allow_write", cfg.mcpAllowWrite)
                .put("backup_dir", cfg.backupDir)
                .put("last_backup_at", cfg.lastBackupAt)
                .put("stats", stats.toJson())
        }

        "crm_search" -> {
            val query = args.optString("query", "").trim()
            require(query.isNotEmpty()) { "query is required" }
            val types = args.optString("types", "")
                .split(',')
                .mapNotNull { CrmEntityType.fromWire(it.trim()) }
                .toSet()
            val limit = args.optInt("limit", 25).coerceIn(1, 100)
            val hits = repo.search(query, types, limit)
            JSONObject()
                .put("query", query)
                .put("count", hits.size)
                .put("hits", JSONArray(hits.map { it.toJson() }))
        }

        "crm_list_clients" -> {
            val query = args.optString("query", "")
            val limit = args.optInt("limit", 100).coerceIn(1, 500)
            val list = repo.listClients(query, limit)
            JSONObject().put("count", list.size).put("clients", JSONArray(list.map { it.toJson() }))
        }

        "crm_list_objects" -> {
            val clientId = args.optLongOrNull("client_id")
                ?: args.optString("client", "").takeIf { it.isNotBlank() }?.let { repo.findClientByName(it)?.id }
            val query = args.optString("query", "")
            val limit = args.optInt("limit", 100).coerceIn(1, 500)
            val list = repo.listObjects(clientId, query, limit)
            JSONObject().put("count", list.size).put("objects", JSONArray(list.map { it.toJson() }))
        }

        "crm_list_reports" -> {
            val objectId = args.optLongOrNull("object_id")
                ?: args.optString("object", "").takeIf { it.isNotBlank() }?.let { repo.findObjectByName(it)?.id }
            val clientId = args.optLongOrNull("client_id")
                ?: args.optString("client", "").takeIf { it.isNotBlank() }?.let { repo.findClientByName(it)?.id }
            val status = args.optString("status", "")
            val includeBody = args.optBoolean("include_body", false)
            val limit = args.optInt("limit", 50).coerceIn(1, 500)
            val list = repo.listReports(objectId, clientId, status, limit)
            JSONObject().put("count", list.size).put("reports", JSONArray(list.map { it.toJson(includeBody) }))
        }

        "crm_list_tenants" -> {
            val objectId = args.optLongOrNull("object_id")
                ?: args.optString("object", "").takeIf { it.isNotBlank() }?.let { repo.findObjectByName(it)?.id }
            val list = repo.listTenants(objectId)
            JSONObject().put("count", list.size).put("tenants", JSONArray(list.map { it.toJson() }))
        }

        "crm_list_contractors" -> {
            val objectId = args.optLongOrNull("object_id")
                ?: args.optString("object", "").takeIf { it.isNotBlank() }?.let { repo.findObjectByName(it)?.id }
            val list = repo.listContractors(objectId)
            JSONObject().put("count", list.size).put("contractors", JSONArray(list.map { it.toJson() }))
        }

        "crm_list_work_plans" -> {
            val objectId = args.optLongOrNull("object_id")
                ?: args.optString("object", "").takeIf { it.isNotBlank() }?.let { repo.findObjectByName(it)?.id }
            val includeBody = args.optBoolean("include_body", true)
            val list = repo.listWorkPlans(objectId)
            JSONObject().put("count", list.size).put("work_plans", JSONArray(list.map { it.toJson(includeBody) }))
        }

        "crm_get_object" -> {
            val id = args.optLongOrNull("id")
                ?: args.optString("name", "").takeIf { it.isNotBlank() }?.let { repo.findObjectByName(it)?.id }
                ?: error("Specify id or existing object name")
            val detail = repo.getObjectDetail(id) ?: error("Object not found: $id")
            detail.toJson()
        }

        "crm_get_client" -> {
            val id = args.optLongOrNull("id")
                ?: args.optString("name", "").takeIf { it.isNotBlank() }?.let { repo.findClientByName(it)?.id }
                ?: error("Specify id or existing client name")
            val detail = repo.getClientDetail(id) ?: error("Client not found: $id")
            detail.toJson()
        }

        "crm_get_report" -> {
            val id = args.optLong("id", 0L)
            require(id > 0) { "Valid report id is required" }
            val r = repo.getReport(id) ?: error("Report not found: $id")
            r.toJson(includeBody = true)
        }

        "crm_get_work_plan" -> {
            val id = args.optLong("id", 0L)
            require(id > 0) { "Valid work plan id is required" }
            val w = repo.getWorkPlan(id) ?: error("Work plan not found: $id")
            w.toJson(includeBody = true)
        }

        "crm_upsert_client" -> {
            requireWriteAllowed()
            val existing = args.optLongOrNull("id")?.let { repo.getClient(it) }
                ?: args.optString("name", "").takeIf { it.isNotBlank() }?.let { repo.findClientByName(it) }
            val name = args.optStringOr("name", existing?.name ?: "").trim()
            require(name.isNotEmpty()) { "name is required" }
            val saved = repo.upsertClient(
                CrmClient(
                    id = existing?.id ?: 0L,
                    name = name,
                    phone = args.optStringOr("phone", existing?.phone ?: ""),
                    address = args.optStringOr("address", existing?.address ?: ""),
                    created = args.optStringOr("created", existing?.created ?: ""),
                    notes = args.optStringOr("notes", existing?.notes ?: ""),
                ),
            )
            JSONObject().put("saved", true).put("client", saved.toJson())
        }

        "crm_upsert_object" -> {
            requireWriteAllowed()
            val existing = args.optLongOrNull("id")?.let { repo.getObject(it) }
                ?: args.optString("name", "").takeIf { it.isNotBlank() }?.let { repo.findObjectByName(it) }
            val name = args.optStringOr("name", existing?.name ?: "").trim()
            require(name.isNotEmpty()) { "name is required" }
            val saved = repo.upsertObject(
                CrmObject(
                    id = existing?.id ?: 0L,
                    name = name,
                    clientId = args.optLongOrNull("client_id") ?: if (args.has("owner")) null else existing?.clientId,
                    ownerName = args.optStringOr("owner", existing?.ownerName ?: ""),
                    address = args.optStringOr("address", existing?.address ?: ""),
                    created = args.optStringOr("created", existing?.created ?: ""),
                    contact1Name = args.optStringOr("contact_1_name", existing?.contact1Name ?: ""),
                    contact1Phone = args.optStringOr("contact_1_phone", existing?.contact1Phone ?: ""),
                    contact2Name = args.optStringOr("contact_2_name", existing?.contact2Name ?: ""),
                    contact2Phone = args.optStringOr("contact_2_phone", existing?.contact2Phone ?: ""),
                    contact3Name = args.optStringOr("contact_3_name", existing?.contact3Name ?: ""),
                    contact3Phone = args.optStringOr("contact_3_phone", existing?.contact3Phone ?: ""),
                    roofSystem = args.optStringOr("roof_system", existing?.roofSystem ?: ""),
                    roofCondition = args.optStringOr("roof_condition", existing?.roofCondition ?: ""),
                    accessDescription = args.optStringOr("access_description", existing?.accessDescription ?: ""),
                    accessCode = args.optStringOr("access_code", existing?.accessCode ?: ""),
                    roofAccess = args.optStringOr("roof_access", existing?.roofAccess ?: ""),
                    lastVisit = args.optStringOr("last_visit", existing?.lastVisit ?: ""),
                    notes = args.optStringOr("notes", existing?.notes ?: ""),
                ),
            )
            refreshWidgetSafe()
            JSONObject().put("saved", true).put("object", saved.toJson())
        }

        "crm_upsert_report" -> {
            requireWriteAllowed()
            val existing = args.optLongOrNull("id")?.let { repo.getReport(it) }
            val saved = repo.upsertReport(
                CrmReport(
                    id = existing?.id ?: 0L,
                    title = args.optStringOr("title", existing?.title ?: ""),
                    objectId = args.optLongOrNull("object_id") ?: if (args.has("object")) null else existing?.objectId,
                    objectName = args.optStringOr("object", existing?.objectName ?: ""),
                    clientId = args.optLongOrNull("client_id") ?: if (args.has("client")) null else existing?.clientId,
                    clientName = args.optStringOr("client", existing?.clientName ?: ""),
                    date = args.optStringOr("date", existing?.date ?: ""),
                    kind = args.optStringOr("kind", existing?.kind ?: ""),
                    ref = args.optStringOr("ref", existing?.ref ?: ""),
                    tenant = args.optStringOr("tenant", existing?.tenant ?: ""),
                    unit = args.optStringOr("unit", existing?.unit ?: ""),
                    status = args.optStringOr("status", existing?.status ?: ""),
                    body = args.optStringOr("body", existing?.body ?: ""),
                ),
                updateObjectLastVisit = true,
            )
            JSONObject().put("saved", true).put("report", saved.toJson(includeBody = true))
        }

        "crm_upsert_tenant" -> {
            requireWriteAllowed()
            val existing = args.optLongOrNull("id")?.let { id -> repo.listTenants().firstOrNull { it.id == id } }
            val saved = repo.upsertTenant(
                CrmTenant(
                    id = existing?.id ?: 0L,
                    name = args.optStringOr("name", existing?.name ?: ""),
                    objectId = args.optLongOrNull("object_id") ?: if (args.has("building")) null else existing?.objectId,
                    buildingName = args.optStringOr("building", existing?.buildingName ?: ""),
                    clientId = existing?.clientId,
                    clientName = args.optStringOr("client", existing?.clientName ?: ""),
                    unit = args.optStringOr("unit", existing?.unit ?: ""),
                    contactName = args.optStringOr("contact_name", existing?.contactName ?: ""),
                    contactPhone = args.optStringOr("contact_phone", existing?.contactPhone ?: ""),
                    contactEmail = args.optStringOr("contact_email", existing?.contactEmail ?: ""),
                    notes = args.optStringOr("notes", existing?.notes ?: ""),
                    created = existing?.created ?: "",
                ),
            )
            JSONObject().put("saved", true).put("tenant", saved.toJson())
        }

        "crm_upsert_contractor" -> {
            requireWriteAllowed()
            val existing = args.optLongOrNull("id")?.let { id -> repo.listContractors().firstOrNull { it.id == id } }
            val company = args.optStringOr("company", existing?.company ?: "").trim()
            require(company.isNotEmpty()) { "company is required" }
            val saved = repo.upsertContractor(
                CrmContractor(
                    id = existing?.id ?: 0L,
                    company = company,
                    role = args.optStringOr("role", existing?.role ?: ""),
                    objectId = args.optLongOrNull("object_id") ?: if (args.has("building")) null else existing?.objectId,
                    buildingName = args.optStringOr("building", existing?.buildingName ?: ""),
                    phone = args.optStringOr("phone", existing?.phone ?: ""),
                    email = args.optStringOr("email", existing?.email ?: ""),
                    notes = args.optStringOr("notes", existing?.notes ?: ""),
                ),
            )
            JSONObject().put("saved", true).put("contractor", saved.toJson())
        }

        "crm_upsert_work_plan" -> {
            requireWriteAllowed()
            val existing = args.optLongOrNull("id")?.let { repo.getWorkPlan(it) }
            val saved = repo.upsertWorkPlan(
                CrmWorkPlan(
                    id = existing?.id ?: 0L,
                    title = args.optStringOr("title", existing?.title ?: ""),
                    objectId = args.optLongOrNull("object_id") ?: if (args.has("object")) null else existing?.objectId,
                    objectName = args.optStringOr("object", existing?.objectName ?: ""),
                    workOrder = args.optStringOr("work_order", existing?.workOrder ?: ""),
                    body = args.optStringOr("body", existing?.body ?: ""),
                ),
            )
            JSONObject().put("saved", true).put("work_plan", saved.toJson(includeBody = true))
        }

        "crm_delete_entity" -> {
            requireWriteAllowed()
            val type = args.optString("type", "").trim().lowercase()
            val id = args.optLong("id", 0L)
            require(id > 0) { "Valid id is required" }
            val deleted = when (type) {
                "client" -> repo.deleteClient(id)
                "object" -> repo.deleteObject(id)
                "report" -> repo.deleteReport(id)
                "tenant" -> repo.deleteTenant(id)
                "contractor" -> repo.deleteContractor(id)
                "work_plan" -> repo.deleteWorkPlan(id)
                "attachment" -> repo.deleteAttachment(id)
                else -> error("Unsupported entity type: $type")
            }
            refreshWidgetSafe()
            JSONObject().put("deleted", deleted).put("type", type).put("id", id)
        }

        "crm_export_backup" -> {
            val cfg = settings.config.first()
            val dir = args.optString("dir", "").ifBlank { cfg.backupDir }
            val summary = backupManager.exportBackup(dir)
            settings.setLastBackupAt(summary.timestamp)
            summary.toJson()
        }

        "crm_import_backup" -> {
            requireWriteAllowed()
            val path = args.optString("path", "").trim()
            require(path.isNotEmpty()) { "path is required" }
            val replaceAll = args.optBoolean("replace_all", false)
            val file = File(path)
            val summary = when {
                file.name.endsWith(".sqlite", ignoreCase = true) || file.name.endsWith(".db", ignoreCase = true) ->
                    backupManager.importFromSqliteFile(file, replaceAll)
                else -> backupManager.importFromJsonFile(file, replaceAll)
            }
            refreshWidgetSafe()
            summary.toJson()
        }

        "crm_board_today" -> {
            val client = boardClient ?: DispatchBoardClient(context, repo)
            val cfg = settings.config.first()
            val truck = args.optString("truck", "").ifBlank { cfg.boardTruck }
            val refresh = args.optBoolean("refresh", true)
            val includeAll = args.optBoolean("include_all_crews", false)
            val snap = if (refresh) {
                client.fetchAndMatch(cfg.boardUrl, truck).getOrElse { err ->
                    client.loadCached() ?: throw err
                }
            } else {
                client.loadCached() ?: client.fetchAndMatch(cfg.boardUrl, truck).getOrThrow()
            }
            JSONObject()
                .put("board_date", snap.boardDate)
                .put("fetched_at", snap.fetchedAt)
                .put("target_truck", truck)
                .put("my_assignment", snap.myAssignment?.toJson() ?: JSONObject.NULL)
                .apply {
                    if (includeAll) {
                        put("all_assignments", JSONArray(snap.allAssignments.map { it.toJson() }))
                    }
                }
        }

        "crm_update_settings" -> {
            requireWriteAllowed()
            val backupDirArg = args.optString("backup_dir", "").trim()
            val updatesDirArg = args.optString("updates_dir", "").trim()
            require(backupDirArg.isEmpty() || backupDirArg.startsWith("/")) {
                "backup_dir must be an absolute path (starting with /): $backupDirArg"
            }
            require(updatesDirArg.isEmpty() || updatesDirArg.startsWith("/")) {
                "updates_dir must be an absolute path (starting with /): $updatesDirArg"
            }
            if (backupDirArg.isNotEmpty()) {
                val dir = File(backupDirArg)
                require(dir.isDirectory || dir.mkdirs()) { "Cannot create backup_dir: $backupDirArg" }
                settings.setBackupDir(backupDirArg)
            }
            if (updatesDirArg.isNotEmpty()) {
                val dir = File(updatesDirArg)
                require(dir.isDirectory || dir.mkdirs()) { "Cannot create updates_dir: $updatesDirArg" }
                settings.setUpdatesDir(updatesDirArg)
            }
            val cfg = settings.config.first()
            val stats = repo.getStats()
            JSONObject()
                .put("updated", backupDirArg.isNotEmpty() || updatesDirArg.isNotEmpty())
                .put("app", "Minis CRM")
                .put("package", context.packageName)
                .put("version", BuildConfig.VERSION_NAME)
                .put("backup_dir", cfg.backupDir)
                .put("updates_dir", cfg.updatesDir)
                .put("mcp_port", cfg.mcpPort)
                .put("mcp_bind", cfg.bindHost)
                .put("mcp_allow_write", cfg.mcpAllowWrite)
                .put("last_backup_at", cfg.lastBackupAt)
                .put("stats", stats.toJson())
        }

        "crm_add_attachment" -> {
            requireWriteAllowed()
            val sourcePath = args.optString("source_path", "").trim()
            require(sourcePath.isNotEmpty()) { "source_path is required" }
            require(sourcePath.startsWith("/")) {
                "source_path must be an absolute path (starting with /): $sourcePath"
            }
            val source = File(sourcePath)
            require(source.isFile) { "Source file not found: $sourcePath" }
            require(source.canRead()) { "Source file is not readable: $sourcePath" }

            val objectIdArg = args.optLongOrNull("object_id")
            val objectNameArg = args.optString("object_name", "").trim()
            val obj = when {
                objectIdArg != null -> repo.getObject(objectIdArg)
                    ?: error("Object not found: id $objectIdArg")
                objectNameArg.isNotEmpty() -> repo.findObjectByName(objectNameArg)
                    ?: error("Object not found: $objectNameArg")
                else -> error("Specify object_id or exact object_name")
            }

            val requestedName = args.optString("file_name", "").trim().ifBlank { source.name }
            val cleanName = requestedName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
                .ifBlank { "attachment_${System.currentTimeMillis()}" }
            val safeObjDir = obj.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "object_${obj.id}" }
            val base = cleanName.substringBeforeLast('.', cleanName)
            val ext = cleanName.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
            var target = File(repo.attachmentsRoot, "Objects/$safeObjDir/$cleanName")
            var counter = 1
            while (target.exists()) {
                target = File(repo.attachmentsRoot, "Objects/$safeObjDir/${base}_$counter$ext")
                counter++
            }
            val relPath = target.relativeTo(repo.attachmentsRoot).path.replace('\\', '/')
            target.parentFile?.mkdirs()
            source.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            val storedName = target.name
            val saved = runCatching {
                repo.addAttachment(
                    CrmAttachment(
                        objectId = obj.id,
                        objectName = obj.name,
                        fileName = storedName,
                        relativePath = relPath,
                        mimeType = CrmBackupManager.guessMimeType(storedName),
                        sizeBytes = target.length(),
                        notes = args.optString("notes", "").trim(),
                    ),
                )
            }.getOrElse { err ->
                runCatching { target.delete() }
                throw err
            }
            JSONObject().put("saved", true).put("attachment", saved.toJson())
        }

        "crm_board_update_settings" -> {
            requireWriteAllowed()
            if (args.has("url")) settings.setBoardUrl(args.getString("url"))
            if (args.has("truck")) settings.setBoardTruck(args.getString("truck"))
            val cfg = settings.config.first()
            JSONObject()
                .put("updated", true)
                .put("board_url", cfg.boardUrl)
                .put("board_truck", cfg.boardTruck)
        }

        "crm_sync_drive" -> {
            val runNow = args.optBoolean("run", true)
            val cfg = settings.config.first()
            if (!runNow) {
                JSONObject()
                    .put("enabled", cfg.driveSyncEnabled)
                    .put("configured", cfg.isDriveSyncConfigured)
                    .put("device_name", cfg.driveSyncDeviceName)
                    .put("last_sync_at", cfg.driveLastSyncAt)
                    .put("last_sync_summary", cfg.driveLastSyncSummary)
                    .put("last_sync_error", cfg.driveLastSyncError)
            } else {
                val runner = driveSyncRunner ?: error("Drive sync runner is not attached")
                val res = runner().getOrThrow()
                res.toJson()
            }
        }

        else -> error("Unknown tool: $name")
    }

    private fun JSONObject.optLongOrNull(key: String): Long? =
        if (has(key) && !isNull(key)) optLong(key, 0L).takeIf { it > 0L } else null

    private fun JSONObject.optStringOr(key: String, fallback: String): String =
        if (has(key) && !isNull(key)) optString(key, fallback) else fallback

    private fun jsonRpcResult(id: Any, result: JSONObject): JSONObject =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("result", result)

    private fun jsonRpcError(id: Any, code: Int, message: String): JSONObject =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("error", JSONObject().put("code", code).put("message", message))
}
