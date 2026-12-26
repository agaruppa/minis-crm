package io.github.agaruppa.miniscrm.board

import android.content.Context
import io.github.agaruppa.miniscrm.db.CrmEntityType
import io.github.agaruppa.miniscrm.db.CrmRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class DispatchBoardClient(
    private val context: Context,
    private val repo: CrmRepository,
) {
    private val cacheFile: File by lazy { File(context.filesDir, "dispatch_board_cache.json") }

    suspend fun loadCached(): DispatchBoardSnapshot? = withContext(Dispatchers.IO) {
        if (!cacheFile.isFile) return@withContext null
        runCatching {
            val snap = DispatchBoardSnapshot.fromJson(JSONObject(cacheFile.readText(Charsets.UTF_8)))
            enrichWithCrmMatches(snap)
        }.getOrNull()
    }

    suspend fun fetchAndMatch(boardUrl: String, targetTruck: String): Result<DispatchBoardSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(boardUrl.isNotBlank()) { "Ссылка на online board не задана" }
                val csvUrl = DispatchBoardParser.toCsvExportUrl(boardUrl)
                val csvText = downloadText(csvUrl)
                val fetchedAt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .withZone(ZoneId.systemDefault())
                    .format(Instant.now())
                val parsed = DispatchBoardParser.parseBoard(
                    csvText = csvText,
                    targetTruck = targetTruck,
                    sourceUrl = boardUrl,
                    fetchedAt = fetchedAt,
                )
                val enriched = enrichWithCrmMatches(parsed)
                runCatching { cacheFile.writeText(enriched.toJson().toString(2), Charsets.UTF_8) }
                enriched
            }
        }

    private suspend fun enrichWithCrmMatches(snap: DispatchBoardSnapshot): DispatchBoardSnapshot {
        val allObjects = repo.listObjects(limit = 1000)

        suspend fun enrichAssignment(a: BoardCrewAssignment): BoardCrewAssignment {
            val enrichedJobs = a.jobs.map { job ->
                if (job.isOff || job.siteText.isBlank()) {
                    job
                } else {
                    val matched = findBestObjectMatch(job.siteText, allObjects)
                    if (matched != null) {
                        job.copy(matchedObjectId = matched.first, matchedObjectName = matched.second)
                    } else {
                        job
                    }
                }
            }
            return a.copy(jobs = enrichedJobs)
        }

        val enrichedMy = snap.myAssignment?.let { enrichAssignment(it) }
        val enrichedAll = snap.allAssignments.map { enrichAssignment(it) }
        return snap.copy(myAssignment = enrichedMy, allAssignments = enrichedAll)
    }

    private suspend fun findBestObjectMatch(
        siteText: String,
        allObjects: List<io.github.agaruppa.miniscrm.db.CrmObject>,
    ): Pair<Long, String>? {
        val norm = siteText.lowercase().trim()
        if (norm.length < 3) return null

        // 1. Direct name or street address substring match
        allObjects.firstOrNull { obj ->
            val objName = obj.name.lowercase()
            val objAddr = obj.address.lowercase()
            (objName.length >= 3 && (norm.contains(objName) || objName.contains(norm))) ||
                (objAddr.length >= 5 && (norm.contains(objAddr.substringBefore(',').trim()) || objAddr.contains(norm)))
        }?.let { return it.id to it.name }

        // 2. FTS search fallback by first significant tokens (e.g. street number + street name)
        val tokens = norm.split(Regex("[^a-zа-я0-9]+")).filter { it.length >= 2 }.take(3)
        if (tokens.isNotEmpty()) {
            val hits = repo.search(tokens.joinToString(" "), setOf(CrmEntityType.OBJECT), limit = 3)
            hits.firstOrNull()?.let { return it.entityId to it.title }
        }
        return null
    }

    private fun downloadText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "MinisCRM/1.0")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code при загрузке online board")
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
