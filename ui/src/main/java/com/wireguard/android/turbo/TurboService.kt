/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.turbo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.activity.TurboActivity
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.android.backend.TurboFirewall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * WG Turbo monitor: while armed, watches the foreground app once per
 * second (UsageStats). When a chosen game comes to the front it brings
 * the chosen tunnel up in Turbo mode (VPN captures everything, the
 * native filtering TUN only lets the game's flows through). When the
 * game leaves, after a short grace period it restores the previous
 * state automatically.
 *
 * Honest limits: detection/transition takes about 1-2 seconds, and if
 * Android force-kills WG Turbo there is no system lockdown, so other
 * apps can regain Internet. That is documented for Saw; Turbo is a
 * firewall inside the VPN, not Android's lockdown.
 */
class TurboService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var isolating = false
    private var busy = false
    private var gameGoneSince: Long = 0
    private var previousTunnelName: String? = null
    private var previousWasUp = false
    private var currentGame: String? = null

    private val tick = object : Runnable {
        override fun run() {
            checkForeground()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL, getString(R.string.turbo_title), NotificationManager.IMPORTANCE_LOW
        )
        channel.description = getString(R.string.turbo_channel_description)
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
        // Permanent (ongoing) notification while Turbo is armed: stable ID,
        // no duplicates, with a Desactivar action. Removed on disable.
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        handler.post(tick)
    }

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (_: Throwable) {
        pkg
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, TurboActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val disable = PendingIntent.getService(
            this, 1,
            Intent(this, TurboService::class.java).setAction(ACTION_DISABLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val tunnelName = TurboPrefs.tunnelName(this) ?: "—"
        val text = if (isolating) {
            val game = currentGame?.let { appLabel(it) } ?: getString(R.string.turbo_service_text)
            getString(R.string.turbo_service_isolating, game, tunnelName)
        } else {
            getString(
                R.string.turbo_service_waiting,
                TurboPrefs.packages(this).size, tunnelName
            )
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.turbo_title))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(
                Notification.Action.Builder(
                    null, getString(R.string.turbo_disable_action), disable
                ).build()
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun refreshNotification() {
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification())
        } catch (_: Throwable) {
        }
    }

    private fun disableTurbo() {
        TurboPrefs.setArmed(this, false)
        handler.removeCallbacks(tick)
        scope.launch {
            if (isolating) stopIsolation(restore = true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISABLE) {
            disableTurbo()
            return START_NOT_STICKY
        }
        refreshNotification()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        if (isolating) scope.launch { stopIsolation(restore = true) }
        super.onDestroy()
    }

    private fun foregroundPackage(): String? {
        val usm = getSystemService(UsageStatsManager::class.java) ?: return null
        val end = System.currentTimeMillis()
        val events = usm.queryEvents(end - 10_000, end)
        val event = UsageEvents.Event()
        var last: String? = null
        var lastTime = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED && event.timeStamp >= lastTime) {
                last = event.packageName
                lastTime = event.timeStamp
            }
        }
        if (last != null) return last
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, end - 60_000, end)
        return stats?.maxByOrNull { it.lastTimeUsed }?.packageName
    }

    private fun checkForeground() {
        if (busy) return
        if (!TurboPrefs.isArmed(this)) {
            if (isolating) scope.launch { stopIsolation(restore = true) }
            stopSelf()
            return
        }
        val games = TurboPrefs.packages(this)
        val foreground = foregroundPackage()
        val gameInFront = foreground != null && games.contains(foreground)
        if (gameInFront) {
            gameGoneSince = 0
            currentGame = foreground
            if (!isolating) scope.launch { startIsolation() }
        } else if (isolating) {
            if (gameGoneSince == 0L) gameGoneSince = System.currentTimeMillis()
            if (System.currentTimeMillis() - gameGoneSince >= GRACE_MS)
                scope.launch { stopIsolation(restore = true) }
        }
    }

    private suspend fun startIsolation() {
        if (busy || isolating) return
        val tunnelName = TurboPrefs.tunnelName(this) ?: return
        val games = TurboPrefs.packages(this)
        if (games.isEmpty()) return
        busy = true
        try {
            val tunnels = Application.getTunnelManager().getTunnels()
            val tunnel = tunnels[tunnelName] ?: return
            val uids = HashSet<Int>()
            for (pkg in games) {
                try {
                    uids += packageManager.getApplicationInfo(pkg, 0).uid
                } catch (_: Throwable) {
                }
            }
            if (uids.isEmpty()) return
            // Remember what was up so leaving the game restores it.
            val currentlyUp = tunnels.firstOrNull { it.state == Tunnel.State.UP }
            previousTunnelName = currentlyUp?.name
            previousWasUp = currentlyUp != null
            if (currentlyUp != null && currentlyUp.name != tunnelName)
                currentlyUp.setStateAsync(Tunnel.State.DOWN)
            if (tunnel.state == Tunnel.State.UP)
                tunnel.setStateAsync(Tunnel.State.DOWN)
            TurboFirewall.configure(this, uids)
            GoBackend.setTurboMode(true)
            tunnel.setStateAsync(Tunnel.State.UP)
            isolating = true
            refreshNotification()
        } catch (_: Throwable) {
            GoBackend.setTurboMode(false)
            TurboFirewall.clear()
            isolating = false
        } finally {
            busy = false
        }
    }

    private suspend fun stopIsolation(restore: Boolean) {
        if (busy) return
        busy = true
        try {
            val tunnelName = TurboPrefs.tunnelName(this)
            val tunnels = Application.getTunnelManager().getTunnels()
            val tunnel = tunnelName?.let { tunnels[it] }
            if (tunnel != null && tunnel.state == Tunnel.State.UP)
                tunnel.setStateAsync(Tunnel.State.DOWN)
            GoBackend.setTurboMode(false)
            TurboFirewall.clear()
            isolating = false
            gameGoneSince = 0
            if (restore && previousWasUp && previousTunnelName != null) {
                tunnels[previousTunnelName!!]?.setStateAsync(Tunnel.State.UP)
            }
            previousTunnelName = null
            previousWasUp = false
            currentGame = null
            refreshNotification()
        } catch (_: Throwable) {
            GoBackend.setTurboMode(false)
            TurboFirewall.clear()
            isolating = false
        } finally {
            busy = false
        }
    }

    companion object {
        const val ACTION_DISABLE = "com.gennis.wgturbo.action.TURBO_DISABLE"
        private const val CHANNEL = "wg_turbo"
        private const val NOTIFICATION_ID = 5201
        private const val GRACE_MS = 5_000L

        fun start(context: Context) {
            val intent = Intent(context, TurboService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                context.startForegroundService(intent)
            else
                context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TurboService::class.java))
        }
    }
}
