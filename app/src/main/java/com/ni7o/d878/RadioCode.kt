package com.ni7o.d878

import java.security.MessageDigest

/**
 * The radio code: 8 characters of Crockford base32 (no I L O U; 40 bits), shown by the web flasher.
 * The firmware checks a 16-byte key = the first 16 bytes of SHA-256("kerchunk:" + code) (the salt is
 * the project's old name, kept so existing radio codes stay valid), the same
 * derivation as site/flasher.js codeKey(). Kitchen builds may use a raw 16-byte key as 32 hex digits.
 */
object RadioCode {
	private const val ABC = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

	/** Upper-cased, separators dropped, O->0 and I/L->1; null unless it's 8 valid characters. */
	fun normalize(s: String): String? {
		val c = s.uppercase().filter { it.isLetterOrDigit() }.replace('O', '0').replace('I', '1').replace('L', '1')
		return if (c.length == 8 && c.all { it in ABC }) c else null
	}

	fun key(input: String): ByteArray? {
		val h = input.trim().lowercase()
		if (h.length == 32 && h.all { it in "0123456789abcdef" })
			return ByteArray(16) { h.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
		val c = normalize(input) ?: return null
		return MessageDigest.getInstance("SHA-256").digest("kerchunk:$c".toByteArray()).copyOf(16)
	}
}
