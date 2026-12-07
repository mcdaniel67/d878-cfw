package com.ni7o.d878.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ni7o.d878.AppState
import kotlinx.coroutines.delay
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.util.Locale

private fun markerIcon(ctx: Context, emoji: String, label: String, highlight: Boolean): BitmapDrawable {
	val d = ctx.resources.displayMetrics.density
	val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26 * d; textAlign = Paint.Align.CENTER }
	val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		textSize = 11 * d; color = 0xFFE6EDF3.toInt(); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
	}
	val lw = labelPaint.measureText(label) + 12 * d
	val w = maxOf(lw, 44 * d).toInt()
	val h = (64 * d).toInt()
	val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
	val c = Canvas(bmp)
	val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (highlight) 0xFF2EE6C5.toInt() else 0xCC131A22.toInt() }
	c.drawCircle(w / 2f, 20 * d, 19 * d, disc)
	c.drawText(emoji, w / 2f, 29 * d, emojiPaint)
	val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6131A22.toInt() }
	c.drawRoundRect(RectF((w - lw) / 2, 44 * d, (w + lw) / 2, 62 * d), 9 * d, 9 * d, pill)
	c.drawText(label, w / 2f, 57 * d, labelPaint)
	return BitmapDrawable(ctx.resources, bmp)
}

private fun meIcon(ctx: Context): BitmapDrawable {
	val d = ctx.resources.displayMetrics.density
	val s = (36 * d).toInt()
	val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
	val c = Canvas(bmp)
	c.drawCircle(s / 2f, s / 2f, 17 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x442EE6C5 })
	c.drawCircle(s / 2f, s / 2f, 9 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
	c.drawCircle(s / 2f, s / 2f, 7 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2EE6C5.toInt() })
	return BitmapDrawable(ctx.resources, bmp)
}

private fun distBearing(from: Location?, lat: Double, lon: Double): String? {
	from ?: return null
	val r = FloatArray(2)
	Location.distanceBetween(from.latitude, from.longitude, lat, lon, r)
	val km = r[0] / 1000
	val mi = km * 0.621371
	val b = ((r[1] + 360) % 360)
	val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
	return String.format(Locale.US, "%.1f mi %s  (%.0f°)", mi, dirs[((b + 22.5) / 45).toInt() % 8], b)
}

