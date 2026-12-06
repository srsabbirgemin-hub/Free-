package com.example.server

import android.content.Context
import android.util.Log
import com.example.data.local.SharedFileEntity
import com.example.data.local.VideoEntity
import com.example.data.repository.VideoRepository
import com.example.security.SecurityManager
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

class LocalVideoHttpServer(
  private val context: Context,
  private val repository: VideoRepository,
  private val securityManager: SecurityManager,
  private val clientTracker: ConnectedClientTracker,
  private val onNewClientConnected: (ConnectedDeviceInfo) -> Unit,
) {
  private val running = AtomicBoolean(false)
  private var serverSocket: ServerSocket? = null
  private var acceptThread: Thread? = null
  private var workerPool: ExecutorService? = null

  val isRunning: Boolean
    get() = running.get()

  var boundPort: Int = 8080
    private set

  fun start(port: Int = 8080): Int {
    if (running.get()) return boundPort
    val socket =
      runCatching { ServerSocket(port, 64, InetAddress.getByName("0.0.0.0")) }
        .getOrElse { ServerSocket(0, 64, InetAddress.getByName("0.0.0.0")) }
    serverSocket = socket
    boundPort = socket.localPort
    running.set(true)
    workerPool = Executors.newCachedThreadPool()

    acceptThread =
      Thread(
          {
            while (running.get()) {
              try {
                val client = socket.accept()
                client.soTimeout = 30_000
                workerPool?.execute { handleClient(client) }
              } catch (e: IOException) {
                if (running.get()) {
                  Log.w(TAG, "Accept error: ${e.message}")
                }
              }
            }
          },
          "StreamBox-HttpAccept",
        )
        .apply { start() }

    return boundPort
  }

  fun stop() {
    running.set(false)
    runCatching { serverSocket?.close() }
    serverSocket = null
    acceptThread?.interrupt()
    acceptThread = null
    workerPool?.shutdownNow()
    workerPool = null
  }

  private fun handleClient(socket: Socket) {
    socket.use { s ->
      try {
        val input = BufferedInputStream(s.getInputStream(), 16 * 1024)
        val output = s.getOutputStream()

        val requestLine = readLineAscii(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) {
          sendJson(output, 400, "Bad Request", JSONObject().put("error", "Malformed request"))
          return
        }
        val method = parts[0].uppercase()
        val rawTarget = parts[1]
        val path = rawTarget.substringBefore('?')
        val query = parseQueryParams(rawTarget.substringAfter('?', ""))
        val headers = readHeaders(input)

        val clientIp = s.inetAddress?.hostAddress.orEmpty()
        if (clientTracker.isBlocked(clientIp)) {
          sendJson(
            output,
            403,
            "Forbidden",
            JSONObject().put("error", "Device access paused by admin"),
          )
          return
        }

        val newlyJoined = clientTracker.recordActivity(clientIp, headers["user-agent"], "HTTP")
        if (newlyJoined != null) {
          onNewClientConnected(newlyJoined)
        }

        // Captive portal probe endpoints
        if (
          path == "/generate_204" ||
            path == "/gen_204" ||
            path == "/hotspot-detect.html" ||
            path == "/connecttest.txt" ||
            path == "/ncsi.txt" ||
            path == "/redirect"
        ) {
          serveCaptivePortalLanding(output)
          return
        }

        // Public shell assets + server info + guest unlock
        when {
          method == "GET" && (path == "/" || path == "/index.html") -> {
            serveAsset(output, "web/index.html", "text/html; charset=utf-8")
            return
          }
          method == "GET" &&
            (path == "/admin.html" || path == "/admin" || path == "/admin/" || path == "/admun.html") -> {
            serveAsset(output, "web/admin.html", "text/html; charset=utf-8")
            return
          }
          method == "GET" && path == "/styles.css" -> {
            serveAsset(output, "web/styles.css", "text/css; charset=utf-8")
            return
          }
          method == "GET" && path == "/app.js" -> {
            serveAsset(output, "web/app.js", "application/javascript; charset=utf-8")
            return
          }
          method == "GET" && path == "/admin.js" -> {
            serveAsset(output, "web/admin.js", "application/javascript; charset=utf-8")
            return
          }
          method == "GET" && path == "/favicon.ico" -> {
            sendEmpty(output, 204, "No Content")
            return
          }
          method == "GET" && path == "/api/info" -> {
            val settings = runBlocking { securityManager.settingsFlow.first() }
            val videos = runBlocking { repository.getVideos("recent") }
            val sharedFiles = runBlocking { repository.getSharedFiles() }
            val json =
              JSONObject()
                .put("appName", "StreamBox")
                .put("totalVideos", videos.size)
                .put("totalFiles", sharedFiles.size)
                .put("offline", true)
                .put("allowGuestDownload", settings.allowGuestDownload)
                .put("guestPinEnabled", settings.guestPinEnabled)
                .put("webAdminEnabled", settings.webAdminEnabled)
                .put("customHostName", settings.customHostName)
                .put("customSrsDomain", "${settings.customHostName}.srs")
                .put("serverTime", System.currentTimeMillis())
            sendJson(output, 200, "OK", json)
            return
          }
          method == "POST" && path == "/api/guest/unlock" -> {
            val body = readBodyJson(input, headers)
            val pin = body?.optString("pin", "").orEmpty()
            val token = runBlocking { securityManager.unlockGuestSession(pin) }
            if (token == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Incorrect Room PIN"))
            } else {
              sendJson(output, 200, "OK", JSONObject().put("token", token))
            }
            return
          }
        }

        // Guest Room PIN enforcement for media & library endpoints (Admin Bearer bypasses PIN)
        val guestToken = headers["x-guest-token"] ?: query["gt"]
        val hasAdminAuth = securityManager.validateBearerToken(headers["authorization"]) != null
        val isGuestApi =
          path.startsWith("/api/videos") ||
            path.startsWith("/api/files") ||
            path == "/api/categories" ||
            path.startsWith("/api/thumb/") ||
            path.startsWith("/api/stream/") ||
            path.startsWith("/api/sub/") ||
            path.startsWith("/api/download/") ||
            path == "/api/requests"

        if (isGuestApi && !hasAdminAuth) {
          val authorized = runBlocking { securityManager.isGuestRequestAuthorized(guestToken) }
          if (!authorized) {
            sendJson(
              output,
              401,
              "Unauthorized",
              JSONObject().put("error", "Room PIN required").put("pinRequired", true),
            )
            return
          }
        }

        when {
          method == "GET" && path == "/api/categories" -> {
            val cats = runBlocking { repository.getCategories() }
            sendJsonArray(output, 200, "OK", JSONArray(cats))
          }

          method == "GET" && path == "/api/videos" -> {
            val sort = query["sort"] ?: "recent"
            val q = query["q"]?.trim()?.lowercase().orEmpty()
            val cat = query["category"]?.trim().orEmpty()
            val list =
              runBlocking { repository.getVideos(sort) }.filter { v ->
                val catOk = cat.isBlank() || cat == "All" || v.category.equals(cat, ignoreCase = true)
                val qOk =
                  q.isBlank() ||
                    v.title.lowercase().contains(q) ||
                    v.description.lowercase().contains(q) ||
                    v.category.lowercase().contains(q)
                catOk && qOk
              }
            val arr = JSONArray()
            list.forEach { arr.put(videoToJson(it)) }
            sendJsonArray(output, 200, "OK", arr)
          }

          method == "GET" && path.startsWith("/api/videos/") -> {
            val id = decodePathSegment(path.removePrefix("/api/videos/"))
            val video = runBlocking { repository.getVideoById(id) }
            if (video == null) {
              sendJson(output, 404, "Not Found", JSONObject().put("error", "Video not found"))
            } else {
              sendJson(output, 200, "OK", videoToJson(video))
            }
          }

          method == "POST" && path.startsWith("/api/videos/") && path.endsWith("/view") -> {
            val id = decodePathSegment(path.removePrefix("/api/videos/").removeSuffix("/view"))
            val video = runBlocking { repository.getVideoById(id) }
            if (video == null) {
              sendJson(output, 404, "Not Found", JSONObject().put("error", "Video not found"))
            } else {
              runBlocking { repository.incrementView(id) }
              sendJson(output, 200, "OK", JSONObject().put("ok", true))
            }
          }

          method == "POST" && path == "/api/requests" -> {
            val body = readBodyJson(input, headers)
            val sender = body?.optString("senderName", "Guest").orEmpty()
            val message = body?.optString("message", "").orEmpty()
            if (message.trim().length < 2) {
              sendJson(
                output,
                400,
                "Bad Request",
                JSONObject().put("error", "Message cannot be empty"),
              )
            } else {
              runBlocking { repository.addGuestRequest(sender, message, clientIp) }
              sendJson(output, 201, "Created", JSONObject().put("ok", true))
            }
          }

          method == "GET" && path.startsWith("/api/thumb/") -> {
            val id = decodePathSegment(path.removePrefix("/api/thumb/"))
            val video = runBlocking { repository.getVideoById(id) }
            val file = video?.let { repository.getThumbnailFile(it) }
            if (file == null || !file.exists()) {
              sendEmpty(output, 404, "Not Found")
            } else {
              serveStaticFile(output, file, "image/jpeg", clientIp)
            }
          }

          method == "GET" && path.startsWith("/api/sub/") -> {
            val id = decodePathSegment(path.removePrefix("/api/sub/"))
            val video = runBlocking { repository.getVideoById(id) }
            val file = video?.let { repository.getSubtitleFile(it) }
            if (file == null || !file.exists()) {
              sendEmpty(output, 404, "Not Found")
            } else {
              serveStaticFile(output, file, "text/vtt; charset=utf-8", clientIp)
            }
          }

          method == "GET" && path.startsWith("/api/download/") -> {
            val settings = runBlocking { securityManager.settingsFlow.first() }
            if (!settings.allowGuestDownload && !hasAdminAuth) {
              sendJson(
                output,
                403,
                "Forbidden",
                JSONObject().put("error", "Offline downloads disabled by host"),
              )
              return
            }
            val id = decodePathSegment(path.removePrefix("/api/download/"))
            val video = runBlocking { repository.getVideoById(id) }
            val file = video?.let { repository.getVideoFile(it) }
            if (video == null || file == null || !file.exists()) {
              sendJson(output, 404, "Not Found", JSONObject().put("error", "File not found"))
            } else {
              val safeName =
                video.title.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(60) +
                  "." +
                  video.fileName.substringAfterLast('.', "mp4")
              serveDownloadFile(output, file, video.mimeType, safeName, clientIp)
            }
          }

          (method == "GET" || method == "HEAD") && path.startsWith("/api/stream/") -> {
            val id = decodePathSegment(path.removePrefix("/api/stream/"))
            val video = runBlocking { repository.getVideoById(id) }
            val file = video?.let { repository.getVideoFile(it) }
            if (video == null || file == null || !file.exists()) {
              sendJson(output, 404, "Not Found", JSONObject().put("error", "Video stream not found"))
            } else {
              serveVideoWithRange(
                output = output,
                file = file,
                mimeType = video.mimeType,
                rangeHeader = headers["range"],
                headOnly = (method == "HEAD"),
                clientIp = clientIp,
              )
            }
          }

          method == "GET" && path == "/api/files" -> {
            val cat = query["category"]?.trim().orEmpty()
            val q = query["q"]?.trim()?.lowercase().orEmpty()
            val list =
              runBlocking { repository.getSharedFiles() }.filter { f ->
                val catOk = cat.isBlank() || cat == "All" || f.category.equals(cat, ignoreCase = true)
                val qOk =
                  q.isBlank() ||
                    f.title.lowercase().contains(q) ||
                    f.originalFileName.lowercase().contains(q) ||
                    f.category.lowercase().contains(q)
                catOk && qOk
              }
            val arr = JSONArray()
            list.forEach { arr.put(sharedFileToJson(it)) }
            sendJsonArray(output, 200, "OK", arr)
          }

          method == "GET" && path.startsWith("/api/files/") && path.endsWith("/preview") -> {
            val id = decodePathSegment(path.removePrefix("/api/files/").removeSuffix("/preview"))
            val entity = runBlocking { repository.getSharedFileById(id) }
            val file = entity?.let { repository.getSharedFile(it) }
            if (entity == null || file == null || !file.exists()) {
              sendEmpty(output, 404, "Not Found")
            } else if (!SecurityManager.isSafePreviewImageMime(entity.mimeType)) {
              sendEmpty(output, 415, "Unsupported Media Type")
            } else {
              serveStaticFile(output, file, entity.mimeType, clientIp)
            }
          }

          method == "GET" && path.startsWith("/api/files/") && path.endsWith("/download") -> {
            val settings = runBlocking { securityManager.settingsFlow.first() }
            if (!settings.allowGuestDownload && !hasAdminAuth) {
              sendJson(
                output,
                403,
                "Forbidden",
                JSONObject().put("error", "Offline downloads disabled by host"),
              )
              return
            }
            val id = decodePathSegment(path.removePrefix("/api/files/").removeSuffix("/download"))
            val entity = runBlocking { repository.getSharedFileById(id) }
            val file = entity?.let { repository.getSharedFile(it) }
            if (entity == null || file == null || !file.exists()) {
              sendJson(output, 404, "Not Found", JSONObject().put("error", "File not found"))
            } else {
              val safeName =
                entity.originalFileName.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(80)
                  .ifBlank { entity.storedFileName }
              serveDownloadFile(output, file, "application/octet-stream", safeName, clientIp)
            }
          }

          method == "POST" && path == "/api/admin/login" -> {
            val body = readBodyJson(input, headers)
            val username = body?.optString("username", "").orEmpty()
            val password = body?.optString("password", "").orEmpty()
            val session = runBlocking { securityManager.createWebSession(username, password) }
            if (session == null) {
              sendJson(
                output,
                401,
                "Unauthorized",
                JSONObject().put("error", "Invalid credentials or remote admin disabled"),
              )
            } else {
              sendJson(
                output,
                200,
                "OK",
                JSONObject()
                  .put("token", session.token)
                  .put("username", session.username)
                  .put("expiresAt", session.expiresAt),
              )
            }
          }

          method == "POST" && path == "/api/admin/logout" -> {
            securityManager.revokeSession(headers["authorization"])
            sendJson(output, 200, "OK", JSONObject().put("ok", true))
          }

          method == "GET" && path == "/api/admin/overview" -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val settings = runBlocking { securityManager.settingsFlow.first() }
            val videos = runBlocking { repository.getVideos("recent") }
            val sharedFiles = runBlocking { repository.getSharedFiles() }
            val requests = runBlocking { repository.guestRequestsFlow.first() }
            val usedBytes =
              videos.sumOf { it.sizeBytes } + sharedFiles.sumOf { it.sizeBytes }
            val storageStats = repository.getStorageStats(videos.size, usedBytes)
            val traffic = clientTracker.trafficFlow.value
            val devices = clientTracker.devicesFlow.value

            val devArr = JSONArray()
            devices.forEach { d ->
              devArr.put(
                JSONObject()
                  .put("ip", d.ipAddress)
                  .put("deviceName", d.deviceLabel)
                  .put("transport", d.source)
                  .put("bytesStreamed", d.bytesStreamed)
                  .put("requestCount", d.requestCount)
                  .put("isBlocked", d.isBlocked)
              )
            }
            val reqArr = JSONArray()
            requests.forEach { r ->
              reqArr.put(
                JSONObject()
                  .put("id", r.id)
                  .put("senderName", r.senderName)
                  .put("message", r.message)
                  .put("senderIp", r.senderIp)
                  .put("createdAt", r.createdAt)
                  .put("isResolved", r.isResolved)
              )
            }
            val payload =
              JSONObject()
                .put("username", session.username)
                .put("totalVideos", videos.size)
                .put("totalFiles", sharedFiles.size)
                .put("usedBytes", usedBytes)
                .put("freeBytes", storageStats.freeDeviceBytes)
                .put("bytesServed", traffic.totalBytesServed)
                .put("activeStreams", traffic.activeStreams)
                .put("allowGuestDownload", settings.allowGuestDownload)
                .put("guestPinEnabled", settings.guestPinEnabled)
                .put("maxUploadSizeMb", settings.maxUploadSizeMb)
                .put("customHostName", settings.customHostName)
                .put("customSrsDomain", "${settings.customHostName}.srs")
                .put("devices", devArr)
                .put("requests", reqArr)
            sendJson(output, 200, "OK", payload)
          }

          method == "POST" && path == "/api/admin/settings" -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val body = readBodyJson(input, headers)
            if (body == null) {
              sendJson(output, 400, "Bad Request", JSONObject().put("error", "Invalid JSON"))
              return
            }
            if (body.has("allowGuestDownload")) {
              runBlocking {
                securityManager.setAllowGuestDownload(body.optBoolean("allowGuestDownload", true))
              }
            }
            if (body.has("customHostName")) {
              runBlocking {
                securityManager.setCustomHostName(body.optString("customHostName", ""))
              }
            }
            sendJson(output, 200, "OK", JSONObject().put("ok", true))
          }

          method == "POST" && path == "/api/admin/videos/upload" -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
            val fileName =
              query["filename"] ?: headers["x-file-name"] ?: "video_${System.currentTimeMillis()}.mp4"
            val title = query["title"] ?: headers["x-title"] ?: ""
            val category = query["category"] ?: headers["x-category"] ?: "General"
            val desc = query["description"] ?: headers["x-description"] ?: ""
            val contentType = headers["content-type"]

            val result = runBlocking {
              repository.importVideoFromStream(
                inputStream = input,
                contentLength = contentLength,
                originalFileName = fileName,
                mimeType = contentType,
                title = title,
                description = desc,
                category = category,
              )
            }
            if (result.isSuccess) {
              sendJson(output, 201, "Created", videoToJson(result.getOrThrow()))
            } else {
              sendJson(
                output,
                400,
                "Bad Request",
                JSONObject().put("error", result.exceptionOrNull()?.message ?: "Upload failed"),
              )
            }
          }

          method == "POST" && path == "/api/admin/files/upload" -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
            val fileName =
              query["filename"] ?: headers["x-file-name"] ?: "file_${System.currentTimeMillis()}"
            val title = query["title"] ?: headers["x-title"] ?: ""
            val category = query["category"] ?: headers["x-category"]
            val contentType = headers["content-type"]

            val result = runBlocking {
              repository.importSharedFileFromStream(
                inputStream = input,
                contentLength = contentLength,
                originalFileName = fileName,
                mimeType = contentType,
                title = title,
                categoryOverride = category,
              )
            }
            if (result.isSuccess) {
              sendJson(output, 201, "Created", sharedFileToJson(result.getOrThrow()))
            } else {
              sendJson(
                output,
                400,
                "Bad Request",
                JSONObject().put("error", result.exceptionOrNull()?.message ?: "Upload failed"),
              )
            }
          }

          method == "POST" && path.startsWith("/api/admin/videos/") && path.endsWith("/edit") -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val id =
              decodePathSegment(path.removePrefix("/api/admin/videos/").removeSuffix("/edit"))
            val body = readBodyJson(input, headers)
            if (body == null) {
              sendJson(output, 400, "Bad Request", JSONObject().put("error", "Invalid JSON"))
              return
            }
            val result = runBlocking {
              repository.updateVideoMetadata(
                id = id,
                title = body.optString("title", ""),
                description = body.optString("description", ""),
                category = body.optString("category", "General"),
              )
            }
            if (result.isSuccess) {
              sendJson(output, 200, "OK", JSONObject().put("ok", true))
            } else {
              sendJson(
                output,
                400,
                "Bad Request",
                JSONObject().put("error", result.exceptionOrNull()?.message ?: "Update failed"),
              )
            }
          }

          method == "DELETE" && path.startsWith("/api/admin/videos/") -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val id = decodePathSegment(path.removePrefix("/api/admin/videos/"))
            val video = runBlocking { repository.getVideoById(id) }
            if (video == null) {
              sendJson(output, 404, "Not Found", JSONObject().put("error", "Video not found"))
            } else {
              runBlocking { repository.deleteVideo(video) }
              sendJson(output, 200, "OK", JSONObject().put("ok", true))
            }
          }

          method == "DELETE" && path.startsWith("/api/admin/files/") -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val id = decodePathSegment(path.removePrefix("/api/admin/files/"))
            val entity = runBlocking { repository.getSharedFileById(id) }
            if (entity == null) {
              sendJson(output, 404, "Not Found", JSONObject().put("error", "File not found"))
            } else {
              runBlocking { repository.deleteSharedFile(entity) }
              sendJson(output, 200, "OK", JSONObject().put("ok", true))
            }
          }

          method == "POST" && path.startsWith("/api/admin/requests/") && path.endsWith("/resolve") -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val id =
              path.removePrefix("/api/admin/requests/").removeSuffix("/resolve").toLongOrNull()
            val body = readBodyJson(input, headers)
            val resolved = body?.optBoolean("resolved", true) ?: true
            if (id == null) {
              sendJson(output, 400, "Bad Request", JSONObject().put("error", "Invalid request id"))
            } else {
              runBlocking { repository.setGuestRequestResolved(id, resolved) }
              sendJson(output, 200, "OK", JSONObject().put("ok", true))
            }
          }

          method == "DELETE" && path.startsWith("/api/admin/requests/") -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val id = path.removePrefix("/api/admin/requests/").toLongOrNull()
            if (id == null) {
              sendJson(output, 400, "Bad Request", JSONObject().put("error", "Invalid request id"))
            } else {
              runBlocking { repository.deleteGuestRequest(id) }
              sendJson(output, 200, "OK", JSONObject().put("ok", true))
            }
          }

          method == "POST" && path == "/api/admin/devices/block" -> {
            val session = securityManager.validateBearerToken(headers["authorization"])
            if (session == null) {
              sendJson(output, 401, "Unauthorized", JSONObject().put("error", "Admin authentication required"))
              return
            }
            val body = readBodyJson(input, headers)
            val targetIp = body?.optString("ip", "").orEmpty()
            val blocked = body?.optBoolean("blocked", true) ?: true
            if (targetIp.isBlank()) {
              sendJson(output, 400, "Bad Request", JSONObject().put("error", "IP required"))
            } else {
              clientTracker.setBlocked(targetIp, blocked)
              sendJson(output, 200, "OK", JSONObject().put("ok", true))
            }
          }

          else -> sendJson(output, 404, "Not Found", JSONObject().put("error", "Endpoint not found"))
        }
      } catch (_: IOException) {
        // Client closed connection mid-stream
      } catch (e: Exception) {
        Log.e(TAG, "Request error", e)
      }
    }
  }

  private fun serveCaptivePortalLanding(output: OutputStream) {
    val html =
      """
      <!DOCTYPE html>
      <html>
      <head>
        <meta charset="UTF-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta http-equiv="refresh" content="0;url=/">
        <title>StreamBox Offline Portal</title>
        <style>
          body{background:#0B0F17;color:#F1F5F9;font-family:sans-serif;display:grid;place-items:center;min-height:100vh;margin:0;padding:24px;text-align:center}
          .btn{display:inline-block;margin:10px 6px 0;padding:14px 24px;background:#00E5FF;color:#06131E;font-weight:700;border-radius:12px;text-decoration:none}
          .btn-alt{background:#1B2436;color:#F1F5F9;border:1px solid #26324A}
        </style>
      </head>
      <body>
        <div>
          <h1>StreamBox Offline Cinema</h1>
          <p>You are connected to the local offline video network.</p>
          <a class="btn" href="/">Open Video Portal</a>
          <a class="btn btn-alt" href="/admin.html">Admin Panel</a>
        </div>
      </body>
      </html>
      """.trimIndent()
    val bytes = html.toByteArray(StandardCharsets.UTF_8)
    val header =
      buildString {
        append("HTTP/1.1 200 OK\r\n")
        append("Content-Type: text/html; charset=utf-8\r\n")
        append("Content-Length: ${bytes.size}\r\n")
        append("Cache-Control: no-store, no-cache, must-revalidate\r\n")
        append("Connection: close\r\n\r\n")
      }
    output.write(header.toByteArray(StandardCharsets.US_ASCII))
    output.write(bytes)
    output.flush()
  }

  private fun serveAsset(output: OutputStream, assetPath: String, contentType: String) {
    val bytes =
      try {
        context.assets.open(assetPath).use { it.readBytes() }
      } catch (_: IOException) {
        sendEmpty(output, 404, "Not Found")
        return
      }
    val header =
      buildString {
        append("HTTP/1.1 200 OK\r\n")
        append("Content-Type: $contentType\r\n")
        append("Content-Length: ${bytes.size}\r\n")
        append("X-Content-Type-Options: nosniff\r\n")
        append("X-Frame-Options: SAMEORIGIN\r\n")
        append("Cache-Control: no-cache\r\n")
        append("Connection: close\r\n\r\n")
      }
    output.write(header.toByteArray(StandardCharsets.US_ASCII))
    output.write(bytes)
    output.flush()
  }

  private fun serveStaticFile(
    output: OutputStream,
    file: File,
    contentType: String,
    clientIp: String,
  ) {
    val len = file.length()
    val header =
      buildString {
        append("HTTP/1.1 200 OK\r\n")
        append("Content-Type: $contentType\r\n")
        append("Content-Length: $len\r\n")
        append("Cache-Control: public, max-age=3600\r\n")
        append("X-Content-Type-Options: nosniff\r\n")
        append("Connection: close\r\n\r\n")
      }
    output.write(header.toByteArray(StandardCharsets.US_ASCII))
    file.inputStream().use { it.copyTo(output, 32 * 1024) }
    output.flush()
    clientTracker.recordBytesStreamed(clientIp, len)
  }

  private fun serveDownloadFile(
    output: OutputStream,
    file: File,
    mimeType: String,
    downloadName: String,
    clientIp: String,
  ) {
    val len = file.length()
    val header =
      buildString {
        append("HTTP/1.1 200 OK\r\n")
        append("Content-Type: $mimeType\r\n")
        append("Content-Length: $len\r\n")
        append("Content-Disposition: attachment; filename=\"$downloadName\"\r\n")
        append("X-Content-Type-Options: nosniff\r\n")
        append("Connection: close\r\n\r\n")
      }
    output.write(header.toByteArray(StandardCharsets.US_ASCII))
    clientTracker.beginStream()
    try {
      streamFileRegion(file, 0L, len, output, clientIp)
      output.flush()
    } finally {
      clientTracker.endStream()
    }
  }

  private fun serveVideoWithRange(
    output: OutputStream,
    file: File,
    mimeType: String,
    rangeHeader: String?,
    headOnly: Boolean,
    clientIp: String,
  ) {
    val totalSize = file.length()
    if (rangeHeader != null) {
      val range = RangeParser.parseSingleByteRange(rangeHeader, totalSize)
      if (range == null) {
        val header =
          "HTTP/1.1 416 Range Not Satisfiable\r\n" +
            "Content-Range: bytes */$totalSize\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
        return
      }

      val header =
        buildString {
          append("HTTP/1.1 206 Partial Content\r\n")
          append("Content-Type: $mimeType\r\n")
          append("Accept-Ranges: bytes\r\n")
          append("Content-Range: bytes ${range.start}-${range.end}/$totalSize\r\n")
          append("Content-Length: ${range.length}\r\n")
          append("X-Content-Type-Options: nosniff\r\n")
          append("Connection: close\r\n\r\n")
        }
      output.write(header.toByteArray(StandardCharsets.US_ASCII))
      if (!headOnly) {
        clientTracker.beginStream()
        try {
          streamFileRegion(file, range.start, range.length, output, clientIp)
        } finally {
          clientTracker.endStream()
        }
      }
      output.flush()
    } else {
      val header =
        buildString {
          append("HTTP/1.1 200 OK\r\n")
          append("Content-Type: $mimeType\r\n")
          append("Accept-Ranges: bytes\r\n")
          append("Content-Length: $totalSize\r\n")
          append("X-Content-Type-Options: nosniff\r\n")
          append("Connection: close\r\n\r\n")
        }
      output.write(header.toByteArray(StandardCharsets.US_ASCII))
      if (!headOnly) {
        clientTracker.beginStream()
        try {
          streamFileRegion(file, 0L, totalSize, output, clientIp)
        } finally {
          clientTracker.endStream()
        }
      }
      output.flush()
    }
  }

  private fun streamFileRegion(
    file: File,
    offset: Long,
    length: Long,
    output: OutputStream,
    clientIp: String,
  ) {
    RandomAccessFile(file, "r").use { raf ->
      raf.seek(offset)
      val buffer = ByteArray(64 * 1024)
      var remaining = length
      var chunkAccumulator = 0L
      try {
        while (remaining > 0) {
          val toRead = minOf(buffer.size.toLong(), remaining).toInt()
          val read = raf.read(buffer, 0, toRead)
          if (read == -1) break
          output.write(buffer, 0, read)
          remaining -= read
          chunkAccumulator += read
          if (chunkAccumulator >= 512 * 1024L) {
            clientTracker.recordBytesStreamed(clientIp, chunkAccumulator)
            chunkAccumulator = 0L
          }
        }
      } finally {
        if (chunkAccumulator > 0L) {
          clientTracker.recordBytesStreamed(clientIp, chunkAccumulator)
        }
      }
    }
  }

  private fun videoToJson(v: VideoEntity): JSONObject =
    JSONObject()
      .put("id", v.id)
      .put("title", v.title)
      .put("description", v.description)
      .put("category", v.category)
      .put("mimeType", v.mimeType)
      .put("sizeBytes", v.sizeBytes)
      .put("durationMs", v.durationMs)
      .put("viewCount", v.viewCount)
      .put("createdAt", v.createdAt)
      .put("hasThumbnail", v.thumbnailFileName != null)
      .put("hasSubtitle", v.subtitleFileName != null)

  private fun sharedFileToJson(f: SharedFileEntity): JSONObject =
    JSONObject()
      .put("id", f.id)
      .put("title", f.title)
      .put("originalFileName", f.originalFileName)
      .put("category", f.category)
      .put("mimeType", f.mimeType)
      .put("isImage", SecurityManager.isSafePreviewImageMime(f.mimeType))
      .put("sizeBytes", f.sizeBytes)
      .put("createdAt", f.createdAt)

  private fun sendJson(output: OutputStream, code: Int, reason: String, json: JSONObject) {
    val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
    val header =
      "HTTP/1.1 $code $reason\r\n" +
        "Content-Type: application/json; charset=utf-8\r\n" +
        "Content-Length: ${bytes.size}\r\n" +
        "Cache-Control: no-store\r\n" +
        "X-Content-Type-Options: nosniff\r\n" +
        "Connection: close\r\n\r\n"
    output.write(header.toByteArray(StandardCharsets.US_ASCII))
    output.write(bytes)
    output.flush()
  }

  private fun sendJsonArray(output: OutputStream, code: Int, reason: String, arr: JSONArray) {
    val bytes = arr.toString().toByteArray(StandardCharsets.UTF_8)
    val header =
      "HTTP/1.1 $code $reason\r\n" +
        "Content-Type: application/json; charset=utf-8\r\n" +
        "Content-Length: ${bytes.size}\r\n" +
        "Cache-Control: no-store\r\n" +
        "X-Content-Type-Options: nosniff\r\n" +
        "Connection: close\r\n\r\n"
    output.write(header.toByteArray(StandardCharsets.US_ASCII))
    output.write(bytes)
    output.flush()
  }

  private fun sendEmpty(output: OutputStream, code: Int, reason: String) {
    val header = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
    output.write(header.toByteArray(StandardCharsets.US_ASCII))
    output.flush()
  }

  private fun readLineAscii(input: InputStream): String? {
    val baos = ByteArrayOutputStream()
    while (true) {
      val b = input.read()
      if (b == -1) return if (baos.size() == 0) null else baos.toString("US-ASCII")
      if (b == '\n'.code) break
      if (b != '\r'.code) baos.write(b)
      if (baos.size() > 8192) return null
    }
    return baos.toString("US-ASCII")
  }

  private fun readHeaders(input: InputStream): Map<String, String> {
    val map = mutableMapOf<String, String>()
    while (true) {
      val line = readLineAscii(input) ?: break
      if (line.isEmpty()) break
      val idx = line.indexOf(':')
      if (idx > 0) {
        map[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
      }
    }
    return map
  }

  private fun readBodyJson(input: InputStream, headers: Map<String, String>): JSONObject? {
    val len = headers["content-length"]?.toIntOrNull() ?: return null
    if (len <= 0 || len > 64 * 1024) return null
    val buf = ByteArray(len)
    var readTotal = 0
    while (readTotal < len) {
      val r = input.read(buf, readTotal, len - readTotal)
      if (r == -1) break
      readTotal += r
    }
    return runCatching { JSONObject(String(buf, 0, readTotal, StandardCharsets.UTF_8)) }.getOrNull()
  }

  private fun parseQueryParams(queryString: String): Map<String, String> {
    if (queryString.isBlank()) return emptyMap()
    return queryString
      .split('&')
      .mapNotNull { pair ->
        val idx = pair.indexOf('=')
        if (idx <= 0) null
        else {
          val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrNull()
          val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull()
          if (k != null && v != null) k to v else null
        }
      }
      .toMap()
  }

  private fun decodePathSegment(raw: String): String =
    runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)

  companion object {
    private const val TAG = "LocalVideoHttpServer"
  }
}
