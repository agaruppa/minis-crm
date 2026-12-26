package io.github.agaruppa.miniscrm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.agaruppa.miniscrm.db.CrmClient
import io.github.agaruppa.miniscrm.db.CrmContractor
import io.github.agaruppa.miniscrm.db.CrmObject
import io.github.agaruppa.miniscrm.db.CrmReport
import io.github.agaruppa.miniscrm.db.CrmTenant
import io.github.agaruppa.miniscrm.db.CrmWorkPlan

sealed interface ActiveEditor {
    data class Client(val initial: CrmClient) : ActiveEditor
    data class Object(val initial: CrmObject) : ActiveEditor
    data class Report(val initial: CrmReport) : ActiveEditor
    data class Tenant(val initial: CrmTenant) : ActiveEditor
    data class Contractor(val initial: CrmContractor) : ActiveEditor
    data class WorkPlan(val initial: CrmWorkPlan) : ActiveEditor
}

@Composable
fun EntityEditorDialog(
    editor: ActiveEditor,
    onDismiss: () -> Unit,
    onSaveClient: (CrmClient) -> Unit,
    onSaveObject: (CrmObject) -> Unit,
    onSaveReport: (CrmReport) -> Unit,
    onSaveTenant: (CrmTenant) -> Unit,
    onSaveContractor: (CrmContractor) -> Unit,
    onSaveWorkPlan: (CrmWorkPlan) -> Unit,
) {
    when (editor) {
        is ActiveEditor.Client -> ClientEditor(editor.initial, onDismiss, onSaveClient)
        is ActiveEditor.Object -> ObjectEditor(editor.initial, onDismiss, onSaveObject)
        is ActiveEditor.Report -> ReportEditor(editor.initial, onDismiss, onSaveReport)
        is ActiveEditor.Tenant -> TenantEditor(editor.initial, onDismiss, onSaveTenant)
        is ActiveEditor.Contractor -> ContractorEditor(editor.initial, onDismiss, onSaveContractor)
        is ActiveEditor.WorkPlan -> WorkPlanEditor(editor.initial, onDismiss, onSaveWorkPlan)
    }
}

