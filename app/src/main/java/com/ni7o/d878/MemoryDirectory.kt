package com.ni7o.d878

import android.os.SystemClock
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class MemoryZone(val id: Int, val name: String)
data class MemoryContact(val number: Int, val type: Int, val colorCode: Int, val timeSlot: Int)
data class MemoryChannel(val slot: Int, val id: Int, val mode: Int, val rx: Long, val name: String, val contact: MemoryContact? = null)
data class MemorySettings(val tx: Long, val power: Int, val receiveOnly: Boolean)
data class MemoryEdit(val channel: MemoryChannel, val revision: Long, val contact: MemoryContact, val settings: MemorySettings? = null)
sealed interface MemoryOperation {
	data class Create(val repeater: Boolean, val preset: FmMemoryPreset? = null) : MemoryOperation
	data class Clone(val source: MemoryEdit) : MemoryOperation
	data class Delete(val source: MemoryEdit) : MemoryOperation
}
enum class RadioListKind(val label: String, val capacity: Int) {
	ZONE("Zones", 250), SCAN("Scan lists", 50), GROUP("Receive groups", 64)
}
data class RadioList(val kind: RadioListKind, val id: Int, val revision: Int, val count: Int, val name: String)
data class RadioListMember(val id: Int, val name: String)
data class RadioListChange(val operation: Int, val position: Int, val value: Int)

/** One request at a time over the radio's authenticated remote channel. */
class MemoryDirectory(private val now: () -> Long = SystemClock::elapsedRealtime, private val send: (ByteArray) -> Unit) {
	val zones = mutableStateListOf<MemoryZone>()
	val channels = mutableStateListOf<MemoryChannel>()
	val zone = mutableStateOf<MemoryZone?>(null)
	val loading = mutableStateOf(false)
	val note = mutableStateOf<String?>(null)
	val editor = mutableStateOf<MemoryEdit?>(null)
	val operation = mutableStateOf<MemoryOperation?>(null)
	val radioOptions = mutableStateOf<List<Int>?>(null)
	val listCatalog = mutableStateOf<RadioListKind?>(null)
	val catalogEntries = mutableStateListOf<MemoryZone>()
	val contactResult = mutableStateOf<RadioListMember?>(null)
	val listEditor = mutableStateOf<RadioList?>(null)
	val members = mutableStateListOf<RadioListMember>()
	val candidateZone = mutableStateOf<MemoryZone?>(null)
	val candidates = mutableStateListOf<MemoryChannel>()

	private data class Request(val bytes: ByteArray, val sentAt: Long)
	private var pending: Request? = null
	private var optionsTag = 0
	private var lifecycleTag = 0
	val writing get() = pending?.bytes?.get(1)?.toInt()?.toChar()?.let { it in "WPJFU" } == true

	fun reset() {
		pending = null
		loading.value = false
		note.value = null
		editor.value = null
		operation.value = null
		radioOptions.value = null
		listCatalog.value = null
		catalogEntries.clear()
		closeList()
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
		operation.value = null
		request('C', selected.id, 0)
	}

	fun closeZone() {
		pending = null
		loading.value = false
		zone.value = null
		channels.clear()
		note.value = null
		editor.value = null
		operation.value = null
	}

	fun loadCatalog(kind: RadioListKind) {
		if (pending != null || kind == RadioListKind.ZONE) return
		listCatalog.value = kind
		catalogEntries.clear()
		note.value = null
		request('Y', kind.ordinal, 0)
	}

	fun closeCatalog() {
		if (writing) return
		pending = null
		loading.value = false
		listCatalog.value = null
		closeList()
		note.value = null
	}

	fun editList(kind: RadioListKind, id: Int) {
		if (pending != null) return
		closeList()
		note.value = null
		request('D', kind.ordinal, id)
	}

	fun closeList() {
		if (writing) return
		listEditor.value = null
		members.clear()
		closeCandidates()
		contactResult.value = null
	}

	fun lookupGroup(group: Int) {
		if (pending != null || group !in 1..0xffffff || listEditor.value?.kind != RadioListKind.GROUP) return
		contactResult.value = null
		note.value = null
		request('T', group, group ushr 8, group ushr 16)
	}

