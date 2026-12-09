package com.ni7o.d878.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ni7o.d878.AppState
import com.ni7o.d878.FmMemoryPreset
import com.ni7o.d878.MemoryChannel
import com.ni7o.d878.MemoryDirectory
import com.ni7o.d878.MemoryEdit
import com.ni7o.d878.MemoryOperation
import com.ni7o.d878.RadioListKind
import java.util.Locale

private data class MemorySession(
    val supported: Boolean,
    val editing: Boolean,
    val legacyEditing: Boolean,
    val catalogues: Boolean,
    val lifecycle: Boolean,
    val tncOn: Boolean,
    val zone: Int?,
    val slot: Int?,
)

@Composable
fun MemoriesScreen(app: AppState, backToRadio: () -> Unit) {
    val directory = app.memories
    val session by remember(app) {
        derivedStateOf(structuralEqualityPolicy()) {
            val status = app.status.value
            MemorySession(
                app.conn.value == AppState.Conn.UNLOCKED && status?.memoryDirectory == true,
                status?.bluetoothMemoryEditor == true,
                status?.memoryProgramming == true && !status.bluetoothMemoryEditor,
                status?.bluetoothListEditor == true,
                status?.bluetoothMemoryLifecycle == true,
                status?.tncOn == true,
                status?.memoryZone, status?.memorySlot,
            )
        }
    }
    val zone = directory.zone.value
    val catalog = directory.listCatalog.value
    val busy = directory.loading.value
    var query by rememberSaveable(zone?.id, catalog) { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val back: () -> Unit = {
        when {
            catalog != null -> directory.closeCatalog()
            zone != null -> directory.closeZone()
            else -> backToRadio()
        }
    }
    val reload: () -> Unit = {
        when {
            catalog != null -> directory.loadCatalog(catalog)
            zone != null -> directory.openZone(zone)
            else -> directory.loadZones()
        }
    }

    BackHandler { if (!directory.writing) back() }
    LaunchedEffect(session.supported) {
        if (session.supported && directory.zones.isEmpty() && !directory.loading.value) directory.loadZones()
    }
    val listTitle = catalog?.label ?: if (zone == null) "Zones" else zone.name
    val channels = directory.channels.toList()
    val entries = (if (catalog != null) directory.catalogEntries else directory.zones).toList()
    val indexed = remember(channels) { channels.map { it to channelDetails(it) } }
    val term = query.trim()
    val visibleChannels = remember(indexed, term) {
        if (term.isEmpty()) indexed else indexed.filter { (channel, detail) ->
            channel.name.contains(term, ignoreCase = true) || detail.contains(term, ignoreCase = true)
        }
    }
    val visibleEntries = remember(entries, term) {
        if (term.isEmpty()) entries else entries.filter { it.name.contains(term, ignoreCase = true) }
    }
    val canEdit = session.editing && !session.tncOn
    val canManage = canEdit && session.lifecycle
    var showNearby by remember(zone?.id, session.supported) { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (zone != null || catalog != null) {
                IconButton(enabled = !directory.writing, onClick = back) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to zones")
                }
            }
            Text(listTitle, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (session.supported && canManage && zone != null) {
                var addMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(enabled = !busy, onClick = { addMenu = true }) { Icon(Icons.Rounded.Add, "Add memory") }
                    DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                        DropdownMenuItem(text = { Text("Nearby repeaters") }, onClick = {
                            addMenu = false
                            showNearby = true
                        })
                        DropdownMenuItem(text = { Text("New FM memory") }, onClick = {
                            addMenu = false
                            directory.newMemory(repeater = false)
                        })
                        DropdownMenuItem(text = { Text("New FM repeater") }, onClick = {
                            addMenu = false
                            directory.newMemory(repeater = true)
                        })
                    }
                }
            }
            if (session.supported) {
                IconButton(enabled = !busy, onClick = reload) { Icon(Icons.Rounded.Refresh, "Reload") }
            }
        }
        if (!session.supported) {
            Surface(color = Palette.surface, shape = MaterialTheme.shapes.large) {
                Text("Connect an unlocked AT-D878 to browse its saved memories.",
                    Modifier.fillMaxWidth().padding(18.dp), color = Palette.dim)
            }
            return@Column
        }
        if (session.catalogues && zone == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((id, label) in listOf(null to "Zones", RadioListKind.SCAN to "Scan lists", RadioListKind.GROUP to "Receive groups")) {
                    FilterChip(selected = catalog == id, onClick = {
                        if (id == null) directory.closeCatalog()
                        else if (catalog != id) directory.loadCatalog(id)
                    }, enabled = !busy, label = { Text(label, maxLines = 1) })
                }
            }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(if (zone != null) "Search memories" else "Search ${listTitle.lowercase(Locale.ROOT)}") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Clear, "Clear search") } }
            } else null,
            singleLine = true, shape = MaterialTheme.shapes.large,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.rx)
        directory.note.value?.let { Text(it, color = Palette.dim, style = MaterialTheme.typography.bodyMedium) }
        if (session.editing && session.tncOn) {
            Text("Turn off TNC Mode on the radio to edit.", color = Palette.amber, style = MaterialTheme.typography.bodySmall)
        }
        var action: (() -> Unit)? = null
        var actionName: String? = null
        if (canEdit && catalog == null && zone == null) {
            action = directory::openRadioOptions
            actionName = "Radio settings"
        } else if (canEdit && session.catalogues && zone != null) {
            action = { directory.editList(RadioListKind.ZONE, zone.id) }
            actionName = "Edit zone"
        } else if (session.legacyEditing && !session.tncOn && zone?.id == session.zone) {
            val active = channels.firstOrNull { it.slot == session.slot && it.mode == 1 }
            if (active != null) {
                action = { directory.edit(active) }
                actionName = "Edit selected memory"
            }
        }

        val total = if (zone != null) indexed.size else entries.size
        val visible = if (zone != null) visibleChannels.size else visibleEntries.size
        val (single, plural) = if (zone != null) "memory" to "memories" else when (catalog) {
            RadioListKind.SCAN -> "list" to "lists"
            RadioListKind.GROUP -> "group" to "groups"
            else -> "zone" to "zones"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val unit = if (total == 1) single else plural
            Text(if (term.isEmpty()) "$total $unit" else "$visible of $total $unit",
                Modifier.weight(1f), color = Palette.dim, style = MaterialTheme.typography.labelMedium)
            if (action != null && actionName != null) TextButton(onClick = action, enabled = !busy) { Text(actionName) }
        }
        if (visible == 0 && !busy) {
            Text(if (term.isNotEmpty()) "No matches for “$term”" else "No $plural saved here.", color = Palette.dim)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
            if (catalog != null) {
                items(visibleEntries, key = { it.id }) {
                    MemoryRow(it.name, null, enabled = !busy && !session.tncOn) { directory.editList(catalog, it.id) }
                }
            } else if (zone == null) {
                items(visibleEntries, key = { it.id }) {
                    MemoryRow(it.name, null, active = session.zone == it.id, enabled = !busy) { directory.openZone(it) }
                }
            } else {
                items(visibleChannels, key = { it.first.slot }) { (channel, detail) ->
                    MemoryRow(channel.name, detail, active = session.zone == zone.id && session.slot == channel.slot,
                        enabled = !busy && !session.tncOn, edit = if (canEdit) {
                            { directory.edit(channel, bluetoothEditor = true) }
                        } else null,
                    ) { directory.select(channel) }
                }
            }
        }
    }
    if (showNearby && canManage) {
        NearbyRepeaters(app.me.value, close = { showNearby = false }) { preset ->
            showNearby = false
            directory.newMemory(repeater = preset.rx != preset.tx, preset = preset)
        }
    }
    directory.editor.value?.let { MemoryEditor(directory, it, canManage) }
    directory.operation.value?.let { operation ->
        val destination = zone ?: return@let
        when (operation) {
            is MemoryOperation.Create -> NewFmEditor(directory, destination.name, operation.repeater, operation.preset)
            is MemoryOperation.Clone -> CloneMemoryEditor(directory, destination.name, operation.source.channel.name)
            is MemoryOperation.Delete -> DeleteMemoryDialog(directory, operation.source.channel.name)
        }
    }
    directory.radioOptions.value?.let { RadioOptionsEditor(directory, it) }
    directory.listEditor.value?.let { RadioListEditor(directory, it) }
}