@Composable
private fun ClientEditor(initial: CrmClient, onDismiss: () -> Unit, onSave: (CrmClient) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var phone by remember { mutableStateOf(initial.phone) }
    var address by remember { mutableStateOf(initial.address) }
    var notes by remember { mutableStateOf(initial.notes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Новый клиент" else "Редактировать клиента") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Имя / компания *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Телефон") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Адрес") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Заметки") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = { onSave(initial.copy(name = name, phone = phone, address = address, notes = notes)); onDismiss() },
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun ObjectEditor(initial: CrmObject, onDismiss: () -> Unit, onSave: (CrmObject) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var owner by remember { mutableStateOf(initial.ownerName) }
    var address by remember { mutableStateOf(initial.address) }
    var c1Name by remember { mutableStateOf(initial.contact1Name) }
    var c1Phone by remember { mutableStateOf(initial.contact1Phone) }
    var c2Name by remember { mutableStateOf(initial.contact2Name) }
    var c2Phone by remember { mutableStateOf(initial.contact2Phone) }
    var roofSystem by remember { mutableStateOf(initial.roofSystem) }
    var roofCondition by remember { mutableStateOf(initial.roofCondition) }
    var accessCode by remember { mutableStateOf(initial.accessCode) }
    var roofAccess by remember { mutableStateOf(initial.roofAccess) }
    var accessDesc by remember { mutableStateOf(initial.accessDescription) }
    var lastVisit by remember { mutableStateOf(initial.lastVisit) }
    var notes by remember { mutableStateOf(initial.notes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Новый объект" else "Редактировать объект") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название здания *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = owner, onValueChange = { owner = it }, label = { Text("Клиент (владелец)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Адрес") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = accessCode, onValueChange = { accessCode = it }, label = { Text("Код доступа") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = roofAccess, onValueChange = { roofAccess = it }, label = { Text("Доступ на крышу / парковка") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = accessDesc, onValueChange = { accessDesc = it }, label = { Text("Описание доступа") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = roofSystem, onValueChange = { roofSystem = it }, label = { Text("Кровельная система") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = roofCondition, onValueChange = { roofCondition = it }, label = { Text("Состояние крыши") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = c1Name, onValueChange = { c1Name = it }, label = { Text("Контакт 1") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = c1Phone, onValueChange = { c1Phone = it }, label = { Text("Тел. 1") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = c2Name, onValueChange = { c2Name = it }, label = { Text("Контакт 2") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = c2Phone, onValueChange = { c2Phone = it }, label = { Text("Тел. 2") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = lastVisit, onValueChange = { lastVisit = it }, label = { Text("Последний визит (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Заметки") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    onSave(
                        initial.copy(
                            name = name,
                            ownerName = owner,
                            address = address,
                            contact1Name = c1Name,
                            contact1Phone = c1Phone,
                            contact2Name = c2Name,
                            contact2Phone = c2Phone,
                            roofSystem = roofSystem,
                            roofCondition = roofCondition,
                            accessCode = accessCode,
                            roofAccess = roofAccess,
                            accessDescription = accessDesc,
                            lastVisit = lastVisit,
                            notes = notes,
                        ),
                    )
                    onDismiss()
                },
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun ReportEditor(initial: CrmReport, onDismiss: () -> Unit, onSave: (CrmReport) -> Unit) {
    var title by remember { mutableStateOf(initial.title) }
    var objectName by remember { mutableStateOf(initial.objectName) }
    var date by remember { mutableStateOf(initial.date) }
    var kind by remember { mutableStateOf(initial.kind) }
    var ref by remember { mutableStateOf(initial.ref) }
    var tenant by remember { mutableStateOf(initial.tenant) }
    var unit by remember { mutableStateOf(initial.unit) }
    var status by remember { mutableStateOf(initial.status) }
    var body by remember { mutableStateOf(initial.body) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Новый отчёт" else "Редактировать отчёт") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = objectName, onValueChange = { objectName = it }, label = { Text("Объект") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Заголовок (опц.)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Дата") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = ref, onValueChange = { ref = it }, label = { Text("WO / Ref") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = kind, onValueChange = { kind = it }, label = { Text("Тип") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = status, onValueChange = { status = it }, label = { Text("Статус") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = tenant, onValueChange = { tenant = it }, label = { Text("Арендатор") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Юнит") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Текст отчёта") }, minLines = 5, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            title = title,
                            objectName = objectName,
                            date = date,
                            kind = kind,
                            ref = ref,
                            tenant = tenant,
                            unit = unit,
                            status = status,
                            body = body,
                        ),
                    )
                    onDismiss()
                },
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun TenantEditor(initial: CrmTenant, onDismiss: () -> Unit, onSave: (CrmTenant) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var unit by remember { mutableStateOf(initial.unit) }
    var contactName by remember { mutableStateOf(initial.contactName) }
    var contactPhone by remember { mutableStateOf(initial.contactPhone) }
    var contactEmail by remember { mutableStateOf(initial.contactEmail) }
    var notes by remember { mutableStateOf(initial.notes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Арендатор") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Юнит") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactName, onValueChange = { contactName = it }, label = { Text("Контактное лицо") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactPhone, onValueChange = { contactPhone = it }, label = { Text("Телефон") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactEmail, onValueChange = { contactEmail = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Заметки") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(initial.copy(name = name, unit = unit, contactName = contactName, contactPhone = contactPhone, contactEmail = contactEmail, notes = notes))
                onDismiss()
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun ContractorEditor(initial: CrmContractor, onDismiss: () -> Unit, onSave: (CrmContractor) -> Unit) {
    var company by remember { mutableStateOf(initial.company) }
    var role by remember { mutableStateOf(initial.role) }
    var phone by remember { mutableStateOf(initial.phone) }
    var email by remember { mutableStateOf(initial.email) }
    var notes by remember { mutableStateOf(initial.notes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Подрядчик") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = company, onValueChange = { company = it }, label = { Text("Компания *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = role, onValueChange = { role = it }, label = { Text("Роль") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Телефон") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Заметки") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(enabled = company.isNotBlank(), onClick = {
                onSave(initial.copy(company = company, role = role, phone = phone, email = email, notes = notes))
                onDismiss()
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun WorkPlanEditor(initial: CrmWorkPlan, onDismiss: () -> Unit, onSave: (CrmWorkPlan) -> Unit) {
    var title by remember { mutableStateOf(initial.title) }
    var objectName by remember { mutableStateOf(initial.objectName) }
    var workOrder by remember { mutableStateOf(initial.workOrder) }
    var body by remember { mutableStateOf(initial.body) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Новый план работ" else "Редактировать план работ") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = objectName, onValueChange = { objectName = it }, label = { Text("Объект") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = workOrder, onValueChange = { workOrder = it }, label = { Text("Номер наряда (WO)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Заголовок (опц.)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("План работ") }, minLines = 5, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(initial.copy(title = title, objectName = objectName, workOrder = workOrder, body = body))
                onDismiss()
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
