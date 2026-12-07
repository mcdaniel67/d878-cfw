package com.ni7o.d878.programming

import java.math.BigDecimal
import java.math.RoundingMode

internal enum class Section(val label: String, val capacity: Int, val bitmap: Int) {
    CHANNEL("Memories", 4000, 0x024c1500),
    ZONE("Zones", 250, 0x024c1300),
    SCAN("Scan lists", 250, 0x024c1340),
    GROUP("Receive groups", 250, 0x025c0b10),
    CONTACT("DMR contacts", 10000, 0x02640000),
    RADIO_ID("Radio IDs", 250, 0x024c1320),
    SETTINGS("Radio settings", 1, 0);

    fun address(slot: Int): Int = when (this) {
        CHANNEL -> 0x00800000 + slot / 128 * 0x40000 + slot % 128 * 64
        ZONE -> 0x02540000 + slot * 32
        SCAN -> 0x01080000 + slot / 16 * 0x40000 + slot % 16 * 512
        GROUP -> 0x02980000 + slot * 512
        CONTACT -> 0x02680000 + slot / 1000 * 0x40000 + slot % 1000 * 100
        RADIO_ID -> 0x02580000 + slot * 32
        SETTINGS -> 0x02500000
    }

    val size: Int get() = when (this) {
        CHANNEL -> 64
        ZONE, RADIO_ID -> 32
        SCAN -> 144
        GROUP -> 288
        CONTACT -> 100
        SETTINGS -> 240
    }
}

internal object CodeplugLayout {
    const val ZONE_MEMBERS = 0x01000000
    const val ZONE_POSITIONS = 0x02500100
    const val BOOT_TEXT = 0x02500600
    const val HIDDEN_ZONES = 0x024c1360
    val duplicable = setOf(Section.CHANNEL, Section.ZONE, Section.SCAN, Section.GROUP)

    fun activatesRecord(address: Int) = (duplicable + Section.RADIO_ID).any {
        address in it.bitmap until it.bitmap + (it.capacity + 7) / 8
    }

    // The journal and transport both use these logical codeplug ranges.
    fun writable(address: Int): Boolean {
        if (address and 15 != 0) return false
        if (activatesRecord(address)) return true
        return when (address) {
            in 0x00800000..0x00fc3fff -> (address - 0x00800000) % 0x40000 < 0x4000
            in ZONE_MEMBERS until ZONE_MEMBERS + 250 * 512 -> true
            in 0x01080000..0x01441fff -> (address - 0x01080000) % 0x40000 % 512 < 144 &&
                (address - 0x01080000) % 0x40000 < 16 * 512
            in 0x02500000..0x025000ef, in BOOT_TEXT until BOOT_TEXT + 32,
            in HIDDEN_ZONES until HIDDEN_ZONES + 32,
            in 0x02540000 until 0x02540000 + 250 * 32,
            in 0x02580000 until 0x02580000 + 250 * 32,
            in ZONE_POSITIONS until ZONE_POSITIONS + 0x400 -> true
            in 0x02680000 until 0x028c0000 + 100000 -> (address - 0x02680000) % 0x40000 < 100000
            in 0x02980000 until 0x02980000 + 250 * 512 -> (address - 0x02980000) % 512 < 288
            else -> false
        }
    }
}

internal data class Slot(val section: Section, val index: Int)
internal data class CodeplugBlock(val address: Int, val original: ByteArray, val edited: ByteArray)

