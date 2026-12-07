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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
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
import java.util.Locale

@Composable
fun MemoriesScreen(app: AppState, backToRadio: () -> Unit) {
	val status = app.status.value
	val supported = app.conn.value == AppState.Conn.UNLOCKED && status?.memoryDirectory == true
	val directory = app.memories
	val zone = directory.zone.value
	val editor = directory.editor.value
	var query by rememberSaveable(zone?.id) { mutableStateOf("") }
	LaunchedEffect(supported) {
		if (supported && directory.zones.isEmpty() && !directory.loading.value) directory.loadZones()
	}
	Column(
		Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
			TextButton(onClick = { if (zone == null) backToRadio() else directory.closeZone() }) {
				Text(if (zone == null) "Radio" else "Zones")
			}
			Text(zone?.name ?: "Memories", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
			if (supported) TextButton(onClick = { if (zone == null) directory.loadZones() else directory.openZone(zone) }) {
				Text("Reload")
			}
		}
		if (!supported) {
			Text("Connect and unlock a radio running firmware with memory browsing.", color = Palette.dim)
			return@Column
		}
		OutlinedTextField(
			value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
			label = { Text(if (zone == null) "Search zones" else "Search this zone") }, singleLine = true,
		)
		if (directory.loading.value) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.rx)
		directory.note.value?.let { Text(it, color = Palette.dim) }
		if (status.memoryProgramming && !status.tncOn && zone?.id == status.memoryZone) {
			val active = directory.channels.firstOrNull { it.slot == status.memorySlot && it.mode == 1 }
			if (active != null) TextButton(onClick = { directory.edit(active) }, enabled = !directory.loading.value) {
				Text("Edit selected DMR memory")
			}
		}
		LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
			if (zone == null) {
				items(directory.zones.filter { it.name.contains(query, ignoreCase = true) }, key = { it.id }) {
					MemoryRow(it.name, if (status.memoryZone == it.id) "On radio" else null) { directory.openZone(it) }
				}
			} else {
				items(directory.channels.filter {
					it.name.contains(query, ignoreCase = true) || channelDetails(it).contains(query, ignoreCase = true)
				}, key = { it.slot }) { channel ->
					val active = status.memoryZone == zone.id && status.memorySlot == channel.slot
					val description = channelDetails(channel) + if (active) " · On radio" else ""
					MemoryRow(channel.name, description, enabled = !directory.loading.value) { directory.select(channel) }
				}
			}
		}
	}
	if (supported && editor != null) MemoryEditor(directory, editor)
}

@Composable
private fun MemoryEditor(directory: MemoryDirectory, edit: MemoryEdit) {
	var ccText by rememberSaveable(edit.revision) { mutableStateOf(edit.contact.colorCode.toString()) }
	var tsText by rememberSaveable(edit.revision) { mutableStateOf(edit.contact.timeSlot.toString()) }
	var groupText by rememberSaveable(edit.revision) { mutableStateOf("") }
	var review by rememberSaveable(edit.revision) { mutableStateOf(false) }
	val cc = ccText.toIntOrNull()
	val ts = tsText.toIntOrNull()
	val group = if (groupText.isBlank()) 0 else groupText.toIntOrNull()?.takeIf { it in 1..0xffffff }
	val changed = cc != edit.contact.colorCode || ts != edit.contact.timeSlot ||
		(group != 0 && (edit.contact.type != 1 || group != edit.contact.number))
	val valid = cc != null && cc in 0..15 && (ts == 1 || ts == 2) && group != null && changed
	val operation = directory.loading.value
	val numberKeyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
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
			Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
				Text(edit.channel.name, style = MaterialTheme.typography.titleMedium)
				if (review) {
					if (cc != edit.contact.colorCode) Text("Color code ${edit.contact.colorCode} → $cc")
					if (ts != edit.contact.timeSlot) Text("Time slot ${edit.contact.timeSlot} → $ts")
					if (group != null && group != 0) Text("$currentContact → TG $group")
					if (operation) LinearProgressIndicator(Modifier.fillMaxWidth())
				} else {
					Text(currentContact, color = Palette.dim)
					OutlinedTextField(ccText, { ccText = it.filter(Char::isDigit).take(2) }, singleLine = true,
						keyboardOptions = numberKeyboard, label = { Text("Color code (0–15)") })
					OutlinedTextField(tsText, { tsText = it.filter(Char::isDigit).take(1) }, singleLine = true,
						keyboardOptions = numberKeyboard, label = { Text("Time slot (1 or 2)") })
					OutlinedTextField(groupText, { groupText = it.filter(Char::isDigit).take(8) }, singleLine = true,
						keyboardOptions = numberKeyboard, label = { Text("New talkgroup · optional") },
						supportingText = { Text("Choose a talkgroup already saved in the radio.") })
				}
				directory.note.value?.let { Text(it, color = Palette.dim) }
			}
		},
		confirmButton = {
			TextButton(enabled = valid && !operation, onClick = {
				if (!review) review = true
				else if (cc != null && ts != null && group != null) directory.saveEdit(cc, ts, group)
			}) { Text(if (review) "Write to radio" else "Review changes") }
		},
		dismissButton = {
			TextButton(enabled = !operation, onClick = { if (review) review = false else directory.closeEditor() }) {
				Text(if (review) "Edit" else "Cancel")
			}
		},
	)
}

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
private fun MemoryRow(name: String, detail: String?, enabled: Boolean = true, onClick: () -> Unit) {
	Surface(
		modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
		color = Palette.surface,
		shape = MaterialTheme.shapes.medium,
	) {
		Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
			Text(name, style = MaterialTheme.typography.titleMedium)
			detail?.let { Text(it, color = Palette.dim, style = MaterialTheme.typography.bodySmall) }
		}
	}
}
