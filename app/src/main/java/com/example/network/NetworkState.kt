package com.example.network

enum class NetworkMode(val label: String, val subtitle: String) {
  OPEN_PORTABLE_HOTSPOT(
    label = "Open Hotspot (No Password)",
    subtitle = "Shares passwordless Open Wi-Fi using your custom Wi-Fi name so viewers auto-reconnect when Wi-Fi is ON",
  ),
  LOCAL_ONLY_HOTSPOT(
    label = "Local-Only Hotspot",
    subtitle = "Starts an app-managed offline Wi-Fi hotspot directly (system-assigned name & password)",
  ),
  WIFI_DIRECT(
    label = "Wi-Fi Direct Group",
    subtitle = "Creates a Wi-Fi Direct group (DIRECT-...) with password for client phones",
  ),
  EXISTING_WIFI_LAN(
    label = "Current Wi-Fi LAN",
    subtitle = "Shares over your currently connected offline Wi-Fi router",
  ),
}

enum class NetworkStatus {
  OFFLINE,
  STARTING,
  LIVE,
  ERROR,
}

data class NetworkUiState(
  val mode: NetworkMode = NetworkMode.LOCAL_ONLY_HOTSPOT,
  val status: NetworkStatus = NetworkStatus.OFFLINE,
  val ssid: String? = null,
  val passphrase: String? = null,
  val isOpenHotspot: Boolean = false,
  val needsHotspotSettingsAction: Boolean = false,
  val ipAddress: String? = null,
  val port: Int = 8080,
  val customHostLabel: String = "srs",
  val mdnsActive: Boolean = false,
  val dnsStatus: DnsResponderStatus = DnsResponderStatus(),
  val errorMessage: String? = null,
  val fallbackMode: NetworkMode? = null,
  val wifiDirectPeerCount: Int = 0,
) {
  val primaryUrl: String?
    get() = ipAddress?.let { "http://$it:$port" }

  val adminUrl: String?
    get() = primaryUrl?.let { "$it/admin.html" }

  val customSrsUrl: String
    get() = "http://$customHostLabel.srs"

  val customSrsAdminUrl: String
    get() = "http://$customHostLabel.srs/admin.html"

  val customSrsPortUrl: String
    get() = "http://$customHostLabel.srs:$port"

  val customSrsPortAdminUrl: String
    get() = "http://$customHostLabel.srs:$port/admin.html"

  val mdnsUrl: String?
    get() = if (status == NetworkStatus.LIVE) "http://$customHostLabel.local:$port" else null

  val mdnsAdminUrl: String?
    get() = mdnsUrl?.let { "$it/admin.html" }

  val wifiQrPayload: String?
    get() {
      if (ssid.isNullOrBlank()) return null
      return if (passphrase.isNullOrBlank()) {
        "WIFI:T:nopass;S:${escapeQr(ssid)};;"
      } else {
        "WIFI:T:WPA;S:${escapeQr(ssid)};P:${escapeQr(passphrase)};;"
      }
    }

  private fun escapeQr(value: String): String =
    value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:")
}
