package com.ni7o.d878

import android.content.Context
import com.ni7o.d878.programming.ProgrammingState
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import kotlin.math.sin
import kotlin.random.Random

/** Everything the UI shows; owns the BLE link and the remote session. Main thread only. */
class AppState private constructor(private val context: Context) : RadioLink.Listener {
	companion object {
		// One instance per process: an activity recreated by rotation must not start a second poller,
		// reconnect loop and beaconing on its own BLE link (the old one would keep running unseen).
		@Volatile private var instance: AppState? = null
		fun get(context: Context): AppState =
			instance ?: synchronized(this) { instance ?: AppState(context.applicationContext).also { instance = it } }
	}

	enum class Conn { IDLE, SCANNING, CONNECTING, READY, UNLOCKED, WRONG_KEY }

	data class Device(val name: String, val address: String, val rssi: Int)
	data class Heard(val time: Long, val source: String, val text: String, val path: String, val raw: String)
	data class Station(val call: String, val last: Heard, val count: Int, val pos: Aprs.Position?)

	private val prefs = context.getSharedPreferences("d878", Context.MODE_PRIVATE)
	internal val programming = ProgrammingState.get(context)
	private val link = RadioLink(context, this)
	private val main = Handler(Looper.getMainLooper())

	val conn = mutableStateOf(Conn.IDLE)
	val detail = mutableStateOf("Not connected")
	val devices = mutableStateListOf<Device>()
	val heard = mutableStateListOf<Heard>()
	val stations = mutableStateListOf<Station>()  // most recently heard first
	val status = mutableStateOf<RadioStatus?>(null)
	val memories = MemoryDirectory { request -> link.send(Kiss.frame(6, request)) }
	val keyHex = mutableStateOf(prefs.getString("key", "") ?: "")
	val lastAddress = mutableStateOf(prefs.getString("addr", null))
	val demo = mutableStateOf(false)
	val log = TripLog(context)

	/** What the firmware's RSSI byte is really doing (uncalibrated: see SMeter). Null in demo mode. */
	data class RssiDiag(val raw: Int, val floor: Int?, val busyPct: Int)
	val rssiDiag = mutableStateOf<RssiDiag?>(null)
	val rssiFloor = mutableStateOf<Int?>(null)      // learned noise floor (raw), null until enough samples
	private var lastGoodRssi = 0xFF
	private val quiet = ArrayDeque<Int>()            // recent valid readings with squelch closed, not transmitting
	private val busyRing = ArrayDeque<Boolean>()     // recent replies: was the chip busy (0xFF)?

	// my station
	val callsign = mutableStateOf(prefs.getString("call", "") ?: "")
	val ssid = mutableStateOf(prefs.getInt("ssid", 9))
	val symbol = mutableStateOf((prefs.getString("sym", ">") ?: ">").first())
	val comment = mutableStateOf(prefs.getString("comment", "D878 Remote") ?: "")
	val beaconMin = mutableStateOf(prefs.getInt("beacon_min", 0))      // 0 = off
	val me = mutableStateOf<Location?>(null)
	val selected = mutableStateOf<String?>(null)                        // station callsign shown on the map
	val scanning = mutableStateOf(false)
	// Phone GPS: keep the newest fix (Gps filters stale/old ones); demo mode pins its own position.
	private val gps = Gps(context) { if (!demo.value) me.value = it }

	fun mySource() = callsign.value.uppercase() + if (ssid.value != 0) "-${ssid.value}" else ""

	fun saveStation() {
		prefs.edit().putString("call", callsign.value.trim().uppercase()).putInt("ssid", ssid.value)
			.putString("sym", symbol.value.toString()).putString("comment", comment.value)
			.putInt("beacon_min", beaconMin.value).apply()
	}

	fun startGps() = gps.start()
	private var fetchingFix = false
	private var fixRequest = 0
	private data class PendingBeacon(val id: Int, val started: Long, val frame: ByteArray)
	private var pendingBeacon: PendingBeacon? = null
	private var beaconId = 0
	private var lastBeaconAttempt: Long? = null
	val lastBeaconNote = mutableStateOf<String?>(null)     // async beacon outcome for the UI

