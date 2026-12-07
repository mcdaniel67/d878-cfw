package com.ni7o.d878.programming

internal class CodeplugField(
    val label: String,
    val initial: String,
    val choices: List<Pair<String, String>> = emptyList(),
    val reference: Section? = null,
    val write: (String) -> Unit,
)

internal class CodeplugEditor(private val codeplug: Codeplug, private val slot: Slot) {
    private val data = codeplug.record(slot)
    private val boot = codeplug.bootText()
    private val fields = mutableListOf<CodeplugField>()
    private var modeIndex = -1
    private var fmFields = IntRange.EMPTY
    private var dmrFields = IntRange.EMPTY
    val members = if (slot.section in setOf(Section.ZONE, Section.SCAN, Section.GROUP)) codeplug.members(slot) else null
    val memberSection = if (slot.section == Section.GROUP) Section.CONTACT else Section.CHANNEL

    init {
        when (slot.section) {
            Section.CHANNEL -> {
                name(0x23)
                val rx = data.bcd(0)
                val offset = data.bcd(4)
                val direction = data.u(8) shr 6
                val tx = rx?.let { if (direction == 1) it + (offset ?: 0) else if (direction == 2) it - (offset ?: 0) else it }
                val txText = tx?.let { java.math.BigDecimal.valueOf(it.toLong(), 5).stripTrailingZeros().toPlainString() } ?: ""
                fields.add(CodeplugField("Receive frequency (MHz)", data.mhz(0)) { })
                fields.add(CodeplugField("Transmit frequency (MHz)", txText) { })
                modeIndex = fields.size
                options("Channel mode", data.u(8) and 3, listOf("FM", "DMR", "FM + DMR RX", "DMR + FM RX")) { data.bits(8, 3, it) }
                options("Power", (data.u(8) shr 2) and 3, listOf("Low", "Medium", "High", "Turbo")) { data.bits(8, 0x0c, it shl 2) }
                options("Receive only", data.u(9) shr 5 and 1, listOf("Allow transmit", "Receive only")) { data.bits(9, 0x20, it shl 5) }
                reference("Scan list", 0x1b, 1, Section.SCAN, 255)
                val fmStart = fields.size
                options("FM bandwidth", data.u(8) shr 4 and 1, listOf("Narrow", "Wide")) { data.bits(8, 0x10, it shl 4) }
                tone(false)
                tone(true)
                fmFields = fmStart until fields.size
                val dmrStart = fields.size
                reference("Transmit contact", 0x14, 4, Section.CONTACT)
                reference("Radio ID", 0x18, 1, Section.RADIO_ID)
                reference("Receive group", 0x1c, 1, Section.GROUP, 255)
                number("Color code", data.u(0x20) and 15, 0..15) { data.bits(0x20, 0x0f, it) }
                options("Time slot", data.u(0x21) and 1, listOf("Slot 1", "Slot 2")) { data.bits(0x21, 1, it) }
                dmrFields = dmrStart until fields.size
            }
            Section.ZONE -> name(0)
            Section.SCAN -> {
                name(0x0f)
                options("Priority scanning", data.u(1), listOf("Off", "Primary", "Secondary", "Both")) { data[1] = it.toByte() }
                scanPriority("Primary memory", 2)
                scanPriority("Secondary memory", 4)
                options("Transmit revert", data.u(0xe), listOf("Selected", "Selected or active", "Primary", "Secondary",
                    "Last called", "Last used", "Primary or active", "Secondary or active")) { data[0xe] = it.toByte() }
            }
            Section.GROUP -> name(0x100)
            Section.CONTACT -> name(1)
            Section.RADIO_ID -> {
                name(5)
                number("DMR ID", data.bcd(0), 1..0xffffff) { data.bcd(0, it) }
            }
            Section.SETTINGS -> {
                toggle("Key tone", 0)
                options("Memory display", data.u(1), listOf("Name", "Frequency")) { data[1] = it.toByte() }
                toggle("Automatic key lock", 2)
                options("Auto power off", data.u(3), listOf("Off", "10 min", "30 min", "60 min", "120 min")) { data[3] = it.toByte() }
                options("Transmit timeout", data.u(4), listOf("Off") + (1..8).map { "${it * 30} s" }) { data[4] = it.toByte() }
                options("Startup display", data.u(6), listOf("Default", "Custom text", "Custom image")) { data[6] = it.toByte() }
                options("VFO step", data.u(8), listOf("2.5", "5", "6.25", "8.33", "10", "12.5", "20", "25", "30", "50").map { "$it kHz" }) { data[8] = it.toByte() }
                number("VFO A squelch", data.u(9), 0..5) { data[9] = it.toByte() }
                number("VFO B squelch", data.u(10), 0..5) { data[10] = it.toByte() }
                options("Power save", data.u(11), listOf("Off", "50%", "66%")) { data[11] = it.toByte() }
                options("VFO scan resume", data.u(14), listOf("Time", "Carrier", "Stop")) { data[14] = it.toByte() }
                options("Display brightness", data.u(0x26), (1..5).map { "Level $it" }) { data[0x26] = it.toByte() }
                options("Backlight time", data.u(0x27), listOf("Always on", "5 s", "10 s", "15 s", "20 s", "25 s", "30 s",
                    "1 min", "2 min", "3 min", "4 min", "5 min", "15 min", "30 min", "45 min", "60 min")) { data[0x27] = it.toByte() }
                toggle("GPS", 0x28)
                toggle("SMS alert", 0x29)
                toggle("FM broadcast monitor", 0x2b)
                options("Talk permit tone", data.u(0x31), listOf("Off", "DMR", "FM", "Both")) { data[0x31] = it.toByte() }
                toggle("Startup tone", 0x39)
                options("Maximum speaker volume", data.u(0x3b), listOf("Indoors") + (1..8).map { "Level $it" }) { data[0x3b] = it.toByte() }
                fields.add(CodeplugField("Startup text, first line", boot.text(0, 14)) { boot.text(0, 14, it) })
                fields.add(CodeplugField("Startup text, second line", boot.text(16, 14)) { boot.text(16, 14, it) })
            }
        }
    }

