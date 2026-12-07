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
}
