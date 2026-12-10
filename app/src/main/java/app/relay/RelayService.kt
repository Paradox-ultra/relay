package app.relay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Runs while Relay is on. Watches the charger and keeps the carrier forwarding state in sync.
 */
class RelayService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val recheck = Runnable {
        Forwarding.reconcile(this)
        refresh()
    }

    private val power = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // Debounce: loose cables can flap connect/disconnect.
            handler.removeCallbacks(recheck)
            handler.postDelayed(recheck, 4000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Forwarding status", NotificationManager.IMPORTANCE_LOW)
        )
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, power, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Forwarding.anyEnabled(this)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // A refresh only updates the notification text; it must not re-send codes.
        if (intent?.action != ACTION_REFRESH) Forwarding.reconcile(this)
        refresh()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(recheck)
        runCatching { unregisterReceiver(power) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun refresh() {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification())
    }

    private fun notification(): Notification {
        val charging = Forwarding.isCharging(this)
        val sims = Sims.list(this)
        val on = Forwarding.allSims(this).filter { Prefs(this, it).enabled }
        val s = if (sims.size > 1 && on.size > 1) {
            // Several SIMs forwarding: one line per SIM.
            val lines = on.map { id ->
                val name = sims.firstOrNull { it.id == id }?.let { Sims.shortName(it) } ?: "SIM"
                val st = Forwarding.status(Prefs(this, id).snapshot(), charging)
                "$name: ${if (st.live) st.detail.substringAfter("→ ").let { "→ $it" } else st.title.lowercase()}"
            }
            Status("Forwarding on ${on.size} SIMs", lines.joinToString("  ·  "), true)
        } else {
            val id = on.firstOrNull() ?: Forwarding.currentSim(this)
            val st = Forwarding.status(Prefs(this, id).snapshot(), charging)
            val name = sims.takeIf { it.size > 1 }?.firstOrNull { it.id == id }?.let { Sims.shortName(it) }
            if (name != null) st.copy(title = "${st.title} · $name") else st
        }
        val stop = PendingIntent.getBroadcast(
            this, 1,
            Intent(this, StopReceiver::class.java).setAction(StopReceiver.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(s.title)
            .setContentText("${s.detail}  ·  Tap to turn off")
            .setContentIntent(stop)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat), "Open Relay", open).build())
            .setOngoing(true)
            .setShowWhen(false)
            .build()
    }

    companion object {
        private const val CHANNEL = "relay"
        private const val NOTIF_ID = 21

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, RelayService::class.java))
        }

        /** Updates the notification text if the service is already running. */
        fun refreshIfRunning(ctx: Context) {
            if (!Forwarding.anyEnabled(ctx)) return
            runCatching {
                ContextCompat.startForegroundService(
                    ctx, Intent(ctx, RelayService::class.java).setAction(ACTION_REFRESH),
                )
            }
        }

        private const val ACTION_REFRESH = "app.relay.action.REFRESH"

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, RelayService::class.java))
        }
    }
}
