package io.github.jzadl.betterglasses.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import io.github.jzadl.betterglasses.BetterGlassesApp
import io.github.jzadl.betterglasses.MainActivity
import io.github.jzadl.betterglasses.R
import io.github.jzadl.betterglasses.domain.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class GlassesConnectionService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collector: Job? = null
    private lateinit var container: io.github.jzadl.betterglasses.AppContainer

    override fun onCreate() {
        super.onCreate()
        container = (application as BetterGlassesApp).container
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground(buildNotification("Connecting…"))
        observeState()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        collector?.cancel()
        serviceScope.cancel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        super.onDestroy()
    }

    private fun observeState() {
        collector?.cancel()
        collector = serviceScope.launch {
            combine(
                container.glasses.connection,
                container.glasses.snapshot,
            ) { connection, snapshot -> connection to snapshot }
                .collect { (connection, snapshot) ->
                    val text = when (connection) {
                        is ConnectionState.Ready -> {
                            val name = connection.name ?: "Glasses"
                            val battery = snapshot.batteryPercent?.let { " · $it%" }.orEmpty()
                            "$name connected$battery"
                        }

                        ConnectionState.Connecting -> "Connecting to the glasses…"
                        ConnectionState.Discovering -> "Reading device details…"
                        ConnectionState.Reconnecting -> "Reconnecting…"
                        is ConnectionState.Failed -> connection.error.userMessage
                        ConnectionState.Disconnected -> "Disconnected"
                    }
                    notificationManager().notify(NOTIFICATION_ID, buildNotification(text))
                }
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_glasses)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = notificationManager()
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_connection),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps the Bluetooth link to the glasses alive."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(NotificationManager::class.java)

    companion object {
        private const val CHANNEL_ID = "glasses_connection"
        private const val NOTIFICATION_ID = 4102
        const val ACTION_STOP = "io.github.jzadl.betterglasses.action.STOP"

        fun start(context: Context) {
            val intent = Intent(context, GlassesConnectionService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, GlassesConnectionService::class.java).setAction(ACTION_STOP),
            )
        }
    }
}