@Composable
fun MapScreen(app: AppState) {
	val ctx = LocalContext.current
	var toast by remember { mutableStateOf<String?>(null) }
	val map = remember {
		Configuration.getInstance().apply {
			load(ctx, ctx.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
			// app-private cache: the default (shared storage /osmdroid) isn't writable on modern Android
			osmdroidBasePath = java.io.File(ctx.filesDir, "osmdroid")
			osmdroidTileCache = java.io.File(ctx.cacheDir, "tiles")
			userAgentValue = "D878Remote/1.0 (" + ctx.packageName + ")"
		}
		// osmdroid's own "is there internet?" check uses getActiveNetworkInfo, which says no on some
		// phones (VPNs, newer Android) and then it never downloads: let the HTTP request decide instead.
		val online = object : org.osmdroid.tileprovider.modules.INetworkAvailablityCheck {
			override fun getNetworkAvailable() = true
			override fun getWiFiNetworkAvailable() = true
			override fun getCellularDataNetworkAvailable() = true
			override fun getRouteToPathExists(hostAddress: Int) = true
		}
		val provider = org.osmdroid.tileprovider.MapTileProviderBasic(
			org.osmdroid.tileprovider.util.SimpleRegisterReceiver(ctx), online, TileSourceFactory.MAPNIK, ctx, null)
		MapView(ctx, provider).apply {
			isTilesScaledToDpi = true
			setMultiTouchControls(true)
			zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
			controller.setZoom(10.0)
			controller.setCenter(GeoPoint(47.45, -122.3))
		}
	}
	var centered by remember { mutableStateOf(false) }
	DisposableEffect(Unit) {
		map.onResume()
		onDispose { map.onPause() }
	}
	LaunchedEffect(toast) { if (toast != null) { delay(2500); toast = null } }
	val note = app.lastBeaconNote.value
	LaunchedEffect(note) { if (note != null) { toast = note; app.lastBeaconNote.value = null } }

	// markers follow state
	val stations = app.stations.toList()
	val me = app.me.value
	val sel = app.selected.value
	LaunchedEffect(stations, me, sel) {
		map.overlays.clear()
		for (st in stations) {
			val p = st.pos ?: continue
			val m = Marker(map)
			m.position = GeoPoint(p.lat, p.lon)
			m.setAnchor(Marker.ANCHOR_CENTER, 20f / 64f)
			m.icon = markerIcon(ctx, p.symbolEmoji, st.call, st.call == sel)
			m.setOnMarkerClickListener { _, _ -> app.selected.value = st.call; true }
			map.overlays.add(m)
		}
		me?.let {
			val m = Marker(map)
			m.position = GeoPoint(it.latitude, it.longitude)
			m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
			m.icon = meIcon(ctx)
			m.setOnMarkerClickListener { _, _ -> true }
			map.overlays.add(m)
			if (!centered) { map.controller.animateTo(m.position, 11.0, 800L); centered = true }
		}
		map.invalidate()
	}

	Box(Modifier.fillMaxSize()) {
		AndroidView({ map }, Modifier.fillMaxSize())
		Text("© OpenStreetMap contributors", color = androidx.compose.ui.graphics.Color(0xFF555555), fontSize = 9.sp,
			modifier = Modifier.align(Alignment.BottomStart).padding(6.dp))

		Column(Modifier.align(Alignment.TopEnd).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
			FloatingActionButton(
				onClick = { me?.let { map.controller.animateTo(GeoPoint(it.latitude, it.longitude), 13.0, 600L) } },
				containerColor = Palette.surfaceHi, contentColor = Palette.rx,
			) { Icon(Icons.Rounded.MyLocation, "My location") }
		}

		AnimatedVisibility(toast != null, Modifier.align(Alignment.TopCenter).padding(top = 16.dp), enter = fadeIn(), exit = fadeOut()) {
			Text(toast ?: "", Modifier.clip(RoundedCornerShape(50)).background(Palette.surfaceHi).padding(horizontal = 16.dp, vertical = 10.dp))
		}

		Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
			val st = stations.firstOrNull { it.call == sel }
			AnimatedVisibility(st != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
				st?.let { s ->
					Row(
						Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Palette.surface)
							.border(1.dp, Palette.line, RoundedCornerShape(22.dp)).padding(16.dp),
						horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
					) {
						Box(Modifier.size(52.dp).clip(CircleShape).background(Palette.rx.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
							Text(s.pos?.symbolEmoji ?: "📍", fontSize = 26.sp)
						}
						Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
							Text(s.call, fontWeight = FontWeight.Bold, fontSize = 20.sp)
							s.pos?.comment?.takeIf { it.isNotBlank() }?.let {
								Text(it, color = Palette.text.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
							}
							s.pos?.let { p -> distBearing(me, p.lat, p.lon)?.let { Text(it, color = Palette.rx, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) } }
							Text("heard ${s.count}× · via ${s.last.path.ifBlank { "direct" }}", color = Palette.dim, fontSize = 12.sp,
								maxLines = 1, overflow = TextOverflow.Ellipsis)
						}
						IconButton(onClick = { app.selected.value = null }) { Icon(Icons.Rounded.Close, "Close", tint = Palette.dim) }
					}
				}
			}
			ExtendedFloatingActionButton(
				onClick = { toast = app.beaconNow() },
				containerColor = Palette.rx, contentColor = Palette.bg,
				icon = { Icon(Icons.Rounded.SettingsInputAntenna, null) },
				text = {
					val label = when {
						app.callsign.value.isBlank() -> "Set your callsign"
						app.status.value?.tncOn == true && app.status.value?.bleTxArmed == false -> "APRS receive only"
						else -> "Beacon as ${app.mySource()}"
					}
					Text(label, fontWeight = FontWeight.SemiBold)
				},
				modifier = Modifier.align(Alignment.End),
			)
		}
	}
}
