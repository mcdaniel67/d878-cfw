package com.ni7o.d878

/** 'r' 'S' reply of the tnc mod's remote channel (kitchen docs/remote.md). Frequencies in 10 Hz. */
data class RadioStatus(
	val rxMain: Long, val txMain: Long, val rxSub: Long, val txSub: Long,
	val mainSideB: Boolean, val dualWatch: Boolean, val txOn: Boolean, val squelchOpen: Boolean,
	val rssi: Int, val tncOn: Boolean, val nameMain: String, val nameSub: String,
	val bleTxArmed: Boolean? = null,
	val memoryDirectory: Boolean = false, val memoryZone: Int? = null, val memorySlot: Int? = null,
	val memoryProgramming: Boolean = false,
	val bluetoothMemoryEditor: Boolean = false,
	val bluetoothListEditor: Boolean = false,
	val bluetoothMemoryLifecycle: Boolean = false,
) {
	companion object {
		private fun u32(b: ByteArray, o: Int): Long =
			(b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
				((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

		private fun name(b: ByteArray, o: Int) =
			String(b, o, 16, Charsets.ISO_8859_1).substringBefore('\u0000').trim()

		fun parse(b: ByteArray, o: Int): RadioStatus? {
			if (b.size < o + 54) return null
			val u = { i: Int -> b[o + i].toInt() and 0xFF }
			return RadioStatus(
				u32(b, o), u32(b, o + 4), u32(b, o + 8), u32(b, o + 12),
				u(16) != 0, u(17) != 0, u(18) != 0, u(19) != 0, u(20), u(21) != 0,
				name(b, o + 22), name(b, o + 38),
				b.getOrNull(o + 54)?.let { it.toInt() != 0 },
				b.getOrNull(o + 55)?.toInt()?.let { it in 1..5 } == true,
				b.getOrNull(o + 56)?.let { it.toInt() and 0xff }?.takeIf { it < 250 },
				b.getOrNull(o + 57)?.let { it.toInt() and 0xff }?.takeIf { it < 250 },
				b.getOrNull(o + 55)?.toInt()?.let { it in 3..5 } == true,
				b.getOrNull(o + 55)?.toInt()?.let { it in 4..5 } == true,
				b.getOrNull(o + 55)?.toInt() == 5,
				b.getOrNull(o + 55)?.toInt() == 5 && (b.getOrNull(o + 58)?.toInt() ?: 0) and 1 != 0,
			)
		}
	}
}
