package io.github.agaruppa.miniscrm

import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.miniscrm.data.AttachmentExporter
import io.github.agaruppa.miniscrm.db.CrmAttachment
import io.github.agaruppa.miniscrm.db.CrmBackupManager
import io.github.agaruppa.miniscrm.db.CrmClient
import io.github.agaruppa.miniscrm.db.CrmDatabaseHelper
import io.github.agaruppa.miniscrm.db.CrmObject
import io.github.agaruppa.miniscrm.db.CrmReport
import io.github.agaruppa.miniscrm.db.CrmRepository
import io.github.agaruppa.miniscrm.sync.DriveSyncEngine
import io.github.agaruppa.miniscrm.sync.DriveSyncTransport
import io.github.agaruppa.miniscrm.sync.RemoteFileDescriptor
import io.github.agaruppa.miniscrm.sync.RemoteListing
import io.github.agaruppa.miniscrm.sync.RemoteStateDescriptor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DriveSyncAndMediaTest {

    private class FakeDriveTransport : DriveSyncTransport {
        val states = LinkedHashMap<String, String>() // deviceId -> json
        val files = LinkedHashMap<String, ByteArray>() // relativePath -> bytes

        override suspend fun ping(scriptUrl: String, token: String): String = "Shared Minis CRM"

        override suspend fun list(scriptUrl: String, token: String): RemoteListing = RemoteListing(
            folderName = "Shared Minis CRM",
            states = states.entries.map { (devId, json) ->
                RemoteStateDescriptor(
                    fileId = "state_$devId",
                    name = "device_$devId.json",
                    deviceId = devId,
                    updatedAt = "2026-12-26T20:00:00Z",
                    size = json.length.toLong(),
                )
            },
            files = files.entries.map { (path, bytes) ->
                RemoteFileDescriptor(
                    fileId = "file_$path",
                    path = path,
                    size = bytes.size.toLong(),
                    updatedAt = "2026-12-26T20:00:00Z",
                )
            },
        )

        override suspend fun getState(scriptUrl: String, token: String, fileId: String): String {
            val devId = fileId.removePrefix("state_")
            return states[devId].orEmpty()
        }

        override suspend fun putState(scriptUrl: String, token: String, deviceId: String, content: String) {
            states[deviceId] = content
        }

        override suspend fun uploadFile(
            scriptUrl: String,
            token: String,
            relativePath: String,
            mimeType: String,
            bytes: ByteArray,
        ) {
            files[relativePath] = bytes
        }

        override suspend fun downloadFile(scriptUrl: String, token: String, fileId: String): ByteArray {
            val path = fileId.removePrefix("file_")
            return files[path] ?: error("Missing remote file $path")
        }
    }

    @Test
    fun bidirectionalSyncMergesUpdatesDeletesAndAttachments() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val repoA = CrmRepository(ctx, CrmDatabaseHelper(ctx, "sync_a_${System.nanoTime()}.sqlite"))
        val repoB = CrmRepository(ctx, CrmDatabaseHelper(ctx, "sync_b_${System.nanoTime()}.sqlite"))

        val transport = FakeDriveTransport()
        val engineA = DriveSyncEngine(repoA, transport)
        val engineB = DriveSyncEngine(repoB, transport)

        // Device A creates client, object, report, and roof photo
        val clientA = repoA.upsertClient(CrmClient(name = "Maple Estates", phone = "+1-555-2000"))
        val objA = repoA.upsertObject(
            CrmObject(
                name = "500 Oak Ave",
                ownerName = clientA.name,
                address = "500 Oak Ave",
                accessCode = "#1111",
            ),
        )
        val repA = repoA.upsertReport(
            CrmReport(
                objectId = objA.id,
                objectName = objA.name,
                date = "2026-12-25",
                kind = "inspection",
                body = "Initial roof inspection ok",
            ),
        )
        val photoRel = "Objects/500 Oak Ave/roof_map_${System.nanoTime()}.jpg"
        val photoBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0x03)
        val fileOnA = File(repoA.attachmentsRoot, photoRel).apply {
            parentFile?.mkdirs()
            writeBytes(photoBytes)
        }
        repoA.addAttachment(
            CrmAttachment(
                objectId = objA.id,
                objectName = objA.name,
                fileName = fileOnA.name,
                relativePath = photoRel,
                mimeType = "image/jpeg",
                sizeBytes = photoBytes.size.toLong(),
            ),
        )

        // Device B creates its own object independently
        repoB.upsertObject(CrmObject(name = "777 Pine Rd", address = "777 Pine Rd", accessCode = "#2222"))

        // Sync A -> Drive
        val resA1 = engineA.syncNow("https://script.google.com/exec", "tok", "devA", "Phone A").getOrThrow()
        assertEquals(1, resA1.filesUploaded)

        // Sync B <-> Drive (merges A's data and pushes B's data)
        val localMutBeforeMergeB = repoB.localMutationVersion.value
        val resB1 = engineB.syncNow("https://script.google.com/exec", "tok", "devB", "Phone B").getOrThrow()
        assertTrue(resB1.recordsUpserted >= 4)
        // Incoming sync merge must NOT bump localMutationVersion (no sync loop!)
        assertEquals(localMutBeforeMergeB, repoB.localMutationVersion.value)

        // Verify Device B received A's client, object, report, attachment and FK links
        val objAOnB = repoB.findObjectByName("500 Oak Ave")
        assertNotNull(objAOnB)
        assertEquals("#1111", objAOnB!!.accessCode)
        assertNotNull(objAOnB.clientId)
        assertEquals(1, repoB.listReports(objectId = objAOnB.id).size)
        assertArrayEquals(photoBytes, transport.files[photoRel])

        // Sync A <- Drive (receives 777 Pine Rd from B)
        engineA.syncNow("https://script.google.com/exec", "tok", "devA", "Phone A").getOrThrow()
        assertNotNull(repoA.findObjectByName("777 Pine Rd"))

        // Now Device B updates 500 Oak Ave accessCode, while Device A deletes repA
        Thread.sleep(20)
        repoB.upsertObject(objAOnB.copy(accessCode = "#9999"))
        assertTrue(repoA.deleteReport(repA.id))

        // Sync both ways
        engineB.syncNow("https://script.google.com/exec", "tok", "devB", "Phone B").getOrThrow()
        engineA.syncNow("https://script.google.com/exec", "tok", "devA", "Phone A").getOrThrow()
        engineB.syncNow("https://script.google.com/exec", "tok", "devB", "Phone B").getOrThrow()

        // Both devices converge: updated accessCode + deleted report does not resurrect
        assertEquals("#9999", repoA.findObjectByName("500 Oak Ave")?.accessCode)
        assertEquals("#9999", repoB.findObjectByName("500 Oak Ave")?.accessCode)
        assertTrue(repoA.listReports().isEmpty())
        assertTrue(repoB.listReports().isEmpty())
    }

    @Test
    fun noMediaFileCreatedInAttachmentsAndBackupDirs() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val repo = CrmRepository(ctx, CrmDatabaseHelper(ctx, "nomedia_${System.nanoTime()}.sqlite"))
        val backupMgr = CrmBackupManager(repo)

        // Accessing attachmentsRoot creates .nomedia
        assertTrue(File(repo.attachmentsRoot, AttachmentExporter.NOMEDIA_FILE).isFile)

        // Exporting backup creates .nomedia in root, snapshot, and latest dirs
        val backupRoot = File(ctx.cacheDir, "nomedia_backup_${System.nanoTime()}")
        val summary = backupMgr.exportBackup(backupRoot.absolutePath)
        assertTrue(File(backupRoot, AttachmentExporter.NOMEDIA_FILE).isFile)
        assertTrue(File(summary.dirPath, AttachmentExporter.NOMEDIA_FILE).isFile)
        assertTrue(File(backupRoot, "latest/${AttachmentExporter.NOMEDIA_FILE}").isFile)
        assertFalse(File(summary.dirPath, "files").list()?.contains("nonexistent") == true)
    }
}
