package com.ni7o.d878

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager

/**
 * Keeps the process alive and running while the radio link is wanted, so it works with the screen
 * off or another app in front. Without it Android caches and then freezes the process: BLE
 * notifications queue up and land in one burst on thaw (every packet gets the same timestamp),
 * the beacon timer stops, and a long backlog can be dropped.
 *
 * Holds a partial wake lock only while the link is up ([awake]): the 1 s status poll and the beacon
 * timer are main-thread Handler posts, which stop when the CPU suspends. While reconnecting (radio off
 * or out of range) the CPU may sleep, so retries just run late instead of draining the battery.
 * The service runs between Connect and Disconnect (or the notification's Disconnect).
 */
class RadioService : Service() {
	companion object {
		private const val CHANNEL = "link"
		private const val ID = 1
		private const val ACTION_STOP = "com.ni7o.d878.STOP"

		fun start(ctx: Context) {
			ctx.startForegroundService(Intent(ctx, RadioService::class.java))
		}

		/** Refresh the notification text, if the service is running (no-op otherwise). */
		fun update(ctx: Context) {
			if (running) ctx.getSystemService(NotificationManager::class.java).notify(ID, notification(ctx))
		}

		fun stop(ctx: Context) {
			ctx.stopService(Intent(ctx, RadioService::class.java))
		}

		@Volatile private var running = false
		private var wake: PowerManager.WakeLock? = null

		/** Keep the CPU awake (link up) or let it sleep (idle/reconnecting). Main thread. */
		fun awake(ctx: Context, on: Boolean) {
			val w = wake ?: ctx.applicationContext.getSystemService(PowerManager::class.java)
				.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "d878:link").apply { setReferenceCounted(false) }
				.also { wake = it }
			if (on && running && !w.isHeld) w.acquire()
			if (!on && w.isHeld) w.release()
		}

		fun notification(ctx: Context): Notification {
			val app = AppState.get(ctx)
			val open = PendingIntent.getActivity(ctx, 0,
				Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
			val stop = PendingIntent.getService(ctx, 1,
				Intent(ctx, RadioService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
			val beacon = app.beaconMin.value.let { if (it > 0) " · beacon every $it min" else "" }
			return Notification.Builder(ctx, CHANNEL)
				.setSmallIcon(R.drawable.ic_launcher_monochrome)
				.setContentTitle(app.detail.value)
				.setContentText("${app.stations.size} stations heard$beacon")
				.setContentIntent(open)
				.setOngoing(true)
				.setOnlyAlertOnce(true)
				.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
				.addAction(Notification.Action.Builder(null, "Disconnect", stop).build())
				.build()
		}
	}

	override fun onBind(intent: Intent?): IBinder? = null

	override fun onCreate() {
		super.onCreate()
		running = true
		getSystemService(NotificationManager::class.java).createNotificationChannel(
			NotificationChannel(CHANNEL, "Radio link", NotificationManager.IMPORTANCE_LOW).apply {
				description = "Shown while D878 Remote stays connected to the radio"
				setShowBadge(false)
			},
		)
	}

	override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
		if (intent?.action == ACTION_STOP) {
			AppState.get(this).disconnect()      // stops this service too
			return START_NOT_STICKY
		}
		// Location only if granted: asking for a type without its permission throws.
		var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
		if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
			checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
			type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
		try {
			startForeground(ID, notification(this), type)
			val c = AppState.get(this).conn.value          // the link may have come up before we did
			awake(this, c == AppState.Conn.READY || c == AppState.Conn.UNLOCKED)
		} catch (e: Exception) {
			// e.g. started while the app was in the background: no link keeper, but don't crash the app
			android.util.Log.w("RadioService", "startForeground failed", e)
			stopSelf()
		}
		// Not sticky: after a crash/kill, a restart with no activity has no one to ask for permissions.
		return START_NOT_STICKY
	}

	override fun onDestroy() {
		running = false
		awake(this, false)
		super.onDestroy()
	}
}
