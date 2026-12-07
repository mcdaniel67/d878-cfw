package com.ni7o.d878

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BeaconReceiptTest {
	@Test
	fun taggedFrameEscapesBothIdBytesAndAx25() {
		val ax25 = byteArrayOf(Kiss.FEND.toByte(), Kiss.FESC.toByte(), 42)
		var decoded = byteArrayOf()
		val decoder = Kiss.Decoder { type, body ->
			assertEquals(7, type)
			decoded = body
		}
		Kiss.taggedTransmit(0xdbc0, ax25).forEach { decoder.feed(byteArrayOf(it)) }
		assertArrayEquals(byteArrayOf(0xc0.toByte(), 0xdb.toByte()) + ax25, decoded)
	}

	@Test
	fun receiptDecodesTheFullIdAndDistinguishesQueuedFromComplete() {
		val body = byteArrayOf('r'.code.toByte(), 'B'.code.toByte(), 0xc0.toByte(), 0xdb.toByte(), 0)
		assertEquals(Kiss.TxReceipt(0xdbc0, Kiss.TxResult.QUEUED), Kiss.transmitReceipt(body))
		body[4] = 1
		assertEquals(Kiss.TxReceipt(0xdbc0, Kiss.TxResult.COMPLETE), Kiss.transmitReceipt(body))
		body[4] = 0xff.toByte()
		assertNull(Kiss.transmitReceipt(body))
		assertNull(Kiss.transmitReceipt(body.copyOf(4)))
	}

	@Test
	fun txArmingStatusIsAnOptionalExtension() {
		val old = ByteArray(56)
		old[23] = 1
		assertNull(RadioStatus.parse(old, 2)?.bleTxArmed)
		assertEquals(false, RadioStatus.parse(old + byteArrayOf(0), 2)?.bleTxArmed)
		assertEquals(true, RadioStatus.parse(old + byteArrayOf(1), 2)?.bleTxArmed)
	}
}
