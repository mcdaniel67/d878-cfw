package com.ni7o.d878.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Palette {
	val bg = Color(0xFF0B0F14)
	val surface = Color(0xFF131A22)
	val surfaceHi = Color(0xFF1B2530)
	val line = Color(0xFF263241)
	val text = Color(0xFFE6EDF3)
	val dim = Color(0xFF8B98A5)
	val rx = Color(0xFF2EE6C5)          // electric teal: receive / healthy
	val rxDim = Color(0xFF155F55)
	val tx = Color(0xFFFF5A5F)          // warm red: transmit
	val amber = Color(0xFFFFB547)       // warnings, S9+
	val faceplate = Brush.verticalGradient(listOf(Color(0xFF17212C), Color(0xFF0F151C)))
}

private val scheme = darkColorScheme(
	primary = Palette.rx,
	onPrimary = Color(0xFF00201B),
	secondary = Palette.amber,
	secondaryContainer = Palette.rxDim,
	onSecondaryContainer = Palette.text,
	background = Palette.bg,
	onBackground = Palette.text,
	surface = Palette.surface,
	onSurface = Palette.text,
	surfaceVariant = Palette.surfaceHi,
	onSurfaceVariant = Palette.dim,
	surfaceContainer = Palette.surface,
	outline = Palette.line,
	outlineVariant = Palette.line,
	error = Palette.tx,
)

val Digits = TextStyle(fontWeight = FontWeight.Light, fontFeatureSettings = "tnum", letterSpacing = (-0.5).sp)

@Composable
fun D878Theme(content: @Composable () -> Unit) {
	val t = Typography()
	MaterialTheme(
		colorScheme = scheme,
		typography = t.copy(
			displaySmall = t.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
			titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
		),
		content = content,
	)
}
