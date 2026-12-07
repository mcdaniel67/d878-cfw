package com.ni7o.d878.ui

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ni7o.d878.AppState
import com.ni7o.d878.programming.Codeplug
import com.ni7o.d878.programming.CodeplugEditor
import com.ni7o.d878.programming.CodeplugField
import com.ni7o.d878.programming.ProgrammingState
import com.ni7o.d878.programming.Section
import com.ni7o.d878.programming.Slot
import com.ni7o.d878.programming.isAnyToneProgrammingUsb

@Composable
internal fun ProgrammingScreen(app: AppState, back: () -> Unit) {
    val state = app.programming
    val context = LocalContext.current
    val action = "${context.packageName}.PROGRAMMING_USB_PERMISSION"
    var pending by remember { mutableStateOf<Pair<UsbDevice, (UsbDevice) -> Unit>?>(null) }
    val codeplug = state.snapshot.value
    val busy = state.busy.value
    val phase = state.recovery.value
    var section by remember(codeplug == null) { mutableStateOf<Section?>(null) }
    var edit by remember { mutableStateOf<Slot?>(null) }
    var duplicate by remember { mutableStateOf<Slot?>(null) }
    var newRadioId by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    val openDump = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) state.openDump(uri)
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != action) return
                val (device, run) = pending ?: return
                pending = null
                if (state.manager.hasPermission(device)) run(device)
                else state.notice.value = "Android did not grant access to the programming cable"
            }
        }
        context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    fun connect(run: (UsbDevice) -> Unit) {
        if (busy || pending != null) return
        val device = state.manager.deviceList.values.filter { it.isAnyToneProgrammingUsb() }.singleOrNull()
        if (device == null) {
            state.notice.value = "Connect one AT-D878 with its programming cable and a USB host adapter."
        } else {
            val launch: (UsbDevice) -> Unit = {
                app.disconnect()
                run(it)
            }
            if (state.manager.hasPermission(device)) launch(device)
            else {
                pending = device to launch
                val request = PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName),
                    PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
                try {
                    state.manager.requestPermission(device, request)
                } catch (error: RuntimeException) {
                    pending = null
                    state.notice.value = error.message ?: "USB permission request failed"
                }
            }
        }
    }

    BackHandler(enabled = true) {
        if (!busy && pending == null) {
            if (section != null) section = null else back()
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !busy && pending == null, onClick = { if (section != null) section = null else back() }) {
            Text(if (section != null) "Programming" else "Radio")
        }
        Text(section?.label ?: "Programming", style = MaterialTheme.typography.headlineSmall)
        if (state.notice.value.isNotBlank()) Text(state.notice.value)
        if (busy || pending != null) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (section == null) {
            val changes = remember(codeplug) { codeplug?.changes().orEmpty() }
            val unresolved = phase == ProgrammingState.Phase.APPLYING || phase == ProgrammingState.Phase.RESTORING
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (codeplug == null && phase == null) {
                    Text("Connect the AT-D878 to your phone with the programming cable. Reading or writing restarts the radio.")
                }
                Button(enabled = !busy && pending == null, onClick = {
                    if (changes.isEmpty()) connect(state::read) else confirmation = "read"
                }, modifier = Modifier.fillMaxWidth()) { Text("Read codeplug from radio") }
                OutlinedButton(enabled = !busy && pending == null, onClick = {
                    if (changes.isEmpty()) openDump.launch(arrayOf("*/*")) else confirmation = "open"
                }, modifier = Modifier.fillMaxWidth()) { Text("Open a USB .bin backup") }
                if (changes.isNotEmpty()) {
                    Button(enabled = !busy && pending == null && !unresolved, onClick = { confirmation = "write" },
                        modifier = Modifier.fillMaxWidth()) { Text("Review and write changes") }
                }
                if (phase != null && phase != ProgrammingState.Phase.RESTORED) {
                    OutlinedButton(enabled = !busy && pending == null, onClick = { connect(state::verify) },
                        modifier = Modifier.fillMaxWidth()) { Text("Verify write") }
                    OutlinedButton(enabled = !busy && pending == null, onClick = { confirmation = "restore" },
                        modifier = Modifier.fillMaxWidth()) { Text("Restore previous values") }
                }
                if (codeplug != null) {
                    for (entry in Section.entries) {
                        val count = remember(codeplug, entry) { codeplug.slots(entry).size }
                        OutlinedButton(enabled = !busy, onClick = {
                            if (entry == Section.SETTINGS) edit = Slot(entry, 0) else section = entry
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (entry == Section.SETTINGS) entry.label else "${entry.label} · $count")
                        }
                    }
                }
            }
        } else if (codeplug != null) {
            if (section == Section.RADIO_ID && codeplug.hasFreeSlot(Section.RADIO_ID)) {
                OutlinedButton(onClick = { newRadioId = true }) { Text("Add radio ID") }
            }
            RecordPicker(codeplug, section!!, onPick = { edit = it })
        }
    }

    edit?.let { slot ->
        if (codeplug != null) EditCodeplugRecord(codeplug, slot, { edit = null },
            onDuplicate = if (codeplug.canDuplicate(slot)) { { edit = null; duplicate = slot } } else null,
        ) {
            state.snapshot.value = it
            state.notice.value = "Changes staged on phone"
            edit = null
        }
    }

    duplicate?.let { slot ->
        if (codeplug != null) {
            var name by remember(slot) { mutableStateOf(codeplug.name(slot).take(11) + " copy") }
            var error by remember(slot) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { duplicate = null },
                title = { Text("Duplicate ${codeplug.name(slot)}") },
                text = {
                    Column {
                        if (slot.section == Section.CHANNEL) {
                            Text("Add the new memory to a zone before using it on the radio.")
                        }
                        OutlinedTextField(name, { name = it }, label = { Text("Name for the copy") }, singleLine = true)
                        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        try {
                            val (draft, copy) = codeplug.duplicate(slot, name)
                            state.snapshot.value = draft
                            state.notice.value = "New record staged on phone"
                            duplicate = null
                            edit = copy
                        } catch (invalid: IllegalArgumentException) {
                            error = invalid.message ?: "Check the name"
                        }
                    }) { Text("Create copy") }
                },
                dismissButton = { TextButton(onClick = { duplicate = null }) { Text("Cancel") } },
            )
        }
    }

    if (newRadioId && codeplug != null) {
        var name by remember { mutableStateOf("") }
        var id by remember { mutableStateOf("") }
        var error by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newRadioId = false },
            title = { Text("Add radio ID") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(id, { id = it }, label = { Text("DMR ID") }, singleLine = true)
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        state.snapshot.value = codeplug.newRadioId(name, id.toIntOrNull() ?: 0)
                        state.notice.value = "New radio ID staged on phone"
                        newRadioId = false
                    } catch (invalid: IllegalArgumentException) {
                        error = invalid.message ?: "Check the entered values"
                    }
                }) { Text("Stage radio ID") }
            },
            dismissButton = { TextButton(onClick = { newRadioId = false }) { Text("Cancel") } },
        )
    }

    confirmation?.let { choice ->
        val title = when (choice) {
            "write" -> "Write staged edits?"
            "restore" -> "Restore previous values?"
            else -> "Discard staged edits?"
        }
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(title) },
            text = {
                Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when (choice) {
                        "write" -> "The phone saves the original values before writing. The radio restarts when done."
                        "restore" -> "Restore the original values from the most recent write. The radio restarts when done."
                        "open" -> "Opening a backup replaces the current draft."
                        else -> "Reading from the radio replaces the current draft."
                    })
                    if (choice == "write") {
                        codeplug?.review()?.forEach { (slot, fields) ->
                            Text("${slot.section.label} · ${codeplug.name(slot)}", style = MaterialTheme.typography.titleSmall)
                            Text(fields.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = null
                    if (choice == "open") openDump.launch(arrayOf("*/*")) else connect(when (choice) {
                        "write" -> state::apply
                        "restore" -> state::restore
                        else -> state::read
                    })
                }) { Text(when (choice) {
                    "write" -> "Write to radio"
                    "restore" -> "Restore"
                    "open" -> "Open backup"
                    else -> "Read radio"
                }) }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RecordPicker(
    codeplug: Codeplug,
    section: Section,
    exclude: List<Int> = emptyList(),
    groupsOnly: Boolean = false,
    onPick: (Slot) -> Unit,
) {
    var search by remember(section) { mutableStateOf("") }
    val slots = remember(codeplug, section, exclude, groupsOnly) {
        val excluded = exclude.toSet()
        codeplug.slots(section).filter { it.index !in excluded && (!groupsOnly || codeplug.groupContact(it)) }
    }
    val matches = remember(codeplug, slots, search) {
        val term = search.trim()
        if (term.isEmpty()) slots else slots.filter {
            codeplug.name(it).contains(term, ignoreCase = true) ||
                codeplug.detail(it).contains(term, ignoreCase = true) || (it.index + 1).toString() == term
        }
    }
    OutlinedTextField(search, { search = it }, label = { Text("Search ${section.label.lowercase()}") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    if (matches.isEmpty()) Text("No records found")
    LazyColumn(Modifier.heightIn(max = 420.dp)) {
        items(matches, key = { it.index }) { slot ->
            TextButton(onClick = { onPick(slot) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth()) {
                    Text(codeplug.name(slot))
                    Text("#${slot.index + 1} · ${codeplug.detail(slot)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditCodeplugRecord(
    codeplug: Codeplug, slot: Slot, cancel: () -> Unit, onDuplicate: (() -> Unit)?, stage: (Codeplug) -> Unit,
) {
    val editor = remember(codeplug, slot) { CodeplugEditor(codeplug, slot) }
    val fields = remember(editor) { editor.fields() }
    val values = remember(editor) { mutableStateListOf(*fields.map { it.initial }.toTypedArray()) }
    val members = remember(editor) { mutableStateListOf(*editor.members.orEmpty().toTypedArray()) }
    var error by remember(editor) { mutableStateOf("") }
    var choose by remember(editor) { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(codeplug.name(slot)) },
        text = {
            Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onDuplicate != null) TextButton(onClick = onDuplicate) { Text("Duplicate this record") }
                for ((index, field) in fields.withIndex()) {
                    if (!editor.visible(index, values)) continue
                    if (field.choices.isEmpty() && field.reference == null) {
                        OutlinedTextField(values[index], { values[index] = it }, label = { Text(field.label) },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                    } else {
                        Text(field.label)
                        OutlinedButton(onClick = { choose = index }, modifier = Modifier.fillMaxWidth()) {
                            Text(fieldLabel(codeplug, field, values[index]))
                        }
                    }
                }
                if (editor.members != null) {
                    Text("Members", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { choose = -1 }) { Text("Add member") }
                    for ((index, member) in members.withIndex()) {
                        val name = if (codeplug.has(editor.memberSection, member)) {
                            codeplug.name(Slot(editor.memberSection, member))
                        } else "Unavailable #${member + 1}"
                        Text(name)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(enabled = index > 0, onClick = { members.add(index - 1, members.removeAt(index)) }) { Text("Up") }
                            TextButton(enabled = index < members.lastIndex, onClick = { members.add(index + 1, members.removeAt(index)) }) { Text("Down") }
                            TextButton(onClick = { members.removeAt(index) }) { Text("Remove") }
                        }
                    }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    stage(editor.save(values.toList(), if (editor.members != null) members.toList() else null))
                } catch (invalid: IllegalArgumentException) {
                    error = invalid.message ?: "Check the entered values"
                }
            }) { Text("Stage changes") }
        },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } },
    )
    choose?.let { index ->
        val field = fields.getOrNull(index)
        val target = field?.reference ?: if (index < 0) editor.memberSection else null
        AlertDialog(
            onDismissRequest = { choose = null },
            title = { Text(field?.label ?: "Add member") },
            text = {
                Column {
                    field?.choices?.forEach { (value, label) ->
                        TextButton(onClick = { values[index] = value; choose = null }) { Text(label) }
                    }
                    if (target != null) RecordPicker(codeplug, target, if (index < 0) members.toList() else emptyList(),
                        groupsOnly = index < 0 && slot.section == Section.GROUP) {
                        if (index < 0) members.add(it.index) else values[index] = it.index.toString()
                        choose = null
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choose = null }) { Text("Close") } },
        )
    }
}

private fun fieldLabel(codeplug: Codeplug, field: CodeplugField, value: String): String {
    field.choices.firstOrNull { it.first == value }?.let { return it.second }
    val index = value.toIntOrNull()
    val target = field.reference
    return if (index != null && target != null && codeplug.has(target, index)) codeplug.name(Slot(target, index))
    else "Stored value $value"
}