	fun beaconBlockReason(): String? = when {
		demo.value -> "Demo mode: not transmitting"
		conn.value == Conn.READY || conn.value == Conn.WRONG_KEY -> "Unlock the radio with its code first"
		conn.value != Conn.UNLOCKED -> "Radio not connected"
		status.value == null -> "Waiting for radio status"
		status.value?.tncOn == false -> "Turn on TNC Mode on the radio"
		status.value?.bleTxArmed == false -> "Turn on BLE TX in the radio menu"
		else -> null
	}

	fun beaconNow(): String {
		if (callsign.value.isBlank()) return "Set your callsign first"
		beaconBlockReason()?.let { return it }
		if (pendingBeacon != null) return "Waiting for the radio’s beacon result"
		val loc = me.value
		if (loc == null || Gps.ageMs(loc) > 120_000) {
			// stale or none: get a fresh one, then send (never beacon an old position)
			if (fetchingFix) return "Getting a GPS fix…"
			fetchingFix = true
			val request = ++fixRequest
			gps.freshFix { l ->
				if (request != fixRequest) return@freshFix
				fetchingFix = false
				if (l != null && Gps.ageMs(l) <= 120_000) { me.value = l; lastBeaconNote.value = beaconNow() }
				else lastBeaconNote.value = "No GPS fix: beacon not sent"
			}
			return "Getting a GPS fix…"
		}
		val f = Aprs.beacon(mySource(), listOf("WIDE1-1"), loc.latitude, loc.longitude, symbol.value, comment.value)
		val now = SystemClock.elapsedRealtime()
		lastBeaconAttempt = now
		if (status.value?.bleTxArmed == null) {
			link.send(Kiss.frame(0, f))
			return "Beacon queued for Bluetooth · radio result unavailable"
		}
		beaconId = (beaconId + 1) and 0xffff
		pendingBeacon = PendingBeacon(beaconId, now, f)
		link.send(Kiss.taggedTransmit(beaconId, f))
		return "Beacon requested"
	}

	private fun finishPendingBeacon(note: String) {
		if (pendingBeacon == null) return
		pendingBeacon = null
		lastBeaconNote.value = note
	}

	private fun cancelBeacon(note: String) {
		fetchingFix = false
		fixRequest++
		finishPendingBeacon(note)
	}

	private val kiss = Kiss.Decoder { type, body ->
		when (type) {
			0 -> Kiss.tnc2(body)?.let { addHeard(it) }
			6 -> onReply(body)
		}
	}

	private fun addHeard(tnc2: String, mine: Boolean = false) {
		val src = tnc2.substringBefore('>')
		val head = tnc2.substringBefore(':')
		val dest = head.substringAfter('>').substringBefore(',')
		val path = head.substringAfter('>').substringAfter(',', "")
		val h = Heard(System.currentTimeMillis(), src, tnc2.substringAfter(':'), if (mine) "sent from this phone" else path, tnc2)
		if (!demo.value) log.packet(tnc2, mine)
		heard.add(0, h)
		if (heard.size > 200) heard.removeAt(heard.size - 1)
		val i = stations.indexOfFirst { it.call == src }
		val prev = if (i >= 0) stations.removeAt(i) else null
		stations.add(0, Station(src, h, (prev?.count ?: 0) + 1, Aprs.position(dest, h.text) ?: prev?.pos))
		RadioService.update(context)
	}

	// ---- connection

	fun scan() {
		devices.clear()
		// scanning is separate from the link: a connected radio keeps its session while you look around
		if (!link.startScan()) { detail.value = "Bluetooth is off"; return }
		scanning.value = true
	}

	override fun onScanEnded() { scanning.value = false }

	// keep the link up: reconnect after unexpected drops, with backoff; a user Disconnect stops it
	private var wantConnected = false
	private var retry = 0
	private val backoff = longArrayOf(2_000, 5_000, 10_000, 30_000)
	private val reconnect = Runnable {
		val a = lastAddress.value
		if (wantConnected && a != null && conn.value == Conn.IDLE && !demo.value) {
			detail.value = "Reconnecting…"
			conn.value = Conn.CONNECTING
			link.connect(a)
		}
	}

