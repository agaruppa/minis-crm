package io.github.agaruppa.miniscrm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.agaruppa.miniscrm.board.BoardJob
import io.github.agaruppa.miniscrm.data.CrmConfig
import io.github.agaruppa.miniscrm.db.CrmClient
import io.github.agaruppa.miniscrm.db.CrmContractor
import io.github.agaruppa.miniscrm.db.CrmEntityType
import io.github.agaruppa.miniscrm.db.CrmObject
import io.github.agaruppa.miniscrm.db.CrmReport
import io.github.agaruppa.miniscrm.db.CrmTenant
import io.github.agaruppa.miniscrm.db.CrmWorkPlan
import io.github.agaruppa.miniscrm.db.SearchHit

@Composable
fun HomeScreen(
    config: CrmConfig,
    ui: CrmUiState,
    mcpRunningPort: Int?,
    syncInProgress: Boolean,
    focusTrigger: Int,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onSelectTab: (MainTab) -> Unit,
    onToggleTabPin: (MainTab) -> Unit,
    onMoveTab: (MainTab, Int) -> Unit,
    onResetTabLayout: () -> Unit,
    onOpenObject: (Long) -> Unit,
    onOpenClient: (Long) -> Unit,
    onOpenReport: (Long) -> Unit,
    onOpenWorkPlan: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onSyncDriveNow: () -> Unit,
    onRefreshBoard: () -> Unit,
    onNewObject: (prefillName: String, prefillAddress: String) -> Unit,
    onNewClient: () -> Unit,
    onNewReport: (prefillObjectId: Long?, prefillObjectName: String, prefillRef: String) -> Unit,
    onNewWorkPlan: (prefillObjectId: Long?, prefillObjectName: String, prefillWo: String) -> Unit,
    onClearBanner: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val snackbarHost = remember { SnackbarHostState() }
    var showAddMenu by remember { mutableStateOf(false) }
    var showTabOrderSheet by remember { mutableStateOf(false) }
    val orderedTabs = remember(config.tabOrder, config.pinnedTabs) {
        MainTab.resolveOrder(config.tabOrder, config.pinnedTabs)
    }
    val pinnedTabSet = remember(config.pinnedTabs) {
        MainTab.resolvePinned(config.pinnedTabs).toSet()
    }

    if (showTabOrderSheet) {
        TabOrderSheet(
            tabOrder = config.tabOrder,
            pinnedTabs = config.pinnedTabs,
            onTogglePin = onToggleTabPin,
            onMove = onMoveTab,
            onReset = onResetTabLayout,
            onDismiss = { showTabOrderSheet = false },
        )
    }

    LaunchedEffect(focusTrigger) {
        if (focusTrigger > 0) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(ui.statusBanner) {
        val msg = ui.statusBanner ?: return@LaunchedEffect
        snackbarHost.showSnackbar(msg)
        onClearBanner()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHost) },
        floatingActionButton = {
            Box {
                FloatingActionButton(onClick = { showAddMenu = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Создать")
                }
                DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Новый объект / здание") },
                        onClick = { showAddMenu = false; onNewObject("", "") },
                    )
                    DropdownMenuItem(
                        text = { Text("Новый клиент") },
                        onClick = { showAddMenu = false; onNewClient() },
                    )
                    DropdownMenuItem(
                        text = { Text("Новый отчёт") },
                        onClick = { showAddMenu = false; onNewReport(null, "", "") },
                    )
                    DropdownMenuItem(
                        text = { Text("Новый план работ") },
                        onClick = { showAddMenu = false; onNewWorkPlan(null, "", "") },
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
        ) {
            Spacer(Modifier.height(8.dp))

            // Top bar: Search + Settings
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = ui.query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                    placeholder = { Text("Поиск: объект, адрес, код, клиент…") },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (ui.query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(ui.query) }),
                )
                Spacer(Modifier.width(4.dp))
                if (config.driveSyncEnabled && config.isDriveSyncConfigured) {
                    IconButton(onClick = onSyncDriveNow, enabled = !syncInProgress) {
                        if (syncInProgress) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                Icons.Default.CloudSync,
                                contentDescription = "Синхронизировать Drive",
                                tint = if (config.driveLastSyncError.isNotBlank()) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Настройки")
                }
            }

            // Status strip (counts + MCP indicator)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${ui.stats.objects} объ. · ${ui.stats.clients} кл. · ${ui.stats.reports} отч.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (mcpRunningPort != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = "MCP :$mcpRunningPort",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            if (ui.query.isNotBlank()) {
                SearchResultsList(
                    hits = ui.searchHits,
                    onOpenObject = onOpenObject,
                    onOpenClient = onOpenClient,
                    onOpenReport = onOpenReport,
                    onOpenWorkPlan = onOpenWorkPlan,
                )
            } else {
                // Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        orderedTabs.forEach { tab ->
                            val isPinned = tab in pinnedTabSet
                            FilterChip(
                                selected = ui.selectedTab == tab,
                                onClick = { onSelectTab(tab) },
                                leadingIcon = if (isPinned) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.PushPin,
                                            contentDescription = "Закреплено",
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                    IconButton(
                        onClick = { showTabOrderSheet = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "Порядок и закрепление вкладок",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                when (ui.selectedTab) {
                    MainTab.OBJECTS -> ObjectsList(ui.objects, onOpenObject)
                    MainTab.BOARD -> BoardTab(
                        config = config,
                        ui = ui,
                        onRefresh = onRefreshBoard,
                        onOpenObject = onOpenObject,
                        onNewObject = onNewObject,
                        onNewClient = onNewClient,
                        onNewReport = onNewReport,
                    )
                    MainTab.CLIENTS -> ClientsList(ui.clients, onOpenClient)
                    MainTab.REPORTS -> ReportsList(ui.reports, onOpenReport)
                    MainTab.MORE -> MoreTab(
                        tenants = ui.tenants,
                        contractors = ui.contractors,
                        workPlans = ui.workPlans,
                        onOpenObject = onOpenObject,
                        onOpenWorkPlan = onOpenWorkPlan,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchResultsList(
    hits: List<SearchHit>,
    onOpenObject: (Long) -> Unit,
    onOpenClient: (Long) -> Unit,
    onOpenReport: (Long) -> Unit,
    onOpenWorkPlan: (Long) -> Unit,
) {
    if (hits.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Ничего не найдено", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(top = 6.dp, bottom = 84.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(hits, key = { "${it.type.wire}:${it.entityId}" }) { hit ->
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        when (hit.type) {
                            CrmEntityType.OBJECT -> onOpenObject(hit.entityId)
                            CrmEntityType.CLIENT -> onOpenClient(hit.entityId)
                            CrmEntityType.REPORT -> onOpenReport(hit.entityId)
                            CrmEntityType.WORK_PLAN -> onOpenWorkPlan(hit.entityId)
                            CrmEntityType.TENANT, CrmEntityType.CONTRACTOR -> Unit
                        }
                    },
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                hit.type.labelRu,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            hit.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hit.subtitle.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            hit.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hit.snippet.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            hit.snippet,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ObjectsList(objects: List<CrmObject>, onOpenObject: (Long) -> Unit) {
    if (objects.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "Объектов пока нет.\nИмпортируйте crm-all.json в Настройках или нажмите +",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(objects, key = { it.id }) { obj ->
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenObject(obj.id) },
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            obj.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (obj.lastVisit.isNotBlank()) {
                            Text(
                                obj.lastVisit,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (obj.ownerName.isNotBlank()) {
                        Text(
                            obj.ownerName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (obj.address.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            obj.address,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (obj.roofSystem.isNotBlank() || obj.accessCode.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (obj.accessCode.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        "Код: ${obj.accessCode}",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            if (obj.roofSystem.isNotBlank()) {
                                Text(
                                    obj.roofSystem,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardTab(
    config: CrmConfig,
    ui: CrmUiState,
    onRefresh: () -> Unit,
    onOpenObject: (Long) -> Unit,
    onNewObject: (String, String) -> Unit,
    onNewClient: () -> Unit,
    onNewReport: (Long?, String, String) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Трак ${config.boardTruck}" +
                                    (ui.board?.myAssignment?.crewName?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = ui.board?.boardDate?.ifBlank { "Online Dispatch Board" } ?: "Нажмите обновить",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        IconButton(onClick = onRefresh, enabled = !ui.boardLoading) {
                            if (ui.boardLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "Обновить")
                            }
                        }
                    }
                    ui.board?.myAssignment?.members?.takeIf { it.isNotEmpty() }?.let { members ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Бригада: ${members.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    ui.board?.fetchedAt?.takeIf { it.isNotBlank() }?.let { ts ->
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Обновлено: $ts",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                        )
                    }
                }
            }
        }

        if (ui.boardError != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        ui.boardError,
                        modifier = Modifier.padding(14.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        val jobs = ui.board?.myAssignment?.jobs.orEmpty()
        if (ui.board != null && jobs.isEmpty()) {
            item {
                Text(
                    "Заданий для трака ${config.boardTruck} на доске не найдено.",
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(jobs) { job ->
            BoardJobCard(
                job = job,
                onOpenObject = onOpenObject,
                onNewObject = onNewObject,
                onNewClient = onNewClient,
                onNewReport = onNewReport,
            )
        }
    }
}

@Composable
private fun BoardJobCard(
    job: BoardJob,
    onOpenObject: (Long) -> Unit,
    onNewObject: (String, String) -> Unit,
    onNewClient: () -> Unit,
    onNewReport: (Long?, String, String) -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = if (job.isOff) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        job.slot,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                if (job.workOrder.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "WO ${job.workOrder}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                job.siteText.ifBlank { job.rawText },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            if (!job.isOff) {
                Spacer(Modifier.height(10.dp))
                if (job.matchedObjectId != null && job.matchedObjectName != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onOpenObject(job.matchedObjectId) }) {
                            Text("Открыть: ${job.matchedObjectName.take(18)}")
                        }
                        OutlinedButton(onClick = {
                            onNewReport(job.matchedObjectId, job.matchedObjectName, job.workOrder)
                        }) {
                            Text("+ Отчёт")
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            onNewObject(job.siteText.ifBlank { job.rawText }, job.siteText)
                        }) {
                            Text("+ Объект")
                        }
                        OutlinedButton(onClick = onNewClient) {
                            Text("+ Клиент")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClientsList(clients: List<CrmClient>, onOpenClient: (Long) -> Unit) {
    if (clients.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Клиентов пока нет", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(clients, key = { it.id }) { c ->
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenClient(c.id) },
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (c.phone.isNotBlank()) {
                        Text(c.phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (c.address.isNotBlank()) {
                        Text(c.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportsList(reports: List<CrmReport>, onOpenReport: (Long) -> Unit) {
    if (reports.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Отчётов пока нет", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(reports, key = { it.id }) { r ->
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenReport(r.id) },
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            r.objectName.ifBlank { r.displayTitle },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(r.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val meta = listOf(r.kind, r.ref, r.tenant, r.unit, r.status)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (r.body.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            r.body.replace("\n", " "),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreTab(
    tenants: List<CrmTenant>,
    contractors: List<CrmContractor>,
    workPlans: List<CrmWorkPlan>,
    onOpenObject: (Long) -> Unit,
    onOpenWorkPlan: (Long) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                "Планы работ (${workPlans.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        items(workPlans, key = { "wp_${it.id}" }) { wp ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenWorkPlan(wp.id) },
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(wp.displayTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (wp.body.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(wp.body.take(140), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        item {
            Text(
                "Арендаторы (${tenants.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        items(tenants, key = { "tn_${it.id}" }) { t ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = t.objectId != null) { t.objectId?.let(onOpenObject) },
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        "${t.displayName}${if (t.unit.isNotBlank()) " (Unit ${t.unit})" else ""}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (t.buildingName.isNotBlank()) {
                        Text(t.buildingName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    val contact = listOf(t.contactName, t.contactPhone, t.contactEmail).filter { it.isNotBlank() }.joinToString(" · ")
                    if (contact.isNotBlank()) {
                        Text(contact, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            Text(
                "Подрядчики (${contractors.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        items(contractors, key = { "ct_${it.id}" }) { c ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = c.objectId != null) { c.objectId?.let(onOpenObject) },
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(c.company, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val meta = listOf(c.role, c.buildingName, c.phone, c.email).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
