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
	}

	private fun label(name: String) = name.encodeToByteArray().copyOf(16)
}