    fun fields() = fields.toList()

    fun visible(index: Int, values: List<String>): Boolean {
        val mode = values.getOrNull(modeIndex)
        return !(mode == "0" && index in dmrFields || mode == "1" && index in fmFields)
    }

    fun save(values: List<String>, members: List<Int>?): Codeplug {
        codeplug.record(slot).copyInto(data)
        codeplug.bootText().copyInto(boot)
        fields.forEachIndexed { index, field ->
            val choice = values[index]
            if (choice != field.initial && visible(index, values)) field.write(choice)
        }
        if (modeIndex >= 0 && values[modeIndex] != fields[modeIndex].initial) {
            val mode = values[modeIndex].toInt()
            if (mode != 0) {
                val group = data.u(0x1c)
                require(codeplug.has(Section.CONTACT, data.number(0x14, 4))) { "Choose a transmit contact for DMR" }
                require(codeplug.has(Section.RADIO_ID, data.u(0x18))) { "Choose a radio ID for DMR" }
                require(group == 255 || codeplug.has(Section.GROUP, group)) { "Choose a receive group or None" }
            }
            if (mode == 1) data.bits(8, 0x10, 0)
        }
        if (slot.section == Section.CHANNEL && (values[1] != fields[1].initial || values[2] != fields[2].initial)) {
            val rx = frequency(values[1])
            val tx = frequency(values[2])
            require(rx > 0 && tx > 0) { "Receive and transmit frequencies must be positive" }
            data.bcd(0, rx)
            data.bcd(4, kotlin.math.abs(tx - rx))
            data.bits(8, 0xc0, (if (tx > rx) 1 else if (tx < rx) 2 else 0) shl 6)
        }
        return codeplug.edit(slot, data, members, if (slot.section == Section.SETTINGS) boot else null)
    }

    private fun name(offset: Int) {
        fields.add(CodeplugField("Name", data.text(offset, 16)) {
            require(it.isNotBlank()) { "Enter a name" }
            data.text(offset, 16, it)
        })
    }

