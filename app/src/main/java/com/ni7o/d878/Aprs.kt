package com.ni7o.d878

import java.util.Locale
import kotlin.math.abs

/** APRS for a station list and map: uncompressed + Mic-E positions, symbols, and our own beacons. */
object Aprs {
	data class Position(val lat: Double, val lon: Double, val table: Char, val symbol: Char, val comment: String) {
		fun pretty(): String = String.format(Locale.US, "%.3f° %s  %.3f° %s",
			abs(lat), if (lat >= 0) "N" else "S", abs(lon), if (lon >= 0) "E" else "W")

		val symbolEmoji: String get() = emoji(symbol)
	}

	/** Symbols offered in the picker, with emoji used everywhere in the UI (primary table '/'). */
	val SYMBOLS = listOf(
		'>' to "Car", 'k' to "Truck", 'v' to "Van", 'j' to "Jeep", '<' to "Motorcycle", 'b' to "Bicycle",
		'[' to "Hiker", '-' to "House", '$' to "Phone", 'y' to "Yagi / station", 'r' to "Antenna",
		'R' to "RV", 's' to "Boat", '\'' to "Plane", 'O' to "Balloon", 'f' to "Fire truck",
		'a' to "Ambulance", 'u' to "Semi", ';' to "Campground", 'U' to "Bus",
	)

	fun emoji(symbol: Char): String = when (symbol) {
		'>' -> "🚗"; 'k' -> "🛻"; 'v' -> "🚐"; 'u' -> "🚚"; '[' -> "🚶"; 'b' -> "🚲"; '<' -> "🏍️"
		'-' -> "🏠"; '#' -> "📶"; '&' -> "🛰️"; '_' -> "🌤️"; 'r' -> "📡"; 'y' -> "📻"; 'j' -> "🚙"
		'$' -> "📱"; 'O' -> "🎈"; '\'' -> "✈️"; 's' -> "⛵"; 'Y' -> "⛵"; 'f' -> "🚒"; 'a' -> "🚑"
		'R' -> "🚌"; 'U' -> "🚌"; ';' -> "⛺"
		else -> "📍"
	}

	private val UNCOMP = Regex("""^(\d{2})(\d{2}\.\d{2})([NS])(.)(\d{3})(\d{2}\.\d{2})([EW])(.)(.*)$""")

	/** Position from a packet's destination call and info field, or null. */
	fun position(dest: String, info: String): Position? {
		if (info.isEmpty()) return null
		if (info[0] == '`' || info[0] == '\'') return micE(dest, info)
		val body = when (info[0]) {
			'!', '=' -> info.substring(1)
			'/', '@' -> if (info.length > 8) info.substring(8) else return null
			else -> return null
		}
		val m = UNCOMP.find(body) ?: return null
		val g = m.groupValues
		if (g[2].toDouble() >= 60 || g[6].toDouble() >= 60) return null
		var lat = g[1].toDouble() + g[2].toDouble() / 60
		if (g[3] == "S") lat = -lat
		var lon = g[5].toDouble() + g[6].toDouble() / 60
		if (g[7] == "W") lon = -lon
		if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
		var comment = g[9]
		if (comment.startsWith("PHG") && comment.length >= 7) comment = comment.substring(7)
		return Position(lat, lon, g[4][0], g[8][0], cleanText(comment))
	}

	/** Mic-E (APRS 1.0 ch. 10): latitude in the destination call, longitude in the info field. */
	private fun micE(dest: String, info: String): Position? {
		val d = dest.substringBefore('-')
		if (d.length != 6 || info.length < 9) return null
		val digits = IntArray(6)
		for (i in 0 until 6) {
			val c = d[i]
			digits[i] = when (c) {
				in '0'..'9' -> c - '0'
				in 'A'..'J' -> c - 'A'
				in 'P'..'Y' -> c - 'P'
				'K', 'L', 'Z' -> 0
				else -> return null
			}
		}
		val north = d[3] in 'P'..'Z'
		val lonOffset = d[4] in 'P'..'Z'
		val west = d[5] in 'P'..'Z'
		var lat = digits[0] * 10 + digits[1] + (digits[2] * 10 + digits[3] + (digits[4] * 10 + digits[5]) / 100.0) / 60.0
		if (!north) lat = -lat
		var deg = info[1].code - 28
		if (lonOffset) deg += 100
		if (deg in 180..189) deg -= 80 else if (deg in 190..199) deg -= 190
		var min = info[2].code - 28
		if (min >= 60) min -= 60
		val hun = info[3].code - 28
		var lon = deg + (min + hun / 100.0) / 60.0
		if (west) lon = -lon
		if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
		var comment = info.substring(9)
		if (comment.isNotEmpty() && comment[0] in "`'>]") comment = comment.substring(1)       // radio type prefix
		comment = comment.replace(Regex("""^.{3}\}"""), "")                                      // altitude "xxx}"
		comment = comment.replace(Regex("""_[0-9"(]$|=$|_\)$|\^$"""), "")                       // radio type suffix
		return Position(lat, lon, info[8], info[7], cleanText(comment))
	}

	/** Drop control characters for display. */
	fun cleanText(s: String): String = s.filter { it.code in 32..126 }.trim()

	// ---- our own beacon

	private fun addr(call: String, ssid: Int, last: Boolean): ByteArray {
		val c = call.uppercase().padEnd(6).take(6)
		val out = ByteArray(7)
		for (i in 0 until 6) out[i] = (c[i].code shl 1).toByte()
		out[6] = (0x60 or (ssid shl 1) or (if (last) 1 else 0)).toByte()
		return out
	}

	private fun callSsid(s: String): Pair<String, Int> {
		val call = s.substringBefore('-')
		val ssid = s.substringAfter('-', "0").toIntOrNull()?.coerceIn(0, 15) ?: 0
		return call to ssid
	}

	// APRS ddmm.hh: round to hundredths of a minute FIRST, then split, so 47.99999 is 4800.00N, never 4760.00N
	private fun dm(v: Double, degDigits: Int, pos: String, neg: String): String {
		val h = Math.round(abs(v) * 6000)              // hundredths of a minute
		val deg = h / 6000
		val min = (h % 6000) / 100.0
		return String.format(Locale.US, "%0${degDigits}d%05.2f%s", deg, min, if (v >= 0) pos else neg)
	}
	fun latStr(v: Double) = dm(v, 2, "N", "S")
	fun lonStr(v: Double) = dm(v, 3, "E", "W")

	/** AX.25 UI frame (no FCS) for a position beacon: SRC>APZKCH,PATH:!lat/lon<sym>comment */
	fun beacon(source: String, path: List<String>, lat: Double, lon: Double, symbol: Char, comment: String): ByteArray {
		val info = "!${latStr(lat)}/${lonStr(lon)}$symbol${comment.take(43)}"
		val (call, ssid) = callSsid(source)
		var hdr = addr("APZKCH", 0, false) + addr(call, ssid, path.isEmpty())
		path.forEachIndexed { i, p -> val (pc, ps) = callSsid(p); hdr += addr(pc, ps, i == path.size - 1) }
		return hdr + byteArrayOf(0x03, 0xF0.toByte()) + info.toByteArray(Charsets.ISO_8859_1)
	}
}
