package com.ni7o.d878

import com.ni7o.d878.programming.Codeplug
import com.ni7o.d878.programming.CodeplugEditor
import com.ni7o.d878.programming.CodeplugLayout
import com.ni7o.d878.programming.ProgrammingLink
import com.ni7o.d878.programming.ProgrammingWire
import com.ni7o.d878.programming.Section
import com.ni7o.d878.programming.Slot
import com.ni7o.d878.programming.bcd
import com.ni7o.d878.programming.number
import com.ni7o.d878.programming.text
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ProgrammingTest {
    @Test
    fun stagesChannelCopyAndZoneMembershipBeforeActivatingNewSlot() {
        val source = fixture()
        val original = Slot(Section.CHANNEL, 0)
        val zone = Slot(Section.ZONE, 0)
        val (draft, copy) = source.duplicate(original, "New memory")
        assertEquals(1, copy.index)
        assertEquals("Local DMR", draft.name(original))
        assertEquals("New memory", draft.name(copy))
        val extended = draft.changes().first { it.address == Section.CHANNEL.address(1) + 0x2000 }
        assertEquals(91.toByte(), extended.edited[3])
        val reordered = draft.edit(zone, draft.record(zone), listOf(copy.index, original.index))
        assertEquals(listOf(0), source.members(zone))
        assertEquals(listOf(1, 0), reordered.members(zone))
        val position = reordered.changes().first { it.address == CodeplugLayout.ZONE_POSITIONS }
        assertEquals(1, position.edited.number(0, 2))
        assertEquals(Section.CHANNEL.bitmap, reordered.changes().last().address)
        assertTrue(reordered.changes().all { CodeplugLayout.writable(it.address) })
        assertThrows(IllegalArgumentException::class.java) {
            reordered.edit(zone, reordered.record(zone), listOf(2))
        }
    }

    @Test
    fun failedEditorValidationCannotLeakTentativeValues() {
        val snapshot = fixture()
        val channel = Slot(Section.CHANNEL, 0)
        val editor = CodeplugEditor(snapshot, channel)
        val values = editor.fields().map { it.initial }.toMutableList()
        values[0] = "Temporary name"
        values[1] = "invalid frequency"
        assertThrows(IllegalArgumentException::class.java) { editor.save(values, null) }
        values[0] = "Local DMR"
        values[1] = "146.52"
        values[2] = "146.52"
        val edited = editor.save(values, null)
        assertEquals("Local DMR", edited.name(channel))
        assertEquals(14652000, edited.record(channel).bcd(0))
        assertEquals(0, edited.record(channel).bcd(4))
        assertEquals(1, edited.changes().size)
    }

    @Test
    fun readsAndWritesStockPacketsWithChecksumsAndSessionFraming() {
        val snapshot = fixture()
        val channel = Slot(Section.CHANNEL, 0)
        val edited = snapshot.record(channel).apply { bcd(0, 14652000) }
        val block = snapshot.edit(channel, edited).changes().single()
        val wire = FakeWire { request ->
            when (request[0]) {
                0x50.toByte() -> byteArrayOf(0x51, 0x58, 6)
                2.toByte() -> "ID878UV\u0000\u0000V101\u0000\u0000\u0006".encodeToByteArray()
                0x52.toByte() -> (byteArrayOf(0x57) + request.drop(1) + block.original + byteArrayOf(0, 6)).apply {
                    this[size - 2] = (1 until size - 2).sumOf { this[it].toInt() }.toByte()
                }
                else -> byteArrayOf(6)
            }
        }
        ProgrammingLink(wire).session { model ->
            assertEquals("D878UV", model)
            assertArrayEquals(block.original, read(block.address, 16))
            write(block, block.edited)
        }
        val packet = wire.sent[3]
        assertArrayEquals(byteArrayOf(0x57, 0, 0x80.toByte(), 0, 0, 16), packet.copyOf(6))
        assertArrayEquals(block.edited, packet.copyOfRange(6, 22))
        assertEquals((1..21).sumOf { packet[it].toInt() }.toByte(), packet[22])
        assertEquals(6.toByte(), packet[23])
        assertArrayEquals("END".encodeToByteArray(), wire.sent.last())
    }

    @Test
    fun rejectsCorruptCodeplugReadBeforeReturningBytes() {
        val wire = FakeWire { request ->
            byteArrayOf(0x57) + request.drop(1) + byteArrayOf(0, 0, 6)
        }
        assertThrows(IOException::class.java) { ProgrammingLink(wire).read(0x00800000, 1) }
    }

    @Test
    fun createsRadioIdAndPublishesTheSlotAfterItsRecord() {
        val snapshot = fixture()
        val draft = snapshot.newRadioId("Portable", 1234567)
        val id = draft.slots(Section.RADIO_ID).single()
        assertEquals("Portable", draft.name(id))
        assertEquals(1234567, draft.record(id).bcd(0))
        assertEquals(Section.RADIO_ID.bitmap, draft.changes().last().address)
        assertEquals(listOf(id to listOf("New record")), draft.review())
        assertTrue(snapshot.slots(Section.RADIO_ID).isEmpty())
    }

    private class FakeWire(val handle: (ByteArray) -> ByteArray) : ProgrammingWire {
        val sent = mutableListOf<ByteArray>()
        override fun send(bytes: ByteArray) { sent += bytes }
        override fun receive(count: Int) = handle(sent.last()).also { assertEquals(count, it.size) }
        override fun close() = Unit
    }

    private fun fixture(): Codeplug {
        val memory = mutableMapOf<Int, Byte>()
        fun put(address: Int, bytes: ByteArray) = bytes.forEachIndexed { i, b -> memory[address + i] = b }
        put(Section.CHANNEL.bitmap, byteArrayOf(1))
        put(Section.ZONE.bitmap, byteArrayOf(1))
        put(Section.CHANNEL.address(0), ByteArray(64).apply {
            bcd(0, 44000000)
            this[8] = 1
            text(0x23, 16, "Local DMR")
        })
        put(Section.CHANNEL.address(0) + 0x2000 + 3, byteArrayOf(91))
        put(Section.ZONE.address(0), ByteArray(32).apply { text(0, 16, "Local") })
        put(CodeplugLayout.ZONE_MEMBERS, byteArrayOf(0, 0, -1, -1))
        put(Section.CONTACT.bitmap, ByteArray(1250) { -1 })
        return Codeplug.read("D878UV", {}) { address, count ->
            ByteArray(count) { memory[address + it] ?: 0 }
        }
    }
}