    private fun toggle(label: String, offset: Int) {
        options(label, if (data.u(offset) != 0) 1 else 0, listOf("Off", "On")) { data[offset] = it.toByte() }
    }

    private fun options(label: String, current: Int, labels: List<String>, set: (Int) -> Unit) {
        fields.add(CodeplugField(label, current.toString(), labels.mapIndexed { i, item -> i.toString() to item }) { set(it.toInt()) })
    }

    private fun number(label: String, current: Int?, range: IntRange, set: (Int) -> Unit) {
        fields.add(CodeplugField(label, current?.toString().orEmpty()) {
            val number = it.toIntOrNull()
            require(number != null && number in range) { "$label must be ${range.first}–${range.last}" }
            set(number)
        })
    }

    private fun reference(label: String, offset: Int, width: Int, section: Section, none: Int? = null) {
        val current = data.number(offset, width)
        fields.add(CodeplugField(label, current.toString(), if (none != null) listOf(none.toString() to "None") else emptyList(), section) {
            val number = it.toInt()
            require(number == none || codeplug.has(section, number)) { "Choose an existing ${label.lowercase()}" }
            data.number(offset, width, number)
        })
    }

    private fun scanPriority(label: String, offset: Int) {
        val value = data.number(offset, 2) - 1
        fields.add(CodeplugField(label, value.toString(), listOf("65534" to "None", "-1" to "Selected memory"),
            Section.CHANNEL) { text ->
            val index = text.toInt()
            require(index == 65534 || index == -1 || codeplug.has(Section.CHANNEL, index)) { "Choose a memory" }
            data.number(offset, 2, index + 1)
        })
    }

    private fun tone(transmit: Boolean) {
        val shift = if (transmit) 2 else 0
        val ctcssOffset = if (transmit) 0x0a else 0x0b
        val dcsOffset = if (transmit) 0x0c else 0x0e
        val mode = data.u(9) shr shift and 3
        val initial = when (mode) {
            0 -> "Off"
            1 -> ctcss.getOrElse(data.u(ctcssOffset)) { "Custom" }
            2 -> {
                val code = data.number(dcsOffset, 2)
                "D${(code and 511).toString(8).padStart(3, '0')}${if (code and 512 == 0) "N" else "I"}"
            }
            else -> "Custom"
        }
        val label = if (transmit) "TX tone" else "RX tone"
        fields.add(CodeplugField("$label (Off, CTCSS Hz, or D023N)", initial) { text ->
            val value = text.trim().uppercase()
            val dcs = dcsPattern.matchEntire(value)
            val toneIndex = ctcss.indexOfFirst { it.toDouble() == value.toDoubleOrNull() }
            val newMode = when {
                value == "OFF" || value.isEmpty() -> 0
                toneIndex >= 0 -> {
                    data[ctcssOffset] = toneIndex.toByte()
                    1
                }
                dcs != null -> {
                    val code = dcs.groupValues[1].toInt(8) + if (dcs.groupValues[2] == "I") 512 else 0
                    data.number(dcsOffset, 2, code)
                    2
                }
                else -> throw IllegalArgumentException("Enter Off, a standard CTCSS frequency, or a DCS code like D023N")
            }
            data.bits(9, 3 shl shift, newMode shl shift)
            if (!transmit) {
                // Preserve the optional-signalling part of the squelch mode.
                data.bits(0x19, 0x10, if (newMode == 0) 0 else 0x10)
            }
        })
    }

    private companion object {
        val dcsPattern = Regex("D([0-7]{3})([NI])")
        val ctcss = ("62.5 67.0 69.3 71.9 74.4 77.0 79.7 82.5 85.4 88.5 91.5 94.8 97.4 100.0 " +
            "103.5 107.2 110.9 114.8 118.8 123.0 127.3 131.8 136.5 141.3 146.2 151.4 156.7 159.8 " +
            "162.2 165.5 167.9 171.3 173.8 177.3 179.9 183.5 186.2 189.9 192.8 196.6 199.5 203.5 " +
            "206.5 210.7 218.1 225.7 229.1 233.6 241.8 250.3 254.1").split(' ')
    }
}
