package com.ni7o.d878

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock

/**
 * Phone position from LocationManager (GPS + network), no Play services. Permission is the caller's job.
 * Only reports fixes worth beaconing: a last-known fix only if it's fresh, and a new fix only if it is
 * newer than the current one, or about as new and more accurate (a stale network fix must never
 * replace a recent GPS one).
 */
class Gps(context: Context, private val onFix: (Location) -> Unit) : LocationListener {
	companion object {
		private const val FRESH_MS = 120_000L

		/** How old a fix is, by the monotonic clock (immune to wall-clock changes). */
		fun ageMs(l: Location): Long = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
	}

	private val lm = context.getSystemService(LocationManager::class.java)
	private var running = false
	private var best: Location? = null

	private fun offer(l: Location) {
		val b = best
		val newer = b == null || l.elapsedRealtimeNanos > b.elapsedRealtimeNanos + 10_000_000_000L
		val sameTimeBetter = b != null && l.elapsedRealtimeNanos >= b.elapsedRealtimeNanos - 10_000_000_000L &&
			l.hasAccuracy() && (!b.hasAccuracy() || l.accuracy < b.accuracy)
		if (newer || sameTimeBetter) {
			best = l
			onFix(l)
		}
	}

	@SuppressLint("MissingPermission")
	fun start() {
		if (running) return
		running = true
		for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
			if (!lm.allProviders.contains(p)) continue
			lm.getLastKnownLocation(p)?.let { if (ageMs(it) < FRESH_MS) offer(it) }
			// registered even if the provider is off right now: fixes start when the user turns Location on
			// time-based (0 m): a phone sitting still must keep getting fresh fixes, or beacons go stale
			lm.requestLocationUpdates(p, 5_000L, 0f, this, Looper.getMainLooper())
		}
	}

	/** One fresh fix on demand (GPS, else network); `done(null)` if neither gives one within ~30 s. */
	@SuppressLint("MissingPermission")
	fun freshFix(done: (Location?) -> Unit) {
		val main = android.os.Handler(Looper.getMainLooper())
		val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
			.filter { lm.allProviders.contains(it) && lm.isProviderEnabled(it) }
		if (providers.isEmpty()) { done(null); return }
		var answered = false
		val signal = android.os.CancellationSignal()
		val timeout = Runnable { if (!answered) { answered = true; signal.cancel(); done(null) } }
		main.postDelayed(timeout, 30_000)
		for (p in providers) {
			lm.getCurrentLocation(p, signal, { main.post(it) }) { l ->
				if (l != null && !answered) {
					answered = true
					main.removeCallbacks(timeout)
					offer(l)
					done(l)
				}
			}
		}
	}

	fun stop() {
		if (!running) return
		running = false
		lm.removeUpdates(this)
	}

	override fun onLocationChanged(location: Location) = offer(location)
	override fun onProviderEnabled(provider: String) {}
	override fun onProviderDisabled(provider: String) {}
}
