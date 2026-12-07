package com.ni7o.d878

import android.os.SystemClock
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf

data class MemoryZone(val id: Int, val name: String)
data class MemoryContact(val number: Int, val type: Int, val colorCode: Int, val timeSlot: Int)
data class MemoryChannel(val slot: Int, val id: Int, val mode: Int, val rx: Long, val name: String, val contact: MemoryContact? = null)
data class MemoryEdit(val channel: MemoryChannel, val revision: Long, val contact: MemoryContact)

/** One request at a time over the radio's authenticated remote channel. */
class MemoryDirectory(private val now: () -> Long = SystemClock::elapsedRealtime, private val send: (ByteArray) -> Unit) {
	val zones = mutableStateListOf<MemoryZone>()
	val channels = mutableStateListOf<MemoryChannel>()
	val zone = mutableStateOf<MemoryZone?>(null)
	val loading = mutableStateOf(false)
	val note = mutableStateOf<String?>(null)
	val editor = mutableStateOf<MemoryEdit?>(null)

	private data class Request(val bytes: ByteArray, val sentAt: Long)
	private var pending: Request? = null
	val writing get() = pending?.bytes?.get(1) == 'W'.code.toByte()

	fun reset() {
		pending = null
		loading.value = false
		note.value = null
		editor.value = null
		zone.value = null
		zones.clear()
		channels.clear()
	}

	fun loadZones() {
		reset()
		request('Z', 0)
	}

	fun openZone(selected: MemoryZone) {
		zone.value = selected
		channels.clear()
		note.value = null
		editor.value = null
		request('C', selected.id, 0)
	}

	fun closeZone() {
		pending = null
		loading.value = false
		zone.value = null
		channels.clear()
		note.value = null
		editor.value = null
	}

	fun select(channel: MemoryChannel) {
		val current = zone.value ?: return
		if (pending != null || channel !in channels) return
		note.value = "Selecting ${channel.name}…"
		request('M', current.id, channel.slot, channel.id and 0xff, channel.id ushr 8)
	}

	fun edit(channel: MemoryChannel) {
		val current = zone.value ?: return
		if (pending != null || channel.mode != 1 || channel !in channels) return
		note.value = null
		request('E', current.id, channel.slot, channel.id and 0xff, channel.id ushr 8)
	}

	fun closeEditor() {
		if (!writing) editor.value = null
	}

	fun saveEdit(cc: Int, ts: Int, group: Int) {
		val current = zone.value ?: return
		val edit = editor.value ?: return
		if (pending != null || cc !in 0..15 || ts !in 1..2 || group !in 0..0xffffff) return
		val channel = edit.channel
		val rev = edit.revision
		note.value = null
		request('W', current.id, channel.slot, channel.id and 0xff, channel.id ushr 8,
			rev.toInt(), (rev ushr 8).toInt(), (rev ushr 16).toInt(), (rev ushr 24).toInt(),
			cc, ts - 1, group, group ushr 8, group ushr 16)
	}

	private fun request(cmd: Char, vararg fields: Int) {
		val bytes = byteArrayOf('R'.code.toByte(), cmd.code.toByte()) + fields.map { it.toByte() }.toByteArray()
		pending = Request(bytes, now())
		loading.value = true
		send(bytes)
	}

	fun expire(now: Long) {
		val request = pending ?: return
		if (now - request.sentAt < if (writing) 30_000 else 5_000) return
		val wasWriting = writing
		pending = null
		loading.value = false
		if (wasWriting) editor.value = null
		note.value = when {
			wasWriting -> "Write result unknown · reload the memory before trying again"
			request.bytes[1] == 'M'.code.toByte() -> "Selection result unknown · check the radio"
			else -> "Radio didn’t answer"
		}
	}

	fun onReply(body: ByteArray): Boolean {
		val req = pending?.bytes ?: return false
		if (body.size < 3 || body[1] != req[1]) return false
		val cmd = req[1].toInt().toChar()
		val header = when (cmd) { 'Z' -> 6; 'E', 'W' -> 15; else -> 7 }
		val echo = if (cmd == 'W') 4 else req.size - 2
		if (body.size < header || !req.copyOfRange(2, 2 + echo).contentEquals(body.copyOfRange(3, 3 + echo))) return false
		pending = null
		loading.value = false

		fun u(i: Int) = body[i].toInt() and 0xff
		fun contact(i: Int): MemoryContact {
			val flags = u(i + 3)
			return MemoryContact(u(i) or (u(i + 1) shl 8) or (u(i + 2) shl 16),
				(flags shr 5) and 3, flags and 15, 1 + ((flags shr 4) and 1))
		}
		fun name(i: Int) = String(body, i, 16, Charsets.ISO_8859_1).substringBefore('\u0000').trim()
		if (u(2) != 0) {
			note.value = when (u(2)) {
				1 -> "Radio busy · return it to standby and try again"
				2 -> "Saved memories changed · reload the list"
				3 -> "Switch the radio to memory mode first"
				4 -> "Turn off TNC Mode to change memories"
				5 -> "Select a saved DMR memory to edit it"
				6 -> "Select this memory on the main side before editing"
				7 -> "Radio rejected the proposed settings"
				8 -> "That talkgroup isn’t saved in the radio’s contacts"
				9 -> "Radio couldn’t verify the write · reload the memory"
				10 -> "Select a different memory on the sub side before writing"
				else -> "Radio refused the request"
			}
			if (cmd == 'W' && u(2) in listOf(2, 5, 6, 9)) editor.value = null
			return true
		}
		if (cmd in "MEW") {
			val i = channels.indexOfFirst { it.slot == u(4) && it.id == (u(5) or (u(6) shl 8)) }
			val selection = channels.getOrNull(i)
			when {
				cmd == 'M' -> note.value = "Radio selected ${selection?.name ?: "the memory"}"
				selection != null -> {
					val actual = contact(11)
					val rev = (0..3).fold(0L) { value, j -> value or (u(7 + j).toLong() shl (j * 8)) }
					channels[i] = selection.copy(contact = actual)
					if (cmd == 'E') editor.value = MemoryEdit(channels[i], rev, actual)
					else {
						editor.value = null
						note.value = "Saved and verified ${selection.name}"
					}
				}
			}
			return true
		}
		val count = u(header - 1)
		val rowSize = when {
			cmd == 'Z' -> 17
			body.size == header + count * 28 -> 28
			else -> 24
		}
		val next = u(header - 2)
		val start = req.last().toInt() and 0xff
		if (count > 2 || body.size != header + rowSize * count || (next != 255 && next !in (start + 1)..249)) {
			note.value = "Radio returned an invalid memory list"
			return true
		}
		for (row in 0 until count) {
			val p = header + row * rowSize
			if (cmd == 'Z') {
				val id = u(p)
				zones += MemoryZone(id, name(p + 1).ifBlank { "Zone ${id + 1}" })
			} else {
				val slot = u(p)
				val rx = (0..3).fold(0L) { hz, i -> hz or (u(p + 4 + i).toLong() shl (i * 8)) }
				val mode = u(p + 3)
				val contact = if (rowSize == 28 && mode != 0) contact(p + 24) else null
				channels += MemoryChannel(slot, u(p + 1) or (u(p + 2) shl 8), mode, rx,
					name(p + 8).ifBlank { "Channel ${slot + 1}" }, contact)
			}
		}
		if (next != 255) {
			if (cmd == 'Z') request('Z', next) else request('C', u(3), next)
		}
		return true
	}
}