	/** Connect to the last radio, if there is one (app start). */
	fun autoConnect() {
		val a = lastAddress.value ?: return
		if (conn.value == Conn.IDLE && !demo.value) connect(a)
	}

	fun connect(address: String) {
		if (programming.busy.value) return
		cancelBeacon("Connection changed · beacon result unknown")
		memories.reset()
		status.value = null
		wantConnected = true
		retry = 0
		main.removeCallbacks(reconnect)
		lastAddress.value = address
		prefs.edit().putString("addr", address).apply()
		devices.clear()
		conn.value = Conn.CONNECTING
		RadioService.start(context)
		link.connect(address)
	}

	fun disconnect() {
		cancelBeacon("Disconnected · beacon result unknown")
		memories.reset()
		wantConnected = false
		main.removeCallbacks(reconnect)
		link.disconnect()
		conn.value = Conn.IDLE
		status.value = null
		rssiDiag.value = null
		loginStartedAt = 0L
		noAnswer.value = false
		detail.value = "Not connected"
		RadioService.stop(context)
		log.conn("user disconnect")
		log.flush()
	}

	fun setKey(hex: String) {
		keyHex.value = hex.trim()
		prefs.edit().putString("key", keyHex.value).apply()
		if (conn.value == Conn.READY || conn.value == Conn.WRONG_KEY) login()
	}

	/** The 16-byte login key: from the 8-character radio code (web flasher), or 32 hex digits (kitchen). */
	fun keyBytes(): ByteArray? = RadioCode.key(keyHex.value)

	private fun command(vararg b: Byte) = link.send(Kiss.frame(6, b))

	// The radio only answers once its TNC is on, which happens a few seconds after it boots (and the app
	// reconnects faster than that after a reboot or a flash), so keep asking while READY.
	private var loginSentAt = 0L
	private var loginStartedAt = 0L
	val noAnswer = mutableStateOf(false)            // READY, key set, but the radio never answers
	// Liveness: the radio's BLE module can keep the link up while the radio itself reboots, so Android
	// never reports a disconnect. Every reply counts as a heartbeat (status is polled once a second).
	private var lastReplyAt = 0L
	private var readySince = 0L

	private fun login() {
		val k = keyBytes() ?: run { detail.value = "Add your radio code in Settings to unlock controls"; return }
		val now = System.currentTimeMillis()
		if (loginStartedAt == 0L) loginStartedAt = now
		loginSentAt = now
		command('R'.code.toByte(), 'L'.code.toByte(), *k)
	}

	fun key(code: Int) {
		if (demo.value) { demoKey(code); return }
		if (conn.value == Conn.UNLOCKED) command('R'.code.toByte(), 'K'.code.toByte(), code.toByte())
	}

	private val poller = object : Runnable {
		override fun run() {
			val elapsed = SystemClock.elapsedRealtime()
			memories.expire(elapsed)
			pendingBeacon?.let {
				if (elapsed - it.started > 45_000) finishPendingBeacon("Radio receipt timed out · beacon result unknown")
			}
			val lastAttempt = lastBeaconAttempt
			if (beaconMin.value > 0 && pendingBeacon == null && me.value != null && beaconBlockReason() == null &&
				(lastAttempt == null || elapsed - lastAttempt >= beaconMin.value * 60_000L)) beaconNow()
			val tnow = System.currentTimeMillis()
			if (conn.value == Conn.UNLOCKED && pendingBeacon == null && !memories.writing && !demo.value && tnow - lastReplyAt > 4_000) {
				conn.value = Conn.READY                     // session lost: "Unlocking…", log in again
				readySince = tnow
				loginStartedAt = 0L
				login()
			}
			if (conn.value == Conn.READY && wantConnected && !demo.value && keyBytes() != null &&
				readySince != 0L && tnow - readySince > 20_000 && tnow - lastReplyAt > 20_000) {
				readySince = 0L
				detail.value = "Radio stopped answering, reconnecting"
				link.disconnect()                           // dead link Android hasn't noticed: start over
				onState("disconnected (no answer)")
			}
			if (conn.value == Conn.READY && keyBytes() != null) {
				val now = System.currentTimeMillis()
				noAnswer.value = loginStartedAt != 0L && now - loginStartedAt > 15_000
				if (now - loginSentAt > 3_000) login()
			}
			if (demo.value) demoTick()
			else if (conn.value == Conn.UNLOCKED && pendingBeacon == null && !memories.writing) command('R'.code.toByte(), 'S'.code.toByte())
			main.postDelayed(this, if (demo.value) 200L else 1000L)
		}
	}

