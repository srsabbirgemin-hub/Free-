package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Registers `_http._tcp` via Android NsdManager and runs an mDNS multicast responder on UDP 5353
 * for `<customHost>.local` and `<customHost>.srs` so mDNS-capable clients can resolve the host.
 */
class LocalMdnsResponder(private val context: Context) {

  private val nsdManager: NsdManager? =
    context.getSystemService(Context.NSD_SERVICE) as? NsdManager
  private val wifiManager: WifiManager? =
    context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

  private var registrationListener: NsdManager.RegistrationListener? = null
  private var multicastLock: WifiManager.MulticastLock? = null
  private var mdnsSocket: MulticastSocket? = null
  private var mdnsThread: Thread? = null
  private val running = AtomicBoolean(false)

  private val activeHostLabel = AtomicReference("srs")
  private var lastIp: String = "192.168.43.1"
  private var lastPort: Int = 8080

  fun start(
    hostIp: String,
    port: Int,
    customHostLabel: String = "srs",
    onStatus: (Boolean) -> Unit,
  ) {
    stop()
    lastIp = hostIp
    lastPort = port
    activeHostLabel.set(customHostLabel.ifBlank { "srs" })
    running.set(true)
    val nsdStarted = registerNsd(activeHostLabel.get(), port, onStatus)
    startMulticastResponder(hostIp)
    onStatus(nsdStarted || running.get())
  }

  fun updateHostLabel(newLabel: String, onStatus: (Boolean) -> Unit = {}) {
    val clean = newLabel.trim().lowercase().ifBlank { "srs" }
    activeHostLabel.set(clean)
    if (running.get()) {
      unregisterNsd()
      registerNsd(clean, lastPort, onStatus)
    }
  }

  private fun registerNsd(label: String, port: Int, onStatus: (Boolean) -> Unit): Boolean {
    return runCatching {
      val serviceInfo =
        NsdServiceInfo().apply {
          serviceName = label
          serviceType = "_http._tcp."
          setPort(port)
        }
      val listener =
        object : NsdManager.RegistrationListener {
          override fun onServiceRegistered(info: NsdServiceInfo) {
            onStatus(true)
          }

          override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
            Log.w(TAG, "NSD registration failed: $errorCode")
          }

          override fun onServiceUnregistered(arg0: NsdServiceInfo) {}

          override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
      registrationListener = listener
      nsdManager?.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
      true
    }.onFailure { Log.w(TAG, "NSD unavailable: ${it.message}") }.getOrDefault(false)
  }

  private fun unregisterNsd() {
    registrationListener?.let { listener ->
      runCatching { nsdManager?.unregisterService(listener) }
    }
    registrationListener = null
  }

  @Suppress("DEPRECATION")
  private fun startMulticastResponder(hostIp: String) {
    val ipAddr = runCatching { InetAddress.getByName(hostIp) }.getOrNull() ?: return
    val ipBytes = ipAddr.address
    if (ipBytes.size != 4) return

    runCatching {
      multicastLock =
        wifiManager?.createMulticastLock("StreamBoxMdnsLock")?.apply {
          setReferenceCounted(false)
          acquire()
        }
      val group = InetAddress.getByName("224.0.0.251")
      val nic = runCatching { NetworkInterface.getByInetAddress(ipAddr) }.getOrNull()
      val socket =
        MulticastSocket(5353).apply {
          reuseAddress = true
          soTimeout = 2000
          if (nic != null) {
            runCatching { networkInterface = nic }
          }
          joinGroup(group)
        }
      mdnsSocket = socket

      mdnsThread =
        Thread(
            {
              val buf = ByteArray(1024)
              while (running.get()) {
                try {
                  val packet = DatagramPacket(buf, buf.size)
                  socket.receive(packet)
                  val qName = extractFirstDnsQuestionName(packet.data, packet.length)
                  val currentLabel = activeHostLabel.get()
                  val customLocal = "$currentLabel.local"
                  val customSrs = "$currentLabel.srs"
                  if (
                    qName != null &&
                      (qName.equals(customLocal, ignoreCase = true) ||
                        qName.equals(customSrs, ignoreCase = true) ||
                        qName.equals("srs.local", ignoreCase = true) ||
                        qName.equals("video.local", ignoreCase = true) ||
                        qName.endsWith(".srs", ignoreCase = true))
                  ) {
                    val response = buildMdnsAResponse(qName, ipBytes)
                    if (packet.port != 5353 && packet.address != null) {
                      runCatching {
                        socket.send(DatagramPacket(response, response.size, packet.address, packet.port))
                      }
                    }
                    val outPacket = DatagramPacket(response, response.size, group, 5353)
                    socket.send(outPacket)
                  }
                } catch (_: Exception) {
                  // Timeout or socket closed
                }
              }
            },
            "StreamBox-mDNS",
          )
          .apply { start() }
    }.onFailure { Log.w(TAG, "Multicast mDNS responder failed: ${it.message}") }
  }

  fun stop() {
    running.set(false)
    unregisterNsd()
    runCatching { mdnsSocket?.close() }
    mdnsSocket = null
    mdnsThread?.interrupt()
    mdnsThread = null
    runCatching {
      if (multicastLock?.isHeld == true) multicastLock?.release()
    }
    multicastLock = null
  }

  private fun extractFirstDnsQuestionName(data: ByteArray, length: Int): String? {
    if (length < 14) return null
    val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
    if (qdCount <= 0) return null
    var idx = 12
    val labels = mutableListOf<String>()
    while (idx < length) {
      val len = data[idx].toInt() and 0xFF
      if (len == 0) break
      if ((len and 0xC0) != 0) return null
      idx++
      if (idx + len > length) return null
      labels.add(String(data, idx, len, StandardCharsets.UTF_8))
      idx += len
    }
    return if (labels.isEmpty()) null else labels.joinToString(".")
  }

  private fun buildMdnsAResponse(hostName: String, ipv4: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    // Header: ID=0, Flags=0x8400 (Response, Authoritative), QD=0, AN=1, NS=0, AR=0
    out.write(byteArrayOf(0, 0, 0x84.toByte(), 0, 0, 0, 0, 1, 0, 0, 0, 0))
    for (label in hostName.split('.')) {
      val b = label.toByteArray(StandardCharsets.UTF_8)
      out.write(b.size)
      out.write(b)
    }
    out.write(0)
    // Type A (1), Class IN + cache flush (0x8001), TTL=120s, RDLENGTH=4
    out.write(byteArrayOf(0, 1, 0x80.toByte(), 1, 0, 0, 0, 120, 0, 4))
    out.write(ipv4)
    return out.toByteArray()
  }

  companion object {
    private const val TAG = "LocalMdnsResponder"
  }
}
