package com.ni7o.d878.programming

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.SystemClock
import java.io.IOException

internal fun supportedModel(model: String) = model in setOf("D878UV", "D878UVII", "D878U2", "D878UV2")

internal fun codeplugModel(factoryLabel: ByteArray): String =
    factoryLabel.decodeToString().takeWhile { it in '0'..'9' || it in 'A'..'Z' }.also {
        if (!supportedModel(it)) throw IOException("The codeplug does not identify as an AT-D878")
    }

internal interface ProgrammingWire : AutoCloseable {
    fun send(bytes: ByteArray)
    fun receive(count: Int): ByteArray
}

internal class ProgrammingLink(private val wire: ProgrammingWire) {
    fun session(action: ProgrammingLink.(String) -> Unit) {
        wire.send("PROGRAM".encodeToByteArray())
        expect(wire.receive(3).contentEquals(byteArrayOf(0x51, 0x58, ACK)), "Radio did not enter programming mode")
        try {
            wire.send(byteArrayOf(2))
            val reply = wire.receive(16)
            val model = reply.decodeToString(1, 9).substringBefore('\u0000').trim()
            expect(reply[0] == 0x49.toByte() && reply.last() == ACK && supportedModel(model),
                "The USB device did not identify as a supported AT-D878")
            action(model)
        } catch (error: Exception) {
            runCatching { end() }.exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
        end()
    }

    fun read(address: Int, count: Int): ByteArray {
        require(address >= 0 && count > 0 && address.toLong() + count <= 0x08000000)
        val result = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val start = address + offset
            val length = minOf(count - offset, 240, 0x20000 - (start and 0x1ffff))
            val request = header(0x52, start, length)
            wire.send(request)
            val reply = wire.receive(length + 8)
            expect(reply[0] == 0x57.toByte() && (1..5).all { reply[it] == request[it] } &&
                reply.last() == ACK && reply[length + 6] == checksum(reply),
                "Invalid codeplug reply at 0x${start.toString(16)}")
            reply.copyInto(result, offset, 6, 6 + length)
            offset += length
        }
        return result
    }

    fun write(block: CodeplugBlock, payload: ByteArray) {
        require(payload.size == 16 && CodeplugLayout.writable(block.address))
        val packet = header(0x57, block.address, 16) + payload + byteArrayOf(0, ACK)
        packet[22] = checksum(packet)
        wire.send(packet)
        expect(wire.receive(1).single() == ACK, "Radio rejected block 0x${block.address.toString(16)}")
    }

    private fun end() {
        wire.send("END".encodeToByteArray())
        expect(wire.receive(1).single() == ACK, "Radio did not confirm the end of the programming session")
    }

    private fun header(command: Int, address: Int, count: Int) = byteArrayOf(
        command.toByte(), (address ushr 24).toByte(), (address ushr 16).toByte(),
        (address ushr 8).toByte(), address.toByte(), count.toByte(),
    )

    private fun checksum(packet: ByteArray) = (1 until packet.size - 2).sumOf { packet[it].toInt() }.toByte()

    private fun expect(valid: Boolean, message: String) {
        if (!valid) throw IOException(message)
    }

    private companion object {
        const val ACK: Byte = 6
    }
}

internal fun UsbDevice.isAnyToneProgrammingUsb() = vendorId == 0x28e9 && productId == 0x018a

internal fun openProgrammingUsb(manager: UsbManager, device: UsbDevice): ProgrammingWire {
    require(device.isAnyToneProgrammingUsb())
    val interfaces = (0 until device.interfaceCount).map(device::getInterface)
    val control = interfaces.singleOrNull { it.interfaceClass == UsbConstants.USB_CLASS_COMM }
        ?: throw IOException("The radio's CDC control interface is missing")
    val data = interfaces.singleOrNull { it.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA }
        ?: throw IOException("The radio's CDC data interface is missing")
    val endpoints = (0 until data.endpointCount).map(data::getEndpoint)
    val input = endpoints.single { it.direction == UsbConstants.USB_DIR_IN && it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
    val output = endpoints.single { it.direction == UsbConstants.USB_DIR_OUT && it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
    val connection = manager.openDevice(device) ?: throw IOException("Android could not open the programming cable")
    try {
        if (!connection.claimInterface(control, true) || !connection.claimInterface(data, true)) {
            throw IOException("Android could not claim the programming cable")
        }
        val lineCoding = byteArrayOf(0, 0xc2.toByte(), 1, 0, 0, 0, 8)
        if (connection.controlTransfer(0x21, 0x20, 0, control.id, lineCoding, lineCoding.size, 1000) != lineCoding.size ||
            connection.controlTransfer(0x21, 0x22, 3, control.id, null, 0, 1000) < 0) {
            throw IOException("Could not configure the radio's USB serial port")
        }
        val packet = ByteArray(input.maxPacketSize.coerceAtLeast(64))
        val drainDeadline = SystemClock.elapsedRealtime() + 120
        while (SystemClock.elapsedRealtime() < drainDeadline) {
            connection.bulkTransfer(input, packet, packet.size, 20)
        }
        return object : ProgrammingWire {
            override fun send(bytes: ByteArray) {
                if (connection.bulkTransfer(output, bytes, bytes.size, 2000) != bytes.size) {
                    throw IOException("USB send failed. Check the programming cable.")
                }
            }

            override fun receive(count: Int): ByteArray {
                val response = ByteArray(count)
                var filled = 0
                val deadline = SystemClock.elapsedRealtime() + 3000
                while (filled < count) {
                    val timeout = deadline - SystemClock.elapsedRealtime()
                    if (timeout <= 0) throw IOException("Radio response timed out")
                    val received = connection.bulkTransfer(input, packet, packet.size, timeout.toInt())
                    if (received < 0) throw IOException("Radio response timed out or the cable disconnected")
                    if (received > count - filled) throw IOException("Unexpected data on the radio's USB port")
                    packet.copyInto(response, filled, 0, received)
                    filled += received
                }
                return response
            }

            override fun close() = connection.close()
        }
    } catch (error: Exception) {
        connection.close()
        throw error
    }
}