private val radioOptionChoices = listOf(
	"Key tone" to listOf("Off", "On"),
	"Memory display" to listOf("Name", "Frequency"),
	"Automatic key lock" to listOf("Off", "On"),
	"Auto power off" to listOf("Off", "10 min", "30 min", "60 min", "120 min"),
	"Transmit timeout" to (listOf("Off") + (1..8).map { "${it * 30} s" }),
	"Display brightness" to (1..5).map { "Level $it" },
	"Backlight time" to listOf("Always on", "5 s", "10 s", "15 s", "20 s", "25 s", "30 s",
		"1 min", "2 min", "3 min", "4 min", "5 min", "15 min", "30 min", "45 min", "60 min"),
	"Startup tone" to listOf("Off", "On"),
)

@Composable
private fun RadioOptionsEditor(directory: MemoryDirectory, original: List<Int>) {
	var draft by rememberSaveable(original) { mutableStateOf(ArrayList(original)) }
	var selected by rememberSaveable(original) { mutableStateOf<Int?>(null) }
	var review by rememberSaveable(original) { mutableStateOf(false) }
	val busy = directory.loading.value
    ProgrammingEditor(
        title = if (review) "Review changes" else "Radio settings",
        subtitle = if (review) "Radio settings" else "AT-D878",
        reviewing = review, enabled = draft != original, busy = busy, note = directory.note.value,
        onClose = directory::closeRadioOptions, onEdit = { review = false },
        onConfirm = { if (review) directory.saveRadioOptions(draft) else review = true },
    ) {
        LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            items(radioOptionChoices.indices.filter { !review || draft[it] != original[it] }) { index ->
                val (label, choices) = radioOptionChoices[index]
                val value = choices.getOrNull(draft[index]) ?: "Stored value ${draft[index]}"
                if (review) {
                    val previous = choices.getOrNull(original[index]) ?: original[index].toString()
                    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = Palette.surface) {
                        Column(Modifier.padding(14.dp)) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.dim)
                            Text("$previous → $value", style = MaterialTheme.typography.titleSmall)
                        }
                    }
                } else MemoryRow(label, value, enabled = !busy) { selected = index }
            }
        }
    }
	selected?.let { index ->
		val (name, labels) = radioOptionChoices[index]
		AlertDialog(
			onDismissRequest = { selected = null },
			title = { Text(name) },
			text = {
				Column(Modifier.verticalScroll(rememberScrollState())) {
					for ((value, label) in labels.withIndex()) {
						TextButton(onClick = {
							draft = ArrayList(draft).apply { this[index] = value }
							selected = null
						}) { Text(label) }
					}
				}
			},
			confirmButton = { TextButton(onClick = { selected = null }) { Text("Cancel") } },
		)
	}
}