	fun loadCandidates(source: MemoryZone) {
		if (pending != null || listEditor.value == null) return
		candidateZone.value = source
		candidates.clear()
		request('C', source.id, 0)
	}

	fun closeCandidates() {
		if (candidateZone.value != null && pending?.bytes?.get(1) == 'C'.code.toByte()) {
			pending = null
			loading.value = false
		}
		candidateZone.value = null
		candidates.clear()
	}

	private fun listIdentity(list: RadioList) =
		intArrayOf(list.kind.ordinal, list.id, *(0..3).map { list.revision ushr (8 * it) }.toIntArray())

	fun renameList(name: String) {
		val list = listEditor.value ?: return
		if (pending != null || name == list.name || name.isBlank() || name.length > 16 || name.any { it !in ' '..'~' }) return
		note.value = null
		request('F', *listIdentity(list), 0, *name.encodeToByteArray().copyOf(16).map { it.toInt() }.toIntArray())
	}

	fun saveMembers(edits: List<RadioListChange>) {
		val list = listEditor.value ?: return
		if (pending != null || edits.size !in 1..12 || members.size != list.count) return
		val ops = edits.flatMap { listOf(it.operation, it.position, it.value and 255, it.value ushr 8) }
		note.value = null
		request('F', *listIdentity(list), edits.size, *ops.toIntArray())
	}

	private fun listPage(list: RadioList, cursor: Int) {
		val identity = listIdentity(list)
		request('N', identity[0], identity[1], cursor, *identity.copyOfRange(2, identity.size))
	}

	fun select(channel: MemoryChannel) {
		val current = zone.value ?: return
		if (pending != null || channel !in channels) return
		note.value = "Selecting ${channel.name}…"
		request('M', current.id, channel.slot, channel.id and 0xff, channel.id ushr 8)
	}

	fun edit(channel: MemoryChannel, bluetoothEditor: Boolean = false) {
		val current = zone.value ?: return
		if (pending != null || (!bluetoothEditor && channel.mode != 1) || channel !in channels) return
		note.value = null
		request(if (bluetoothEditor) 'I' else 'E', current.id, channel.slot, channel.id and 0xff, channel.id ushr 8)
	}

	fun closeEditor() {
		if (!writing) editor.value = null
	}

	fun newMemory(repeater: Boolean, preset: FmMemoryPreset? = null) {
		if (pending != null || zone.value == null) return
		note.value = null
		operation.value = MemoryOperation.Create(repeater, preset)
	}

	fun duplicateOrDelete(delete: Boolean) {
		val original = editor.value ?: return
		if (pending != null || original.settings == null) return
		editor.value = null
		note.value = null
		operation.value = if (delete) MemoryOperation.Delete(original) else MemoryOperation.Clone(original)
	}

	fun closeOperation() {
		if (!writing) {
			operation.value = null
			note.value = null
		}
	}

	private fun lifecyclePacket(size: Int, zone: MemoryZone, kind: Int): ByteBuffer =
		ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
			.put('R'.code.toByte()).put('U'.code.toByte()).put(zone.id.toByte())
			.put((++lifecycleTag).toByte()).put(kind.toByte())

	fun createFm(name: String, rx: Long, tx: Long, power: Int, receiveOnly: Boolean, wide: Boolean, tone: Int) {
		val current = zone.value ?: return
		if (pending != null || operation.value !is MemoryOperation.Create || !validName(name) ||
			rx !in 1..99_999_999L || tx !in 1..99_999_999L || power !in 0..3 ||
			(tone != 0 && tone !in 670..2541)) return
		val flags = power or (if (receiveOnly) 4 else 0) or (if (wide) 8 else 0)
		val packet = lifecyclePacket(32, current, 0).put(name.encodeToByteArray().copyOf(16))
			.putInt(rx.toInt()).putInt(tx.toInt()).put(flags.toByte()).putShort(tone.toShort())
		note.value = null
		request(packet.array())
	}

