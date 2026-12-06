package com.example.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.net.toUri
import com.example.MainActivity
import com.example.R
import com.example.StreamBoxApplication
import com.example.server.ConnectedDeviceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class OfflineServerService : Service() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var wakeLock: PowerManager.WakeLock? = null
  private var wifiLock: WifiManager.WifiLock? = null

  private val app: StreamBoxApplication
    get() = application as StreamBoxApplication

  override fun onCreate() {
    super.onCreate()
    createNotificationChannels(this)
    acquireLocks()

    scope.launch {
      combine(app.networkController.state, app.clientTracker.devicesFlow) { net, devices ->
        net to devices.size
      }.collect { (net, deviceCount) ->
        if (net.status == NetworkStatus.LIVE || net.status == NetworkStatus.STARTING) {
          val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
          nm.notify(NOTIFICATION_SERVER_ID, buildServerNotification(net, deviceCount))
        }
      }
    }
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_STOP -> {
        app.networkController.stopNetwork()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        return START_NOT_STICKY
      }
      ACTION_START, null -> {
        val modeName = intent?.getStringExtra(EXTRA_MODE)
        val mode =
          runCatching { modeName?.let { NetworkMode.valueOf(it) } }.getOrNull()
            ?: app.networkController.state.value.mode
        val port = intent?.getIntExtra(EXTRA_PORT, 8080) ?: 8080

        val initialNotification =
          buildServerNotification(
            app.networkController.state.value.copy(status = NetworkStatus.STARTING, mode = mode),
            0,
          )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
          startForeground(
            NOTIFICATION_SERVER_ID,
            initialNotification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
          )
        } else {
          startForeground(NOTIFICATION_SERVER_ID, initialNotification)
        }
        app.networkController.startNetwork(mode, port)
      }
    }
    return START_STICKY
  }

  override fun onDestroy() {
    scope.cancel()
    releaseLocks()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun acquireLocks() {
    runCatching {
      val pm = getSystemService(POWER_SERVICE) as? PowerManager
      wakeLock =
        pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StreamBox::ServerWakeLock")?.apply {
          setReferenceCounted(false)
          acquire(6 * 60 * 60 * 1000L)
        }
      val wm = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
      @Suppress("DEPRECATION")
      val mode =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
          WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
      wifiLock =
        wm?.createWifiLock(mode, "StreamBox::WifiLock")?.apply {
          setReferenceCounted(false)
          acquire()
        }
    }
  }

  private fun releaseLocks() {
    runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
    runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
  }

  private fun buildServerNotification(state: NetworkUiState, deviceCount: Int): Notification {
    val openAppIntent =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        pendingIntentFlags(),
      )
    val stopIntent =
      PendingIntent.getService(
        this,
        1,
        Intent(this, OfflineServerService::class.java).apply { action = ACTION_STOP },
        pendingIntentFlags(),
      )

    val title =
      if (state.status == NetworkStatus.LIVE) {
        "StreamBox Live · ${state.primaryUrl ?: "Local Network"}"
      } else {
        "Starting ${state.mode.label}..."
      }
    val text =
      if (state.status == NetworkStatus.LIVE) {
        val ssidPart = state.ssid?.let { "Wi-Fi: $it · " } ?: ""
        "${ssidPart}$deviceCount connected"
      } else {
        "Preparing offline video server"
      }

    return NotificationCompat.Builder(this, CHANNEL_SERVER)
      .setSmallIcon(R.drawable.ic_stat_streambox)
      .setContentTitle(title)
      .setContentText(text)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setContentIntent(openAppIntent)
      .addAction(0, getString(R.string.action_stop_network), stopIntent)
      .build()
  }

  companion object {
    const val CHANNEL_SERVER = "streambox_server_channel"
    const val CHANNEL_DEVICES = "streambox_devices_channel"
    private const val NOTIFICATION_SERVER_ID = 1001
    private const val ACTION_START = "com.example.action.START_SERVER"
    private const val ACTION_STOP = "com.example.action.STOP_SERVER"
    private const val EXTRA_MODE = "extra_mode"
    private const val EXTRA_PORT = "extra_port"

    fun start(context: Context, mode: NetworkMode, port: Int = 8080) {
      val intent =
        Intent(context, OfflineServerService::class.java).apply {
          action = ACTION_START
          putExtra(EXTRA_MODE, mode.name)
          putExtra(EXTRA_PORT, port)
        }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
      } else {
        context.startService(intent)
      }
    }

    fun stop(context: Context) {
      val intent =
        Intent(context, OfflineServerService::class.java).apply { action = ACTION_STOP }
      runCatching { context.startService(intent) }.onFailure {
        runCatching { context.stopService(Intent(context, OfflineServerService::class.java)) }
      }
    }

    private fun pendingIntentFlags(): Int =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
      } else {
        PendingIntent.FLAG_UPDATE_CURRENT
      }

    fun createNotificationChannels(context: Context) {
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val serverChannel =
        NotificationChannel(
            CHANNEL_SERVER,
            context.getString(R.string.notif_channel_server_name),
            NotificationManager.IMPORTANCE_LOW,
          )
          .apply { description = context.getString(R.string.notif_channel_server_desc) }

      val deviceChannel =
        NotificationChannel(
            CHANNEL_DEVICES,
            context.getString(R.string.notif_channel_devices_name),
            NotificationManager.IMPORTANCE_HIGH,
          )
          .apply { description = context.getString(R.string.notif_channel_devices_desc) }

      nm.createNotificationChannel(serverChannel)
      nm.createNotificationChannel(deviceChannel)
    }

    fun postNewDeviceNotification(
      context: Context,
      device: ConnectedDeviceInfo,
      websiteUrl: String,
    ) {
      createNotificationChannels(context)
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val browserIntent =
        PendingIntent.getActivity(
          context,
          device.ipAddress.hashCode(),
          Intent(Intent.ACTION_VIEW, websiteUrl.toUri()),
          pendingIntentFlags(),
        )
      val appIntent =
        PendingIntent.getActivity(
          context,
          0,
          Intent(context, MainActivity::class.java),
          pendingIntentFlags(),
        )

      val notif =
        NotificationCompat.Builder(context, CHANNEL_DEVICES)
          .setSmallIcon(R.drawable.ic_stat_streambox)
          .setContentTitle("New Device Joined: ${device.deviceLabel}")
          .setContentText("IP ${device.ipAddress} · Portal: $websiteUrl")
          .setAutoCancel(true)
          .setContentIntent(appIntent)
          .addAction(0, context.getString(R.string.action_open_browser), browserIntent)
          .build()

      runCatching { nm.notify(2000 + (device.ipAddress.hashCode() and 0x0FFF), notif) }
    }
  }
}
