package com.ni7o.d878.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** RX / TX / idle chip; RX pulses, TX glows. */
@Composable
fun ActivityChip(tx: Boolean, rx: Boolean) {
	val pulse = if (tx || rx) {
		rememberInfiniteTransition(label = "pulse").animateFloat(
			0.55f, 1f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "a",
		).value
	} else 1f
	val (label, color) = when {
		tx -> "TX" to Palette.tx
		rx -> "RX" to Palette.rx
		else -> "STANDBY" to Palette.dim
	}
	Row(
		Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = if (tx || rx) 0.16f else 0.08f))
			.padding(horizontal = 12.dp, vertical = 6.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(8.dp),
	) {
		Box(Modifier.size(8.dp).scale(pulse).clip(CircleShape).background(color))
		Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
	}
}

/**
 * Segmented S-meter. [rssi] is the AT1846S reg 0x1B >> 8 byte (chip dB scale, not calibrated to dBm).
 * Zero sits at [floor] (the learned squelch-closed noise floor; 44 until one is learned) and 56 dB
 * above it pins the meter. Segments past S9 turn amber.
 */
@Composable
fun SMeter(rssi: Int?, floor: Int? = null, modifier: Modifier = Modifier) {
	val target = if (rssi == null || rssi == 0xFF) 0f else ((rssi - (floor ?: 44)) / 56f).coerceIn(0f, 1f)
	val level by animateFloatAsState(target, spring(dampingRatio = 0.7f, stiffness = 300f), label = "s")
	val segs = 15
	Column(modifier) {
		Row(Modifier.fillMaxWidth().height(22.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
			for (i in 0 until segs) {
				val on = level * segs > i
				val c = if (i >= 10) Palette.amber else Palette.rx
				Box(
					Modifier.weight(1f).fillMaxWidth().height((10 + i).dp).align(Alignment.Bottom)
						.clip(RoundedCornerShape(3.dp)).background(if (on) c else Palette.line),
				)
			}
		}
		Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
			listOf("S1", "3", "5", "7", "9", "+20", "+40").forEach {
				Text(it, color = Palette.dim, fontSize = 10.sp)
			}
		}
	}
}

/**
 * Rotary knob: drag around it; every [detentDeg] of rotation calls [onStep] (+1 clockwise,
 * -1 counter-clockwise) with a haptic tick, like the radio's channel knob.
 */
@Composable
fun TuningKnob(onStep: (Int) -> Unit, size: Dp = 168.dp, detentDeg: Float = 24f) {
	val haptic = LocalHapticFeedback.current
	val angle = remember { mutableFloatStateOf(0f) }
	val acc = remember { mutableFloatStateOf(0f) }
	val shown by animateFloatAsState(angle.floatValue, spring(stiffness = 900f), label = "k")
	Canvas(
		Modifier.size(size).pointerInput(Unit) {
			var last = 0f
			detectDragGestures(
				onDragStart = { p ->
					last = Math.toDegrees(atan2((p.y - this.size.height / 2).toDouble(), (p.x - this.size.width / 2).toDouble())).toFloat()
				},
			) { change, _ ->
				val p = change.position
				val a = Math.toDegrees(atan2((p.y - this.size.height / 2).toDouble(), (p.x - this.size.width / 2).toDouble())).toFloat()
				var d = a - last
				if (d > 180) d -= 360
				if (d < -180) d += 360
				last = a
				angle.floatValue += d
				acc.floatValue += d
				while (acc.floatValue >= detentDeg) { acc.floatValue -= detentDeg; onStep(1); haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
				while (acc.floatValue <= -detentDeg) { acc.floatValue += detentDeg; onStep(-1); haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
			}
		},
	) {
		val r = this.size.minDimension / 2
		val c = Offset(this.size.width / 2, this.size.height / 2)
		// detent ring
		for (i in 0 until 360 step 15) {
			val rad = i * PI / 180
			val inner = r * 0.9f
			drawLine(
				Palette.line, Offset(c.x + inner * cos(rad).toFloat(), c.y + inner * sin(rad).toFloat()),
				Offset(c.x + r * cos(rad).toFloat(), c.y + r * sin(rad).toFloat()), strokeWidth = 3f, cap = StrokeCap.Round,
			)
		}
		// knob body
		drawCircle(
			Brush.radialGradient(listOf(Color(0xFF2A3644), Color(0xFF141B23)), center = c - Offset(r * 0.2f, r * 0.25f), radius = r),
			radius = r * 0.8f, center = c,
		)
		drawCircle(Palette.line, radius = r * 0.8f, center = c, style = Stroke(2f))
		// grip marker
		rotate(shown, c) {
			drawLine(Palette.rx, Offset(c.x, c.y - r * 0.72f), Offset(c.x, c.y - r * 0.45f), strokeWidth = 8f, cap = StrokeCap.Round)
		}
	}
}

/** Rounded control key with a press bounce and a haptic click. */
@Composable
fun RadioKey(label: String, modifier: Modifier = Modifier, accent: Color = Palette.text, onClick: () -> Unit) {
	val haptic = LocalHapticFeedback.current
	val interaction = remember { MutableInteractionSource() }
	val pressed by interaction.collectIsPressedAsState()
	val s by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.4f, stiffness = 800f), label = "p")
	Box(
		modifier.defaultMinSize(minHeight = 48.dp).scale(s).clip(RoundedCornerShape(16.dp)).background(Palette.surfaceHi)
			.clickable(interactionSource = interaction, indication = null, role = Role.Button) {
				haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
				onClick()
			}
			.padding(vertical = 14.dp),
		contentAlignment = Alignment.Center,
	) {
		Text(label, color = accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
	}
}
