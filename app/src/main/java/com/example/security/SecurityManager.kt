package com.example.security

import android.content.Context
import android.os.Build
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.securityDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "streambox_security")

data class SecuritySettings(
  val isAdminConfigured: Boolean = false,
  val adminUsername: String = "admin",
  val webAdminEnabled: Boolean = true,
  val allowGuestDownload: Boolean = true,
  val guestPinEnabled: Boolean = false,
  val maxUploadSizeMb: Long = 2048L,
  val serverPort: Int = 8080,
  val customHostName: String = "srs",
  val hotspotSsid: String = "StreamBox_Free",
  val hotspotOpenNoPassword: Boolean = true,
  val syncFolderUri: String? = null,
  val syncFolderPath: String = "",
  val autoSyncFolder: Boolean = true,
)

data class ApiSession(
  val token: String,
  val username: String,
  val createdAt: Long,
  val expiresAt: Long,
)

class SecurityManager(context: Context) {

  private val dataStore = context.securityDataStore
  private val secureRandom = SecureRandom()
  private val activeSessions = ConcurrentHashMap<String, ApiSession>()
  private val activeGuestTokens = ConcurrentHashMap<String, Long>()

  val settingsFlow: Flow<SecuritySettings> =
    dataStore.data.map { prefs ->
      SecuritySettings(
        isAdminConfigured = !prefs[KEY_PASSWORD_HASH].isNullOrBlank(),
        adminUsername = prefs[KEY_ADMIN_USERNAME] ?: "admin",
        webAdminEnabled = prefs[KEY_WEB_ADMIN_ENABLED] ?: true,
        allowGuestDownload = prefs[KEY_ALLOW_GUEST_DOWNLOAD] ?: true,
        guestPinEnabled =
          (prefs[KEY_GUEST_PIN_ENABLED] ?: false) && !prefs[KEY_GUEST_PIN_HASH].isNullOrBlank(),
        maxUploadSizeMb = prefs[KEY_MAX_UPLOAD_MB] ?: 2048L,
        serverPort = prefs[KEY_SERVER_PORT] ?: 8080,
        customHostName = prefs[KEY_CUSTOM_HOST_NAME]?.ifBlank { "srs" } ?: "srs",
        hotspotSsid = prefs[KEY_HOTSPOT_SSID]?.ifBlank { "StreamBox_Free" } ?: "StreamBox_Free",
        hotspotOpenNoPassword = prefs[KEY_HOTSPOT_OPEN] ?: true,
        syncFolderUri = prefs[KEY_SYNC_FOLDER_URI]?.takeIf { it.isNotBlank() },
        syncFolderPath = prefs[KEY_SYNC_FOLDER_PATH].orEmpty(),
        autoSyncFolder = prefs[KEY_AUTO_SYNC_FOLDER] ?: true,
      )
    }

  suspend fun isAdminConfigured(): Boolean {
    val prefs = dataStore.data.first()
    return !prefs[KEY_PASSWORD_HASH].isNullOrBlank()
  }

  suspend fun setupAdminCredentials(username: String, password: String): Result<Unit> {
    val cleanUser = username.trim()
    if (cleanUser.length < 3 || cleanUser.length > 32) {
      return Result.failure(IllegalArgumentException("Username must be 3-32 characters"))
    }
    if (password.length < 6) {
      return Result.failure(IllegalArgumentException("Password must be at least 6 characters"))
    }
    val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
    val algo = preferredPbkdf2Algorithm()
    val hash = pbkdf2(password, salt, algo)
    dataStore.edit { prefs ->
      prefs[KEY_ADMIN_USERNAME] = cleanUser
      prefs[KEY_PASSWORD_SALT] = Base64.encodeToString(salt, Base64.NO_WRAP)
      prefs[KEY_PASSWORD_HASH] = Base64.encodeToString(hash, Base64.NO_WRAP)
      prefs[KEY_PASSWORD_ALGO] = algo
    }
    return Result.success(Unit)
  }

