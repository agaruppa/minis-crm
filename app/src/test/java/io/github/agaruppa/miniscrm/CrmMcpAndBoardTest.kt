package io.github.agaruppa.miniscrm

import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.miniscrm.board.DispatchBoardParser
import io.github.agaruppa.miniscrm.data.CrmSettingsStore
import io.github.agaruppa.miniscrm.db.CrmBackupManager
import io.github.agaruppa.miniscrm.db.CrmDatabaseHelper
import io.github.agaruppa.miniscrm.db.CrmRepository
import io.github.agaruppa.miniscrm.mcp.CrmMcpHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CrmMcpAndBoardTest {

    @Test
    fun mcpFullReadWriteLifecycle() = runBlocking(Dispatchers.IO) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val settings = CrmSettingsStore(ctx)
        val repo = CrmRepository(ctx, CrmDatabaseHelper(ctx, "test_mcp_${System.nanoTime()}.sqlite"))
        val handler = CrmMcpHandler(ctx, settings, repo, CrmBackupManager(repo))

        // tools/list
        val listResp = JSONObject(handler.handleJsonRpc("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""))
        val tools = listResp.getJSONObject("result").getJSONArray("tools")
        assertTrue(tools.length() >= 18)

        // upsert client + object + report
        val clientResp = callTool(handler, "crm_upsert_client", JSONObject().put("name", "Transit Corp").put("phone", "555-0199"))
        assertTrue(clientResp.getBoolean("saved"))

        val objResp = callTool(
            handler,
            "crm_upsert_object",
            JSONObject()
                .put("name", "Central Station")
                .put("owner", "Transit Corp")
                .put("address", "79 Station St, Example City")
                .put("access_code", "4411"),
        )
        assertTrue(objResp.getBoolean("saved"))

        val repResp = callTool(
            handler,
            "crm_upsert_report",
            JSONObject()
                .put("object", "Central Station")
                .put("date", "2026-12-26")
                .put("kind", "repair")
                .put("ref", "26-1501")
                .put("body", "Patched EPDM seam near canopy."),
        )
        assertTrue(repResp.getBoolean("saved"))

        // get_object returns everything in 1 call
        val detail = callTool(handler, "crm_get_object", JSONObject().put("name", "Central Station"))
        assertEquals("4411", detail.getJSONObject("object").getString("access_code"))
        assertEquals("Transit Corp", detail.getJSONObject("client").getString("name"))
        assertEquals(1, detail.getJSONArray("reports").length())

        // search works
        val search = callTool(handler, "crm_search", JSONObject().put("query", "EPDM seam"))
        assertEquals(1, search.getInt("count"))
    }

    private suspend fun callTool(handler: CrmMcpHandler, name: String, args: JSONObject): JSONObject {
        val req = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 42)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", name).put("arguments", args))
        val resp = JSONObject(handler.handleJsonRpc(req.toString()))
        val result = resp.getJSONObject("result")
        assertFalse("Tool $name returned error: $result", result.getBoolean("isError"))
        val text = result.getJSONArray("content").getJSONObject(0).getString("text")
        return JSONObject(text)
    }

    @Test
    fun mcpUpdateSettingsChangesDirsAndRejectsRelativePaths() = runBlocking(Dispatchers.IO) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val settings = CrmSettingsStore(ctx)
        val repo = CrmRepository(ctx, CrmDatabaseHelper(ctx, "test_settings_${System.nanoTime()}.sqlite"))
        val handler = CrmMcpHandler(ctx, settings, repo, CrmBackupManager(repo))

        val tmpRoot = java.io.File(System.getProperty("java.io.tmpdir")!!)
        val backupDir = java.io.File(tmpRoot, "crm_backup_${System.nanoTime()}").absolutePath
        val updatesDir = java.io.File(tmpRoot, "crm_updates_${System.nanoTime()}").absolutePath

        val resp = callTool(
            handler,
            "crm_update_settings",
            JSONObject().put("backup_dir", backupDir).put("updates_dir", updatesDir),
        )
        assertTrue(resp.getBoolean("updated"))
        assertEquals(backupDir, resp.getString("backup_dir"))
        assertEquals(updatesDir, resp.getString("updates_dir"))
        assertTrue(resp.has("mcp_port"))
        assertTrue(java.io.File(backupDir).isDirectory)
        assertTrue(java.io.File(updatesDir).isDirectory)

        val cfg = settings.config.first()
        assertEquals(backupDir, cfg.backupDir)
        assertEquals(updatesDir, cfg.updatesDir)

        // relative path must be rejected and must not change settings
        val badReq = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 43)
            .put("method", "tools/call")
            .put(
                "params",
                JSONObject()
                    .put("name", "crm_update_settings")
                    .put("arguments", JSONObject().put("backup_dir", "relative/path")),
            )
        val badResp = JSONObject(handler.handleJsonRpc(badReq.toString()))
        val badResult = badResp.getJSONObject("result")
        assertTrue(badResult.getBoolean("isError"))
        assertTrue(badResult.getJSONArray("content").getJSONObject(0).getString("text").contains("absolute"))
        assertEquals(backupDir, settings.config.first().backupDir)
    }

    @Test
    fun mcpAddAttachmentCopiesFileAndValidatesInput() = runBlocking(Dispatchers.IO) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val settings = CrmSettingsStore(ctx)
        val repo = CrmRepository(ctx, CrmDatabaseHelper(ctx, "test_attach_${System.nanoTime()}.sqlite"))
        val handler = CrmMcpHandler(ctx, settings, repo, CrmBackupManager(repo))

        callTool(handler, "crm_upsert_object", JSONObject().put("name", "Harbour Depot").put("address", "12 Dock Rd"))

        // source file on the "device"
        val tmpRoot = java.io.File(System.getProperty("java.io.tmpdir")!!)
        val src = java.io.File(tmpRoot, "roof-map-${System.nanoTime()}.jpg")
        src.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7))

        val resp = callTool(
            handler,
            "crm_add_attachment",
            JSONObject()
                .put("object_name", "Harbour Depot")
                .put("source_path", src.absolutePath)
                .put("notes", "Roof map"),
        )
        assertTrue(resp.getBoolean("saved"))
        val att = resp.getJSONObject("attachment")
        assertTrue(att.getLong("id") > 0L)
        assertTrue(att.getLong("object_id") > 0L)
        assertEquals("Harbour Depot", att.getString("object"))
        assertEquals(src.name, att.getString("file_name"))
        assertEquals(7L, att.getLong("size_bytes"))
        assertEquals("image/jpeg", att.getString("mime_type"))
        assertEquals("Roof map", att.getString("notes"))
        assertTrue(att.getString("relative_path").startsWith("Objects/Harbour Depot/"))

        // record is in the DB and the file is copied into the app attachments folder
        val stored = repo.listAttachments(att.getLong("object_id"))
        assertEquals(1, stored.size)
        val copied = repo.resolveAttachmentFile(stored[0])
        assertTrue(copied.isFile)
        assertEquals(7L, copied.length())
        assertEquals(7L, stored[0].sizeBytes)

        // explicit file_name is honoured
        val resp2 = callTool(
            handler,
            "crm_add_attachment",
            JSONObject()
                .put("object_id", att.getLong("object_id"))
                .put("source_path", src.absolutePath)
                .put("file_name", "map-2026.jpg"),
        )
        assertEquals("map-2026.jpg", resp2.getJSONObject("attachment").getString("file_name"))
        assertEquals(2, repo.listAttachments(att.getLong("object_id")).size)

        // errors must not change the DB
        val missing = callToolError(
            handler,
            "crm_add_attachment",
            JSONObject().put("object_name", "Harbour Depot").put("source_path", "/nonexistent/path/roof.jpg"),
        )
        assertTrue(missing.contains("not found", ignoreCase = true))

        val relative = callToolError(
            handler,
            "crm_add_attachment",
            JSONObject().put("object_name", "Harbour Depot").put("source_path", "relative/roof.jpg"),
        )
        assertTrue(relative.contains("absolute", ignoreCase = true))

        val noObject = callToolError(
            handler,
            "crm_add_attachment",
            JSONObject().put("object_name", "No Such Object").put("source_path", src.absolutePath),
        )
        assertTrue(noObject.contains("not found", ignoreCase = true))

        assertEquals(2, repo.listAttachments(att.getLong("object_id")).size)
        assertTrue(src.isFile)
    }

    private suspend fun callToolError(handler: CrmMcpHandler, name: String, args: JSONObject): String {
        val req = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 77)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", name).put("arguments", args))
        val resp = JSONObject(handler.handleJsonRpc(req.toString()))
        val result = resp.getJSONObject("result")
        assertTrue("Tool $name was expected to fail: $result", result.getBoolean("isError"))
        return result.getJSONArray("content").getJSONObject(0).getString("text")
    }

    @Test
    fun googleSheetsBoardParserExtractsTruckAndJobs() {
        val url = "https://docs.google.com/spreadsheets/d/EXAMPLE_SHEET_ID_12345/edit?usp=drivesdk"
        assertEquals(
            "https://docs.google.com/spreadsheets/d/EXAMPLE_SHEET_ID_12345/export?format=csv",
            DispatchBoardParser.toCsvExportUrl(url),
        )

        val csv = """
            :),,,DAILY DISPATCH BOARD,,,,,,,,,DATE:,"Tuesday, Dec 29, 2026",,
            ,,,,,,,,,,,,,,,
            CREW,Alpha Crew,Beta Crew,Gamma Crew,
            TRUCK,201,202,203,
            JOB 1,26-1434                    100 Main St Unit 10,Off,Off,
            JOB 2,26-1422                    200 Oak Ave,,,
            NAMES,Alex,Sam,Chris,
            ,Pat,Jordan,Taylor,
        """.trimIndent()

        val snap = DispatchBoardParser.parseBoard(csv, targetTruck = "201")
        assertEquals("Tuesday, Dec 29, 2026", snap.boardDate)
        val my = snap.myAssignment
        assertNotNull(my)
        assertEquals("Alpha Crew", my!!.crewName)
        assertEquals(listOf("Alex", "Pat"), my.members)
        assertEquals(2, my.jobs.size)
        assertEquals("26-1434", my.jobs[0].workOrder)
        assertEquals("100 Main St Unit 10", my.jobs[0].siteText)
        assertFalse(my.jobs[0].isOff)
        assertEquals("26-1422", my.jobs[1].workOrder)
        assertEquals("200 Oak Ave", my.jobs[1].siteText)
    }
}
