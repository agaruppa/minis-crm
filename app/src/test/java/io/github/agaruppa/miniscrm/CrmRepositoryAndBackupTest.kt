package io.github.agaruppa.miniscrm

import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.miniscrm.db.CrmBackupManager
import io.github.agaruppa.miniscrm.db.CrmClient
import io.github.agaruppa.miniscrm.db.CrmDatabaseHelper
import io.github.agaruppa.miniscrm.db.CrmEntityType
import io.github.agaruppa.miniscrm.db.CrmObject
import io.github.agaruppa.miniscrm.db.CrmReport
import io.github.agaruppa.miniscrm.db.CrmRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CrmRepositoryAndBackupTest {

    private fun createRepo(name: String): CrmRepository {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        return CrmRepository(ctx, CrmDatabaseHelper(ctx, name))
    }

    @Test
    fun crudSearchAndCascadeRenameWork() = runTest {
        val repo = createRepo("test_crud_${System.nanoTime()}.sqlite")

        val client = repo.upsertClient(CrmClient(name = "Acme Property Corp", phone = "+1-555-010-0100"))
        val obj = repo.upsertObject(
            CrmObject(
                name = "100 Main St",
                ownerName = "Acme Property Corp",
                address = "100 Main St, Example City",
                accessCode = "#4821",
                roofSystem = "Inverted PVC / EPDM",
                contact1Name = "Alex Manager",
                contact1Phone = "+1-555-010-0101",
            ),
        )
        assertEquals(client.id, obj.clientId)

        val report = repo.upsertReport(
            CrmReport(
                objectName = "100 Main St",
                date = "2026-12-20",
                kind = "leak",
                ref = "26-1001",
                status = "open",
                body = "Found membrane puncture near HVAC curb.",
            ),
        )
        assertEquals(obj.id, report.objectId)
        assertEquals(client.id, report.clientId)

        assertEquals("2026-12-20", repo.getObject(obj.id)?.lastVisit)

        val ftsHits = repo.search("membrane puncture")
        assertTrue(ftsHits.any { it.type == CrmEntityType.REPORT && it.entityId == report.id })

        val codeHits = repo.search("#4821")
        assertTrue(codeHits.any { it.type == CrmEntityType.OBJECT && it.entityId == obj.id })

        repo.upsertClient(client.copy(name = "Acme Holdings Ltd"))
        assertEquals("Acme Holdings Ltd", repo.getObject(obj.id)?.ownerName)
    }

    @Test
    fun jsonImportExportAndSqliteRoundTrip() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val repo = createRepo("test_backup_${System.nanoTime()}.sqlite")
        val backupMgr = CrmBackupManager(repo)

        val sampleJson = """
            {
              "clients": [
                {"name": "Northside Medical", "phone": "+1-555-010-1010", "address": "150 Example Rd", "notes": "Clinic"}
              ],
              "objects": [
                {
                  "name": "Northside Medical Centre",
                  "owner": "[[Northside Medical]]",
                  "address": "150 Example Rd, Example City",
                  "contact_1": {"name": "John Doe", "phone": "555-0111"},
                  "roof_system": "BUR + ModBit",
                  "access_code": "9901"
                }
              ],
              "reports": [
                {"object": "Northside Medical Centre", "client": "Northside Medical", "date": "2026-12-10", "kind": "inspection", "ref": "26-1400", "body": "All drains cleared"}
              ],
              "tenants": [
                {"name": "Clinic A", "building": "Northside Medical Centre", "unit": "201", "contact_name": "Jane"}
              ],
              "contractors": [
                {"company": "Example HVAC", "role": "HVAC", "building": "Northside Medical Centre", "phone": "555-0133"}
              ],
              "work_plans": [
                {"object": "Northside Medical Centre", "work_order": "26-1400", "body": "1. Seal pitch pocket\n2. Replace flashing"}
              ],
              "attachments": [
                {"object": "Northside Medical Centre", "file_name": "roof_map.png", "relative_path": "Objects/Northside Medical Centre/roof_map.png"}
              ]
            }
        """.trimIndent()

        val srcFiles = File(ctx.cacheDir, "src_files_${System.nanoTime()}").apply { mkdirs() }
        val dummyMap = File(srcFiles, "Objects/Northside Medical Centre/roof_map.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        assertTrue(dummyMap.isFile)

        val imp = backupMgr.importFromJsonString(sampleJson, srcFiles, replaceAll = true)
        assertEquals(1, imp.clients)
        assertEquals(1, imp.objects)
        assertEquals(1, imp.reports)
        assertEquals(1, imp.tenants)
        assertEquals(1, imp.contractors)
        assertEquals(1, imp.workPlans)
        assertEquals(1, imp.attachments)
        assertEquals(1, imp.filesCopied)

        val detail = repo.getObjectDetail(repo.findObjectByName("Northside Medical Centre")!!.id)
        assertNotNull(detail)
        assertEquals("John Doe", detail!!.obj.contact1Name)
        assertEquals("Northside Medical", detail.client?.name)
        assertEquals(1, detail.workPlans.size)

        val outDir = File(ctx.cacheDir, "backup_out_${System.nanoTime()}")
        val exported = backupMgr.exportBackup(outDir.absolutePath)
        assertTrue(File(exported.jsonPath).isFile)
        assertTrue(File(exported.sqlitePath).isFile)

        val repo2 = createRepo("test_reimport_${System.nanoTime()}.sqlite")
        val reimp = CrmBackupManager(repo2).importFromSqliteFile(File(exported.sqlitePath), replaceAll = true)
        assertEquals(1, reimp.clients)
        assertEquals(1, reimp.objects)
        assertEquals(1, reimp.reports)
        assertEquals(1, reimp.workPlans)
    }
}
