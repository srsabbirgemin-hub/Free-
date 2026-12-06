package com.example.network

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import com.example.data.repository.VideoRepository
import com.example.security.SecurityManager
import com.example.server.ConnectedClientTracker
import com.example.server.ConnectedDeviceInfo
import com.example.server.LocalVideoHttpServer
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class OfflineNetworkController(
  private val context: Context,
  private val repository: VideoRepository,
  private val securityManager: SecurityManager,
  private val clientTracker: ConnectedClientTracker,
  private val onNewDeviceAlert: (ConnectedDeviceInfo, String) -> Unit,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val wifiManager =
    context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
  private val p2pManager =
    context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager

  private var hotspotBridge: java.io.Closeable? = null
  private var p2pChannel: WifiP2pManager.Channel? = null
  private var p2pReceiver: BroadcastReceiver? = null
  private var folderSyncJob: Job? = null
  private val mdnsResponder = LocalMdnsResponder(context)
  private val dnsResponder = LocalDnsResponder()

  private val _state =
    MutableStateFlow(
      NetworkUiState(
        mode =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) NetworkMode.LOCAL_ONLY_HOTSPOT
          else NetworkMode.OPEN_PORTABLE_HOTSPOT
      )
    )
  val state: StateFlow<NetworkUiState> = _state.asStateFlow()

  init {
    scope.launch {
      securityManager.settingsFlow.collect { settings ->
        val clean = settings.customHostName
        val changed = _state.value.customHostLabel != clean
        _state.update { current ->
          val updatedSsid =
            if (
              current.status == NetworkStatus.LIVE &&
                current.mode == NetworkMode.OPEN_PORTABLE_HOTSPOT
            ) {
              settings.hotspotSsid
            } else {
              current.ssid
            }
          current.copy(
            customHostLabel = clean,
            ssid = updatedSsid,
            isOpenHotspot =
              if (current.mode == NetworkMode.OPEN_PORTABLE_HOTSPOT) {
                settings.hotspotOpenNoPassword
              } else {
                current.isOpenHotspot
              },
          )
        }
        if (changed && _state.value.status == NetworkStatus.LIVE) {
          mdnsResponder.updateHostLabel(clean) { mdnsOk ->
            _state.update { s -> s.copy(mdnsActive = mdnsOk) }
          }
          dnsResponder.updateHostLabel(clean)
        }
      }
    }
  }

  private val httpServer =
    LocalVideoHttpServer(
      context = context,
      repository = repository,
      securityManager = securityManager,
      clientTracker = clientTracker,
      onNewClientConnected = { info ->
        val url = _state.value.primaryUrl ?: "http://192.168.43.1:${_state.value.port}"
        onNewDeviceAlert(info, url)
      },
    )

  fun updateCustomHostLabel(newLabel: String) {
    val clean = SecurityManager.sanitizeHostLabel(newLabel).ifBlank { "srs" }
    _state.update { it.copy(customHostLabel = clean) }
    if (_state.value.status == NetworkStatus.LIVE) {
      mdnsResponder.updateHostLabel(clean) { mdnsOk ->
        _state.update { s -> s.copy(mdnsActive = mdnsOk) }
      }
      dnsResponder.updateHostLabel(clean)
    }
  }

  fun setPreferredMode(mode: NetworkMode) {
    if (_state.value.status == NetworkStatus.OFFLINE || _state.value.status == NetworkStatus.ERROR) {
      _state.update {
        it.copy(
          mode = mode,
          errorMessage = null,
          fallbackMode = null,
          needsHotspotSettingsAction = false,
        )
      }
    }
  }

  fun startNetwork(mode: NetworkMode = _state.value.mode, port: Int = 8080) {
    if (_state.value.status == NetworkStatus.LIVE || _state.value.status == NetworkStatus.STARTING) {
      return
    }
    clientTracker.clear()
    _state.update { current ->
      NetworkUiState(
        mode = mode,
        status = NetworkStatus.STARTING,
        port = port,
        customHostLabel = current.customHostLabel,
      )
    }

    when (mode) {
      NetworkMode.OPEN_PORTABLE_HOTSPOT -> startOpenPortableHotspot(port)
      NetworkMode.LOCAL_ONLY_HOTSPOT -> startLocalOnlyHotspot(port)
      NetworkMode.WIFI_DIRECT -> startWifiDirectGroup(port)
      NetworkMode.EXISTING_WIFI_LAN -> startExistingWifiLan(port)
    }
  }

  fun stopNetwork() {
    folderSyncJob?.cancel()
    folderSyncJob = null
    dnsResponder.stop()
    mdnsResponder.stop()
    httpServer.stop()
    runCatching { hotspotBridge?.close() }
    hotspotBridge = null
    stopWifiDirect()
    clientTracker.clear()
    _state.update { current ->
      NetworkUiState(
        mode = current.mode,
        status = NetworkStatus.OFFLINE,
        port = current.port,
        customHostLabel = current.customHostLabel,
      )
    }
  }

  private fun ensureAutoFolderSyncLoop() {
    if (folderSyncJob?.isActive == true) return
    folderSyncJob =
      scope.launch(Dispatchers.IO) {
        while (isActive && _state.value.status == NetworkStatus.LIVE) {
          val settings = securityManager.settingsFlow.first()
          if (
            settings.autoSyncFolder &&
              (!settings.syncFolderUri.isNullOrBlank() || settings.syncFolderPath.isNotBlank())
          ) {
            runCatching { repository.syncConfiguredFolder() }
          }
          delay(15_000L)
        }
      }
  }

  private fun startLocalOnlyHotspot(port: Int) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
      _state.update {
        it.copy(
          status = NetworkStatus.ERROR,
          needsHotspotSettingsAction = true,
          errorMessage =
            "App-managed Local-Only Hotspot requires Android 8.0+. On Android 5–7, use Open Hotspot (No Password) or Wi-Fi Direct Group.",
          fallbackMode = NetworkMode.OPEN_PORTABLE_HOTSPOT,
        )
      }
      return
    }
    val wm = wifiManager
    if (wm == null) {
      _state.update {
        it.copy(
          status = NetworkStatus.ERROR,
          errorMessage = "Wi-Fi hardware is unavailable on this device.",
          fallbackMode = NetworkMode.EXISTING_WIFI_LAN,
        )
      }
      return
    }
    try {
      val bridge = LocalOnlyHotspotBridge(wm)
      hotspotBridge = bridge
      bridge.start(
        onStarted = { ssid, pass ->
          scope.launch {
            if (_state.value.status == NetworkStatus.OFFLINE) return@launch
            val customHost = securityManager.settingsFlow.first().customHostName
            val boundPort = httpServer.start(port)
            val ip = resolveBestLocalIp(preferAp = true)
            mdnsResponder.start(ip, boundPort, customHost) { mdnsOk ->
              _state.update { s -> s.copy(mdnsActive = mdnsOk) }
            }
            dnsResponder.start(ip, customHost) { dnsStatus ->
              _state.update { s -> s.copy(dnsStatus = dnsStatus) }
            }
            _state.update {
              it.copy(
                status = NetworkStatus.LIVE,
                ssid = ssid,
                passphrase = pass,
                ipAddress = ip,
                port = boundPort,
                customHostLabel = customHost,
                errorMessage = null,
                fallbackMode = null,
              )
            }
            ensureAutoFolderSyncLoop()
          }
        },
        onStopped = {
          if (_state.value.status == NetworkStatus.LIVE) {
            stopNetwork()
          }
        },
        onFailed = { message ->
          _state.update {
            it.copy(
              status = NetworkStatus.ERROR,
              errorMessage = message,
              fallbackMode = NetworkMode.WIFI_DIRECT,
            )
          }
        },
      )
    } catch (se: SecurityException) {
      _state.update {
        it.copy(
          status = NetworkStatus.ERROR,
          errorMessage = "Missing Nearby Wi-Fi / Location permission (${se.message}).",
          fallbackMode = NetworkMode.EXISTING_WIFI_LAN,
        )
      }
    } catch (e: Exception) {
      _state.update {
        it.copy(
          status = NetworkStatus.ERROR,
          errorMessage = e.message ?: "Local-Only Hotspot unavailable on this device.",
          fallbackMode = NetworkMode.WIFI_DIRECT,
        )
      }
    }
  }

  @RequiresApi(Build.VERSION_CODES.O)
  private class LocalOnlyHotspotBridge(private val wifiManager: WifiManager) : java.io.Closeable {
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    @SuppressLint("MissingPermission")
    fun start(
      onStarted: (String?, String?) -> Unit,
      onStopped: () -> Unit,
      onFailed: (String) -> Unit,
    ) {
      wifiManager.startLocalOnlyHotspot(
        object : WifiManager.LocalOnlyHotspotCallback() {
          override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
            reservation = res
            val (ssid, pass) = extractHotspotCredentials(res)
            onStarted(ssid, pass)
          }

          override fun onStopped() {
            onStopped()
          }

          override fun onFailed(reason: Int) {
            val message =
              when (reason) {
                ERROR_INCOMPATIBLE_MODE ->
                  "Portable Hotspot or Wi-Fi Direct is already active. Turn it off or switch to Open Hotspot / Wi-Fi Direct."
                ERROR_NO_CHANNEL ->
                  "No Wi-Fi channel available right now. Try Wi-Fi Direct or Open Hotspot."
                ERROR_TETHERING_DISALLOWED ->
                  "Device policy restricts Local-Only Hotspot. Try Wi-Fi Direct Group instead."
                else -> "Could not start Local-Only Hotspot (code $reason)."
              }
            onFailed(message)
          }
        },
        Handler(Looper.getMainLooper()),
      )
    }

    @Suppress("DEPRECATION")
    private fun extractHotspotCredentials(
      reservation: WifiManager.LocalOnlyHotspotReservation
    ): Pair<String?, String?> {
      return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val cfg = reservation.softApConfiguration
        val ssid =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cfg.wifiSsid?.toString()?.removeSurrounding("\"")
          } else {
            cfg.ssid
          }
        ssid to cfg.passphrase
      } else {
        val cfg = reservation.wifiConfiguration
        cfg?.SSID?.removeSurrounding("\"") to cfg?.preSharedKey
      }
    }

    override fun close() {
      reservation?.close()
      reservation = null
    }
  }

  @SuppressLint("MissingPermission")
  private fun startWifiDirectGroup(port: Int) {
    val manager = p2pManager
    if (manager == null) {
      _state.update {
        it.copy(
          status = NetworkStatus.ERROR,
          errorMessage = "Wi-Fi Direct hardware is unavailable on this device.",
          fallbackMode = NetworkMode.EXISTING_WIFI_LAN,
        )
      }
      return
    }
    try {
      val channel = manager.initialize(context, Looper.getMainLooper(), null)
      p2pChannel = channel
      registerP2pReceiver(manager, channel)

      manager.createGroup(
        channel,
        object : WifiP2pManager.ActionListener {
          override fun onSuccess() {
            scope.launch {
              val boundPort = httpServer.start(port)
              delay(450)
              requestP2pGroupInfo(manager, channel, boundPort)
            }
          }

          override fun onFailure(reason: Int) {
            stopWifiDirect()
            _state.update {
              it.copy(
                status = NetworkStatus.ERROR,
                errorMessage =
                  "Wi-Fi Direct failed (code $reason). Ensure Wi-Fi is turned ON and try again.",
                fallbackMode = NetworkMode.EXISTING_WIFI_LAN,
              )
            }
          }
        },
      )
    } catch (se: SecurityException) {
      _state.update {
        it.copy(
          status = NetworkStatus.ERROR,
          errorMessage = "Permission required for Wi-Fi Direct: ${se.message}",
          fallbackMode = NetworkMode.EXISTING_WIFI_LAN,
        )
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun requestP2pGroupInfo(
    manager: WifiP2pManager,
    channel: WifiP2pManager.Channel,
    boundPort: Int,
  ) {
    manager.requestGroupInfo(channel) { group: WifiP2pGroup? ->
      scope.launch {
        val customHost = securityManager.settingsFlow.first().customHostName
        val ip = resolveBestLocalIp(preferP2p = true)
        mdnsResponder.start(ip, boundPort, customHost) { mdnsOk ->
          _state.update { s -> s.copy(mdnsActive = mdnsOk) }
        }
        dnsResponder.start(ip, customHost) { dnsStatus ->
          _state.update { s -> s.copy(dnsStatus = dnsStatus) }
        }
        val clients = group?.clientList ?: emptyList()
        clients.forEach { dev: WifiP2pDevice ->
          val pseudoIp = "p2p-${dev.deviceAddress}"
          val newlyJoined = clientTracker.recordActivity(pseudoIp, dev.deviceName, "Wi-Fi Direct")
          if (newlyJoined != null) {
            onNewDeviceAlert(newlyJoined, "http://$ip:$boundPort")
          }
        }
        _state.update {
          it.copy(
            status = NetworkStatus.LIVE,
            ssid = group?.networkName ?: "DIRECT-StreamBox",
            passphrase = group?.passphrase,
            ipAddress = ip,
            port = boundPort,
            customHostLabel = customHost,
            wifiDirectPeerCount = clients.size,
            errorMessage = null,
            fallbackMode = null,
          )
        }
        ensureAutoFolderSyncLoop()
      }
    }
  }

  private fun registerP2pReceiver(manager: WifiP2pManager, channel: WifiP2pManager.Channel) {
    val receiver =
      object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
          if (intent?.action == WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION) {
            val p2pInfo =
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(
                  WifiP2pManager.EXTRA_WIFI_P2P_INFO,
                  WifiP2pInfo::class.java,
                )
              } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO)
              }
            if (p2pInfo?.groupFormed == true && _state.value.status != NetworkStatus.OFFLINE) {
              requestP2pGroupInfo(manager, channel, httpServer.boundPort)
            }
          }
        }
      }
    p2pReceiver = receiver
    val filter = IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    } else {
      context.registerReceiver(receiver, filter)
    }
  }

  @SuppressLint("MissingPermission")
  private fun stopWifiDirect() {
    p2pReceiver?.let { runCatching { context.unregisterReceiver(it) } }
    p2pReceiver = null
    val channel = p2pChannel
    val manager = p2pManager
    if (manager != null && channel != null) {
      runCatching { manager.removeGroup(channel, null) }
    }
    p2pChannel = null
  }

  private fun startOpenPortableHotspot(port: Int) {
    scope.launch(Dispatchers.IO) {
      val settings = securityManager.settingsFlow.first()
      val apIp = findHotspotApIpv4Address()
      if (apIp == null) {
        _state.update {
          it.copy(
            status = NetworkStatus.ERROR,
            needsHotspotSettingsAction = true,
            errorMessage =
              "Open Hotspot is OFF. Tap 'Open Hotspot Settings', set Wi-Fi Name to \"${settings.hotspotSsid}\" & Security = None (No Password), turn Hotspot ON, then tap Start Network.",
            fallbackMode = NetworkMode.LOCAL_ONLY_HOTSPOT,
          )
        }
        return@launch
      }
      val customHost = settings.customHostName
      val boundPort = httpServer.start(port)
      mdnsResponder.start(apIp, boundPort, customHost) { mdnsOk ->
        _state.update { s -> s.copy(mdnsActive = mdnsOk) }
      }
      dnsResponder.start(apIp, customHost) { dnsStatus ->
        _state.update { s -> s.copy(dnsStatus = dnsStatus) }
      }
      _state.update {
        it.copy(
          status = NetworkStatus.LIVE,
          ssid = settings.hotspotSsid,
          passphrase = null,
          isOpenHotspot = true,
          needsHotspotSettingsAction = false,
          ipAddress = apIp,
          port = boundPort,
          customHostLabel = customHost,
          errorMessage = null,
          fallbackMode = null,
        )
      }
      ensureAutoFolderSyncLoop()
    }
  }

  private fun findHotspotApIpv4Address(): String? {
    val candidates = mutableListOf<Pair<String, String>>()
    runCatching {
      val interfaces = NetworkInterface.getNetworkInterfaces()
      while (interfaces.hasMoreElements()) {
        val ni = interfaces.nextElement()
        if (!ni.isUp || ni.isLoopback) continue
        val name = ni.name.lowercase()
        val addrs = ni.inetAddresses
        while (addrs.hasMoreElements()) {
          val addr = addrs.nextElement()
          if (addr is Inet4Address && !addr.isLoopbackAddress) {
            val host = addr.hostAddress ?: continue
            if (isPrivateLanIp(host)) {
              candidates.add(name to host)
            }
          }
        }
      }
    }
    // Prefer dedicated AP / softap / tether interfaces or standard gateway .1 hotspot IPs
    candidates.firstOrNull {
      it.first.startsWith("ap") ||
        it.first.contains("softap") ||
        it.first.contains("swlan") ||
        it.first.contains("tether") ||
        it.first == "wlan1" ||
        it.first == "wlan2"
    }?.let { return it.second }
    candidates.firstOrNull { it.first.startsWith("wlan") && it.second.endsWith(".1") }?.let {
      return it.second
    }
    return null
  }

  private fun startExistingWifiLan(port: Int) {
    scope.launch(Dispatchers.IO) {
      val ip = findLanIpv4Address(preferAp = false, preferP2p = false)
      if (ip == null) {
        _state.update {
          it.copy(
            status = NetworkStatus.ERROR,
            errorMessage =
              "No active Wi-Fi or Hotspot IP found. Connect to a Wi-Fi network, turn on Portable Hotspot, or use Local-Only Hotspot.",
            fallbackMode = NetworkMode.LOCAL_ONLY_HOTSPOT,
          )
        }
        return@launch
      }
      val customHost = securityManager.settingsFlow.first().customHostName
      val boundPort = httpServer.start(port)
      mdnsResponder.start(ip, boundPort, customHost) { mdnsOk ->
        _state.update { s -> s.copy(mdnsActive = mdnsOk) }
      }
      dnsResponder.start(ip, customHost) { dnsStatus ->
        _state.update { s -> s.copy(dnsStatus = dnsStatus) }
      }
      _state.update {
        it.copy(
          status = NetworkStatus.LIVE,
          ssid = "Current Wi-Fi / Hotspot",
          passphrase = null,
          isOpenHotspot = false,
          needsHotspotSettingsAction = false,
          ipAddress = ip,
          port = boundPort,
          customHostLabel = customHost,
          errorMessage = null,
          fallbackMode = null,
        )
      }
      ensureAutoFolderSyncLoop()
    }
  }

  private suspend fun resolveBestLocalIp(
    preferAp: Boolean = false,
    preferP2p: Boolean = false,
  ): String {
    repeat(6) {
      val found = findLanIpv4Address(preferAp = preferAp, preferP2p = preferP2p)
      if (found != null) return found
      delay(250)
    }
    return if (preferP2p) "192.168.49.1" else "192.168.43.1"
  }

  private fun findLanIpv4Address(preferAp: Boolean, preferP2p: Boolean): String? {
    val candidates = mutableListOf<Pair<String, String>>()
    runCatching {
      val interfaces = NetworkInterface.getNetworkInterfaces()
      while (interfaces.hasMoreElements()) {
        val ni = interfaces.nextElement()
        if (!ni.isUp || ni.isLoopback) continue
        val name = ni.name.lowercase()
        val addrs = ni.inetAddresses
        while (addrs.hasMoreElements()) {
          val addr = addrs.nextElement()
          if (addr is Inet4Address && !addr.isLoopbackAddress) {
            val host = addr.hostAddress ?: continue
            if (isPrivateLanIp(host)) {
              candidates.add(name to host)
            }
          }
        }
      }
    }.onFailure { Log.w(TAG, "Interface scan error: ${it.message}") }

    if (candidates.isEmpty()) return null
    if (preferP2p) {
      candidates.firstOrNull { it.first.contains("p2p") }?.let { return it.second }
    }
    if (preferAp) {
      candidates.firstOrNull {
        it.first.contains("ap") || it.first.contains("swlan") || it.first.contains("wlan")
      }?.let { return it.second }
    }
    candidates.firstOrNull { it.first.startsWith("wlan") }?.let { return it.second }
    return candidates.first().second
  }

  private fun isPrivateLanIp(ip: String): Boolean {
    if (ip.startsWith("192.168.") || ip.startsWith("10.")) return true
    if (ip.startsWith("172.")) {
      val second = ip.split('.').getOrNull(1)?.toIntOrNull() ?: return false
      return second in 16..31
    }
    return false
  }

  companion object {
    private const val TAG = "OfflineNetworkCtrl"
  }
}
