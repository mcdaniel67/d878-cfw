package com.ni7o.d878

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioCodeTest {
	private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

	// Same vector as site/flasher.js codeKey("K7QM3XRP"): the page and the app must agree.
	@Test fun derivesTheSameKeyAsTheWebFlasher() {
		assertEquals("9527aba8a3e17ec81df64cc8fc7b4d3f", hex(RadioCode.key("K7QM-3XRP")!!))
		assertEquals("9527aba8a3e17ec81df64cc8fc7b4d3f", hex(RadioCode.key(" k7qm 3xrp ")!!))
	}

	@Test fun forgivesLookalikes() {
		assertEquals("K0Q13XRP", RadioCode.normalize("koql-3xrp"))
	}

	@Test fun acceptsKitchenHexKeys() {
		val h = "00112233445566778899aabbccddeeff"
		assertEquals(h, hex(RadioCode.key(h)!!))
	}

	@Test fun rejectsJunk() {
		assertNull(RadioCode.key("K7QM-3XR"))
		assertNull(RadioCode.key("K7QM-3XRU"))
		assertNull(RadioCode.key(""))
	}
}
