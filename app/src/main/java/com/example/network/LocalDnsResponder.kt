package com.example.network

import android.util.Log
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class DnsResponderStatus(
  val isRunning: Boolean = false,
  val boundPort: Int? = null,
  val isStandardPort53: Boolean = false,
  val note: String = "Standby",
)

/**
 * Lightweight local UDP DNS responder for `*.srs` hostnames.
 *
 * Attempts UDP port 53 first (standard DNS); on unrooted Android devices where the OS blocks
 * privileged ports (< 1024), it falls back to unprivileged port 5354 and reports the OS limit
 * honestly so the UI can guide users to `.local:8080`, direct IP, QR codes, or router DNS.
 */
class LocalDnsResponder {

  private val running = AtomicBoolean(false)
  private val activeLabel = AtomicReference("srs")
  private var dnsSocket: DatagramSocket? = null
  private var dnsThread: Thread? = null

  fun start(
    hostIp: String,
    customHostLabel: String,
    onStatus: (DnsResponderStatus) -> Unit,
  ) {
    stop()
    activeLabel.set(customHostLabel.ifBlank { "srs" })
    val ipAddr = runCatching { InetAddress.getByName(hostIp) }.getOrNull()
    val ipBytes = ipAddr?.address
    if (ipBytes == null || ipBytes.size != 4) {
      onStatus(DnsResponderStatus(isRunning = false, note = "Invalid host IPv4 address"))
      return
    }

    var socket: DatagramSocket? = null
    var standardPort53 = false
    var boundPort: Int? = null

    try {
      socket = DatagramSocket(53).apply {
        reuseAddress = true
        soTimeout = 2000
      }
      standardPort53 = true
      boundPort = 53
    } catch (e: Exception) {
      Log.i(TAG, "UDP port 53 restricted on unrooted device (${e.message}); trying fallback $FALLBACK_DNS_PORT")
      try {
        socket = DatagramSocket(FALLBACK_DNS_PORT).apply {
          reuseAddress = true
          soTimeout = 2000
        }
        boundPort = FALLBACK_DNS_PORT
      } catch (e2: Exception) {
        Log.w(TAG, "Fallback UDP DNS port unavailable: ${e2.message}")
      }
    }

    if (socket == null || boundPort == null) {
      onStatus(
        DnsResponderStatus(
          isRunning = false,
          boundPort = null,
          isStandardPort53 = false,
          note = "Port 53 blocked by Android (non-root); using mDNS (.local:8080) & Direct IP",
        )
      )
      return
    }

    dnsSocket = socket
    running.set(true)
    val statusNote =
      if (standardPort53) {
        "DNS port 53 active for ${activeLabel.get()}.srs"
      } else {
        "Unrooted Android blocks UDP 53 (DNS) & TCP 80; listener on :$boundPort, mDNS on .local:8080"
      }
    onStatus(
      DnsResponderStatus(
        isRunning = true,
        boundPort = boundPort,
        isStandardPort53 = standardPort53,
        note = statusNote,
      )
    )

    dnsThread =
      Thread(
          {
            val buf = ByteArray(1024)
            while (running.get()) {
              try {
                val packet = DatagramPacket(buf, buf.size)
                socket.receive(packet)
                val queryInfo = parseDnsQuery(packet.data, packet.length) ?: continue
                if (shouldAnswerHost(queryInfo.domainName, activeLabel.get())) {
                  val reply = buildDnsAResponse(packet.data, packet.length, queryInfo, ipBytes)
                  if (reply != null) {
                    val outPacket = DatagramPacket(reply, reply.size, packet.address, packet.port)
                    socket.send(outPacket)
                  }
                }
              } catch (_: Exception) {
                // Socket timeout or closed
              }
            }
          },
          "StreamBox-LocalDNS",
        )
        .apply { start() }
  }

  fun updateHostLabel(newLabel: String) {
    val clean = newLabel.trim().lowercase().ifBlank { "srs" }
    activeLabel.set(clean)
  }

  fun stop() {
    running.set(false)
    runCatching { dnsSocket?.close() }
    dnsSocket = null
    dnsThread?.interrupt()
    dnsThread = null
  }

  internal data class DnsQueryInfo(
    val domainName: String,
    val qType: Int,
    val qClass: Int,
    val questionEndOffset: Int,
  )

  companion object {
    private const val TAG = "LocalDnsResponder"
    const val FALLBACK_DNS_PORT = 5354

    internal fun shouldAnswerHost(domainName: String, activeCustomLabel: String): Boolean {
      val clean = domainName.trim().trimEnd('.').lowercase()
      if (clean.isBlank()) return false
      val customSrs = "${activeCustomLabel.lowercase()}.srs"
      val customLocal = "${activeCustomLabel.lowercase()}.local"
      return clean == customSrs ||
        clean == customLocal ||
        clean == "srs.srs" ||
        clean == "video.srs" ||
        clean.endsWith(".srs")
    }

    internal fun parseDnsQuery(data: ByteArray, length: Int): DnsQueryInfo? {
      if (length < 16) return null
      val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
      if (qdCount <= 0) return null
      var idx = 12
      val labels = mutableListOf<String>()
      while (idx < length) {
        val len = data[idx].toInt() and 0xFF
        idx++
        if (len == 0) break
        if ((len and 0xC0) != 0 || idx + len > length) return null
        labels.add(String(data, idx, len, StandardCharsets.UTF_8))
        idx += len
      }
      if (labels.isEmpty() || idx + 4 > length) return null
      val qType = ((data[idx].toInt() and 0xFF) shl 8) or (data[idx + 1].toInt() and 0xFF)
      val qClass = ((data[idx + 2].toInt() and 0xFF) shl 8) or (data[idx + 3].toInt() and 0xFF)
      return DnsQueryInfo(
        domainName = labels.joinToString("."),
        qType = qType,
        qClass = qClass,
        questionEndOffset = idx + 4,
      )
    }

    internal fun buildDnsAResponse(
      request: ByteArray,
      requestLen: Int,
      query: DnsQueryInfo,
      ipv4: ByteArray,
    ): ByteArray? {
      if (ipv4.size != 4 || query.questionEndOffset > requestLen) return null
      // Answer Type A (1) or ANY (255) queries; return empty NODATA for AAAA (28) so clients fall back to A
      val answerA = query.qType == 1 || query.qType == 255
      val out = ByteArrayOutputStream()
      // Transaction ID (2 bytes)
      out.write(request[0].toInt() and 0xFF)
      out.write(request[1].toInt() and 0xFF)
      // Flags: Standard response, Authoritative, Recursion Desired mirrored, No Error
      val rd = request[2].toInt() and 0x01
      out.write(0x84 or rd)
      out.write(0x00)
      // QDCOUNT = 1
      out.write(0x00)
      out.write(0x01)
      // ANCOUNT = 1 if A/ANY, else 0
      out.write(0x00)
      out.write(if (answerA) 0x01 else 0x00)
      // NSCOUNT = 0, ARCOUNT = 0
      out.write(byteArrayOf(0, 0, 0, 0))
      // Echo Question section verbatim
      out.write(request, 12, query.questionEndOffset - 12)
      if (answerA) {
        // Pointer to question name at offset 12 (0xC00C)
        out.write(0xC0)
        out.write(0x0C)
        // Type A (1), Class IN (1), TTL = 60s, RDLENGTH = 4
        out.write(byteArrayOf(0, 1, 0, 1, 0, 0, 0, 60, 0, 4))
        out.write(ipv4)
      }
      return out.toByteArray()
    }
  }
}