	init {
		main.post(poller)
	}

	private fun onReply(b: ByteArray) {
		if (b.size < 2 || b[0] != 'r'.code.toByte()) return
		when (b[1].toInt().toChar()) {
			'L' -> {
				lastReplyAt = System.currentTimeMillis()
				loginStartedAt = 0L
				noAnswer.value = false
				val ok = b.size > 2 && b[2].toInt() == 1
				conn.value = if (ok) Conn.UNLOCKED else Conn.WRONG_KEY
				detail.value = if (ok) "Connected" else "Radio code doesn't match"
			}
			'S' -> RadioStatus.parse(b, 2)?.let { lastReplyAt = System.currentTimeMillis(); onStatus(it) }
			'B' -> onBeaconReceipt(b)
			'Z', 'C', 'M', 'E', 'W' -> if (memories.onReply(b)) lastReplyAt = System.currentTimeMillis()
		}
	}

	private fun onBeaconReceipt(body: ByteArray) {
		val receipt = Kiss.transmitReceipt(body) ?: return
		val pending = pendingBeacon?.takeIf { it.id == receipt.id } ?: return
		lastReplyAt = System.currentTimeMillis()
		val note = when (receipt.result) {
			Kiss.TxResult.QUEUED -> {
				lastBeaconNote.value = "Radio queued the beacon"
				return
			}
			Kiss.TxResult.COMPLETE -> {
				Kiss.tnc2(pending.frame)?.let { addHeard(it, mine = true) }
				"Radio transmitted the beacon"
			}
			Kiss.TxResult.DISABLED -> "Radio refused the beacon · enable TNC Mode and BLE TX"
			Kiss.TxResult.CHANNEL -> "Radio refused the beacon · select an analog simplex channel"
			Kiss.TxResult.BUSY -> "Channel stayed busy · beacon not sent"
			Kiss.TxResult.FAILED -> "Radio did not confirm a complete transmission"
			Kiss.TxResult.INVALID -> "Radio rejected the beacon frame"
		}
		finishPendingBeacon(note)
	}

	// The RSSI byte is AT1846S 0x1B >> 8 read without waiting for the chip's bus lock: 0xFF means stock
	// held it at that moment. Hold the last good value through those, and learn the noise floor from
	// readings taken with the squelch closed (the absolute scale isn't calibrated to dBm).
	private fun onStatus(st: RadioStatus) {
		log.status(st)
		val busy = st.rssi == 0xFF
		if (st.rxMain != status.value?.rxMain) { quiet.clear(); rssiFloor.value = null }   // floor differs per band/channel
		busyRing.addLast(busy)
		if (busyRing.size > 60) busyRing.removeFirst()
		if (!busy) {
			lastGoodRssi = st.rssi
			if (!st.squelchOpen && !st.txOn) {
				quiet.addLast(st.rssi)
				if (quiet.size > 120) quiet.removeFirst()
				if (quiet.size >= 10) rssiFloor.value = quiet.sorted()[quiet.size / 5]   // 20th percentile
			}
		}
		rssiDiag.value = RssiDiag(st.rssi, rssiFloor.value, busyRing.count { it } * 100 / busyRing.size)
		status.value = if (busy) st.copy(rssi = lastGoodRssi) else st
	}

	override fun onDevice(name: String, address: String, rssi: Int) {
		val d = Device(name, address, rssi)
		val i = devices.indexOfFirst { it.address == address }
		if (i >= 0) devices[i] = d else devices.add(d)
	}

