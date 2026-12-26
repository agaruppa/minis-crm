package io.github.agaruppa.miniscrm.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.agaruppa.miniscrm.db.ClientDetail
import io.github.agaruppa.miniscrm.db.CrmAttachment
import io.github.agaruppa.miniscrm.db.CrmObject
import io.github.agaruppa.miniscrm.db.CrmReport
import io.github.agaruppa.miniscrm.db.CrmWorkPlan
import io.github.agaruppa.miniscrm.db.ObjectDetail
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ObjectDetailScreen(
    detail: ObjectDetail,
    resolveFile: (CrmAttachment) -> File,
    onBack: () -> Unit,
    onEditObject: (CrmObject) -> Unit,
    onDeleteObject: (Long) -> Unit,
    onOpenClient: (Long) -> Unit,
    onOpenReport: (Long) -> Unit,
    onNewReport: (Long, String) -> Unit,
    onOpenWorkPlan: (Long) -> Unit,
    onNewWorkPlan: (Long, String) -> Unit,
    onNewTenant: (Long, String) -> Unit,
    onNewContractor: (Long, String) -> Unit,
    onAddAttachment: (Long, String) -> Unit,
    onDeleteAttachment: (Long) -> Unit,
    onDownloadAttachment: (CrmAttachment) -> Unit,
    onOpenExternalFile: (File, String) -> Unit,
    onCallPhone: (String) -> Unit,
    onOpenMaps: (String) -> Unit,
    onCopyText: (String, String) -> Unit,
) {
    val obj = detail.obj
    var confirmDelete by remember { mutableStateOf(false) }
    var viewingImage by remember { mutableStateOf<Pair<CrmAttachment, File>?>(null) }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить объект?") },
            text = { Text("Удалить «${obj.name}»? Связанные отчёты останутся в базе.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDeleteObject(obj.id) }) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }

    viewingImage?.let { (att, imgFile) ->
        ImageViewerDialog(
            file = imgFile,
            onDownload = { onDownloadAttachment(att) },
            onDismiss = { viewingImage = null },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(obj.name, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    IconButton(onClick = { onEditObject(obj) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Редактировать")
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Удалить")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header card: Owner, Address, Last Visit
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (detail.client != null) {
                            Text(
                                text = "Клиент: ${detail.client.name}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { onOpenClient(detail.client.id) },
                            )
                        } else if (obj.ownerName.isNotBlank()) {
                            Text("Клиент: ${obj.ownerName}", style = MaterialTheme.typography.titleSmall)
                        }
                        if (obj.address.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenMaps(obj.address) },
                            ) {
                                Icon(Icons.Default.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text(obj.address, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            }
                        }
                        if (obj.lastVisit.isNotBlank()) {
                            Text(
                                "Последний визит: ${obj.lastVisit}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Roof & Access card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Доступ и кровля", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (obj.accessCode.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onCopyText("Код доступа", obj.accessCode) },
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(
                                        "Код доступа: ${obj.accessCode}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Icon(Icons.Default.ContentCopy, contentDescription = "Копировать")
                            }
                        }
                        LabeledLine("Доступ на крышу", obj.roofAccess)
                        LabeledLine("Описание доступа", obj.accessDescription)
                        LabeledLine("Кровельная система", obj.roofSystem)
                        LabeledLine("Состояние", obj.roofCondition)
                        if (obj.accessCode.isBlank() && obj.roofAccess.isBlank() && obj.roofSystem.isBlank() && obj.roofCondition.isBlank() && obj.accessDescription.isBlank()) {
                            Text("Нет данных о кровле и доступе", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Contacts
            if (obj.contacts.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Контакты на объекте", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            obj.contacts.forEach { (name, phone) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        if (name.isNotBlank()) Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        if (phone.isNotBlank()) Text(phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    if (phone.isNotBlank()) {
                                        IconButton(onClick = { onCallPhone(phone) }) {
                                            Icon(Icons.Default.Call, contentDescription = "Позвонить", tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Notes
            if (obj.notes.isNotBlank()) {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Заметки", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(obj.notes, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            // Reports section
            item {
                SectionHeader(
                    title = "Отчёты (${detail.reports.size})",
                    actionLabel = "+ Отчёт",
                    onAction = { onNewReport(obj.id, obj.name) },
                )
            }
            items(detail.reports, key = { "r_${it.id}" }) { r ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenReport(r.id) },
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(r.displayTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(r.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (r.body.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(r.body.replace("\n", " ").take(140), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                    }
                }
            }

            // Work plans
            item {
                SectionHeader(
                    title = "Планы работ (${detail.workPlans.size})",
                    actionLabel = "+ План",
                    onAction = { onNewWorkPlan(obj.id, obj.name) },
                )
            }
            items(detail.workPlans, key = { "wp_${it.id}" }) { wp ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenWorkPlan(wp.id) },
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(wp.displayTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (wp.body.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(wp.body.take(140), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                    }
                }
            }

            // Attachments
            item {
                SectionHeader(
                    title = "Вложения / карты крыш (${detail.attachments.size})",
                    actionLabel = "+ Файл",
                    onAction = { onAddAttachment(obj.id, obj.name) },
                )
            }
            items(detail.attachments, key = { "att_${it.id}" }) { att ->
                val f = resolveFile(att)
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (f.isFile) {
                                if (att.isImage) viewingImage = att to f else onOpenExternalFile(f, att.mimeType.ifBlank { "*/*" })
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(att.fileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                if (f.isFile) "${att.sizeBytes / 1024} KB" else "Файл отсутствует локально",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (f.isFile) {
                            IconButton(onClick = { onDownloadAttachment(att) }) {
                                Icon(Icons.Default.Download, contentDescription = "Скачать копию")
                            }
                        }
                        IconButton(onClick = { onDeleteAttachment(att.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Удалить вложение")
                        }
                    }
                }
            }

            // Tenants
            item {
                SectionHeader(
                    title = "Арендаторы (${detail.tenants.size})",
                    actionLabel = "+ Арендатор",
                    onAction = { onNewTenant(obj.id, obj.name) },
                )
            }
            items(detail.tenants, key = { "t_${it.id}" }) { t ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${t.displayName}${if (t.unit.isNotBlank()) " · Unit ${t.unit}" else ""}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            val info = listOf(t.contactName, t.contactPhone, t.contactEmail).filter { it.isNotBlank() }.joinToString(" · ")
                            if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.bodySmall)
                            if (t.notes.isNotBlank()) Text(t.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (t.contactPhone.isNotBlank()) {
                            IconButton(onClick = { onCallPhone(t.contactPhone) }) {
                                Icon(Icons.Default.Call, contentDescription = "Позвонить")
                            }
                        }
                    }
                }
            }

            // Contractors
            item {
                SectionHeader(
                    title = "Подрядчики (${detail.contractors.size})",
                    actionLabel = "+ Подрядчик",
                    onAction = { onNewContractor(obj.id, obj.name) },
                )
            }
            items(detail.contractors, key = { "c_${it.id}" }) { c ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.company, style = MaterialTheme.typography.titleSmall)
                            val info = listOf(c.role, c.phone, c.email).filter { it.isNotBlank() }.joinToString(" · ")
                            if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.bodySmall)
                        }
                        if (c.phone.isNotBlank()) {
                            IconButton(onClick = { onCallPhone(c.phone) }) {
                                Icon(Icons.Default.Call, contentDescription = "Позвонить")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientDetailScreen(
    detail: ClientDetail,
    onBack: () -> Unit,
    onEditClient: (io.github.agaruppa.miniscrm.db.CrmClient) -> Unit,
    onDeleteClient: (Long) -> Unit,
    onOpenObject: (Long) -> Unit,
    onNewObjectForClient: (Long, String) -> Unit,
    onOpenReport: (Long) -> Unit,
    onCallPhone: (String) -> Unit,
    onOpenMaps: (String) -> Unit,
) {
    val c = detail.client
    var confirmDelete by remember { mutableStateOf(false) }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить клиента?") },
            text = { Text("Удалить «${c.name}»?") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDeleteClient(c.id) }) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(c.name, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    IconButton(onClick = { onEditClient(c) }) { Icon(Icons.Default.Edit, contentDescription = "Редактировать") }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = "Удалить") }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (c.phone.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { onCallPhone(c.phone) },
                            ) {
                                Icon(Icons.Default.Call, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text(c.phone, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (c.address.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { onOpenMaps(c.address) },
                            ) {
                                Icon(Icons.Default.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text(c.address, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (c.notes.isNotBlank()) {
                            Text(c.notes, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            item {
                SectionHeader(
                    title = "Объекты (${detail.objects.size})",
                    actionLabel = "+ Объект",
                    onAction = { onNewObjectForClient(c.id, c.name) },
                )
            }
            items(detail.objects, key = { it.id }) { obj ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenObject(obj.id) },
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(obj.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (obj.address.isNotBlank()) Text(obj.address, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (detail.reports.isNotEmpty()) {
                item {
                    Text(
                        "Отчёты (${detail.reports.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                items(detail.reports, key = { it.id }) { r ->
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenReport(r.id) },
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text("${r.date} · ${r.objectName.ifBlank { r.displayTitle }}", style = MaterialTheme.typography.titleSmall)
                            if (r.kind.isNotBlank() || r.status.isNotBlank()) {
                                Text(listOf(r.kind, r.ref, r.status).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportDetailScreen(
    report: CrmReport,
    onBack: () -> Unit,
    onEdit: (CrmReport) -> Unit,
    onDelete: (Long) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(report.displayTitle, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                },
                actions = {
                    IconButton(onClick = { onEdit(report) }) { Icon(Icons.Default.Edit, contentDescription = "Редактировать") }
                    IconButton(onClick = { onDelete(report.id) }) { Icon(Icons.Default.Delete, contentDescription = "Удалить") }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LabeledLine("Объект", report.objectName)
                        LabeledLine("Клиент", report.clientName)
                        LabeledLine("Дата", report.date)
                        LabeledLine("Тип", report.kind)
                        LabeledLine("Ref / WO", report.ref)
                        LabeledLine("Арендатор", report.tenant)
                        LabeledLine("Юнит", report.unit)
                        LabeledLine("Статус", report.status)
                    }
                }
            }
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        report.body.ifBlank { "(Пустой текст отчёта)" },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkPlanDetailScreen(
    plan: CrmWorkPlan,
    onBack: () -> Unit,
    onEdit: (CrmWorkPlan) -> Unit,
    onDelete: (Long) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(plan.displayTitle, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                },
                actions = {
                    IconButton(onClick = { onEdit(plan) }) { Icon(Icons.Default.Edit, contentDescription = "Редактировать") }
                    IconButton(onClick = { onDelete(plan.id) }) { Icon(Icons.Default.Delete, contentDescription = "Удалить") }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LabeledLine("Объект", plan.objectName)
                        LabeledLine("Наряд (WO)", plan.workOrder)
                    }
                }
            }
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        plan.body.ifBlank { "(Пустой план работ)" },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, actionLabel: String, onAction: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        TextButton(onClick = onAction) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(actionLabel)
        }
    }
}

@Composable
private fun LabeledLine(label: String, value: String) {
    if (value.isBlank()) return
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ImageViewerDialog(
    file: File,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bmp = remember(file.absolutePath) { runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = file.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 6f)
                                offset = if (scale > 1f) offset + pan else Offset.Zero
                            }
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                )
            } else {
                Text(
                    "Не удалось открыть изображение ${file.name}",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onDownload) {
                    Icon(Icons.Default.Download, contentDescription = "Скачать копию", tint = Color.White)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = Color.White)
                }
            }
        }
    }
}
