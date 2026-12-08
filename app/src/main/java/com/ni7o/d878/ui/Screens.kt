package com.ni7o.d878.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ni7o.d878.AppState
import com.ni7o.d878.AppState.Conn
import kotlinx.coroutines.delay
import java.util.Locale

internal fun mhzLabel(f10: Long) = String.format(Locale.US, if (f10 % 10 == 0L) "%.4f" else "%.5f", f10 / 100000.0)

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
	Box(
		modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Palette.faceplate)
			.border(1.dp, Palette.line, RoundedCornerShape(24.dp)).padding(20.dp),
	) { content() }
}

@Composable
fun ConnectionPill(app: AppState) {
	val c = app.conn.value
	val keySet = app.keyBytes() != null
	val retrying = c == Conn.IDLE && (app.detail.value.startsWith("Lost the radio") || app.detail.value.startsWith("Radio stopped"))
	val scanning = app.scanning.value && c == Conn.IDLE
	// in-between states get a spinner; settled states get an icon
	val noAnswer = c == Conn.READY && keySet && app.noAnswer.value
	val busy = scanning || c == Conn.CONNECTING || (c == Conn.READY && keySet && !noAnswer) || retrying
	val label = when {
		app.demo.value -> "Demo radio"
		c == Conn.UNLOCKED -> "Connected"
		noAnswer -> "Radio not answering"
		c == Conn.READY && keySet -> "Unlocking…"
		c == Conn.READY -> "Locked · add code"
		c == Conn.CONNECTING -> "Connecting…"
		scanning -> "Scanning…"
		c == Conn.WRONG_KEY -> "Wrong radio code"
		retrying -> "Reconnecting…"
		app.detail.value == "Bluetooth is off" -> "Bluetooth is off"
		else -> "Not connected"
	}
	val color by animateColorAsState(
		when {
			c == Conn.UNLOCKED -> Palette.rx
			c == Conn.WRONG_KEY -> Palette.tx
			busy -> Palette.text
			c == Conn.READY -> Palette.amber
			else -> Palette.dim
		},
		label = "c",
	)
	Row(
		Modifier.clip(RoundedCornerShape(50)).background(Palette.surfaceHi).padding(horizontal = 12.dp, vertical = 6.dp),
		verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
	) {
		if (busy) {
			androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = Palette.rx, strokeWidth = 2.dp)
		} else {
			Icon(
				when (c) { Conn.UNLOCKED -> Icons.Rounded.LockOpen; Conn.IDLE -> Icons.Rounded.Bluetooth; else -> Icons.Rounded.Lock },
				null, tint = color, modifier = Modifier.size(16.dp),
			)
		}
		Text(label, color = color, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

// ---------------------------------------------------------------------------------------- Radio

@Composable
fun RadioScreen(app: AppState, goSettings: () -> Unit, goMemories: () -> Unit) {
	val st = app.status.value
	Column(
		Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
		verticalArrangement = Arrangement.spacedBy(16.dp),
	) {
		if (st == null) {
			Panel {
				Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
					Text("No radio yet", style = MaterialTheme.typography.titleLarge)
					Text(
						if (app.conn.value == Conn.READY) "Connected over Bluetooth. Add your radio code (Settings) to unlock the controls."
						else "Connect to your AT-D878 over Bluetooth to see its channel, signal and controls here.",
						color = Palette.dim,
					)
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						Button(onClick = goSettings) { Text(if (app.conn.value == Conn.READY) "Add key" else "Connect") }
						OutlinedButton(onClick = { app.setDemo(true) }) { Text("Try demo") }
					}
				}
			}
			return@Column
		}
		Panel {
			Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
				Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
					ActivityChip(st.txOn, st.squelchOpen)
					Text(if (st.mainSideB) "SIDE B" else "SIDE A", color = Palette.dim, fontSize = 12.sp, letterSpacing = 1.5.sp)
				}
				AnimatedContent(
					st.nameMain to st.rxMain,
					transitionSpec = { (slideInVertically { it / 3 } + fadeIn()) togetherWith (slideOutVertically { -it / 3 } + fadeOut()) },
					label = "chan",
				) { (name, rx) ->
					Column {
						Text(name.ifBlank { "VFO" }, style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
						Row(verticalAlignment = Alignment.Bottom) {
							Text(mhzLabel(rx), style = Digits, fontSize = 40.sp, color = if (st.txOn) Palette.tx else Palette.text)
							Text(" MHz", color = Palette.dim, modifier = Modifier.padding(bottom = 8.dp))
						}
					}
				}
				val shift = st.txMain - st.rxMain
				if (shift != 0L) {
					Text("TX ${mhzLabel(st.txMain)} MHz", color = Palette.dim, fontSize = 13.sp)
				}
				if (st.rssi == 0xFF) {
					Text("Signal level unavailable", color = Palette.dim, style = MaterialTheme.typography.bodySmall)
				} else SMeter(st.rssi, app.rssiFloor.value)
				app.rssiDiag.value?.let { d ->
					// raw firmware numbers, until the meter is calibrated against real signals
					Text(
						"raw ${if (d.raw == 0xFF) "busy" else d.raw} · floor ${d.floor ?: "…"} · busy ${d.busyPct}%",
						style = Digits, color = Palette.dim, fontSize = 11.sp,
					)
				}
				if (st.dualWatch) {
					Row(
						Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.surfaceHi).padding(12.dp),
						horizontalArrangement = Arrangement.SpaceBetween,
					) {
						Text("SUB  " + st.nameSub.ifBlank { "VFO" }, color = Palette.dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
							modifier = Modifier.weight(1f))
						Text(mhzLabel(st.rxSub), style = Digits, color = Palette.dim)
					}
				}
			}
		}
		if (st.memoryDirectory) OutlinedButton(onClick = goMemories, modifier = Modifier.fillMaxWidth()) {
			Text("Browse memories")
		}
		if (st.memoryDirectory && !st.tncOn) return@Column
		Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
			TuningKnob(onStep = { app.key(if (it > 0) 0x11 else 0x12) })
		}
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			RadioKey("▲", Modifier.weight(1f)) { app.key(0x0F) }
			RadioKey("▼", Modifier.weight(1f)) { app.key(0x10) }
			RadioKey("MENU", Modifier.weight(1f), Palette.rx) { app.key(0x0D) }
			RadioKey("EXIT", Modifier.weight(1f)) { app.key(0x0E) }
		}
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			RadioKey("P1", Modifier.weight(1f)) { app.key(0x13) }
			RadioKey("P2", Modifier.weight(1f)) { app.key(0x14) }
			RadioKey("PF1", Modifier.weight(1f)) { app.key(0x15) }
			RadioKey("PF2", Modifier.weight(1f)) { app.key(0x16) }
		}
		Spacer(Modifier.height(8.dp))
	}
}