	override fun onState(state: String) {
		log.conn(state)
		when {
			state == "ready" && conn.value != Conn.CONNECTING -> {}   // late: the link changed meanwhile
			state == "ready" -> {
				retry = 0; conn.value = Conn.READY; detail.value = "Connected"
				RadioService.awake(context, true)
				readySince = System.currentTimeMillis(); loginStartedAt = 0L; login()
			}
			state.startsWith("disconnected") -> {
				cancelBeacon("Lost the radio · beacon result unknown")
				memories.reset()
				conn.value = Conn.IDLE; status.value = null; loginStartedAt = 0L; noAnswer.value = false; rssiDiag.value = null
				RadioService.awake(context, false)
				if (wantConnected && !demo.value) {
					val d = backoff[minOf(retry, backoff.size - 1)]
					retry++
					detail.value = "Lost the radio, retrying in ${d / 1000}s"
					link.disconnect()        // close the dead GATT before reconnecting
					main.postDelayed(reconnect, d)
				} else {
					detail.value = "Disconnected"
				}
			}
			state.startsWith("connect") -> detail.value = "Connecting…"
			else -> detail.value = state
		}
		RadioService.update(context)
	}

	override fun onData(data: ByteArray) = kiss.feed(data)

	/** App is going away for good: stop polling, reconnecting, beaconing and GPS. */
	fun close() {
		cancelBeacon("Disconnected · beacon result unknown")
		main.removeCallbacks(poller)
		main.removeCallbacks(reconnect)
		wantConnected = false
		link.stopScan()
		link.disconnect()
		gps.stop()
		RadioService.stop(context)
		log.flush()
		conn.value = Conn.IDLE
		synchronized(Companion) { if (instance === this) instance = null }
	}

	// ---- demo mode: animated fake radio for showing the UI without one

	private var t = 0.0
	private var demoChan = 0
	private val demoChans = listOf(
		Triple("APRS 144.39", 14439000L, 14439000L), Triple("*Smplx-2m-01", 14652000L, 14652000L),
		Triple("K7NWS TigerMtnW", 14682000L, 14622000L), Triple("TBU-Washington2", 44262500L, 44762500L),
	)
	private val demoCalls = listOf("KJ7T-9", "W7DK", "KB7UVC", "AI7TX-2", "KD7UBJ-1", "AC7VA-9", "WA7LAW")

	fun setDemo(on: Boolean) {
		cancelBeacon("Mode changed · beacon result unknown")
		demo.value = on
		heard.clear()
		stations.clear()
		if (on) {
			conn.value = Conn.UNLOCKED; detail.value = "Demo radio"
			me.value = Location("demo").apply { latitude = 47.6205; longitude = -122.3493 }   // demo: Space Needle
		} else disconnect()
	}

	private fun demoKey(code: Int) {
		when (code) {
			0x0F, 0x11 -> demoChan = (demoChan + 1) % demoChans.size
			0x10, 0x12 -> demoChan = (demoChan + demoChans.size - 1) % demoChans.size
		}
	}

	private fun demoTick() {
		t += 0.2
		val c = demoChans[demoChan]
		val busy = sin(t / 3) > 0.3
		val tx = sin(t / 7) > 0.92
		status.value = RadioStatus(
			c.second, c.third, 14652000L, 14652000L, false, true, tx, busy && !tx,
			if (busy) 70 + (10 * sin(t * 2)).toInt() + Random.nextInt(4) else 42 + Random.nextInt(3), true,
			c.first, "*Smplx-2m-01",
		)
		if (Random.nextInt(40) == 0) {
			val call = demoCalls.random()
			val sym = listOf('>', '-', '#', 'k', '[', 'y').random()
			val lat = 47.6205 + (Random.nextDouble() - 0.5) * 0.25
			val lon = -122.3493 + (Random.nextDouble() - 0.5) * 0.35
			addHeard("$call>APDR17,JUPITR*,WIDE2:!${Aprs.latStr(lat)}/${Aprs.lonStr(lon)}${sym}demo station")
		}
	}
}
