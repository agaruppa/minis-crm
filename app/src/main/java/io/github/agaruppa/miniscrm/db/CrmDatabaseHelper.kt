package io.github.agaruppa.miniscrm.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID

class CrmDatabaseHelper(
    context: Context,
    dbName: String = DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE clients (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sync_uid TEXT NOT NULL DEFAULT '',
                name TEXT NOT NULL UNIQUE COLLATE NOCASE,
                phone TEXT NOT NULL DEFAULT '',
                address TEXT NOT NULL DEFAULT '',
                created TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '',
                updated_at TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_clients_sync_uid ON clients(sync_uid)")

        db.execSQL(
            """
            CREATE TABLE objects (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sync_uid TEXT NOT NULL DEFAULT '',
                name TEXT NOT NULL UNIQUE COLLATE NOCASE,
                client_id INTEGER REFERENCES clients(id) ON DELETE SET NULL,
                owner_name TEXT NOT NULL DEFAULT '',
                address TEXT NOT NULL DEFAULT '',
                created TEXT NOT NULL DEFAULT '',
                contact_1_name TEXT NOT NULL DEFAULT '',
                contact_1_phone TEXT NOT NULL DEFAULT '',
                contact_2_name TEXT NOT NULL DEFAULT '',
                contact_2_phone TEXT NOT NULL DEFAULT '',
                contact_3_name TEXT NOT NULL DEFAULT '',
                contact_3_phone TEXT NOT NULL DEFAULT '',
                roof_system TEXT NOT NULL DEFAULT '',
                roof_condition TEXT NOT NULL DEFAULT '',
                access_description TEXT NOT NULL DEFAULT '',
                access_code TEXT NOT NULL DEFAULT '',
                roof_access TEXT NOT NULL DEFAULT '',
                last_visit TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '',
                updated_at TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_objects_client ON objects(client_id)")
        db.execSQL("CREATE INDEX idx_objects_last_visit ON objects(last_visit)")
        db.execSQL("CREATE INDEX idx_objects_sync_uid ON objects(sync_uid)")

        db.execSQL(
            """
            CREATE TABLE reports (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sync_uid TEXT NOT NULL DEFAULT '',
                title TEXT NOT NULL DEFAULT '',
                object_id INTEGER REFERENCES objects(id) ON DELETE SET NULL,
                object_name TEXT NOT NULL DEFAULT '',
                client_id INTEGER REFERENCES clients(id) ON DELETE SET NULL,
                client_name TEXT NOT NULL DEFAULT '',
                date TEXT NOT NULL DEFAULT '',
                kind TEXT NOT NULL DEFAULT '',
                ref TEXT NOT NULL DEFAULT '',
                tenant TEXT NOT NULL DEFAULT '',
                unit TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT '',
                body TEXT NOT NULL DEFAULT '',
                updated_at TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_reports_object ON reports(object_id)")
        db.execSQL("CREATE INDEX idx_reports_client ON reports(client_id)")
        db.execSQL("CREATE INDEX idx_reports_date ON reports(date)")
        db.execSQL("CREATE INDEX idx_reports_sync_uid ON reports(sync_uid)")

        db.execSQL(
            """
            CREATE TABLE tenants (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sync_uid TEXT NOT NULL DEFAULT '',
                name TEXT NOT NULL DEFAULT '',
                object_id INTEGER REFERENCES objects(id) ON DELETE SET NULL,
                building_name TEXT NOT NULL DEFAULT '',
                client_id INTEGER REFERENCES clients(id) ON DELETE SET NULL,
                client_name TEXT NOT NULL DEFAULT '',
                unit TEXT NOT NULL DEFAULT '',
                contact_name TEXT NOT NULL DEFAULT '',
                contact_phone TEXT NOT NULL DEFAULT '',
                contact_email TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '',
                created TEXT NOT NULL DEFAULT '',
                updated_at TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_tenants_object ON tenants(object_id)")
        db.execSQL("CREATE INDEX idx_tenants_client ON tenants(client_id)")
        db.execSQL("CREATE INDEX idx_tenants_sync_uid ON tenants(sync_uid)")

        db.execSQL(
            """
            CREATE TABLE contractors (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sync_uid TEXT NOT NULL DEFAULT '',
                company TEXT NOT NULL,
                role TEXT NOT NULL DEFAULT '',
                object_id INTEGER REFERENCES objects(id) ON DELETE SET NULL,
                building_name TEXT NOT NULL DEFAULT '',
                phone TEXT NOT NULL DEFAULT '',
                email TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '',
                updated_at TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_contractors_object ON contractors(object_id)")
        db.execSQL("CREATE INDEX idx_contractors_sync_uid ON contractors(sync_uid)")

        db.execSQL(
            """
            CREATE TABLE work_plans (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sync_uid TEXT NOT NULL DEFAULT '',
                title TEXT NOT NULL DEFAULT '',
                object_id INTEGER REFERENCES objects(id) ON DELETE SET NULL,
                object_name TEXT NOT NULL DEFAULT '',
                work_order TEXT NOT NULL DEFAULT '',
                body TEXT NOT NULL DEFAULT '',
                updated_at TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_work_plans_object ON work_plans(object_id)")
        db.execSQL("CREATE INDEX idx_work_plans_sync_uid ON work_plans(sync_uid)")

        db.execSQL(
            """
            CREATE TABLE attachments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sync_uid TEXT NOT NULL DEFAULT '',
                object_id INTEGER REFERENCES objects(id) ON DELETE CASCADE,
                object_name TEXT NOT NULL DEFAULT '',
                report_id INTEGER REFERENCES reports(id) ON DELETE SET NULL,
                file_name TEXT NOT NULL,
                relative_path TEXT NOT NULL,
                mime_type TEXT NOT NULL DEFAULT '',
                size_bytes INTEGER NOT NULL DEFAULT 0,
                notes TEXT NOT NULL DEFAULT '',
                created_at TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_attachments_object ON attachments(object_id)")
        db.execSQL("CREATE INDEX idx_attachments_sync_uid ON attachments(sync_uid)")

        db.execSQL(
            """
            CREATE TABLE sync_tombstones (
                entity_type TEXT NOT NULL,
                sync_uid TEXT NOT NULL,
                deleted_at TEXT NOT NULL,
                PRIMARY KEY (entity_type, sync_uid)
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE VIRTUAL TABLE crm_fts USING fts4(
                entity_type,
                entity_id,
                title,
                subtitle,
                content,
                tokenize=unicode61
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            upgradeV1ToV2(db)
        }
    }

    private fun upgradeV1ToV2(db: SQLiteDatabase) {
        val tables = listOf("clients", "objects", "reports", "tenants", "contractors", "work_plans", "attachments")
        for (table in tables) {
            if (!hasColumn(db, table, "sync_uid")) {
                db.execSQL("ALTER TABLE $table ADD COLUMN sync_uid TEXT NOT NULL DEFAULT ''")
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_${table}_sync_uid ON $table(sync_uid)")
        }

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_tombstones (
                entity_type TEXT NOT NULL,
                sync_uid TEXT NOT NULL,
                deleted_at TEXT NOT NULL,
                PRIMARY KEY (entity_type, sync_uid)
            )
            """.trimIndent(),
        )

        backfillSyncUids(db)
    }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIdx >= 0 && c.getString(nameIdx).equals(column, ignoreCase = true)) {
                    return@use true
                }
            }
            false
        }

    private fun backfillSyncUids(db: SQLiteDatabase) {
        backfillTable(db, "clients", "SELECT id, name FROM clients WHERE sync_uid = ''") { c ->
            "client:${c.getString(1).orEmpty().trim().lowercase()}"
        }
        backfillTable(db, "objects", "SELECT id, name FROM objects WHERE sync_uid = ''") { c ->
            "object:${c.getString(1).orEmpty().trim().lowercase()}"
        }
        backfillTable(
            db,
            "reports",
            "SELECT id, object_name, date, kind, ref, title, body FROM reports WHERE sync_uid = ''",
        ) { c ->
            "report:${c.getString(1).orEmpty().trim().lowercase()}|${c.getString(2).orEmpty().trim()}|" +
                "${c.getString(3).orEmpty().trim().lowercase()}|${c.getString(4).orEmpty().trim().lowercase()}|" +
                "${c.getString(5).orEmpty().trim().lowercase()}|${c.getString(6).orEmpty().take(80).trim()}"
        }
        backfillTable(
            db,
            "tenants",
            "SELECT id, building_name, unit, name, contact_phone FROM tenants WHERE sync_uid = ''",
        ) { c ->
            "tenant:${c.getString(1).orEmpty().trim().lowercase()}|${c.getString(2).orEmpty().trim().lowercase()}|" +
                "${c.getString(3).orEmpty().trim().lowercase()}|${c.getString(4).orEmpty().trim()}"
        }
        backfillTable(
            db,
            "contractors",
            "SELECT id, building_name, company, role FROM contractors WHERE sync_uid = ''",
        ) { c ->
            "contractor:${c.getString(1).orEmpty().trim().lowercase()}|${c.getString(2).orEmpty().trim().lowercase()}|" +
                "${c.getString(3).orEmpty().trim().lowercase()}"
        }
        backfillTable(
            db,
            "work_plans",
            "SELECT id, object_name, work_order, title FROM work_plans WHERE sync_uid = ''",
        ) { c ->
            "work_plan:${c.getString(1).orEmpty().trim().lowercase()}|${c.getString(2).orEmpty().trim().lowercase()}|" +
                "${c.getString(3).orEmpty().trim().lowercase()}"
        }
        backfillTable(
            db,
            "attachments",
            "SELECT id, relative_path FROM attachments WHERE sync_uid = ''",
        ) { c ->
            "attachment:${c.getString(1).orEmpty().trim().lowercase()}"
        }
    }

    private fun backfillTable(
        db: SQLiteDatabase,
        table: String,
        query: String,
        seedBuilder: (android.database.Cursor) -> String,
    ) {
        val seen = HashMap<String, Int>()
        val updates = ArrayList<Pair<Long, String>>()
        db.rawQuery(query, null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val baseSeed = seedBuilder(c)
                val count = (seen[baseSeed] ?: 0) + 1
                seen[baseSeed] = count
                val finalSeed = if (count == 1) baseSeed else "$baseSeed#$count"
                updates += id to deterministicSyncUid(finalSeed)
            }
        }
        for ((id, uid) in updates) {
            db.update(
                table,
                ContentValues().apply { put("sync_uid", uid) },
                "id = ?",
                arrayOf(id.toString()),
            )
        }
    }

    companion object {
        const val DB_NAME = "minis_crm.sqlite"
        const val DB_VERSION = 2

        fun deterministicSyncUid(seed: String): String =
            UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()
    }
}
