package com.ni7o.d878.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ni7o.d878.AppState
import com.ni7o.d878.MemoryChannel
import com.ni7o.d878.MemoryDirectory
import com.ni7o.d878.MemoryEdit
import com.ni7o.d878.RadioListKind
import java.util.Locale

@Composable
fun MemoriesScreen(app: AppState, backToRadio: () -> Unit) {
	val status = app.status.value
	val supported = app.conn.value == AppState.Conn.UNLOCKED && status?.memoryDirectory == true
	val directory = app.memories
	val zone = directory.zone.value
	val catalog = directory.listCatalog.value
	val editor = directory.editor.value
	var query by rememberSaveable(zone?.id, catalog) { mutableStateOf("") }
	LaunchedEffect(supported) {
		if (supported && directory.zones.isEmpty() && !directory.loading.value) directory.loadZones()
	}
	Column(
		Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
			TextButton(enabled = !directory.writing, onClick = {
				when {
					catalog != null -> directory.closeCatalog()
					zone == null -> backToRadio()
					else -> directory.closeZone()
				}
			}) {
				Text(if (zone == null && catalog == null) "Radio" else "Zones")
			}
			Text(catalog?.label ?: zone?.name ?: "Memories",
				style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
			if (supported) TextButton(enabled = !directory.loading.value, onClick = {
				when {
					catalog != null -> directory.loadCatalog(catalog)
					zone == null -> directory.loadZones()
					else -> directory.openZone(zone)
				}
			}) {
				Text("Reload")
			}
		}
		if (!supported) {
			Text("Connect and unlock a radio running firmware with memory browsing.", color = Palette.dim)
			return@Column
		}
		OutlinedTextField(
			value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
			label = { Text(if (catalog != null) "Search ${catalog.label.lowercase()}" else if (zone == null) "Search zones" else "Search this zone") },
			singleLine = true,
		)
		if (directory.loading.value) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.rx)
		directory.note.value?.let { Text(it, color = Palette.dim) }
		if (status.bluetoothMemoryEditor && status.tncOn) {
			Text("Turn off TNC Mode on the radio to save Bluetooth edits.", color = Palette.dim)
		}
		if (status.bluetoothMemoryEditor && !status.tncOn && zone == null && catalog == null) {
			Row {
				TextButton(onClick = directory::openRadioOptions, enabled = !directory.loading.value) {
					Text("Edit radio settings")
				}
			}
			if (status.bluetoothListEditor) Row {
				for (kind in listOf(RadioListKind.SCAN, RadioListKind.GROUP)) {
					TextButton(onClick = { directory.loadCatalog(kind) }, enabled = !directory.loading.value) { Text(kind.label) }
				}
			}
		} else if (status.bluetoothListEditor && !status.tncOn && zone != null) {
			TextButton(onClick = { directory.editList(RadioListKind.ZONE, zone.id) }, enabled = !directory.loading.value) {
				Text("Edit zone")
			}
		}
		if (status.memoryProgramming && !status.bluetoothMemoryEditor && !status.tncOn && zone?.id == status.memoryZone) {
			val active = directory.channels.firstOrNull { it.slot == status.memorySlot && it.mode == 1 }
			if (active != null) TextButton(onClick = { directory.edit(active) }, enabled = !directory.loading.value) {
				Text("Edit selected DMR memory")
			}
		}
		LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
			if (catalog != null) {
				items(directory.catalogEntries.filter { it.name.contains(query, ignoreCase = true) }, key = { it.id }) {
					MemoryRow(it.name, null, enabled = !directory.loading.value && !status.tncOn) { directory.editList(catalog, it.id) }
				}
			} else if (zone == null) {
				items(directory.zones.filter { it.name.contains(query, ignoreCase = true) }, key = { it.id }) {
					MemoryRow(it.name, if (status.memoryZone == it.id) "On radio" else null) { directory.openZone(it) }
				}
			} else {
				items(directory.channels.filter {
					it.name.contains(query, ignoreCase = true) || channelDetails(it).contains(query, ignoreCase = true)
				}, key = { it.slot }) { channel ->
					val active = status.memoryZone == zone.id && status.memorySlot == channel.slot
					val description = channelDetails(channel) + if (active) " · On radio" else ""
					MemoryRow(channel.name, description, enabled = !directory.loading.value,
						edit = if (status.bluetoothMemoryEditor && !status.tncOn) {
							{ directory.edit(channel, bluetoothEditor = true) }
						} else null,
					) { directory.select(channel) }
				}
			}
		}
	}
	if (supported && editor != null) MemoryEditor(directory, editor)
	if (supported) directory.radioOptions.value?.let { RadioOptionsEditor(directory, it) }
	if (supported) directory.listEditor.value?.let { RadioListEditor(directory, it) }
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
	AlertDialog(
		onDismissRequest = { if (!busy) directory.closeRadioOptions() },
		title = { Text(if (review) "Review radio settings" else "Radio settings") },
		text = {
			Column(Modifier.verticalScroll(rememberScrollState())) {
				for ((index, item) in radioOptionChoices.withIndex()) {
					val description = item.second.getOrNull(draft[index]) ?: "Stored value ${draft[index]}"
					if (review) {
						if (draft[index] != original[index]) Text("${item.first} → $description", Modifier.padding(vertical = 6.dp))
					} else {
						TextButton(onClick = { selected = index }, enabled = !busy) { Text("${item.first} · $description") }
					}
				}
				if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
				directory.note.value?.let { Text(it, color = Palette.dim) }
			}
		},
		confirmButton = {
			TextButton(enabled = !busy && draft != original, onClick = {
				if (review) directory.saveRadioOptions(draft) else review = true
			}) { Text(if (review) "Write to radio" else "Review changes") }
		},
		dismissButton = {
			TextButton(enabled = !busy, onClick = { if (review) review = false else directory.closeRadioOptions() }) {
				Text(if (review) "Edit" else "Cancel")
			}
		},
	)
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
private fun MemoryEditor(directory: MemoryDirectory, edit: MemoryEdit) {
	val settings = edit.settings
	var name by rememberSaveable(edit.revision) { mutableStateOf(edit.channel.name) }
	var rxText by rememberSaveable(edit.revision) { mutableStateOf(editableFrequency(edit.channel.rx)) }
	var txText by rememberSaveable(edit.revision) { mutableStateOf(settings?.let { editableFrequency(it.tx) }.orEmpty()) }
	var power by rememberSaveable(edit.revision) { mutableStateOf(settings?.power ?: 0) }
	var receiveOnly by rememberSaveable(edit.revision) { mutableStateOf(settings?.receiveOnly ?: false) }
	var ccText by rememberSaveable(edit.revision) { mutableStateOf(edit.contact.colorCode.toString()) }
	var tsText by rememberSaveable(edit.revision) { mutableStateOf(edit.contact.timeSlot.toString()) }
	var groupText by rememberSaveable(edit.revision) { mutableStateOf("") }
	var review by rememberSaveable(edit.revision) { mutableStateOf(false) }
	val cc = ccText.toIntOrNull()
	val ts = tsText.toIntOrNull()
	val group = if (groupText.isBlank()) 0 else groupText.toIntOrNull()?.takeIf { it in 1..0xffffff }
	val dmr = edit.channel.mode != 0
	val changedDmr = dmr && (cc != edit.contact.colorCode || ts != edit.contact.timeSlot ||
		(group != 0 && (edit.contact.type != 1 || group != edit.contact.number)))
	val rx = parseFrequency(rxText)
	val tx = parseFrequency(txText)
	val changedName = settings != null && name != edit.channel.name
	val changedRadio = settings != null && (rx != edit.channel.rx || tx != settings.tx ||
		power != settings.power || receiveOnly != settings.receiveOnly)
	val valid = cc != null && cc in 0..15 && (ts == 1 || ts == 2) && group != null &&
		(settings == null || (rx != null && tx != null && (!changedName || (name.isNotBlank() && name.all { it in ' '..'~' })))) &&
		(changedDmr || changedName || changedRadio)
	val operation = directory.loading.value
	val numberKeyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
	val decimalKeyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal)
	val currentContact = when (edit.contact.type) {
		0 -> "Private ${edit.contact.number}"
		1 -> "TG ${edit.contact.number}"
		2 -> "All Call"
		else -> "No DMR contact"
	}
	AlertDialog(
		onDismissRequest = { if (!operation) directory.closeEditor() },
		title = { Text(if (review) "Review radio changes" else "Edit ${edit.channel.name}") },
		text = {
			Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
				Text(edit.channel.name, style = MaterialTheme.typography.titleMedium)
				if (review) {
					if (changedName) Text("Name → $name")
					if (settings != null && rx != edit.channel.rx) Text("Receive → $rxText MHz")
					if (settings != null && tx != settings.tx) Text("Transmit → $txText MHz")
					if (settings != null && power != settings.power) Text("Power → ${powerLevels[power]}")
					if (settings != null && receiveOnly != settings.receiveOnly) Text(if (receiveOnly) "Receive only" else "Transmit enabled")
					if (dmr && cc != edit.contact.colorCode) Text("Color code ${edit.contact.colorCode} → $cc")
					if (dmr && ts != edit.contact.timeSlot) Text("Time slot ${edit.contact.timeSlot} → $ts")
					if (dmr && group != null && group != 0) Text("$currentContact → TG $group")
					if (operation) LinearProgressIndicator(Modifier.fillMaxWidth())
				} else {
					if (settings != null) {
						OutlinedTextField(name, { name = it.take(16) }, singleLine = true, label = { Text("Memory name") })
						OutlinedTextField(rxText, { rxText = it.take(10) }, singleLine = true, keyboardOptions = decimalKeyboard,
							label = { Text("Receive frequency (MHz)") })
						OutlinedTextField(txText, { txText = it.take(10) }, singleLine = true, keyboardOptions = decimalKeyboard,
							label = { Text("Transmit frequency (MHz)") })
						TextButton(onClick = { power = (power + 1) % powerLevels.size }) { Text("Power · ${powerLevels[power]}") }
						Row(verticalAlignment = Alignment.CenterVertically) {
							Checkbox(receiveOnly, { receiveOnly = it })
							Text("Receive only")
						}
					}
					if (dmr) {
						Text(currentContact, color = Palette.dim)
						OutlinedTextField(ccText, { ccText = it.filter(Char::isDigit).take(2) }, singleLine = true,
							keyboardOptions = numberKeyboard, label = { Text("Color code (0–15)") })
						OutlinedTextField(tsText, { tsText = it.filter(Char::isDigit).take(1) }, singleLine = true,
							keyboardOptions = numberKeyboard, label = { Text("Time slot (1 or 2)") })
						OutlinedTextField(groupText, { groupText = it.filter(Char::isDigit).take(8) }, singleLine = true,
							keyboardOptions = numberKeyboard, label = { Text("New talkgroup · optional") },
							supportingText = { Text("Choose a talkgroup already saved in the radio.") })
					}
				}
				directory.note.value?.let { Text(it, color = Palette.dim) }
			}
		},
		confirmButton = {
			TextButton(enabled = valid && !operation, onClick = {
				if (!review) review = true
				else if (cc != null && ts != null && group != null) {
					if (settings == null) directory.saveEdit(cc, ts, group)
					else if (rx != null && tx != null) directory.saveBluetoothEdit(name, rx, tx, power, receiveOnly, cc, ts, group)
				}
			}) { Text(if (review) "Write to radio" else "Review changes") }
		},
		dismissButton = {
			TextButton(enabled = !operation, onClick = { if (review) review = false else directory.closeEditor() }) {
				Text(if (review) "Edit" else "Cancel")
			}
		},
	)
}

private val powerLevels = listOf("Low", "Medium", "High", "Turbo")
private fun editableFrequency(value: Long) = java.math.BigDecimal.valueOf(value, 5).stripTrailingZeros().toPlainString()
private fun parseFrequency(value: String): Long? = runCatching {
	value.trim().replace(',', '.').toBigDecimal().movePointRight(5).longValueExact().takeIf { it in 1..99_999_999 }
}.getOrNull()

private fun frequency(rx: Long) = String.format(Locale.US, "%.4f", rx / 100000.0)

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
private fun MemoryRow(name: String, detail: String?, enabled: Boolean = true, edit: (() -> Unit)? = null, onClick: () -> Unit) {
	Surface(
		modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
		color = Palette.surface,
		shape = MaterialTheme.shapes.medium,
	) {
		Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
				Text(name, style = MaterialTheme.typography.titleMedium)
				detail?.let { Text(it, color = Palette.dim, style = MaterialTheme.typography.bodySmall) }
			}
			if (edit != null) TextButton(enabled = enabled, onClick = edit) { Text("Edit") }
		}
	}
}