  suspend fun verifyAdminCredentials(username: String, password: String): Boolean {
    val prefs = dataStore.data.first()
    val storedUser = prefs[KEY_ADMIN_USERNAME] ?: return false
    val saltB64 = prefs[KEY_PASSWORD_SALT] ?: return false
    val hashB64 = prefs[KEY_PASSWORD_HASH] ?: return false
    if (!storedUser.equals(username.trim(), ignoreCase = false)) return false
    val salt = Base64.decode(saltB64, Base64.NO_WRAP)
    val expectedHash = Base64.decode(hashB64, Base64.NO_WRAP)
    val algo = prefs[KEY_PASSWORD_ALGO] ?: preferredPbkdf2Algorithm()
    val candidateHash = pbkdf2(password, salt, algo)
    return MessageDigest.isEqual(expectedHash, candidateHash)
  }

  suspend fun verifyAdminPasswordOnly(password: String): Boolean {
    val prefs = dataStore.data.first()
    val saltB64 = prefs[KEY_PASSWORD_SALT] ?: return false
    val hashB64 = prefs[KEY_PASSWORD_HASH] ?: return false
    val salt = Base64.decode(saltB64, Base64.NO_WRAP)
    val expectedHash = Base64.decode(hashB64, Base64.NO_WRAP)
    val algo = prefs[KEY_PASSWORD_ALGO] ?: preferredPbkdf2Algorithm()
    val candidateHash = pbkdf2(password, salt, algo)
    return MessageDigest.isEqual(expectedHash, candidateHash)
  }

  suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> {
    if (!verifyAdminPasswordOnly(currentPassword)) {
      return Result.failure(IllegalArgumentException("Current password is incorrect"))
    }
    if (newPassword.length < 6) {
      return Result.failure(IllegalArgumentException("New password must be at least 6 characters"))
    }
    val prefs = dataStore.data.first()
    val username = prefs[KEY_ADMIN_USERNAME] ?: "admin"
    revokeAllWebSessions()
    return setupAdminCredentials(username, newPassword)
  }

  suspend fun setWebAdminEnabled(enabled: Boolean) {
    dataStore.edit { it[KEY_WEB_ADMIN_ENABLED] = enabled }
    if (!enabled) revokeAllWebSessions()
  }

  suspend fun setAllowGuestDownload(allowed: Boolean) {
    dataStore.edit { it[KEY_ALLOW_GUEST_DOWNLOAD] = allowed }
  }

  suspend fun configureGuestPin(pin: String): Result<Unit> {
    val clean = pin.trim()
    if (clean.length < 4 || clean.length > 12) {
      return Result.failure(IllegalArgumentException("Room PIN must be 4-12 characters"))
    }
    val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
    val algo = preferredPbkdf2Algorithm()
    val hash = pbkdf2(clean, salt, algo)
    dataStore.edit { prefs ->
      prefs[KEY_GUEST_PIN_ENABLED] = true
      prefs[KEY_GUEST_PIN_SALT] = Base64.encodeToString(salt, Base64.NO_WRAP)
      prefs[KEY_GUEST_PIN_HASH] = Base64.encodeToString(hash, Base64.NO_WRAP)
      prefs[KEY_GUEST_PIN_ALGO] = algo
    }
    activeGuestTokens.clear()
    return Result.success(Unit)
  }

  suspend fun disableGuestPin() {
    dataStore.edit { it[KEY_GUEST_PIN_ENABLED] = false }
    activeGuestTokens.clear()
  }

