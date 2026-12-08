package com.ni7o.d878

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import com.ni7o.d878.ui.AprsScreen
import com.ni7o.d878.ui.ConnectionPill
import com.ni7o.d878.ui.MapScreen
import com.ni7o.d878.ui.Palette
import com.ni7o.d878.ui.D878Theme
import com.ni7o.d878.ui.RadioScreen
import com.ni7o.d878.ui.MemoriesScreen
import com.ni7o.d878.ui.SettingsScreen

class MainActivity : ComponentActivity() {
	private lateinit var app: AppState

	private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
		if (r.values.all { it }) app.scan()
	}

	private val loc = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

	private val locPerm = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
		if (loc.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
			app.startGps()
			// already running without the location type (granted just now): re-promote it with location
			if (app.conn.value != AppState.Conn.IDLE && !app.demo.value) RadioService.start(this)
		}
	}

	private fun scan() {
		val need = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
		if (need.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) app.scan() else permissions.launch(need)
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
		app = AppState.get(this)
		val notif = Manifest.permission.POST_NOTIFICATIONS
		// one request: location (beacons) + notifications (the "connected" notice that keeps the link alive)
		val ask = (if (loc.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) emptyArray() else loc) +
			(if (checkSelfPermission(notif) == PackageManager.PERMISSION_GRANTED) emptyArray() else arrayOf(notif))
		if (loc.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) app.startGps()
		if (ask.isNotEmpty()) locPerm.launch(ask)
		if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) app.autoConnect()
		setContent {
			D878Theme {
				var tab by rememberSaveable { mutableIntStateOf(0) }
				Scaffold(
					containerColor = Palette.bg,
					topBar = {
						Row(
							Modifier.fillMaxWidth().background(Palette.bg).statusBarsPadding().padding(top = 8.dp, start = 20.dp, end = 16.dp, bottom = 8.dp),
							horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
						) {
							Text("D878 Remote", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Palette.text)
							ConnectionPill(app)
						}
					},
					bottomBar = {
						NavigationBar(containerColor = Palette.surface) {
							val c = NavigationBarItemDefaults.colors(
								selectedIconColor = Palette.rx, selectedTextColor = Palette.rx,
								indicatorColor = Palette.rx.copy(alpha = 0.15f),
								unselectedIconColor = Palette.dim, unselectedTextColor = Palette.dim,
							)
							NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Rounded.Radio, null) }, label = { Text("Radio") }, colors = c)
							NavigationBarItem(tab == 4, { tab = 4 }, { Icon(Icons.AutoMirrored.Rounded.List, null) }, label = { Text("Memories") }, colors = c)
							NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Rounded.Map, null) }, label = { Text("Map") }, colors = c)
							NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Rounded.SettingsInputAntenna, null) }, label = { Text("APRS") }, colors = c)
							NavigationBarItem(tab == 3, { tab = 3 }, { Icon(Icons.Rounded.Settings, null) }, label = { Text("Settings") }, colors = c)
						}
					},
				) { pad ->
					Column(Modifier.fillMaxSize().padding(pad)) {
						AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { t ->
							when (t) {
								0 -> RadioScreen(app, goSettings = { tab = 3 }, goMemories = { tab = 4 })
								1 -> MapScreen(app)
								2 -> AprsScreen(app)
								4 -> MemoriesScreen(app) { tab = 0 }
								else -> SettingsScreen(app) { scan() }
							}
						}
					}
				}
			}
		}
	}

	override fun onDestroy() {
		if (isFinishing) app.close()          // not on rotation: the shared state carries on
		super.onDestroy()
	}
}
