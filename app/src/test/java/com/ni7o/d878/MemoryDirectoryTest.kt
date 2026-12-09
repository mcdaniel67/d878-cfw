package com.ni7o.d878

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MemoryDirectoryTest {
	@Test
	fun keepsBrowsingAvailableOnOlderFirmware() {
		val status = ByteArray(60)
		status[57] = 2
		assertTrue(RadioStatus.parse(status, 2)!!.memoryDirectory)
		assertFalse(RadioStatus.parse(status, 2)!!.memoryProgramming)
		status[57] = 3
		assertTrue(RadioStatus.parse(status, 2)!!.memoryProgramming)
		assertFalse(RadioStatus.parse(status, 2)!!.bluetoothMemoryEditor)
		status[57] = 4
		assertTrue(RadioStatus.parse(status, 2)!!.bluetoothMemoryEditor)
		assertTrue(RadioStatus.parse(status, 2)!!.memoryDirectory)
		assertFalse(RadioStatus.parse(status, 2)!!.bluetoothListEditor)
		status[57] = 5
		assertTrue(RadioStatus.parse(status, 2)!!.bluetoothListEditor)
		assertFalse(RadioStatus.parse(status, 2)!!.bluetoothMemoryLifecycle)
		assertTrue(RadioStatus.parse(status + byteArrayOf(1), 2)!!.bluetoothMemoryLifecycle)
	}

	@Test
	fun createsAnFmRepeaterAndRefreshesAfterAcknowledgmentOrUnknownResult() {
		val sent = mutableListOf<ByteArray>()
		val directory = MemoryDirectory(now = { 0 }, send = { sent.add(it) })
		val zone = MemoryZone(7, "Trip")
		val empty = byteArrayOf(114, 67, 0, 7, 0, -1, 0)
		directory.openZone(zone)
		assertTrue(directory.onReply(empty))
		directory.newMemory(repeater = true)
		directory.createFm("Pass", 14694000, 14634000, 0, false, true, 1000)
		val packet = ByteBuffer.wrap(sent.last()).order(ByteOrder.LITTLE_ENDIAN)
		assertArrayEquals(byteArrayOf(82, 85, 7, 1, 0) + label("Pass"), packet.array().copyOf(21))
		assertEquals(14694000, packet.getInt(21))
		assertEquals(14634000, packet.getInt(25))
		assertEquals(8.toByte(), packet.get(29))
		assertEquals(1000.toShort(), packet.getShort(30))
		assertFalse(directory.onReply(byteArrayOf(114, 85, 0, 7, 0, 0, 45, 0)))
		assertTrue(directory.writing)
		assertTrue(directory.onReply(byteArrayOf(114, 85, 0, 7, 1, 0, 45, 0)))
		assertEquals("Saved and verified the new memory", directory.note.value)
		assertArrayEquals(byteArrayOf(82, 67, 7, 0), sent.last())
		assertEquals(null, directory.operation.value)
		assertTrue(directory.onReply(empty))

		directory.newMemory(repeater = true)
		directory.createFm("Ridge", 14694000, 14634000, 0, false, true, 1000)
		directory.expire(30_100)
		assertArrayEquals(byteArrayOf(82, 67, 7, 0), sent.last())
		assertTrue(directory.note.value!!.startsWith("Write result unknown"))
		assertFalse(directory.writing)
		assertFalse(directory.onReply(byteArrayOf(114, 85, 0, 7, 2, 0, 46, 0)))
	}

	@Test
	fun previewsAnFmMemoryAndWritesOnlyTheChangedBluetoothFields() {
		val sent = mutableListOf<ByteArray>()
		val directory = MemoryDirectory(now = { 0 }, send = { sent.add(it) })
		directory.openZone(MemoryZone(7, "Local"))
		assertTrue(directory.onReply(ByteBuffer.allocate(35).order(ByteOrder.LITTLE_ENDIAN)
			.put(byteArrayOf('r'.code.toByte(), 'C'.code.toByte(), 0, 7, 0, -1, 1, 9))
			.putShort(511).put(0).putInt(14652000).put(label("FM simplex")).putInt(0).array()))
		directory.edit(directory.channels.single(), bluetoothEditor = true)
		assertArrayEquals(byteArrayOf(82, 73, 7, 9, -1, 1), sent.last())
		val preview = ByteBuffer.allocate(41).order(ByteOrder.LITTLE_ENDIAN)
			.put(byteArrayOf(114, 73, 0, 7, 9, -1, 1))
			.putInt(1234).put(label("FM simplex")).putInt(14652000).putInt(14652000)
			.put(0).put(0).put(byteArrayOf(0, 0, 0, 0x60)).array()
		assertTrue(directory.onReply(preview))
		assertEquals(MemorySettings(14652000, 0, false), directory.editor.value?.settings)
		directory.saveBluetoothEdit("Monitor", 14652000, 14652000, 0, true, 0, 1, 0)
		assertTrue(directory.writing)
		val request = ByteBuffer.wrap(sent.last()).order(ByteOrder.LITTLE_ENDIAN)
		assertEquals(41, request.capacity())
		assertEquals('P'.code.toByte(), request.get(1))
		assertEquals(1234, request.getInt(6))
		assertEquals(5.toByte(), request.get(10))
		assertEquals(4.toByte(), request.get(35))
		assertArrayEquals(label("Monitor"), request.array().copyOfRange(11, 27))
		val receipt = preview.copyOf().apply {
			this[1] = 'P'.code.toByte()
			this[35] = 4
			label("Monitor").copyInto(this, 11)
		}
		assertFalse(directory.onReply(receipt.copyOf().also { it[4] = 8 }))
		assertTrue(directory.writing)
		assertTrue(directory.onReply(receipt))
		assertEquals("Monitor", directory.channels.single().name)
		assertEquals("Saved and verified Monitor", directory.note.value)
		assertFalse(directory.writing)
	}

	@Test
	fun walksPagesAndSelectsTheIdentityShownInTheList() {
		val sent = mutableListOf<ByteArray>()
		val directory = MemoryDirectory(now = { 0 }, send = { sent.add(it) })
		directory.loadZones()
		assertArrayEquals("RZ\u0000".encodeToByteArray(), sent.last())
		assertFalse(directory.onReply(byteArrayOf('r'.code.toByte(), 'Z'.code.toByte(), 0, 7, -1, 0)))
		assertTrue(directory.onReply("rZ\u0000\u0000\u0008\u0001\u0007".encodeToByteArray() + label("Local DMR")))
		assertArrayEquals("RZ\u0008".encodeToByteArray(), sent.last())
		assertTrue(directory.onReply(byteArrayOf('r'.code.toByte(), 'Z'.code.toByte(), 0, 8, -1, 0)))
		directory.openZone(directory.zones.single())
		val page = ByteBuffer.allocate(35).order(ByteOrder.LITTLE_ENDIAN)
			.put(byteArrayOf('r'.code.toByte(), 'C'.code.toByte(), 0, 7, 0, -1, 1, 9))
			.putShort(511).put(1).putInt(44350000).put(label("Local repeater"))
			.put(byteArrayOf(91, 0, 0, 0x37)).array()
		assertTrue(directory.onReply(page))
		assertEquals(MemoryChannel(9, 511, 1, 44350000, "Local repeater", MemoryContact(91, 1, 7, 2)),
			directory.channels.single())
		directory.select(directory.channels.single())
		assertArrayEquals(byteArrayOf('R'.code.toByte(), 'M'.code.toByte(), 7, 9, -1, 1), sent.last())
		assertTrue(directory.onReply(byteArrayOf('r'.code.toByte(), 'M'.code.toByte(), 0, 7, 9, -1, 1)))
		assertEquals("Radio selected Local repeater", directory.note.value)

		directory.edit(directory.channels.single())
		assertArrayEquals(byteArrayOf('R'.code.toByte(), 'E'.code.toByte(), 7, 9, -1, 1), sent.last())
		val revision = byteArrayOf(12, -23, 56, 78)
		val edit = byteArrayOf('r'.code.toByte(), 'E'.code.toByte(), 0, 7, 9, -1, 1) + revision +
			byteArrayOf(91, 0, 0, 0x37)
		assertTrue(directory.onReply(edit))
		directory.saveEdit(9, 1, 3100)
		assertArrayEquals(byteArrayOf('R'.code.toByte(), 'W'.code.toByte(), 7, 9, -1, 1) + revision +
			byteArrayOf(9, 0, 0x1c, 0x0c, 0), sent.last())
		assertTrue(directory.writing)
		val done = edit.copyOf().also {
			it[1] = 'W'.code.toByte()
			it[7] = 13
			it[11] = 0x1c
			it[12] = 0x0c
			it[14] = 0x29
		}
		assertTrue(directory.onReply(done))
		assertFalse(directory.writing)
		assertEquals(null, directory.editor.value)
		assertEquals(MemoryContact(3100, 1, 9, 1), directory.channels.single().contact)
	}

	private fun label(name: String) = name.encodeToByteArray().copyOf(16)

	@Test
	fun checksTheBluetoothSettingsReceiptTagAndSendsOnlyChangedOptions() {
		val sent = mutableListOf<ByteArray>()
		val directory = MemoryDirectory(now = { 0 }, send = { sent.add(it) })
		directory.openRadioOptions()
		assertArrayEquals(byteArrayOf(82, 72, 1), sent.last())
		val original = byteArrayOf(0, 1, 0, 0, 0, 1, 2, 0)
		assertFalse(directory.onReply(byteArrayOf(114, 72, 0, 0) + original))
		assertTrue(directory.onReply(byteArrayOf(114, 72, 0, 1) + original))
		val updated = original.copyOf().apply { this[5] = 3 }
		directory.saveRadioOptions(updated.map(Byte::toInt))
		assertArrayEquals(byteArrayOf(82, 74, 2, 0x20) + original + updated, sent.last())
		assertTrue(directory.writing)
		assertTrue(directory.onReply(byteArrayOf(114, 74, 0, 2) + updated))
		assertFalse(directory.writing)
		assertEquals("Saved and verified radio settings", directory.note.value)
	}

	@Test
	fun opensAReceiveGroupFindsASavedTalkgroupAndCommitsAgainstThePreview() {
		val sent = mutableListOf<ByteArray>()
		val directory = MemoryDirectory(now = { 0 }, send = { sent.add(it) })
		directory.loadCatalog(RadioListKind.GROUP)
		assertArrayEquals(byteArrayOf(82, 89, 2, 0), sent.last())
		assertTrue(directory.onReply(byteArrayOf(114, 89, 0, 2, 0, -1, 1, 7) + label("Receive")))
		directory.editList(RadioListKind.GROUP, directory.catalogEntries.single().id)
		assertArrayEquals(byteArrayOf(82, 68, 2, 7), sent.last())
		val revision = byteArrayOf(11, 22, 33, 44)
		val detail = byteArrayOf(114, 68, 0, 2, 7) + revision + byteArrayOf(1) + label("Receive")
		assertTrue(directory.onReply(detail))
		assertArrayEquals(byteArrayOf(82, 78, 2, 7, 0) + revision, sent.last())
		val members = byteArrayOf(114, 78, 0, 2, 7, 0, 1, -1) + revision + byteArrayOf(0, 0) + label("Local")
		assertFalse(directory.onReply(members.copyOf().also { it[11] = 12 }))
		assertTrue(directory.onReply(members))
		assertEquals(listOf(RadioListMember(0, "Local")), directory.members.toList())
		directory.lookupGroup(3100)
		assertArrayEquals(byteArrayOf(82, 84, 0x1c, 0x0c, 0), sent.last())
		assertTrue(directory.onReply(byteArrayOf(114, 84, 0, 0x1c, 0x0c, 0, 3, 0) + label("Regional")))
		val result = directory.contactResult.value!!
		assertEquals(RadioListMember(3, "Regional"), result)
		directory.saveMembers(listOf(RadioListChange(1, 1, result.id)))
		assertArrayEquals(byteArrayOf(82, 70, 2, 7) + revision + byteArrayOf(1, 1, 1, 3, 0), sent.last())
		assertTrue(directory.writing)
		assertTrue(directory.onReply(detail.copyOf().apply {
			this[1] = 70
			this[5] = 12
			this[9] = 2
		}))
		assertEquals("Saved and verified Receive", directory.note.value)
		assertFalse(directory.writing)
	}

	@Test
	fun readsCandidateZoneWithoutReplacingTheZoneBeingEdited() {
		val sent = mutableListOf<ByteArray>()
		val directory = MemoryDirectory(now = { 0 }, send = { sent.add(it) })
		fun row(zone: Int, id: Int, name: String) = ByteBuffer.allocate(35).order(ByteOrder.LITTLE_ENDIAN)
			.put(byteArrayOf(114, 67, 0, zone.toByte(), 0, -1, 1, 0))
			.putShort(id.toShort()).put(0).putInt(14652000).put(label(name)).putInt(0).array()
		directory.openZone(MemoryZone(1, "Target"))
		assertTrue(directory.onReply(row(1, 99, "First")))
		directory.editList(RadioListKind.ZONE, 1)
		val revision = byteArrayOf(1, 2, 3, 4)
		assertTrue(directory.onReply(byteArrayOf(114, 68, 0, 0, 1) + revision + byteArrayOf(1) + label("Target")))
		assertTrue(directory.onReply(byteArrayOf(114, 78, 0, 0, 1, 0, 1, -1) + revision + byteArrayOf(99, 0) + label("First")))
		directory.loadCandidates(MemoryZone(2, "Source"))
		assertTrue(directory.onReply(row(2, 101, "Candidate")))
		assertEquals("First", directory.channels.single().name)
		assertEquals("Candidate", directory.candidates.single().name)
		directory.closeCandidates()
		directory.renameList("Renamed")
		assertArrayEquals(byteArrayOf(82, 70, 0, 1) + revision + byteArrayOf(0) + label("Renamed"), sent.last())
	}
}
