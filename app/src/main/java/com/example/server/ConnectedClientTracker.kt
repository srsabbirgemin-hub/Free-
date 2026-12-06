package com.example.server

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ConnectedDeviceInfo(
  val ipAddress: String,
  val deviceLabel: String,
  val source: String,
  val firstSeenAt: Long,
  val lastSeenAt: Long,
  val requestCount: Int = 1,
  val bytesStreamed: Long = 0L,
  val isBlocked: Boolean = false,
)

data class ServerTrafficStats(
  val totalBytesServed: Long = 0L,
  val activeStreams: Int = 0,
  val totalRequests: Long = 0L,
)

class ConnectedClientTracker {
  private val devicesLock = Any()
  private val devices = LinkedHashMap<String, ConnectedDeviceInfo>()
  private val blockedIps = HashSet<String>()
  private val totalBytesServed = AtomicLong(0L)
  private val totalRequests = AtomicLong(0L)
  private val activeStreams = AtomicInteger(0)

  private val _devicesFlow = MutableStateFlow<List<ConnectedDeviceInfo>>(emptyList())
  val devicesFlow: StateFlow<List<ConnectedDeviceInfo>> = _devicesFlow.asStateFlow()

  private val _trafficFlow = MutableStateFlow(ServerTrafficStats())
  val trafficFlow: StateFlow<ServerTrafficStats> = _trafficFlow.asStateFlow()

  fun isBlocked(ipAddress: String): Boolean =
    synchronized(devicesLock) { blockedIps.contains(ipAddress) }

  fun setBlocked(ipAddress: String, blocked: Boolean) {
    synchronized(devicesLock) {
      if (blocked) blockedIps.add(ipAddress) else blockedIps.remove(ipAddress)
      devices[ipAddress]?.let { existing ->
        devices[ipAddress] = existing.copy(isBlocked = blocked)
      }
    }
    publishDevices()
  }

  /**
   * Records client activity and returns the newly created [ConnectedDeviceInfo] ONLY if this IP
   * has not been seen before in this network session.
   */
  fun recordActivity(ipAddress: String, userAgent: String?, source: String = "HTTP"): ConnectedDeviceInfo? {
    if (ipAddress.isBlank() || ipAddress == "127.0.0.1" || ipAddress == "::1") return null
    totalRequests.incrementAndGet()
    val now = System.currentTimeMillis()
    val label = parseDeviceLabel(userAgent, source)
    var newlyJoined: ConnectedDeviceInfo? = null

    synchronized(devicesLock) {
      val blocked = blockedIps.contains(ipAddress)
      val existing = devices[ipAddress]
      if (existing == null) {
        val created =
          ConnectedDeviceInfo(
            ipAddress = ipAddress,
            deviceLabel = label,
            source = source,
            firstSeenAt = now,
            lastSeenAt = now,
            requestCount = 1,
            bytesStreamed = 0L,
            isBlocked = blocked,
          )
        devices[ipAddress] = created
        newlyJoined = created
      } else {
        devices[ipAddress] =
          existing.copy(
            deviceLabel = if (label != "Browser Client") label else existing.deviceLabel,
            lastSeenAt = now,
            requestCount = existing.requestCount + 1,
            isBlocked = blocked,
          )
      }
    }
    publishDevices()
    publishTraffic()
    return newlyJoined
  }

  fun beginStream() {
    activeStreams.incrementAndGet()
    publishTraffic()
  }

  fun endStream() {
    while (true) {
      val current = activeStreams.get()
      val next = if (current > 0) current - 1 else 0
      if (activeStreams.compareAndSet(current, next)) break
    }
    publishTraffic()
  }

  fun recordBytesStreamed(ipAddress: String, bytes: Long) {
    if (bytes <= 0L) return
    totalBytesServed.addAndGet(bytes)
    if (ipAddress.isNotBlank()) {
      synchronized(devicesLock) {
        devices[ipAddress]?.let { existing ->
          devices[ipAddress] = existing.copy(bytesStreamed = existing.bytesStreamed + bytes)
        }
      }
    }
    publishTraffic()
    publishDevices()
  }

  fun clear() {
    synchronized(devicesLock) {
      devices.clear()
      blockedIps.clear()
    }
    totalBytesServed.set(0L)
    totalRequests.set(0L)
    activeStreams.set(0)
    _devicesFlow.value = emptyList()
    _trafficFlow.value = ServerTrafficStats()
  }

  private fun publishDevices() {
    val snapshot = synchronized(devicesLock) { devices.values.toList() }
    _devicesFlow.value = snapshot.sortedByDescending { it.lastSeenAt }
  }

  private fun publishTraffic() {
    _trafficFlow.value =
      ServerTrafficStats(
        totalBytesServed = totalBytesServed.get(),
        activeStreams = activeStreams.get(),
        totalRequests = totalRequests.get(),
      )
  }

  companion object {
    fun parseDeviceLabel(userAgent: String?, source: String): String {
      if (userAgent.isNullOrBlank()) return if (source == "Wi-Fi Direct") "Wi-Fi Direct Device" else "Browser Client"
      val ua = userAgent.lowercase()
      return when {
        ua.contains("iphone") -> "iPhone"
        ua.contains("ipad") -> "iPad"
        ua.contains("android") -> {
          val match = Regex("android [^;)]+;\\s*([^;)]+)").find(ua)
          val model = match?.groupValues?.getOrNull(1)?.trim()?.uppercase()
          if (!model.isNullOrBlank() && model.length <= 24) "Android ($model)" else "Android Phone"
        }
        ua.contains("windows") -> "Windows PC"
        ua.contains("macintosh") -> "Mac"
        ua.contains("linux") -> "Linux Device"
        else -> "Browser Client"
      }
    }
  }
}
