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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.unit.dp
import com.ni7o.d878.AppState
import com.ni7o.d878.MemoryChannel
import java.util.Locale

@Composable
fun MemoriesScreen(app: AppState, backToRadio: () -> Unit) {
	val status = app.status.value
	val supported = app.conn.value == AppState.Conn.UNLOCKED && status?.memoryDirectory == true
	val directory = app.memories
	val zone = directory.zone.value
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