  suspend fun unlockGuestSession(pin: String): String? {
    val prefs = dataStore.data.first()
    val enabled = prefs[KEY_GUEST_PIN_ENABLED] ?: false
    if (!enabled) return null
    val saltB64 = prefs[KEY_GUEST_PIN_SALT] ?: return null
    val hashB64 = prefs[KEY_GUEST_PIN_HASH] ?: return null
    val salt = Base64.decode(saltB64, Base64.NO_WRAP)
    val expectedHash = Base64.decode(hashB64, Base64.NO_WRAP)
    val algo = prefs[KEY_GUEST_PIN_ALGO] ?: preferredPbkdf2Algorithm()
    val candidate = pbkdf2(pin.trim(), salt, algo)
    if (!MessageDigest.isEqual(expectedHash, candidate)) return null

    pruneGuestTokens()
    val tokenBytes = ByteArray(24).also { secureRandom.nextBytes(it) }
    val token =
      Base64.encodeToString(tokenBytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    activeGuestTokens[token] = System.currentTimeMillis() + GUEST_SESSION_TTL_MS
    return token
  }

  suspend fun isGuestRequestAuthorized(token: String?): Boolean {
    val settings = settingsFlow.first()
    if (!settings.guestPinEnabled) return true
    if (token.isNullOrBlank()) return false
    val exp = activeGuestTokens[token] ?: return false
    val now = System.currentTimeMillis()
    if (now > exp) {
      activeGuestTokens.remove(token)
      return false
    }
    activeGuestTokens[token] = now + GUEST_SESSION_TTL_MS
    return true
  }

  suspend fun setMaxUploadSizeMb(limitMb: Long) {
    val clamped = limitMb.coerceIn(100L, 8192L)
    dataStore.edit { it[KEY_MAX_UPLOAD_MB] = clamped }
  }

  suspend fun setCustomHostName(hostName: String): Result<String> {
    val clean = sanitizeHostLabel(hostName)
    if (clean.length < 2) {
      return Result.failure(IllegalArgumentException("Host name must be at least 2 characters (a-z, 0-9, -)"))
    }
    dataStore.edit { it[KEY_CUSTOM_HOST_NAME] = clean }
    return Result.success(clean)
  }

  suspend fun setHotspotSsid(ssid: String): Result<String> {
    val clean = sanitizeWifiSsid(ssid)
    if (clean.isBlank()) {
      return Result.failure(IllegalArgumentException("Wi-Fi name cannot be empty"))
    }
    dataStore.edit { it[KEY_HOTSPOT_SSID] = clean }
    return Result.success(clean)
  }

  suspend fun setHotspotOpenNoPassword(open: Boolean) {
    dataStore.edit { it[KEY_HOTSPOT_OPEN] = open }
  }

  suspend fun setSyncFolder(uriString: String?, displayPath: String) {
    val cleanPath = sanitizeDisplayName(displayPath, 260)
    dataStore.edit { prefs ->
      if (uriString.isNullOrBlank()) prefs.remove(KEY_SYNC_FOLDER_URI)
      else prefs[KEY_SYNC_FOLDER_URI] = uriString
      prefs[KEY_SYNC_FOLDER_PATH] = cleanPath
    }
  }

  suspend fun clearSyncFolder() {
    dataStore.edit { prefs ->
      prefs.remove(KEY_SYNC_FOLDER_URI)
      prefs.remove(KEY_SYNC_FOLDER_PATH)
    }
  }

  suspend fun setAutoSyncFolder(enabled: Boolean) {
    dataStore.edit { it[KEY_AUTO_SYNC_FOLDER] = enabled }
  }

  suspend fun getSyncedSignatures(): Set<String> {
    return dataStore.data.first()[KEY_SYNCED_SIGNATURES] ?: emptySet()
  }

  suspend fun addSyncedSignatures(signatures: Collection<String>) {
    if (signatures.isEmpty()) return
    dataStore.edit { prefs ->
      val current = prefs[KEY_SYNCED_SIGNATURES] ?: emptySet()
      val merged = (current + signatures).toList().takeLast(2000).toSet()
      prefs[KEY_SYNCED_SIGNATURES] = merged
    }
  }

  suspend fun clearSyncedSignatures() {
    dataStore.edit { it.remove(KEY_SYNCED_SIGNATURES) }
  }

  suspend fun createWebSession(username: String, password: String): ApiSession? {
    val settings = settingsFlow.first()
    if (!settings.webAdminEnabled) return null
    if (!verifyAdminCredentials(username, password)) return null
    pruneExpiredSessions()
    val tokenBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
    val token =
      Base64.encodeToString(tokenBytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    val now = System.currentTimeMillis()
    val session =
      ApiSession(
        token = token,
        username = username.trim(),
        createdAt = now,
        expiresAt = now + SESSION_TTL_MS,
      )
    activeSessions[token] = session
    return session
  }

  fun validateBearerToken(authHeader: String?): ApiSession? {
    if (authHeader.isNullOrBlank() || !authHeader.startsWith("Bearer ", ignoreCase = true)) {
      return null
    }
    val token = authHeader.substring(7).trim()
    val session = activeSessions[token] ?: return null
    val now = System.currentTimeMillis()
    if (now > session.expiresAt) {
      activeSessions.remove(token)
      return null
    }
    val refreshed = session.copy(expiresAt = now + SESSION_TTL_MS)
    activeSessions[token] = refreshed
    return refreshed
  }

  fun revokeSession(authHeader: String?) {
    if (authHeader.isNullOrBlank() || !authHeader.startsWith("Bearer ", ignoreCase = true)) return
    activeSessions.remove(authHeader.substring(7).trim())
  }

  fun revokeAllWebSessions() {
    activeSessions.clear()
  }

  fun activeWebSessionCount(): Int {
    pruneExpiredSessions()
    return activeSessions.size
  }

  private fun pruneExpiredSessions() {
    val now = System.currentTimeMillis()
    val iterator = activeSessions.entries.iterator()
    while (iterator.hasNext()) {
      if (iterator.next().value.expiresAt < now) {
        iterator.remove()
      }
    }
  }

  private fun pruneGuestTokens() {
    val now = System.currentTimeMillis()
    val iterator = activeGuestTokens.entries.iterator()
    while (iterator.hasNext()) {
      if (iterator.next().value < now) {
        iterator.remove()
      }
    }
  }

  private fun preferredPbkdf2Algorithm(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) "PBKDF2WithHmacSHA256"
    else "PBKDF2WithHmacSHA1"

  private suspend fun pbkdf2(password: String, salt: ByteArray, algorithm: String): ByteArray =
    withContext(Dispatchers.Default) {
      val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, HASH_BITS)
      val factory =
        try {
          SecretKeyFactory.getInstance(algorithm)
        } catch (_: NoSuchAlgorithmException) {
          SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
        }
      factory.generateSecret(spec).encoded
    }

  companion object {
    private val KEY_ADMIN_USERNAME = stringPreferencesKey("admin_username")
    private val KEY_PASSWORD_SALT = stringPreferencesKey("password_salt")
    private val KEY_PASSWORD_HASH = stringPreferencesKey("password_hash")
    private val KEY_PASSWORD_ALGO = stringPreferencesKey("password_algo")
    private val KEY_WEB_ADMIN_ENABLED = booleanPreferencesKey("web_admin_enabled")
    private val KEY_ALLOW_GUEST_DOWNLOAD = booleanPreferencesKey("allow_guest_download")
    private val KEY_GUEST_PIN_ENABLED = booleanPreferencesKey("guest_pin_enabled")
    private val KEY_GUEST_PIN_SALT = stringPreferencesKey("guest_pin_salt")
    private val KEY_GUEST_PIN_HASH = stringPreferencesKey("guest_pin_hash")
    private val KEY_GUEST_PIN_ALGO = stringPreferencesKey("guest_pin_algo")
    private val KEY_MAX_UPLOAD_MB = longPreferencesKey("max_upload_mb")
    private val KEY_SERVER_PORT = intPreferencesKey("server_port")
    private val KEY_CUSTOM_HOST_NAME = stringPreferencesKey("custom_host_name")
    private val KEY_HOTSPOT_SSID = stringPreferencesKey("hotspot_ssid")
    private val KEY_HOTSPOT_OPEN = booleanPreferencesKey("hotspot_open_no_password")
    private val KEY_SYNC_FOLDER_URI = stringPreferencesKey("sync_folder_uri")
    private val KEY_SYNC_FOLDER_PATH = stringPreferencesKey("sync_folder_path")
    private val KEY_AUTO_SYNC_FOLDER = booleanPreferencesKey("auto_sync_folder")
    private val KEY_SYNCED_SIGNATURES =
      androidx.datastore.preferences.core.stringSetPreferencesKey("synced_folder_signatures")

    private const val SALT_BYTES = 16
    private const val PBKDF2_ITERATIONS = 120_000
    private const val HASH_BITS = 256
    private const val SESSION_TTL_MS = 30 * 60 * 1000L
    private const val GUEST_SESSION_TTL_MS = 6 * 60 * 60 * 1000L

    private val ALLOWED_VIDEO_MIMES =
      setOf(
        "video/mp4",
        "video/webm",
        "video/x-matroska",
        "video/mkv",
        "video/quicktime",
        "video/3gpp",
        "video/x-m4v",
        "video/mpeg",
      )

    private val ALLOWED_VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp")
    private val ALLOWED_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    private val ALLOWED_SUBTITLE_EXTENSIONS = setOf("srt", "vtt")
    private val ALLOWED_APP_ARCHIVE_EXTENSIONS =
      setOf("apk", "apks", "xapk", "zip", "rar", "7z", "tar", "gz")
    private val ALLOWED_AUDIO_EXTENSIONS = setOf("mp3", "m4a", "wav", "ogg", "aac", "flac")
    private val ALLOWED_DOC_EXTENSIONS =
      setOf("pdf", "txt", "csv", "json", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "epub", "srt", "vtt")
    private val BLOCKED_WEB_OR_SCRIPT_EXTENSIONS =
      setOf("html", "htm", "xhtml", "js", "mjs", "svg", "php", "jsp", "asp", "aspx", "sh", "bat", "cmd", "exe", "msi", "vbs", "ps1")

    fun safeResolveFile(baseDir: File, untrustedName: String): File? {
      if (
        untrustedName.isBlank() ||
          untrustedName.contains('\u0000') ||
          untrustedName.contains('/') ||
          untrustedName.contains('\\') ||
          untrustedName.contains("..")
      ) {
        return null
      }
      val baseCanonical = baseDir.canonicalFile
      val target = File(baseCanonical, untrustedName).canonicalFile
      val basePath = baseCanonical.path
      val targetPath = target.path
      if (!targetPath.startsWith(basePath + File.separator)) {
        return null
      }
      return target
    }

    fun isValidVideoFormat(mimeType: String?, fileName: String?): Boolean {
      val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
      val cleanMime = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
      val mimeOk =
        cleanMime.startsWith("video/") &&
          (cleanMime in ALLOWED_VIDEO_MIMES || ext in ALLOWED_VIDEO_EXTENSIONS)
      val extOk = ext in ALLOWED_VIDEO_EXTENSIONS
      return mimeOk || extOk
    }

    fun isValidThumbnailFormat(mimeType: String?, fileName: String?): Boolean {
      val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
      val cleanMime = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
      return cleanMime.startsWith("image/") || ext in ALLOWED_IMAGE_EXTENSIONS
    }

    fun isValidSubtitleFormat(mimeType: String?, fileName: String?): Boolean {
      val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
      val cleanMime = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
      return cleanMime == "text/vtt" ||
        cleanMime == "application/x-subrip" ||
        ext in ALLOWED_SUBTITLE_EXTENSIONS
    }

    fun isValidSharedFileFormat(fileName: String?, mimeType: String? = null): Boolean {
      val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
      if (ext in BLOCKED_WEB_OR_SCRIPT_EXTENSIONS) return false
      val allAllowed =
        ALLOWED_IMAGE_EXTENSIONS +
          ALLOWED_APP_ARCHIVE_EXTENSIONS +
          ALLOWED_AUDIO_EXTENSIONS +
          ALLOWED_DOC_EXTENSIONS
      if (ext in allAllowed) return true
      val cleanMime = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
      if (cleanMime == "image/svg+xml" || cleanMime.contains("javascript") || cleanMime == "text/html") {
        return false
      }
      return cleanMime.startsWith("image/") || cleanMime.startsWith("audio/") || cleanMime == "application/pdf"
    }

    fun classifySharedFile(fileName: String?, mimeType: String?, requestedCategory: String? = null): Pair<String, String> {
      val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
      val cleanMime = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
      val resolvedCategory =
        when {
          ext in ALLOWED_IMAGE_EXTENSIONS || (cleanMime.startsWith("image/") && cleanMime != "image/svg+xml") -> "Photos"
          ext in ALLOWED_APP_ARCHIVE_EXTENSIONS -> "Apps"
          ext in ALLOWED_AUDIO_EXTENSIONS || cleanMime.startsWith("audio/") -> "Audio"
          ext in ALLOWED_DOC_EXTENSIONS || cleanMime == "application/pdf" -> "Documents"
          !requestedCategory.isNullOrBlank() -> sanitizeDisplayName(requestedCategory, 32).ifBlank { "Files" }
          else -> "Files"
        }
      val safeMime =
        when (ext) {
          "jpg", "jpeg" -> "image/jpeg"
          "png" -> "image/png"
          "webp" -> "image/webp"
          "gif" -> "image/gif"
          "bmp" -> "image/bmp"
          "pdf" -> "application/pdf"
          "mp3" -> "audio/mpeg"
          "m4a" -> "audio/mp4"
          "wav" -> "audio/wav"
          "ogg" -> "audio/ogg"
          "txt", "csv" -> "text/plain; charset=utf-8"
          else -> "application/octet-stream"
        }
      return resolvedCategory to safeMime
    }

    fun isSafePreviewImageMime(mimeType: String): Boolean =
      mimeType in setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/bmp")

    fun sanitizeHostLabel(input: String): String {
      var cleaned = input.trim().lowercase()
      cleaned = cleaned.removePrefix("http://").removePrefix("https://")
      cleaned =
        cleaned.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
      cleaned = cleaned.removeSuffix(".srs").removeSuffix(".local")
      return cleaned.replace(Regex("[^a-z0-9-]"), "").trim('-').take(32)
    }

    fun sanitizeWifiSsid(input: String): String {
      return input.replace(Regex("[\\r\\n\\t\\u0000]"), "").trim().take(32)
    }

    fun sanitizeDisplayName(input: String, maxLength: Int = 120): String {
      return input.replace(Regex("[\\r\\n\\t\\u0000]"), " ").trim().take(maxLength)
    }

    fun treeIdToDisplayPath(treeDocId: String): String {
      val clean = treeDocId.trim()
      return when {
        clean.startsWith("primary:", ignoreCase = true) -> {
          val rel = clean.substringAfter(':').trim('/')
          if (rel.isEmpty()) "/storage/emulated/0/" else "/storage/emulated/0/$rel/"
        }
        clean.contains(':') -> {
          val vol = clean.substringBefore(':')
          val rel = clean.substringAfter(':').trim('/')
          if (rel.isEmpty()) "/storage/$vol/" else "/storage/$vol/$rel/"
        }
        else -> clean
      }
    }

    fun extractRelativeStoragePath(rawPath: String): String? {
      val normalized = rawPath.trim().replace('\\', '/')
      if (normalized.isBlank()) return null
      val prefixes = listOf("/storage/emulated/0/", "/sdcard/", "storage/emulated/0/", "sdcard/")
      for (prefix in prefixes) {
        if (normalized.startsWith(prefix, ignoreCase = true)) {
          return normalized.substring(prefix.length).trim('/')
        }
      }
      return normalized.trim('/').takeIf { it.isNotBlank() }
    }
  }
}