internal class Codeplug private constructor(
    val model: String,
    val identity: ByteArray,
    private val raw: Map<Int, ByteArray>,
    private val valid: Map<Section, List<Int>>,
    private val drafts: Map<Int, Byte> = emptyMap(),
    private val editedSlots: Set<Slot> = emptySet(),
) {
    fun slots(section: Section) = valid.getValue(section).map { Slot(section, it) }
    fun has(section: Section, index: Int) = valid.getValue(section).binarySearch(index) >= 0

    fun name(slot: Slot): String {
        val data = record(slot)
        val (offset, length) = when (slot.section) {
            Section.CHANNEL -> 0x23 to 16
            Section.ZONE -> 0 to 16
            Section.SCAN -> 0x0f to 16
            Section.GROUP -> 0x100 to 16
            Section.CONTACT, Section.RADIO_ID -> (if (slot.section == Section.CONTACT) 1 else 5) to 16
            Section.SETTINGS -> return "Display, audio and startup"
        }
        return data.text(offset, length).ifBlank { "Unnamed" }
    }

    fun detail(slot: Slot): String = when (slot.section) {
        Section.CHANNEL -> record(slot).let {
            "${listOf("FM", "DMR", "FM + DMR RX", "DMR + FM RX")[it.u(8) and 3]} · ${it.mhz(0)} MHz"
        }
        Section.CONTACT -> record(slot).let {
            "${listOf("Private", "Group", "All call").getOrElse(it.u(0)) { "Contact" }} · ${it.bcd(0x23) ?: "Unknown ID"}"
        }
        Section.RADIO_ID -> record(slot).let { "DMR ID ${it.bcd(0) ?: "unknown"}" }
        Section.SETTINGS -> ""
        else -> "${members(slot).size} members"
    }

    fun record(slot: Slot): ByteArray = bytes(slot.section.address(slot.index), slot.section.size)
    fun bootText() = bytes(CodeplugLayout.BOOT_TEXT, 32)
    fun groupContact(slot: Slot) = slot.section == Section.CONTACT && record(slot).u(0) == 1
    fun canDuplicate(slot: Slot) = slot.section in CodeplugLayout.duplicable &&
        hasFreeSlot(slot.section)
    fun hasFreeSlot(section: Section) = valid.getValue(section).size < section.capacity

    fun members(slot: Slot): List<Int> {
        val layout = membership(slot)
        val data = bytes(layout.address, layout.length * layout.width)
        return List(layout.length) { data.number(it * layout.width, layout.width) }
            .takeWhile { it != if (layout.width == 2) 0xffff else -1 }
    }

    fun edit(
        slot: Slot, record: ByteArray, members: List<Int>? = null, boot: ByteArray? = null,
    ): Codeplug {
        val update = drafts.toMutableMap()
        require(record.size == slot.section.size && has(slot.section, slot.index))
        stage(update, slot.section.address(slot.index), record)
        if (boot != null) {
            require(slot.section == Section.SETTINGS && boot.size == 32)
            stage(update, CodeplugLayout.BOOT_TEXT, boot)
        }
        if (members != null && members != members(slot)) {
            val layout = membership(slot)
            val target = if (slot.section == Section.GROUP) Section.CONTACT else Section.CHANNEL
            require(members.isNotEmpty() && members.size <= layout.length && members.distinct().size == members.size) {
                "Choose 1–${layout.length} distinct members"
            }
            require(members.all { has(target, it) && (target != Section.CONTACT || groupContact(Slot(target, it))) }) {
                "Every member must be an existing ${if (target == Section.CONTACT) "DMR group contact" else "memory"}"
            }
            val encoded = ByteArray(layout.length * layout.width) { 0xff.toByte() }
            members.forEachIndexed { i, member -> encoded.number(i * layout.width, layout.width, member) }
            stage(update, layout.address, encoded)
            if (slot.section == Section.ZONE) {
                // The radio stores a separate selected member position per zone for A and B.
                for (side in 0..1) {
                    val address = CodeplugLayout.ZONE_POSITIONS + side * 0x200 + slot.index * 2
                    val selected = members(slot).getOrNull(bytes(address, 2).number(0, 2))
                    val newPosition = members.indexOf(selected).coerceAtLeast(0)
                    stage(update, address, ByteArray(2).apply { number(0, 2, newPosition) })
                }
            }
        }
        return Codeplug(model, identity, raw, valid, update, if (update == drafts) editedSlots else editedSlots + slot)
    }

    fun duplicate(slot: Slot, name: String): Pair<Codeplug, Slot> {
        val section = slot.section
        require(canDuplicate(slot)) { "There is no free slot in ${section.label.lowercase()}" }
        require(name.isNotBlank()) { "Enter a name for the copy" }
        val index = (0 until section.capacity).first { !has(section, it) }
        val copy = Slot(section, index)
        val update = drafts.toMutableMap()
        val data = record(slot)
        val nameOffset = when (section) {
            Section.CHANNEL -> 0x23
            Section.ZONE -> 0
            Section.SCAN -> 0x0f
            Section.GROUP -> 0x100
            else -> error("Unsupported copy")
        }
        data.text(nameOffset, 16, name)
        stage(update, section.address(index), data)
        if (section == Section.CHANNEL) {
            stage(update, section.address(index) + 0x2000, bytes(section.address(slot.index) + 0x2000, 64))
        }
        if (section == Section.ZONE) {
            stage(update, membership(copy).address, bytes(membership(slot).address, 512))
            for (side in 0..1) {
                stage(update, CodeplugLayout.ZONE_POSITIONS + side * 0x200 + index * 2, ByteArray(2))
            }
            val hidden = CodeplugLayout.HIDDEN_ZONES + index / 8
            stage(update, hidden, bytes(hidden, 1).apply { bits(0, 1 shl (index % 8), 0) })
        }
        return activate(copy, update) to copy
    }

    fun newRadioId(name: String, id: Int): Codeplug {
        require(name.isNotBlank()) { "Enter a name" }
        require(id in 1..0xffffff) { "Enter a DMR ID from 1 to 16777215" }
        val section = Section.RADIO_ID
        require(hasFreeSlot(section)) { "There is no free radio ID slot" }
        val index = (0 until section.capacity).first { !has(section, it) }
        val data = ByteArray(32).apply {
            bcd(0, id)
            text(5, 16, name)
        }
        val update = drafts.toMutableMap()
        stage(update, section.address(index), data)
        return activate(Slot(section, index), update)
    }

    private fun activate(slot: Slot, update: MutableMap<Int, Byte>): Codeplug {
        val flag = slot.section.bitmap + slot.index / 8
        stage(update, flag, bytes(flag, 1).apply { bits(0, 1 shl (slot.index % 8), 0xff) })
        val active = valid + (slot.section to (valid.getValue(slot.section) + slot.index).sorted())
        return Codeplug(model, identity, raw, active, update, editedSlots + slot)
    }

    fun changes() = drafts.keys.map { it and -16 }.distinct()
        .sortedWith(compareBy({ CodeplugLayout.activatesRecord(it) }, { it })).map { address ->
            CodeplugBlock(address, raw.getValue(address), bytes(address, 16))
        }

    fun directoryMatches(read: (Int, Int) -> ByteArray): Boolean =
        Section.entries.filter { it.bitmap != 0 }.all { section ->
            val length = (section.capacity + 7) / 8
            val expected = ByteArray(length) { original(section.bitmap + it) }
            read(section.bitmap, length).contentEquals(expected)
        }

    fun review(): List<Pair<Slot, List<String>>> {
        val baseline = Codeplug(model, identity, raw, valid)
        return editedSlots.mapNotNull { slot ->
            val section = slot.section
            val bit = 1 shl (slot.index % 8)
            val added = section in CodeplugLayout.duplicable + Section.RADIO_ID &&
                original(section.bitmap + slot.index / 8).toInt() and bit == 0
            if (added) return@mapNotNull slot to listOf("New record")
            val current = CodeplugEditor(this, slot)
            val previous = CodeplugEditor(baseline, slot)
            val fieldChanges = current.fields().zip(previous.fields()).mapNotNull { (next, old) ->
                if (next.initial == old.initial) null else next.label
            }
            val changes = if (current.members != previous.members) fieldChanges + "Member list" else fieldChanges
            if (changes.isEmpty()) null else slot to changes
        }
    }

    private fun stage(update: MutableMap<Int, Byte>, address: Int, data: ByteArray) {
        for ((i, b) in data.withIndex()) {
            val position = address + i
            if (original(position) == b) update.remove(position) else update[position] = b
        }
    }

    private fun bytes(address: Int, size: Int) =
        ByteArray(size) { drafts[address + it] ?: original(address + it) }

    private fun original(address: Int) = raw.getValue(address and -16)[address and 15]

    private data class Membership(val address: Int, val length: Int, val width: Int)

    private fun membership(slot: Slot) = when (slot.section) {
        Section.ZONE -> Membership(CodeplugLayout.ZONE_MEMBERS + slot.index * 512, 250, 2)
        Section.SCAN -> Membership(slot.section.address(slot.index) + 32, 50, 2)
        Section.GROUP -> Membership(slot.section.address(slot.index), 64, 4)
        else -> error("This record has no member list")
    }

    companion object {
        fun read(model: String, progress: (String) -> Unit, read: (Int, Int) -> ByteArray): Codeplug {
            val identity = read(0x02fa0030, 32)
            val data = mutableMapOf<Int, ByteArray>()
            fun load(address: Int, length: Int) {
                val first = address and -16
                val count = ((address + length + 15) and -16) - first
                val bytes = read(first, count)
                for (i in bytes.indices step 16) data[first + i] = bytes.copyOfRange(i, i + 16)
            }
            val valid = Section.entries.associateWith { section ->
                if (section == Section.SETTINGS) return@associateWith listOf(0)
                load(section.bitmap, (section.capacity + 7) / 8)
                (0 until section.capacity).filter { id ->
                    val address = section.bitmap + id / 8
                    val set = data.getValue(address and -16).u(address and 15) and (1 shl (id % 8)) != 0
                    if (section == Section.CONTACT) !set else set
                }
            }
            for ((section, ids) in valid) {
                progress("Reading ${section.label.lowercase()}…")
                when (section) {
                    Section.CHANNEL -> repeat(32) { bank ->
                        val first = bank * 128
                        val length = minOf(128, section.capacity - first) * 64
                        val address = section.address(first)
                        load(address, length)
                        load(address + 0x2000, length)
                    }
                    Section.ZONE -> {
                        load(section.address(0), section.capacity * 32)
                        load(CodeplugLayout.ZONE_MEMBERS, section.capacity * 512)
                        load(CodeplugLayout.HIDDEN_ZONES, 32)
                    }
                    Section.SCAN, Section.GROUP -> {
                        for (id in 0 until section.capacity) load(section.address(id), section.size)
                    }
                    Section.CONTACT -> {
                        // Four 100-byte contacts share a 16-byte-aligned region.
                        ids.map { it / 4 * 4 }.distinct().forEach { load(section.address(it), 400) }
                    }
                    Section.RADIO_ID -> load(section.address(0), section.capacity * section.size)
                    else -> ids.forEach { load(section.address(it), section.size) }
                }
            }
            load(CodeplugLayout.ZONE_POSITIONS, 0x400)
            load(CodeplugLayout.BOOT_TEXT, 32)
            return Codeplug(model, identity, data, valid)
        }
    }
}

