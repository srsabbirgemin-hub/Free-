package com.example

import com.example.data.repository.SrtToVttConverter
import com.example.data.repository.VideoUrlValidator
import com.example.network.LocalDnsResponder
import com.example.network.NetworkMode
import com.example.network.NetworkStatus
import com.example.network.NetworkUiState
import com.example.security.SecurityManager
import com.example.server.ConnectedClientTracker
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SecurityUtilsTest {

  @get:Rule val tempDir = TemporaryFolder()

  @Test
  fun `safeResolveFile blocks path traversal and allows confined files`() {
    val base = tempDir.newFolder("videos")
    val valid = SecurityManager.safeResolveFile(base, "vid_123.mp4")
    assertNotNull(valid)
    assertEquals(File(base.canonicalFile, "vid_123.mp4"), valid)

    assertNull(SecurityManager.safeResolveFile(base, "../secrets.db"))
    assertNull(SecurityManager.safeResolveFile(base, "sub/vid.mp4"))
    assertNull(SecurityManager.safeResolveFile(base, "..\\vid.mp4"))
    assertNull(SecurityManager.safeResolveFile(base, ""))
  }

  @Test
  fun `video and subtitle format validation allows supported types and rejects executables`() {
    assertTrue(SecurityManager.isValidVideoFormat("video/mp4", "movie.mp4"))
    assertTrue(SecurityManager.isValidVideoFormat(null, "clip.mkv"))
    assertFalse(SecurityManager.isValidVideoFormat("application/octet-stream", "payload.apk"))
    assertFalse(SecurityManager.isValidVideoFormat("text/html", "index.html"))

    assertTrue(SecurityManager.isValidSubtitleFormat("application/x-subrip", "subs.srt"))
    assertTrue(SecurityManager.isValidSubtitleFormat("text/vtt", "subs.vtt"))
    assertFalse(SecurityManager.isValidSubtitleFormat("application/javascript", "evil.js"))
  }

  @Test
  fun `client tracker deduplicates alerts, blocks ips, and tracks streamed bytes`() {
    val tracker = ConnectedClientTracker()
    val first = tracker.recordActivity("192.168.43.15", "Mozilla/5.0 (Linux; Android 14; Pixel 8)")
    val second = tracker.recordActivity("192.168.43.15", "Mozilla/5.0 (Linux; Android 14; Pixel 8)")

    assertNotNull(first)
    assertNull(second)
    assertEquals(1, tracker.devicesFlow.value.size)
    assertEquals(2, tracker.devicesFlow.value.first().requestCount)

    tracker.recordBytesStreamed("192.168.43.15", 1024L * 1024L)
    assertEquals(1024L * 1024L, tracker.trafficFlow.value.totalBytesServed)
    assertEquals(1024L * 1024L, tracker.devicesFlow.value.first().bytesStreamed)

    tracker.setBlocked("192.168.43.15", true)
    assertTrue(tracker.isBlocked("192.168.43.15"))
    assertTrue(tracker.devicesFlow.value.first().isBlocked)
  }

  @Test
  fun `srt to vtt converter normalizes timestamps cleanly`() {
    val srt = "1\r\n00:00:01,500 --> 00:00:04,200\r\nHello Offline World\r\n"
    val vtt = SrtToVttConverter.convertToWebVtt(srt)
    assertTrue(vtt.startsWith("WEBVTT"))
    assertTrue(vtt.contains("00:00:01.500 --> 00:00:04.200"))
    assertTrue(vtt.contains("Hello Offline World"))
  }

  @Test
  fun `video url validator allows public mp4 links and rejects restricted pages or local hosts`() {
    val valid = VideoUrlValidator.validatePublicHttpUrl("https://cdn.example.com/videos/demo.mp4")
    assertTrue(valid is VideoUrlValidator.ValidationResult.Valid)

    assertTrue(
      VideoUrlValidator.validatePublicHttpUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        is VideoUrlValidator.ValidationResult.Rejected
    )
    assertTrue(
      VideoUrlValidator.validatePublicHttpUrl("https://youtu.be/dQw4w9WgXcQ")
        is VideoUrlValidator.ValidationResult.Rejected
    )
    assertTrue(
      VideoUrlValidator.validatePublicHttpUrl("https://www.facebook.com/watch/?v=12345")
        is VideoUrlValidator.ValidationResult.Rejected
    )
    assertTrue(
      VideoUrlValidator.validatePublicHttpUrl("https://fb.watch/abc123/")
        is VideoUrlValidator.ValidationResult.Rejected
    )
    assertTrue(
      VideoUrlValidator.validatePublicHttpUrl("https://www.tiktok.com/@user/video/123456")
        is VideoUrlValidator.ValidationResult.Rejected
    )
    assertTrue(
      VideoUrlValidator.validatePublicHttpUrl("https://www.instagram.com/reel/abc123/")
        is VideoUrlValidator.ValidationResult.Rejected
    )
    assertTrue(
      VideoUrlValidator.validatePublicHttpUrl("file:///sdcard/movie.mp4")
        is VideoUrlValidator.ValidationResult.Rejected
    )
    assertTrue(
      VideoUrlValidator.validatePublicHttpUrl("http://127.0.0.1:8080/video.mp4")
        is VideoUrlValidator.ValidationResult.Rejected
    )
    assertTrue(
      VideoUrlValidator.validatePublicHttpUrl("http://localhost/video.mp4")
        is VideoUrlValidator.ValidationResult.Rejected
    )
  }

  @Test
  fun `shared file format validation allows photos apps audio docs and blocks scripts`() {
    assertTrue(SecurityManager.isValidSharedFileFormat("photo.jpg", "image/jpeg"))
    assertTrue(SecurityManager.isValidSharedFileFormat("picture.png", "image/png"))
    assertTrue(SecurityManager.isValidSharedFileFormat("installer.apk", "application/vnd.android.package-archive"))
    assertTrue(SecurityManager.isValidSharedFileFormat("bundle.zip", "application/zip"))
    assertTrue(SecurityManager.isValidSharedFileFormat("manual.pdf", "application/pdf"))
    assertTrue(SecurityManager.isValidSharedFileFormat("song.mp3", "audio/mpeg"))

    assertFalse(SecurityManager.isValidSharedFileFormat("page.html", "text/html"))
    assertFalse(SecurityManager.isValidSharedFileFormat("script.js", "application/javascript"))
    assertFalse(SecurityManager.isValidSharedFileFormat("vector.svg", "image/svg+xml"))
    assertFalse(SecurityManager.isValidSharedFileFormat("setup.exe", "application/octet-stream"))
    assertFalse(SecurityManager.isValidSharedFileFormat("run.sh", "text/x-shellscript"))

    assertEquals("Photos" to "image/jpeg", SecurityManager.classifySharedFile("photo.jpg", "image/jpeg"))
    assertEquals("Apps" to "application/octet-stream", SecurityManager.classifySharedFile("app.apk", "application/vnd.android.package-archive"))
    assertEquals("Documents" to "application/pdf", SecurityManager.classifySharedFile("notes.pdf", "application/pdf"))
    assertEquals("Audio" to "audio/mpeg", SecurityManager.classifySharedFile("track.mp3", "audio/mpeg"))
  }

  @Test
  fun `safe preview image mime and hostname sanitization enforce strict allowlists`() {
    assertTrue(SecurityManager.isSafePreviewImageMime("image/jpeg"))
    assertTrue(SecurityManager.isSafePreviewImageMime("image/png"))
    assertTrue(SecurityManager.isSafePreviewImageMime("image/webp"))
    assertFalse(SecurityManager.isSafePreviewImageMime("image/svg+xml"))
    assertFalse(SecurityManager.isSafePreviewImageMime("application/octet-stream"))

    assertEquals("mycinema", SecurityManager.sanitizeHostLabel("My Cinema!"))
    assertEquals("srs-hub", SecurityManager.sanitizeHostLabel("  SRS-Hub_01?  ".replace("_01?", "")))
    assertEquals("streambox99", SecurityManager.sanitizeHostLabel("---StreamBox99---"))
    assertEquals("abcd", SecurityManager.sanitizeHostLabel("http://abcd.srs"))
    assertEquals("abcd", SecurityManager.sanitizeHostLabel("abcd.srs"))
    assertEquals("my-hub", SecurityManager.sanitizeHostLabel("http://my-hub.srs:8080/admin.html"))
  }

  @Test
  fun `local dns responder matches custom srs domains and builds valid A record reply`() {
    assertTrue(LocalDnsResponder.shouldAnswerHost("abcd.srs", "abcd"))
    assertTrue(LocalDnsResponder.shouldAnswerHost("ABCD.SRS.", "abcd"))
    assertTrue(LocalDnsResponder.shouldAnswerHost("abcd.local", "abcd"))
    assertTrue(LocalDnsResponder.shouldAnswerHost("srs.srs", "abcd"))
    assertFalse(LocalDnsResponder.shouldAnswerHost("google.com", "abcd"))

    // Minimal DNS query for abcd.srs, Type A (1), Class IN (1)
    val queryPacket =
      byteArrayOf(
        0x12, 0x34, // ID
        0x01, 0x00, // Standard query RD=1
        0x00, 0x01, // QDCOUNT=1
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        4, 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), 'd'.code.toByte(),
        3, 's'.code.toByte(), 'r'.code.toByte(), 's'.code.toByte(),
        0,
        0x00, 0x01, // Type A
        0x00, 0x01, // Class IN
      )
    val parsed = LocalDnsResponder.parseDnsQuery(queryPacket, queryPacket.size)
    assertNotNull(parsed)
    assertEquals("abcd.srs", parsed?.domainName)
    assertEquals(1, parsed?.qType)

    val reply =
      LocalDnsResponder.buildDnsAResponse(
        queryPacket,
        queryPacket.size,
        parsed!!,
        byteArrayOf(192.toByte(), 168.toByte(), 43, 1),
      )
    assertNotNull(reply)
    assertEquals(0x12.toByte(), reply!![0])
    assertEquals(0x34.toByte(), reply[1])
    assertEquals(1.toByte(), reply[7]) // ANCOUNT = 1
    assertEquals(192.toByte(), reply[reply.size - 4])
    assertEquals(168.toByte(), reply[reply.size - 3])
    assertEquals(43.toByte(), reply[reply.size - 2])
    assertEquals(1.toByte(), reply[reply.size - 1])
  }

  @Test
  fun `open hotspot wifi ssid sanitization and nopass QR generation work properly`() {
    assertEquals("FreeVideo_WiFi", SecurityManager.sanitizeWifiSsid("  FreeVideo_WiFi\n\t "))
    assertEquals(32, SecurityManager.sanitizeWifiSsid("A".repeat(48)).length)

    val openState =
      NetworkUiState(
        mode = NetworkMode.OPEN_PORTABLE_HOTSPOT,
        status = NetworkStatus.LIVE,
        ssid = "StreamBox_Free",
        passphrase = null,
        isOpenHotspot = true,
        ipAddress = "192.168.43.1",
      )
    assertEquals("WIFI:T:nopass;S:StreamBox_Free;;", openState.wifiQrPayload)

    val protectedState = openState.copy(passphrase = "pass1234", isOpenHotspot = false)
    assertEquals("WIFI:T:WPA;S:StreamBox_Free;P:pass1234;;", protectedState.wifiQrPayload)
  }

  @Test
  fun `folder sync path helpers convert storage paths and tree IDs cleanly`() {
    assertEquals(
      "offline-video/videos",
      SecurityManager.extractRelativeStoragePath("/storage/emulated/0/offline-video/videos/"),
    )
    assertEquals(
      "offline-video/videos",
      SecurityManager.extractRelativeStoragePath("/sdcard/offline-video/videos"),
    )
    assertEquals(
      "/storage/emulated/0/offline-video/videos/",
      SecurityManager.treeIdToDisplayPath("primary:offline-video/videos"),
    )
    assertEquals(
      "/storage/emulated/0/",
      SecurityManager.treeIdToDisplayPath("primary:"),
    )

    assertTrue(SecurityManager.isValidVideoFormat(null, "clip.mp4"))
    assertTrue(SecurityManager.isValidSharedFileFormat("my_app.apk", null))
    assertTrue(SecurityManager.isValidSharedFileFormat("song.mp3", null))
    assertTrue(SecurityManager.isValidSharedFileFormat("poster.jpg", null))
    assertEquals("Apps", SecurityManager.classifySharedFile("my_app.apk", null).first)
    assertEquals("Audio", SecurityManager.classifySharedFile("song.mp3", null).first)
    assertEquals("Photos", SecurityManager.classifySharedFile("poster.jpg", null).first)
  }
}
