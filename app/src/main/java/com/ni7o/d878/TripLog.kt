package com.ni7o.d878

import android.content.Context
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * A CSV of what the radio said, one file per day, for reading after a drive without adb attached:
 *   adb pull /sdcard/Android/data/com.ni7o.d878/files/logs/
 * Lines: `epoch_ms,kind,...`
 *   S,rssi_raw,squelch_open,tx_on,rx_main_10hz   one per status reply (1/s while unlocked); rssi 255 = chip busy
 *   P,tnc2                                        a received (or own: `P*`) APRS packet
 *   C,text                                        connection changes
 * Files older than [KEEP_DAYS] are deleted. Writes happen on one background thread.
 */
class TripLog(context: Context) {
	companion object { private const val KEEP_DAYS = 14 }

	private val dir = File(context.getExternalFilesDir(null), "logs").apply { mkdirs() }
	private val io = Executors.newSingleThreadExecutor { Thread(it, "TripLog").apply { isDaemon = true } }
	private val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)
	private var file: String? = null
	private var out: FileWriter? = null
	private var lastFlush = 0L

	init {
		io.execute {
			val cutoff = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
			dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
		}
	}

	fun status(s: RadioStatus) = line("S,${s.rssi},${if (s.squelchOpen) 1 else 0},${if (s.txOn) 1 else 0},${s.rxMain}")
	fun packet(tnc2: String, mine: Boolean) = line((if (mine) "P*," else "P,") + tnc2.replace('\n', ' ').replace('\r', ' '))
	fun conn(text: String) = line("C,$text")

	private fun line(body: String) {
		val now = System.currentTimeMillis()
		io.execute {
			try {
				val name = "d878-${day.format(Date(now))}.csv"
				if (name != file) { out?.close(); out = FileWriter(File(dir, name), true); file = name }
				out!!.write("$now,$body\n")
				if (now - lastFlush > 5_000) { out!!.flush(); lastFlush = now }   // a killed app loses ≤ 5 s
			} catch (_: Exception) { out = null; file = null }
		}
	}

	fun flush() = io.execute { try { out?.flush() } catch (_: Exception) {} }
}