	fun cloneOrDeleteMemory(name: String = "") {
		val current = zone.value ?: return
		if (pending != null) return
		val action = operation.value
		val edit = when (action) {
			is MemoryOperation.Clone -> action.source
			is MemoryOperation.Delete -> action.source
			else -> return
		}
		val clone = action is MemoryOperation.Clone
		if (edit.channel !in channels || clone && !validName(name)) return
		val packet = lifecyclePacket(if (clone) 28 else 12, current, if (clone) 1 else 2)
			.put(edit.channel.slot.toByte()).putShort(edit.channel.id.toShort()).putInt(edit.revision.toInt())
		if (clone) packet.put(name.encodeToByteArray().copyOf(16))
		note.value = null
		request(packet.array())
	}

	private fun validName(name: String) = name.isNotBlank() && name.length <= 16 && name.all { it in ' '..'~' }

	fun openRadioOptions() {
		if (pending != null) return
		note.value = null
		request('H', ++optionsTag)
	}

	fun closeRadioOptions() {
		if (!writing) radioOptions.value = null
	}

	fun saveRadioOptions(values: List<Int>) {
		val previous = radioOptions.value ?: return
		if (pending != null || values.size != previous.size || values.any { it !in 0..255 }) return
		val mask = values.indices.fold(0) { bits, i -> if (values[i] == previous[i]) bits else bits or (1 shl i) }
		if (mask == 0) return
		note.value = null
		request('J', *(listOf(++optionsTag, mask) + previous + values).toIntArray())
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

	fun saveBluetoothEdit(name: String, rx: Long, tx: Long, power: Int, receiveOnly: Boolean, cc: Int, ts: Int, group: Int) {
		val zone = zone.value ?: return
		val edit = editor.value ?: return
		val old = edit.settings ?: return
		val selected = edit.channel
		if (pending != null || rx !in 1..99_999_999L || tx !in 1..99_999_999L || power !in 0..3 ||
			cc !in 0..15 || ts !in 1..2 || group !in 0..0xffffff) return
		val rename = name != selected.name
		if (rename && (name.isBlank() || name.length > 16 || name.any { it !in ' '..'~' })) return
		var mask = if (rename) 1 else 0
		if (rx != selected.rx || tx != old.tx) mask = mask or 2
		if (power != old.power || receiveOnly != old.receiveOnly) mask = mask or 4
		if (selected.mode != 0 && (cc != edit.contact.colorCode || ts != edit.contact.timeSlot ||
				(group != 0 && (group != edit.contact.number || edit.contact.type != 1)))) mask = mask or 8
		if (mask == 0) return
		val bytes = java.nio.ByteBuffer.allocate(41).order(java.nio.ByteOrder.LITTLE_ENDIAN)
		bytes.put('R'.code.toByte()).put('P'.code.toByte())
		bytes.put(zone.id.toByte()).put(selected.slot.toByte()).putShort(selected.id.toShort())
		bytes.putInt(edit.revision.toInt()).put(mask.toByte())
		bytes.put(if (rename) name.encodeToByteArray().copyOf(16) else ByteArray(16))
		bytes.putInt(rx.toInt()).putInt(tx.toInt()).put((power or if (receiveOnly) 4 else 0).toByte())
		bytes.put(cc.toByte()).put((ts - 1).toByte())
		val newGroup = group.takeUnless { edit.contact.type == 1 && it == edit.contact.number } ?: 0
		repeat(3) { bytes.put((newGroup ushr (8 * it)).toByte()) }
		note.value = null
		request(bytes.array())
	}

	private fun request(cmd: Char, vararg fields: Int) {
		request(byteArrayOf('R'.code.toByte(), cmd.code.toByte()) + fields.map { it.toByte() }.toByteArray())
	}

	private fun request(bytes: ByteArray) {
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
		if (wasWriting) {
			editor.value = null
			radioOptions.value = null
		}
		if (request.bytes[1] == 'U'.code.toByte()) {
			zone.value?.let(::openZone)
			note.value = "Write result unknown · check the refreshed zone before trying again"
			return
		}
		if (request.bytes[1].toInt().toChar() in "DNF") closeList()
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
		val header = when (cmd) {
			'Z' -> 6
			'E', 'W' -> 15
			'I', 'P' -> 41
			'H', 'J' -> 12
			'D', 'F' -> 26
			'N' -> 12
			'T' -> 24
			'U' -> 8
			else -> 7
		}
		val echo = when (cmd) { 'W', 'P' -> 4; 'H', 'J' -> 1; 'F', 'U' -> 2; 'N' -> 3; else -> req.size - 2 }
		if (body.size < header || !req.copyOfRange(2, 2 + echo).contentEquals(body.copyOfRange(3, 3 + echo))) return false
		if (cmd == 'N' && !req.copyOfRange(5, 9).contentEquals(body.copyOfRange(8, 12))) return false
		pending = null
		loading.value = false

		fun u(i: Int) = body[i].toInt() and 0xff
		fun contact(i: Int): MemoryContact {
			val flags = u(i + 3)
			return MemoryContact(u(i) or (u(i + 1) shl 8) or (u(i + 2) shl 16),
				(flags shr 5) and 3, flags and 15, 1 + ((flags shr 4) and 1))
		}
		fun name(i: Int) = String(body, i, 16, Charsets.ISO_8859_1).substringBefore('\u0000').trim()
		if (cmd == 'U' && (u(2) in listOf(0, 2, 9))) {
			zone.value?.let(::openZone)
			note.value = when {
				u(2) == 2 -> "Radio data changed · select the memory again"
				u(2) == 9 || u(5) >= 250 || (u(6) or (u(7) shl 8)) >= 4000 ->
					"Radio couldn’t verify the write · check the refreshed zone"
				req[4].toInt() == 2 -> "Deleted the memory"
				req[4].toInt() == 1 -> "Saved and verified the copy"
				else -> "Saved and verified the new memory"
			}
			return true
		}
		if (u(2) != 0) {
			note.value = when (u(2)) {
				1 -> "Radio busy · return it to standby and try again"
				2 -> when (cmd) {
					'J' -> "Radio settings changed · reopen the editor"
					'D', 'N', 'F' -> "The list changed on the radio · reopen the editor"
					else -> "Saved memories changed · reload the list"
				}
				3 -> "Switch the radio to memory mode first"
				4 -> "Turn off TNC Mode to change memories"
				5 -> "Select a saved DMR memory to edit it"
				6 -> "Select this memory on the main side before editing"
				7 -> "Radio rejected the proposed settings"
				8 -> "That talkgroup isn’t saved in the radio’s contacts"
				9 -> "Radio couldn’t verify the write · reopen the editor"
				10 -> "Select a different memory on the sub side before writing"
				11 -> "Those frequencies are outside this radio’s configured band plan"
				12 -> when (if (cmd == 'U') 0 else u(3)) {
					1 -> "Select channels using another scan list on both sides before saving"
					2 -> "Select channels using another receive group on both sides before saving"
					else -> "Switch both sides away from this zone before changing members"
				}
				13 -> "The radio’s member list contains gaps and needs to be repaired before editing"
				14 -> "The zone or radio is full"
				15 -> "This channel ID is still used in a zone, scan list, or APRS settings"
				16 -> "Add another memory to this zone before deleting its last one"
				else -> "Radio refused the request"
			}
			if (cmd in "WP" && u(2) in listOf(2, 5, 6, 9)) editor.value = null
			if (cmd == 'J' && u(2) in listOf(2, 9)) radioOptions.value = null
			if (cmd == 'N' || cmd == 'F' && u(2) in listOf(2, 9)) closeList()
			return true
		}
		if (cmd == 'H' || cmd == 'J') {
			radioOptions.value = if (cmd == 'H') (4 until header).map(::u) else null
			if (cmd == 'J') note.value = "Saved and verified radio settings"
			return true
		}
		if (cmd == 'T') {
			if (listEditor.value?.kind == RadioListKind.GROUP) {
				val group = u(3) or (u(4) shl 8) or (u(5) shl 16)
				val label = name(8)
				contactResult.value = RadioListMember(u(6) or (u(7) shl 8), if (label.isBlank()) "TG $group" else label)
			}
			return true
		}
		if (cmd == 'D' || cmd == 'F') {
			val kind = RadioListKind.entries.getOrNull(u(3)) ?: return false
			val id = u(4)
			val title = name(10).ifBlank { "#${id + 1}" }
			val revision = (0..3).fold(0) { value, i -> value or (u(5 + i) shl (8 * i)) }
			val list = RadioList(kind, id, revision, u(9), title)
			if (list.count > kind.capacity) return false
			if (cmd == 'D') {
				listEditor.value = list
				if (list.count > 0) listPage(list, 0)
			} else {
				val entries = if (kind == RadioListKind.ZONE) zones else catalogEntries
				entries.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { entries[it] = MemoryZone(id, title) }
				closeList()
				if (kind == RadioListKind.ZONE && zone.value?.id == id) openZone(MemoryZone(id, title))
				note.value = "Saved and verified $title"
			}
			return true
		}
		if (cmd == 'N') {
			val list = listEditor.value ?: return false
			val count = u(6)
			val next = u(7)
			if (count !in 1..2 || members.size != u(5) || body.size != header + count * 18 ||
				(next != 255 && (next != members.size + count || next >= list.count)) ||
				(next == 255 && members.size + count != list.count)) {
				closeList()
				note.value = "Radio returned an invalid member list"
				return true
			}
			for (row in 0 until count) {
				val p = header + row * 18
				val id = u(p) or (u(p + 1) shl 8)
				members += RadioListMember(id, name(p + 2).ifBlank { "Memory ${id + 1}" })
			}
			if (next != 255) listPage(list, next)
			return true
		}
		if (cmd in "MEWIP") {
			val i = channels.indexOfFirst { it.slot == u(4) && it.id == (u(5) or (u(6) shl 8)) }
			val selection = channels.getOrNull(i)
			when {
				cmd == 'M' -> note.value = "Radio selected ${selection?.name ?: "the memory"}"
				selection != null -> {
					fun word(i: Int) = (0..3).fold(0L) { value, j -> value or (u(i + j).toLong() shl (j * 8)) }
					val full = cmd in "IP"
					val actual = contact(if (full) 37 else 11)
					val rev = word(7)
					val settings = if (full) MemorySettings(word(31), u(35) and 3, u(35) and 4 != 0) else null
					val savedName = if (full) name(11).ifBlank { selection.name } else selection.name
					channels.indices.filter { channels[it].id == selection.id }.forEach { index ->
						channels[index] = channels[index].copy(name = savedName,
							rx = if (full) word(27) else selection.rx, mode = if (full) u(36) else selection.mode,
							contact = actual.takeIf { !full || u(36) != 0 })
					}
					if (cmd in "EI") editor.value = MemoryEdit(channels[i], rev, actual, settings)
					else {
						editor.value = null
						note.value = "Saved and verified $savedName"
					}
				}
			}
			return true
		}
		val count = u(header - 1)
		val rowSize = when {
			cmd == 'Z' || cmd == 'Y' -> 17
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
			if (cmd == 'Z' || cmd == 'Y') {
				val id = u(p)
				val entries = if (cmd == 'Y') catalogEntries else zones
				entries += MemoryZone(id, name(p + 1).ifBlank { if (cmd == 'Y') "Scan list ${id + 1}" else "Zone ${id + 1}" })
			} else {
				val slot = u(p)
				val rx = (0..3).fold(0L) { hz, i -> hz or (u(p + 4 + i).toLong() shl (i * 8)) }
				val mode = u(p + 3)
				val contact = if (rowSize == 28 && mode != 0) contact(p + 24) else null
				val entries = if (candidateZone.value != null) candidates else channels
				entries += MemoryChannel(slot, u(p + 1) or (u(p + 2) shl 8), mode, rx,
					name(p + 8).ifBlank { "Channel ${slot + 1}" }, contact)
			}
		}
		if (next != 255) {
			when (cmd) {
				'Z' -> request(cmd, next)
				'Y' -> request(cmd, u(3), next)
				else -> request('C', u(3), next)
			}
		}
		return true
	}
}
