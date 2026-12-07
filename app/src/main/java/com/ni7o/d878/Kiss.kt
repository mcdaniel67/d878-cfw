package com.ni7o.d878

/** KISS framing (FEND/FESC) and AX.25 -> TNC2 text, enough for an APRS monitor. */
object Kiss {
	const val FEND = 0xC0
	const val FESC = 0xDB
	const val TFEND = 0xDC
	const val TFESC = 0xDD
	enum class TxResult { QUEUED, COMPLETE, DISABLED, CHANNEL, BUSY, FAILED, INVALID }
	data class TxReceipt(val id: Int, val result: TxResult)

	fun taggedTransmit(id: Int, ax25: ByteArray): ByteArray =
		frame(7, byteArrayOf(id.toByte(), (id ushr 8).toByte()) + ax25)

	fun transmitReceipt(body: ByteArray): TxReceipt? {
		if (body.size != 5 || body[0] != 'r'.code.toByte() || body[1] != 'B'.code.toByte()) return null
		val id = (body[2].toInt() and 0xff) or ((body[3].toInt() and 0xff) shl 8)
		val result = TxResult.entries.getOrNull(body[4].toInt() and 0xff) ?: return null
		return TxReceipt(id, result)
	}

	/** Wrap [body] as one KISS frame of [type] (0 = data on port 0). */
	fun frame(type: Int, body: ByteArray): ByteArray {
		val out = ArrayList<Byte>(body.size + 4)
		out += FEND.toByte()
		out += type.toByte()
		for (b in body) {
			when (b.toInt() and 0xFF) {
				FEND -> { out += FESC.toByte(); out += TFEND.toByte() }
				FESC -> { out += FESC.toByte(); out += TFESC.toByte() }
				else -> out += b
			}
		}
		out += FEND.toByte()
		return out.toByteArray()
	}

	/** Streaming decoder: feed raw bytes, get (type, body) for every complete frame. */
	class Decoder(private val onFrame: (Int, ByteArray) -> Unit) {
		private val cur = ArrayList<Byte>()
		private var inFrame = false
		private var esc = false

		fun feed(data: ByteArray) {
			for (raw in data) {
				val b = raw.toInt() and 0xFF
				when {
					b == FEND -> {
						if (inFrame && cur.isNotEmpty()) {
							val bytes = cur.toByteArray()
							onFrame(bytes[0].toInt() and 0x0F, bytes.copyOfRange(1, bytes.size))
						}
						cur.clear(); inFrame = true; esc = false
					}
					!inFrame -> {}
					b == FESC -> esc = true
					esc -> { cur += (if (b == TFEND) FEND else if (b == TFESC) FESC else b).toByte(); esc = false }
					else -> cur += raw
				}
			}
		}
	}

	private fun call(a: ByteArray, off: Int): String {
		val sb = StringBuilder()
		for (i in 0 until 6) {
			val c = (a[off + i].toInt() and 0xFF) shr 1
			if (c != ' '.code) sb.append(c.toChar())
		}
		val ssid = ((a[off + 6].toInt() and 0xFF) shr 1) and 0x0F
		if (ssid != 0) sb.append('-').append(ssid)
		return sb.toString()
	}

	/** AX.25 UI frame (no FCS) -> "SRC>DST,PATH*:info", or null if it isn't one. */
	fun tnc2(f: ByteArray): String? {
		val calls = ArrayList<String>()
		var i = 0
		while (i + 7 <= f.size) {
			val c = call(f, i)
			val hbit = (f[i + 6].toInt() and 0x80) != 0
			calls += if (calls.size >= 2 && hbit) "$c*" else c
			i += 7
			if ((f[i - 1].toInt() and 1) != 0) break
		}
		if (calls.size < 2 || i + 2 > f.size) return null
		val path = calls.drop(2).joinToString("") { ",$it" }
		val info = String(f, i + 2, f.size - i - 2, Charsets.ISO_8859_1).trimEnd('\r', '\n')
		return "${calls[1]}>${calls[0]}$path:$info"
	}
}
