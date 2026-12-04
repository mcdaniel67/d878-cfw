package com.ni7o.d878

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.UUID

/**
 * The radio's BLE pipe: the APRS/BT board's module, service FFE1 (we write FFE3, it notifies on
 * FFE2). With the kitchen `tnc` mod in TNC mode this carries plain KISS both ways.
 * Each write must stay below 100 bytes: the radio sees it as one "+DATA:00,NN" line with a
 * two-digit length. Permissions (BLUETOOTH_SCAN/CONNECT) are the caller's job.
 */
@SuppressLint("MissingPermission")
class RadioLink(context: Context, private val listener: Listener) {
	interface Listener {
		fun onDevice(name: String, address: String, rssi: Int)
		fun onState(state: String)
		fun onData(data: ByteArray)
		fun onScanEnded()
	}

	companion object {
		private const val TAG = "RadioLink"
		private fun uuid16(v: Int) = UUID.fromString(String.format("0000%04x-0000-1000-8000-00805f9b34fb", v))
		val SERVICE: UUID = uuid16(0xFFE1)
		val TX: UUID = uuid16(0xFFE3)
		val RX: UUID = uuid16(0xFFE2)
		val CCCD: UUID = uuid16(0x2902)
		const val MAX_WRITE = 64            // the radio parses a 2-digit length per write
		const val MTU = 185
	}

	private val app = context.applicationContext
	private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
	private val main = Handler(Looper.getMainLooper())
	private var gatt: BluetoothGatt? = null
	private var tx: BluetoothGattCharacteristic? = null      // set only once the link is fully ready
	private var pendingTx: BluetoothGattCharacteristic? = null
	private val queue = ArrayDeque<ByteArray>()
	private var writing = false
	private var writeSize = 20              // ATT default (MTU 23); raised once the MTU exchange succeeds
	private var scanning = false
	private var gen = 0                     // bumped on every connect/disconnect: late callbacks of an old GATT are ignored

	private val scanCallback = object : ScanCallback() {
		override fun onScanResult(callbackType: Int, result: ScanResult) {
			val name = result.scanRecord?.deviceName ?: return
			main.post { listener.onDevice(name, result.device.address, result.rssi) }
		}
	}
	private val scanTimeout = Runnable { stopScan() }

	/** false if Bluetooth is off (no scanner). */
	fun startScan(): Boolean {
		if (scanning) return true
		val sc = adapter.bluetoothLeScanner ?: return false
		sc.startScan(scanCallback)
		scanning = true
		main.removeCallbacks(scanTimeout)
		main.postDelayed(scanTimeout, 15_000)
		return true
	}

	fun stopScan() {
		main.removeCallbacks(scanTimeout)
		if (!scanning) return
		scanning = false
		try { adapter.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: IllegalStateException) {}
		listener.onScanEnded()
	}

	fun connect(address: String) {
		stopScan()
		disconnect()
		val my = gen
		state("connecting to $address")
		val dev: BluetoothDevice = adapter.getRemoteDevice(address)
		gatt = dev.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
		// nothing below the GATT layer times out a half-finished setup: give it 15 s, then start over
		main.postDelayed({ if (gen == my && tx == null && gatt != null) fail("setup timed out") }, 15_000)
	}

	fun disconnect() {
		gen++
		gatt?.let { it.disconnect(); it.close() }
		gatt = null
		tx = null
		pendingTx = null
		writeSize = 20
		synchronized(queue) { queue.clear(); writing = false }
	}

	/** Drop this GATT and report a disconnect, so the app's reconnect/backoff takes over. */
	private fun fail(why: String) {
		Log.w(TAG, why)
		disconnect()
		state("disconnected ($why)")
	}

	/** Queue bytes for the radio; split into writes of at most the negotiated size. */
	fun send(data: ByteArray) {
		synchronized(queue) {
			var i = 0
			while (i < data.size) {
				val n = minOf(writeSize, data.size - i)
				queue.addLast(data.copyOfRange(i, i + n))
				i += n
			}
		}
		pump()
	}

	private fun pump() {
		val g = gatt ?: return
		val c = tx ?: return
		val chunk = synchronized(queue) {
			if (writing || queue.isEmpty()) return
			writing = true
			queue.removeFirst()
		}
		val rc = g.writeCharacteristic(c, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
		if (rc != BluetoothStatusCodes.SUCCESS) {
			// busy (or tearing down): no onCharacteristicWrite will come, so put it back and retry
			synchronized(queue) { queue.addFirst(chunk); writing = false }
			val my = gen
			main.postDelayed({ if (gen == my) pump() }, 50)
		}
	}

	private fun state(s: String) {
		Log.d(TAG, s)
		main.post { listener.onState(s) }
	}

	private val callback = object : BluetoothGattCallback() {
		private fun current(g: BluetoothGatt) = g === gatt

		override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
			if (!current(g)) return
			if (newState == BluetoothProfile.STATE_CONNECTED) {
				state("connected, discovering services")
				if (!g.discoverServices()) main.post { if (current(g)) fail("service discovery failed") }
			} else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
				main.post { if (current(g)) fail(if (status == BluetoothGatt.GATT_SUCCESS) "link closed" else "status $status") }
			}
		}

		override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
			if (!current(g)) return
			val svc = if (status == BluetoothGatt.GATT_SUCCESS) g.getService(SERVICE) else null
			val txc = svc?.getCharacteristic(TX)
			val rxc = svc?.getCharacteristic(RX)
			if (txc == null || rxc == null) {
				main.post { if (current(g)) fail("no FFE1 pipe: is it the radio's ELET_AGHF_LE?") }
				return
			}
			pendingTx = txc
			g.setCharacteristicNotification(rxc, true)
			val d = rxc.getDescriptor(CCCD)
			if (d == null || g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) != BluetoothStatusCodes.SUCCESS)
				askMtu(g)
		}

		override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
			if (current(g)) askMtu(g)
		}

		// Writes longer than MTU-3 become ATT "long writes", which the module mangles: ask for a bigger
		// MTU first, and never write more than it allows.
		private fun askMtu(g: BluetoothGatt) {
			if (!g.requestMtu(MTU)) ready(g)
		}

		override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
			if (!current(g)) return
			if (status == BluetoothGatt.GATT_SUCCESS) writeSize = minOf(MAX_WRITE, mtu - 3)
			Log.d(TAG, "MTU $mtu (status $status), writes of up to $writeSize bytes")
			ready(g)
		}

		private fun ready(g: BluetoothGatt) {
			// The module can drop a write that arrives right after the connection comes up.
			main.postDelayed({
				if (current(g)) { tx = pendingTx; state("ready"); pump() }
			}, 300)
		}

		override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
			if (!current(g)) return
			synchronized(queue) { writing = false }
			pump()
		}

		override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
			if (!current(g)) return
			main.post { listener.onData(value) }
		}
	}
}
