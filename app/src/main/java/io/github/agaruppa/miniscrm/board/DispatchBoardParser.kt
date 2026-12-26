package io.github.agaruppa.miniscrm.board

import org.json.JSONArray
import org.json.JSONObject

data class BoardJob(
    val slot: String, // "JOB 1", "JOB 2", "JOB SITE", etc.
    val rawText: String,
    val workOrder: String,
    val siteText: String,
    val isOff: Boolean,
    val matchedObjectId: Long? = null,
    val matchedObjectName: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("slot", slot)
        .put("raw", rawText)
        .put("work_order", workOrder)
        .put("site", siteText)
        .put("is_off", isOff)
        .put("matched_object_id", matchedObjectId ?: JSONObject.NULL)
        .put("matched_object_name", matchedObjectName ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = BoardJob(
            slot = o.optString("slot", ""),
            rawText = o.optString("raw", ""),
            workOrder = o.optString("work_order", ""),
            siteText = o.optString("site", ""),
            isOff = o.optBoolean("is_off", false),
            matchedObjectId = if (o.has("matched_object_id") && !o.isNull("matched_object_id")) o.optLong("matched_object_id") else null,
            matchedObjectName = if (o.has("matched_object_name") && !o.isNull("matched_object_name")) o.optString("matched_object_name") else null,
        )
    }
}

data class BoardCrewAssignment(
    val section: String, // "SERVICE & REPAIR" or "PRODUCTION"
    val truck: String,
    val crewName: String,
    val members: List<String>,
    val jobs: List<BoardJob>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("section", section)
        .put("truck", truck)
        .put("crew_name", crewName)
        .put("members", JSONArray(members))
        .put("jobs", JSONArray(jobs.map { it.toJson() }))

    companion object {
        fun fromJson(o: JSONObject): BoardCrewAssignment {
            val membersArr = o.optJSONArray("members") ?: JSONArray()
            val members = (0 until membersArr.length()).mapNotNull { membersArr.optString(it).takeIf(String::isNotBlank) }
            val jobsArr = o.optJSONArray("jobs") ?: JSONArray()
            val jobs = (0 until jobsArr.length()).mapNotNull { jobsArr.optJSONObject(it)?.let(BoardJob::fromJson) }
            return BoardCrewAssignment(
                section = o.optString("section", ""),
                truck = o.optString("truck", ""),
                crewName = o.optString("crew_name", ""),
                members = members,
                jobs = jobs,
            )
        }
    }
}

data class DispatchBoardSnapshot(
    val boardDate: String,
    val fetchedAt: String,
    val sourceUrl: String,
    val targetTruck: String,
    val myAssignment: BoardCrewAssignment?,
    val allAssignments: List<BoardCrewAssignment>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("board_date", boardDate)
        .put("fetched_at", fetchedAt)
        .put("source_url", sourceUrl)
        .put("target_truck", targetTruck)
        .put("my_assignment", myAssignment?.toJson() ?: JSONObject.NULL)
        .put("all_assignments", JSONArray(allAssignments.map { it.toJson() }))

    companion object {
        fun fromJson(o: JSONObject): DispatchBoardSnapshot {
            val allArr = o.optJSONArray("all_assignments") ?: JSONArray()
            val all = (0 until allArr.length()).mapNotNull { allArr.optJSONObject(it)?.let(BoardCrewAssignment::fromJson) }
            val my = o.optJSONObject("my_assignment")?.let(BoardCrewAssignment::fromJson)
            return DispatchBoardSnapshot(
                boardDate = o.optString("board_date", ""),
                fetchedAt = o.optString("fetched_at", ""),
                sourceUrl = o.optString("source_url", ""),
                targetTruck = o.optString("target_truck", ""),
                myAssignment = my,
                allAssignments = all,
            )
        }
    }
}

object DispatchBoardParser {

    private val SHEET_ID_REGEX = Regex("""/spreadsheets/d/([a-zA-Z0-9_-]+)""")
    private val GID_REGEX = Regex("""[?#&]gid=(\d+)""")
    private val WORK_ORDER_REGEX = Regex("""\b(\d{2}-\d{3,5}|\d{5})\b""")

