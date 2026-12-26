package io.github.agaruppa.miniscrm.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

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
                name TEXT NOT NULL UNIQUE COLLATE NOCASE,
                phone TEXT NOT NULL DEFAULT '',
                address TEXT NOT NULL DEFAULT '',
                created TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '',
                updated_at TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE objects (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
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

        db.execSQL(
            """
            CREATE TABLE reports (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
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

        db.execSQL(
            """
            CREATE TABLE tenants (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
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

        db.execSQL(
            """
            CREATE TABLE contractors (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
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

        db.execSQL(
            """
            CREATE TABLE work_plans (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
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

        db.execSQL(
            """
            CREATE TABLE attachments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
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
        // v1 initial schema
    }

    companion object {
        const val DB_NAME = "minis_crm.sqlite"
        const val DB_VERSION = 1
    }
}