// ----------------------------------------------------------------------------------------- APRS

@Composable
fun AprsScreen(app: AppState) {
	if (app.stations.isEmpty()) {
		val status = app.status.value
		val message = when {
			app.conn.value != Conn.UNLOCKED -> "Connect your radio to receive APRS packets."
			status == null -> "Waiting for radio status."
			!status.tncOn -> "Turn on TNC Mode to receive APRS packets in the app."
			else -> "Listening on ${mhzLabel(status.rxMain)} MHz"
		}
		Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
			Text(message, color = Palette.dim)
		}
		return
	}
	val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
	LaunchedEffect(Unit) { while (true) { delay(1000); now.longValue = System.currentTimeMillis() } }
	LazyColumn(
		Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		item {
			Text("${app.stations.size} station${if (app.stations.size == 1) "" else "s"} · ${app.heard.size} packet${if (app.heard.size == 1) "" else "s"}", color = Palette.dim, fontSize = 13.sp,
				modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
		}
		items(app.stations, key = { it.call }) { st ->
			val fresh by remember(st.last.time) { derivedStateOf { now.longValue - st.last.time < 4000 } }
			val age by remember(st.last.time) { derivedStateOf { ago(now.longValue - st.last.time) } }
			val glow by animateColorAsState(if (fresh) Palette.rx else Palette.line, label = "g")
			Row(
				Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.surface)
					.border(1.dp, glow, RoundedCornerShape(18.dp)).padding(14.dp),
				horizontalArrangement = Arrangement.spacedBy(12.dp),
			) {
				Box(
					Modifier.size(44.dp).clip(CircleShape).background(Palette.rx.copy(alpha = 0.14f)),
					contentAlignment = Alignment.Center,
				) { Text(st.pos?.symbolEmoji ?: "📡", fontSize = 20.sp) }
				Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
					Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
						Text(st.call, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
						Text(age, color = if (fresh) Palette.rx else Palette.dim, fontSize = 12.sp)
					}
					val comment = st.pos?.comment ?: com.ni7o.d878.Aprs.cleanText(st.last.text)
					if (comment.isNotBlank()) {
						Text(comment, color = Palette.text.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
					}
					Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
						st.pos?.let { Text(it.pretty(), style = Digits, color = Palette.dim, fontSize = 12.sp) }
						Text(if (st.count > 1) "${st.count}×" else "", color = Palette.dim, fontSize = 12.sp)
					}
					if (st.last.path.isNotEmpty()) Text("via " + st.last.path, color = Palette.dim.copy(alpha = 0.7f), fontSize = 11.sp,
						maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
		}
	}
}

private fun ago(ms: Long): String = when {
	ms < 5_000 -> "now"
	ms < 60_000 -> "${ms / 1000}s"
	ms < 3_600_000 -> "${ms / 60_000}m"
	else -> "${ms / 3_600_000}h"
}

// ------------------------------------------------------------------------------------- Settings

@Composable
fun SettingsScreen(app: AppState, scan: () -> Unit) {
	Column(
		Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
		verticalArrangement = Arrangement.spacedBy(16.dp),
	) {
		Panel {
			Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					Icon(Icons.AutoMirrored.Rounded.BluetoothSearching, null, tint = Palette.rx)
					Text("Radio", style = MaterialTheme.typography.titleLarge)
				}
				Text(app.detail.value, color = Palette.dim)
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					Button(onClick = scan, enabled = !app.demo.value) { Text("Scan") }
					app.lastAddress.value?.let { a ->
						OutlinedButton(onClick = { app.connect(a) }, enabled = !app.demo.value) { Text("Reconnect") }
					}
					OutlinedButton(onClick = { app.disconnect() }) { Text("Disconnect") }
				}
				app.devices.sortedWith(compareByDescending<AppState.Device> { it.name.startsWith("ELET_AGHF_LE") }.thenByDescending { it.rssi })
					.take(8).forEach { d ->
						val radio = d.name.startsWith("ELET_AGHF_LE")
						Row(
							Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
								.background(if (radio) Palette.rx.copy(alpha = 0.10f) else Palette.surfaceHi)
								.clickable { app.connect(d.address) }.padding(12.dp),
							verticalAlignment = Alignment.CenterVertically,
						) {
							Column(Modifier.weight(1f)) {
								Text(if (radio) "AT-D878 (${d.name})" else d.name, fontWeight = if (radio) FontWeight.SemiBold else FontWeight.Normal)
								Text(d.address, color = Palette.dim, fontSize = 12.sp)
							}
							SignalBars(d.rssi)
						}
					}
			}
		}
		Panel {
			Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					Icon(Icons.Rounded.Key, null, tint = Palette.amber)
					Text("Radio code", style = MaterialTheme.typography.titleLarge)
				}
				Text("The 8-character code the web flasher showed (or the 32-digit key from a kitchen build). Unlocks the controls; APRS works without it.",
					color = Palette.dim, fontSize = 13.sp)
				var k by remember { mutableStateOf(app.keyHex.value) }
				val ok = app.keyBytes() != null
				OutlinedTextField(k, { k = it; app.setKey(it) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
					placeholder = { Text("e.g. K7QM-3XRP") },
					keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
						capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters, autoCorrectEnabled = false),
					isError = k.isNotBlank() && !ok,
					supportingText = { if (k.isNotBlank()) Text(if (ok) "✓ looks right" else "8 characters, like K7QM-3XRP") })
			}
		}
		MyStationPanel(app)
		Panel {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Column(Modifier.weight(1f)) {
					Text("Demo mode", style = MaterialTheme.typography.titleLarge)
					Text("A simulated radio, for showing the app off.", color = Palette.dim, fontSize = 13.sp)
				}
				Switch(app.demo.value, { app.setDemo(it) })
			}
		}
	}
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MyStationPanel(app: AppState) {
	Panel {
		Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				Text(com.ni7o.d878.Aprs.emoji(app.symbol.value), fontSize = 28.sp)
				Column {
					Text("My station", style = MaterialTheme.typography.titleLarge)
					Text(app.mySource(), color = Palette.rx, fontWeight = FontWeight.SemiBold)
				}
			}
			Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				OutlinedTextField(app.callsign.value, { app.callsign.value = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6); app.saveStation() },
					label = { Text("Callsign") }, singleLine = true, modifier = Modifier.weight(1f))
				OutlinedTextField(app.comment.value, { app.comment.value = it.take(43); app.saveStation() },
					label = { Text("Comment") }, singleLine = true, modifier = Modifier.weight(1.6f))
			}
			Text("SSID", color = Palette.dim, fontSize = 13.sp)
			androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
				listOf(0 to "none", 7 to "-7 HT", 9 to "-9 mobile", 5 to "-5 phone", 1 to "-1 home", 10 to "-10 net").forEach { (v, l) ->
					Chip(l, app.ssid.value == v) { app.ssid.value = v; app.saveStation() }
				}
			}
			Text("Symbol", color = Palette.dim, fontSize = 13.sp)
			androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
				com.ni7o.d878.Aprs.SYMBOLS.forEach { (c, name) ->
					val on = app.symbol.value == c
					Box(
						Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))
							.background(if (on) Palette.rx.copy(alpha = 0.18f) else Palette.surfaceHi)
							.border(if (on) 2.dp else 0.dp, if (on) Palette.rx else Color.Transparent, RoundedCornerShape(14.dp))
							.clickable { app.symbol.value = c; app.saveStation() },
						contentAlignment = Alignment.Center,
					) { Text(com.ni7o.d878.Aprs.emoji(c), fontSize = 24.sp) }
				}
			}
			Text("Auto beacon", color = Palette.dim, fontSize = 13.sp)
			androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
				listOf(0 to "Off", 2 to "2 min", 5 to "5 min", 10 to "10 min", 30 to "30 min").forEach { (v, l) ->
					Chip(l, app.beaconMin.value == v) { app.beaconMin.value = v; app.saveStation() }
				}
			}
			Text("Beacons go out through the radio on its current channel (TNC mode, simplex) as ${app.mySource()}, path WIDE1-1, with your phone's GPS position.",
				color = Palette.dim, fontSize = 12.sp)
		}
	}
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
	Text(
		label,
		Modifier.clip(RoundedCornerShape(50)).background(if (on) Palette.rx.copy(alpha = 0.18f) else Palette.surfaceHi)
			.border(1.dp, if (on) Palette.rx else Palette.line, RoundedCornerShape(50))
			.clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
		color = if (on) Palette.rx else Palette.text, fontSize = 13.sp,
	)
}

@Composable
private fun SignalBars(rssi: Int) {
	val n = when { rssi > -60 -> 4; rssi > -70 -> 3; rssi > -80 -> 2; else -> 1 }
	Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
		for (i in 1..4) {
			Box(Modifier.width(5.dp).height((6 + 4 * i).dp).clip(RoundedCornerShape(2.dp))
				.background(if (i <= n) Palette.rx else Palette.line))
		}
	}
}

@Suppress("unused")
private val unusedColor = Color.Unspecified
@Suppress("unused")
private val unusedButtonDefaults = ButtonDefaults