    /** Преобразует обычную ссылку Google Sheets в прямой URL экспорта CSV. */
    fun toCsvExportUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.contains("export?format=csv", ignoreCase = true) || trimmed.endsWith(".csv", ignoreCase = true)) {
            return trimmed
        }
        val idMatch = SHEET_ID_REGEX.find(trimmed) ?: return trimmed
        val sheetId = idMatch.groupValues[1]
        val gid = GID_REGEX.find(trimmed)?.groupValues?.get(1)
        return buildString {
            append("https://docs.google.com/spreadsheets/d/").append(sheetId).append("/export?format=csv")
            if (!gid.isNullOrBlank()) append("&gid=").append(gid)
        }
    }

    /** RFC-4180 CSV-парсер (корректно обрабатывает кавычки, запятые и переносы строк внутри ячеек). */
    fun parseCsv(csvText: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = csvText.length

        while (i < len) {
            val ch = csvText[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && csvText[i + 1] == '"') {
                        cell.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    cell.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(cell.toString())
                        cell.setLength(0)
                    }
                    '\r' -> {
                        // skip CR; LF will terminate row
                    }
                    '\n' -> {
                        currentRow.add(cell.toString())
                        cell.setLength(0)
                        rows.add(currentRow)
                        currentRow = mutableListOf()
                    }
                    else -> cell.append(ch)
                }
            }
            i++
        }
        if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(cell.toString())
            rows.add(currentRow)
        }
        return rows
    }

    fun parseBoard(
        csvText: String,
        targetTruck: String,
        sourceUrl: String = "",
        fetchedAt: String = "",
    ): DispatchBoardSnapshot {
        val rows = parseCsv(csvText)
        val boardDate = extractDate(rows)
        val assignments = mutableListOf<BoardCrewAssignment>()

        for (rIdx in rows.indices) {
            val label = rows[rIdx].firstOrNull()?.trim()?.uppercase().orEmpty()
            if (label != "TRUCK") continue

            val prevLabel = rows.getOrNull(rIdx - 1)?.firstOrNull()?.trim()?.uppercase().orEmpty()
            val prev2Label = rows.getOrNull(rIdx - 2)?.firstOrNull()?.trim()?.uppercase().orEmpty()

            if (prevLabel == "CREW") {
                // SERVICE & REPAIR CREWS layout: CREW -> TRUCK -> JOB 1..N -> NAMES -> ...
                assignments += parseServiceRepairBlock(rows, rIdx)
            } else if (prevLabel.startsWith("JOB #") || prev2Label.startsWith("JOB SITE")) {
                // PRODUCTION CREWS layout: JOB SITE -> JOB # -> TRUCK -> CREW -> ...
                assignments += parseProductionBlock(rows, rIdx)
            }
        }

        val normTarget = targetTruck.trim()
        val my = assignments.firstOrNull { truckMatches(it.truck, normTarget) }
        return DispatchBoardSnapshot(
            boardDate = boardDate,
            fetchedAt = fetchedAt,
            sourceUrl = sourceUrl,
            targetTruck = normTarget,
            myAssignment = my,
            allAssignments = assignments,
        )
    }

    private fun extractDate(rows: List<List<String>>): String {
        for (row in rows.take(5)) {
            for (c in row.indices) {
                if (row[c].trim().equals("DATE:", ignoreCase = true)) {
                    for (next in c + 1 until row.size) {
                        val v = row[next].trim()
                        if (v.isNotEmpty()) return v
                    }
                }
            }
        }
        return ""
    }

    private fun parseServiceRepairBlock(rows: List<List<String>>, truckRowIdx: Int): List<BoardCrewAssignment> {
        val crewRow = rows.getOrNull(truckRowIdx - 1).orEmpty()
        val truckRow = rows[truckRowIdx]

        val jobRowIndices = mutableListOf<Pair<String, Int>>()
        var namesRowIdx = -1
        var scan = truckRowIdx + 1
        while (scan < rows.size && scan < truckRowIdx + 15) {
            val lbl = rows[scan].firstOrNull()?.trim()?.uppercase().orEmpty()
            when {
                lbl.startsWith("JOB") -> jobRowIndices += lbl to scan
                lbl.startsWith("NAME") -> {
                    namesRowIdx = scan
                    break
                }
                lbl.isNotEmpty() && !lbl.startsWith("JOB") -> break
            }
            scan++
        }

        val maxCols = maxOf(crewRow.size, truckRow.size)
        val result = mutableListOf<BoardCrewAssignment>()
        for (col in 1 until maxCols) {
            val truck = truckRow.getOrNull(col)?.trim().orEmpty()
            val crewName = crewRow.getOrNull(col)?.trim().orEmpty()
            if (truck.isEmpty() && crewName.isEmpty()) continue

            val jobs = jobRowIndices.mapNotNull { (slot, r) ->
                val raw = rows[r].getOrNull(col)?.trim().orEmpty()
                if (raw.isEmpty()) null else parseJobCell(slot, raw)
            }

            val members = mutableListOf<String>()
            if (namesRowIdx >= 0) {
                var mr = namesRowIdx
                while (mr < rows.size && mr < namesRowIdx + 10) {
                    if (mr > namesRowIdx && rows[mr].firstOrNull()?.trim().orEmpty().isNotEmpty()) break
                    val m = rows[mr].getOrNull(col)?.trim().orEmpty()
                    if (m.isEmpty()) {
                        if (mr > namesRowIdx) break
                    } else {
                        members += m
                    }
                    mr++
                }
            }

            result += BoardCrewAssignment(
                section = "SERVICE & REPAIR",
                truck = truck,
                crewName = crewName,
                members = members,
                jobs = jobs,
            )
        }
        return result
    }

    private fun parseProductionBlock(rows: List<List<String>>, truckRowIdx: Int): List<BoardCrewAssignment> {
        val jobNumRow = rows.getOrNull(truckRowIdx - 1).orEmpty()
        val jobSiteRow = rows.getOrNull(truckRowIdx - 2).orEmpty()
        val truckRow = rows[truckRowIdx]
        val crewStartIdx = if (rows.getOrNull(truckRowIdx + 1)?.firstOrNull()?.trim()?.uppercase() == "CREW") {
            truckRowIdx + 1
        } else {
            -1
        }

        val maxCols = minOf(maxOf(truckRow.size, jobSiteRow.size), 9) // production columns sit on left side before Trucking Priority
        val result = mutableListOf<BoardCrewAssignment>()
        for (col in 1 until maxCols) {
            val truck = truckRow.getOrNull(col)?.trim().orEmpty()
            val site = jobSiteRow.getOrNull(col)?.trim().orEmpty()
            val jobNum = jobNumRow.getOrNull(col)?.trim().orEmpty()
            if (truck.isEmpty() && site.isEmpty()) continue

            val jobs = if (site.isNotEmpty() || jobNum.isNotEmpty()) {
                val raw = listOf(jobNum, site).filter { it.isNotEmpty() }.joinToString(" ")
                listOf(
                    BoardJob(
                        slot = "JOB SITE",
                        rawText = raw,
                        workOrder = jobNum,
                        siteText = site,
                        isOff = site.equals("Off", ignoreCase = true),
                    ),
                )
            } else {
                emptyList()
            }

            val members = mutableListOf<String>()
            if (crewStartIdx >= 0) {
                var mr = crewStartIdx
                while (mr < rows.size && mr < crewStartIdx + 12) {
                    if (mr > crewStartIdx && rows[mr].firstOrNull()?.trim().orEmpty().isNotEmpty()) break
                    val m = rows[mr].getOrNull(col)?.trim().orEmpty()
                    if (m.isEmpty()) {
                        if (mr > crewStartIdx) break
                    } else {
                        members += m
                    }
                    mr++
                }
            }

            result += BoardCrewAssignment(
                section = "PRODUCTION",
                truck = truck,
                crewName = members.firstOrNull().orEmpty(),
                members = members,
                jobs = jobs,
            )
        }
        return result
    }

    fun parseJobCell(slot: String, raw: String): BoardJob {
        val compact = raw.replace(Regex("\\s+"), " ").trim()
        val isOff = compact.equals("off", ignoreCase = true) ||
            compact.equals("booked off", ignoreCase = true) ||
            compact.equals("sick", ignoreCase = true) ||
            compact.equals("rain day", ignoreCase = true)
        val woMatch = WORK_ORDER_REGEX.find(compact)
        val workOrder = woMatch?.groupValues?.get(1).orEmpty()
        val site = if (woMatch != null) {
            compact.removeRange(woMatch.range)
                .replace(Regex("^[-–—:\\s]+|[-–—:\\s]+$"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
        } else {
            compact
        }
        return BoardJob(
            slot = slot,
            rawText = compact,
            workOrder = workOrder,
            siteText = site,
            isOff = isOff,
        )
    }

    fun truckMatches(cellTruck: String, targetTruck: String): Boolean {
        if (targetTruck.isBlank() || cellTruck.isBlank()) return false
        val tokens = cellTruck.split(Regex("[/,\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }
        return tokens.any { it.equals(targetTruck, ignoreCase = true) }
    }
}