@Composable
private fun MemoryEditor(directory: MemoryDirectory, edit: MemoryEdit, canManage: Boolean) {
    val settings = edit.settings
    var name by rememberSaveable(edit.revision) { mutableStateOf(edit.channel.name) }
    var rxText by rememberSaveable(edit.revision) { mutableStateOf(editableFrequency(edit.channel.rx)) }
    var txText by rememberSaveable(edit.revision) { mutableStateOf(settings?.let { editableFrequency(it.tx) }.orEmpty()) }
    var power by rememberSaveable(edit.revision) { mutableStateOf(settings?.power ?: 0) }
    var receiveOnly by rememberSaveable(edit.revision) { mutableStateOf(settings?.receiveOnly ?: false) }
    var ccText by rememberSaveable(edit.revision) { mutableStateOf(edit.contact.colorCode.toString()) }
    var slot by rememberSaveable(edit.revision) { mutableStateOf(edit.contact.timeSlot) }
    var groupText by rememberSaveable(edit.revision) { mutableStateOf("") }
    var review by rememberSaveable(edit.revision) { mutableStateOf(false) }
    val cc = ccText.toIntOrNull()
    val group = if (groupText.isBlank()) 0 else groupText.toIntOrNull()?.takeIf { it in 1..0xffffff }
    val rx = parseFrequency(rxText)
    val tx = parseFrequency(txText)
    val dmr = edit.channel.mode != 0
    val currentContact = when (edit.contact.type) {
        0 -> "Private ${edit.contact.number}"
        1 -> "TG ${edit.contact.number}"
        2 -> "All Call"
        else -> "No contact"
    }
    val changes = buildList {
        if (settings != null) {
            if (name != edit.channel.name) add(EditSummary("Name", edit.channel.name, name))
            if (rx != edit.channel.rx) add(EditSummary("Receive", "${editableFrequency(edit.channel.rx)} MHz", "$rxText MHz"))
            if (tx != settings.tx) add(EditSummary("Transmit", "${editableFrequency(settings.tx)} MHz", "$txText MHz"))
            if (power != settings.power) add(EditSummary("Power", powerLevels[settings.power], powerLevels[power]))
            if (receiveOnly != settings.receiveOnly) {
                add(EditSummary("Transmit permission", if (settings.receiveOnly) "Receive only" else "Transmit enabled",
                    if (receiveOnly) "Receive only" else "Transmit enabled"))
            }
        }
        if (dmr) {
            if (cc != edit.contact.colorCode) add(EditSummary("Color code", edit.contact.colorCode.toString(), ccText))
            if (slot != edit.contact.timeSlot) add(EditSummary("Time slot", edit.contact.timeSlot.toString(), slot.toString()))
            if (group != null && group != 0 && (edit.contact.type != 1 || group != edit.contact.number)) {
                add(EditSummary("Transmit contact", currentContact, "TG $group"))
            }
        }
    }
    val valid = cc != null && cc in 0..15 && slot in 1..2 && group != null && changes.isNotEmpty() &&
        (settings == null || (rx != null && tx != null &&
            (name == edit.channel.name || name.isNotBlank() && name.all { it in ' '..'~' })))
    val busy = directory.loading.value
    val numberKeyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
    val decimalKeyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    val mode = when (edit.channel.mode) { 0 -> "FM"; 1 -> "DMR"; else -> "Mixed mode" }
    ProgrammingEditor(
        title = if (review) "Review changes" else edit.channel.name,
        subtitle = if (review) edit.channel.name else "$mode memory",
        reviewing = review, enabled = valid, busy = busy, note = directory.note.value,
        onClose = directory::closeEditor, onEdit = { review = false },
        onConfirm = {
            if (!review) review = true
            else if (cc != null && group != null) {
                if (settings == null) directory.saveEdit(cc, slot, group)
                else if (rx != null && tx != null) directory.saveBluetoothEdit(name, rx, tx, power, receiveOnly, cc, slot, group)
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (review) {
                for (field in changes) {
                    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = Palette.surface) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(field.label, style = MaterialTheme.typography.labelMedium, color = Palette.dim)
                            Text("${field.before} → ${field.after}", style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            } else {
                if (settings != null) {
                    OutlinedTextField(name, { name = it.take(16) }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Memory name") })
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(rxText, { rxText = it.take(10) }, modifier = Modifier.weight(1f),
                            singleLine = true, keyboardOptions = decimalKeyboard, label = { Text("Receive (MHz)") })
                        OutlinedTextField(txText, { txText = it.take(10) }, modifier = Modifier.weight(1f),
                            singleLine = true, keyboardOptions = decimalKeyboard, label = { Text("Transmit (MHz)") })
                    }
                    Column {
                        Text("Power", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((i, label) in powerLevels.withIndex()) {
                                FilterChip(selected = power == i, onClick = { power = i }, label = { Text(label) })
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Receive only", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Switch(checked = receiveOnly, onCheckedChange = { receiveOnly = it })
                    }
                }
                if (dmr) {
                    if (settings != null) HorizontalDivider(color = Palette.line)
                    Text("DMR", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(ccText, { ccText = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f),
                            singleLine = true, keyboardOptions = numberKeyboard, label = { Text("Color code") })
                        Column {
                            Text("Time slot", style = MaterialTheme.typography.labelSmall, color = Palette.dim)
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                for (i in 1..2) FilterChip(selected = slot == i, onClick = { slot = i }, label = { Text(i.toString()) })
                            }
                        }
                    }
                    OutlinedTextField(groupText, { groupText = it.filter(Char::isDigit).take(8) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = numberKeyboard,
                        label = { Text("Transmit talkgroup") }, placeholder = { Text(currentContact) },
                        supportingText = { Text(
                            if (edit.contact.type == 3) "Enter a saved group ID to add a contact."
                            else "Current contact · $currentContact. Enter a saved group ID to change it."
                        ) })
                }
                if (canManage && settings != null) {
                    HorizontalDivider(color = Palette.line)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !busy, onClick = { directory.duplicateOrDelete(delete = false) }) {
                            Text("Clone saved memory")
                        }
                        TextButton(enabled = !busy, onClick = { directory.duplicateOrDelete(delete = true) }) {
                            Text("Delete memory", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

private data class EditSummary(val label: String, val before: String, val after: String)

@Composable
private fun NewFmEditor(directory: MemoryDirectory, zone: String, repeater: Boolean, preset: FmMemoryPreset?) {
    var name by rememberSaveable { mutableStateOf(preset?.name.orEmpty()) }
    var rxText by rememberSaveable { mutableStateOf(preset?.let { editableFrequency(it.rx) }.orEmpty()) }
    var offsetText by rememberSaveable {
        mutableStateOf(preset?.let { editableFrequency(kotlin.math.abs(it.tx - it.rx)) }.orEmpty())
    }
    var plus by rememberSaveable { mutableStateOf(preset != null && preset.tx > preset.rx) }
    var toneText by rememberSaveable {
        mutableStateOf(preset?.tone?.takeIf { it > 0 }?.let { "${it / 10}.${it % 10}" }.orEmpty())
    }
    var power by rememberSaveable { mutableStateOf(0) }
    var receiveOnly by rememberSaveable { mutableStateOf(false) }
    var wide by rememberSaveable { mutableStateOf(true) }
    var review by rememberSaveable { mutableStateOf(false) }
    val rx = parseFrequency(rxText)
    val offset = if (repeater) parseFrequency(offsetText) else 0L
    val tx = if (rx != null && offset != null) rx + (if (plus) offset else -offset) else null
    val tone = if (toneText.isBlank()) 0 else toneText.trim().replace(',', '.').toBigDecimalOrNull()?.let {
        runCatching { it.movePointRight(1).intValueExact() }.getOrNull()?.takeIf { value -> value in 670..2541 }
    }
    val title = if (repeater) "New FM repeater" else "New FM memory"
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    ProgrammingEditor(
        title = if (review) name.trim() else title, subtitle = zone, reviewing = review,
        enabled = name.isNotBlank() && name.all { it in ' '..'~' } && rx != null && tx != null &&
            tx in 1..99_999_999L && tone != null,
        busy = directory.loading.value, note = directory.note.value,
        onClose = directory::closeOperation, onEdit = { review = false },
        onConfirm = {
            if (!review) review = true
            else if (rx != null && tx != null && tone != null) {
                directory.createFm(name.trim(), rx, tx, power, receiveOnly, wide, tone)
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (review && rx != null && tx != null) {
                Text("Receive ${frequency(rx)} MHz")
                Text(if (receiveOnly) "Receive only" else "Transmit ${frequency(tx)} MHz · ${powerLevels[power]}")
                Text(if (wide) "Wide FM · 25 kHz" else "Narrow FM · 12.5 kHz")
                if (tone != null && tone > 0 && !receiveOnly) Text("Transmit CTCSS ${tone / 10}.${tone % 10} Hz")
            } else {
                OutlinedTextField(name, { name = it.take(16) }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("Memory name") })
                OutlinedTextField(rxText, { rxText = it.take(10) }, Modifier.fillMaxWidth(),
                    singleLine = true, keyboardOptions = decimal, label = { Text("Receive (MHz)") })
                if (repeater) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(offsetText, { offsetText = it.take(10) }, Modifier.weight(1f),
                            singleLine = true, keyboardOptions = decimal, label = { Text("Offset (MHz)") })
                        FilterChip(selected = !plus, onClick = { plus = false }, label = { Text("−") })
                        FilterChip(selected = plus, onClick = { plus = true }, label = { Text("+") })
                    }
                    if (tx != null && tx > 0) Text("Transmit ${frequency(tx)} MHz", color = Palette.dim)
                }
                OutlinedTextField(toneText, { toneText = it.take(5) }, Modifier.fillMaxWidth(),
                    singleLine = true, keyboardOptions = decimal, label = { Text("Transmit CTCSS (Hz)") },
                    supportingText = { Text(if (tone == null) "Enter a tone from 67.0 to 254.1 Hz" else "Optional") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = wide, onClick = { wide = true }, label = { Text("Wide FM") })
                    FilterChip(selected = !wide, onClick = { wide = false }, label = { Text("Narrow FM") })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Receive only", Modifier.weight(1f))
                    Switch(checked = receiveOnly, onCheckedChange = { receiveOnly = it })
                }
                if (!receiveOnly) {
                    Text("Power", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((i, label) in powerLevels.withIndex()) {
                            FilterChip(selected = power == i, onClick = { power = i }, label = { Text(label) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CloneMemoryEditor(directory: MemoryDirectory, zone: String, source: String) {
    var name by rememberSaveable { mutableStateOf(source.filter { it in ' '..'~' }.take(11) + " Copy") }
    var review by rememberSaveable { mutableStateOf(false) }
    ProgrammingEditor(
        title = if (review) name.trim() else "Clone memory", subtitle = zone, reviewing = review,
        enabled = name.isNotBlank() && name.all { it in ' '..'~' },
        busy = directory.loading.value, note = directory.note.value,
        onClose = directory::closeOperation, onEdit = { review = false },
        onConfirm = { if (review) directory.cloneOrDeleteMemory(name.trim()) else review = true },
    ) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Copy the saved settings from $source into $zone.")
            if (!review) OutlinedTextField(name, { name = it.take(16) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("New memory name") })
        }
    }
}

@Composable
private fun DeleteMemoryDialog(directory: MemoryDirectory, name: String) {
    val busy = directory.loading.value
    AlertDialog(
        title = { Text("Delete $name?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This removes the saved memory from the radio.")
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                directory.note.value?.let { Text(it, color = Palette.amber) }
            }
        },
        onDismissRequest = directory::closeOperation,
        dismissButton = { TextButton(onClick = directory::closeOperation, enabled = !busy) { Text("Cancel") } },
        confirmButton = {
            TextButton(onClick = { directory.cloneOrDeleteMemory() }, enabled = !busy) {
                Text("Delete memory", color = MaterialTheme.colorScheme.error)
            }
        },
    )
}

private val powerLevels = listOf("Low", "Medium", "High", "Turbo")
private fun editableFrequency(value: Long) = java.math.BigDecimal.valueOf(value, 5).stripTrailingZeros().toPlainString()
private fun parseFrequency(value: String): Long? = runCatching {
	value.trim().replace(',', '.').toBigDecimal().movePointRight(5).longValueExact().takeIf { it in 1..99_999_999 }
}.getOrNull()

private fun frequency(rx: Long) = mhzLabel(rx)

private fun channelDetails(channel: MemoryChannel): String {
	val mode = when (channel.mode) { 0 -> "FM"; 1 -> "DMR"; else -> "Mixed" }
	return buildString {
		append("$mode · ${frequency(channel.rx)} MHz")
		channel.contact?.let {
			when (it.type) {
				0 -> append(" · Private ${it.number}")
				1 -> append(" · TG ${it.number}")
				2 -> append(" · All Call")
			}
			append(" · CC ${it.colorCode} · TS ${it.timeSlot}")
		}
	}
}

@Composable
private fun MemoryRow(
    name: String, detail: String?, enabled: Boolean = true, active: Boolean = false,
    edit: (() -> Unit)? = null, onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (active) Palette.surfaceHi else Palette.surface,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, color = Palette.text, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    detail?.let { Text(it, color = Palette.dim, style = MaterialTheme.typography.bodySmall) }
                }
                if (active) Text("On radio", Modifier.padding(start = 8.dp), color = Palette.rx, style = MaterialTheme.typography.labelSmall)
                if (edit == null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Palette.dim)
            }
            if (edit != null) IconButton(enabled = enabled, onClick = edit) {
                Icon(Icons.Rounded.Edit, "Edit $name", tint = if (enabled) Palette.rx else Palette.dim)
            }
        }
    }
}