internal fun ByteArray.u(offset: Int) = this[offset].toInt() and 255
internal fun ByteArray.number(offset: Int, width: Int) = (0 until width).fold(0) { n, i -> n or (u(offset + i) shl (8 * i)) }
internal fun ByteArray.number(offset: Int, width: Int, value: Int) {
    repeat(width) { this[offset + it] = (value ushr (8 * it)).toByte() }
}
internal fun ByteArray.bits(offset: Int, mask: Int, value: Int) {
    this[offset] = ((u(offset) and mask.inv()) or (value and mask)).toByte()
}
internal fun ByteArray.text(offset: Int, limit: Int): String {
    val end = (offset until offset + limit).firstOrNull { u(it) == 0 || u(it) == 255 } ?: offset + limit
    return decodeToString(offset, end)
}
internal fun ByteArray.text(offset: Int, limit: Int, value: String) {
    require(value.length <= limit && value.all { it in ' '..'~' }) { "Enter up to $limit printable ASCII characters" }
    fill(0, offset, offset + limit)
    value.encodeToByteArray().copyInto(this, offset)
}
internal fun ByteArray.bcd(offset: Int): Int? {
    var value = 0
    repeat(4) {
        val b = u(offset + it)
        if (b / 16 > 9 || b % 16 > 9) return null
        value = value * 100 + b / 16 * 10 + b % 16
    }
    return value
}
internal fun ByteArray.bcd(offset: Int, value: Int) {
    require(value in 0..99_999_999)
    var n = value
    for (i in 3 downTo 0) {
        this[offset + i] = ((n % 100 / 10 shl 4) or (n % 10)).toByte()
        n /= 100
    }
}
internal fun ByteArray.mhz(offset: Int) = bcd(offset)?.let { BigDecimal.valueOf(it.toLong(), 5).stripTrailingZeros().toPlainString() } ?: ""
internal fun frequency(value: String): Int = runCatching {
    value.toBigDecimal().movePointRight(5).setScale(0, RoundingMode.UNNECESSARY).intValueExact()
}.getOrNull()?.takeIf { it in 0..99_999_999 } ?: throw IllegalArgumentException("Use MHz with up to five decimal places")
