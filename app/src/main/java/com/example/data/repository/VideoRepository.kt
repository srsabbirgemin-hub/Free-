package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.graphics.scale
import com.example.data.local.GuestRequestDao
import com.example.data.local.GuestRequestEntity
import com.example.data.local.SharedFileDao
import com.example.data.local.SharedFileEntity
import com.example.data.local.VideoDao
import com.example.data.local.VideoEntity
import com.example.security.SecurityManager
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class StorageStats(
  val videoCount: Int = 0,
  val usedByVideosBytes: Long = 0L,
  val freeDeviceBytes: Long = 0L,
  val totalDeviceBytes: Long = 0L,
)

data class FolderSyncSummary(
  val scannedCount: Int = 0,
  val addedVideos: Int = 0,
  val addedFiles: Int = 0,
  val skippedCount: Int = 0,
  val errorCount: Int = 0,
  val folderLabel: String = "",
)

class VideoRepository(
  private val context: Context,
  private val videoDao: VideoDao,
  private val guestRequestDao: GuestRequestDao,
  private val sharedFileDao: SharedFileDao,
  private val securityManager: SecurityManager,
) {

  val videosDir: File = File(context.filesDir, "videos").apply { mkdirs() }
  val thumbnailsDir: File = File(context.filesDir, "thumbnails").apply { mkdirs() }
  val subtitlesDir: File = File(context.filesDir, "subtitles").apply { mkdirs() }
  val sharedFilesDir: File = File(context.filesDir, "shared_files").apply { mkdirs() }

  private val folderSyncMutex = Mutex()

  val videosFlow: Flow<List<VideoEntity>> = videoDao.observeAllByRecent()
  val categoriesFlow: Flow<List<String>> = videoDao.observeCategories()
  val totalVideoBytesFlow: Flow<Long> = videoDao.observeTotalSizeBytes()
  val videoCountFlow: Flow<Int> = videoDao.observeVideoCount()
  val guestRequestsFlow: Flow<List<GuestRequestEntity>> = guestRequestDao.observeAll()
  val sharedFilesFlow: Flow<List<SharedFileEntity>> = sharedFileDao.observeAll()
  val sharedFilesBytesFlow: Flow<Long> = sharedFileDao.observeTotalSizeBytes()

  suspend fun getVideos(sortBy: String = "recent"): List<VideoEntity> =
    if (sortBy == "popular") videoDao.getAllByPopular() else videoDao.getAllByRecent()

  suspend fun getVideoById(id: String): VideoEntity? = videoDao.getById(id)

  suspend fun getSharedFiles(): List<SharedFileEntity> = sharedFileDao.getAll()

  suspend fun getSharedFileById(id: String): SharedFileEntity? = sharedFileDao.getById(id)

  fun getSharedFile(entity: SharedFileEntity): File? =
    SecurityManager.safeResolveFile(sharedFilesDir, entity.storedFileName)

  suspend fun getCategories(): List<String> = videoDao.getCategories()

  suspend fun incrementView(id: String) = videoDao.incrementViewCount(id)

  suspend fun addGuestRequest(senderName: String, message: String, senderIp: String) {
    val cleanSender = SecurityManager.sanitizeDisplayName(senderName.ifBlank { "Guest" }, 40)
    val cleanMessage = SecurityManager.sanitizeDisplayName(message, 280)
    if (cleanMessage.isBlank()) return
    guestRequestDao.insert(
      GuestRequestEntity(
        senderName = cleanSender.ifBlank { "Guest" },
        message = cleanMessage,
        senderIp = senderIp,
      )
    )
  }

  suspend fun setGuestRequestResolved(id: Long, resolved: Boolean) =
    guestRequestDao.setResolved(id, resolved)

  suspend fun deleteGuestRequest(id: Long) = guestRequestDao.deleteById(id)

  fun getVideoFile(video: VideoEntity): File? =
    SecurityManager.safeResolveFile(videosDir, video.fileName)

  fun getThumbnailFile(video: VideoEntity): File? =
    video.thumbnailFileName?.let { SecurityManager.safeResolveFile(thumbnailsDir, it) }

  fun getSubtitleFile(video: VideoEntity): File? =
    video.subtitleFileName?.let { SecurityManager.safeResolveFile(subtitlesDir, it) }

  fun getStorageStats(videoCount: Int, usedByVideosBytes: Long): StorageStats {
    val stat = StatFs(context.filesDir.absolutePath)
    return StorageStats(
      videoCount = videoCount,
      usedByVideosBytes = usedByVideosBytes,
      freeDeviceBytes = stat.availableBytes,
      totalDeviceBytes = stat.totalBytes,
    )
  }

  suspend fun importVideoFromUri(
    videoUri: Uri,
    thumbnailUri: Uri?,
    subtitleUri: Uri? = null,
    title: String,
    description: String,
    category: String,
    displayNameOverride: String? = null,
    mimeTypeOverride: String? = null,
    sizeBytesOverride: Long = -1L,
    onProgress: (Float) -> Unit,
  ): Result<VideoEntity> =
    withContext(Dispatchers.IO) {
      val cleanTitle = SecurityManager.sanitizeDisplayName(title, 120)
      if (cleanTitle.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("Video title cannot be empty"))
      }
      val cleanDesc = SecurityManager.sanitizeDisplayName(description, 1000)
      val cleanCategory =
        SecurityManager.sanitizeDisplayName(category.ifBlank { "General" }, 40).ifBlank { "General" }

      val resolver = context.contentResolver
      val localFile = if (videoUri.scheme == "file") videoUri.path?.let(::File) else null
      var originalName: String? = displayNameOverride ?: localFile?.name
      var declaredSize = if (sizeBytesOverride > 0) sizeBytesOverride else (localFile?.length() ?: -1L)
      val mimeType =
        mimeTypeOverride
          ?: resolver.getType(videoUri)
          ?: originalName?.let { URLConnection.guessContentTypeFromName(it) }
          ?: "video/mp4"

      if (originalName.isNullOrBlank() || declaredSize <= 0) {
        runCatching {
          resolver
            .query(videoUri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
              if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && originalName.isNullOrBlank()) {
                  originalName = cursor.getString(nameIdx)
                }
                if (sizeIdx >= 0 && declaredSize <= 0) {
                  declaredSize = cursor.getLong(sizeIdx)
                }
              }
            }
        }
      }

      if (!SecurityManager.isValidVideoFormat(mimeType, originalName)) {
        return@withContext Result.failure(
          IllegalArgumentException("Unsupported video format. Allowed: MP4, MKV, WebM, MOV, M4V, 3GP.")
        )
      }

      val maxBytes = securityManager.settingsFlow.first().maxUploadSizeMb * 1024L * 1024L
      if (declaredSize > 0 && declaredSize > maxBytes) {
        return@withContext Result.failure(
          IllegalArgumentException(
            "Video exceeds configured limit (${maxBytes / (1024 * 1024)} MB)."
          )
        )
      }

      val freeBytes = StatFs(context.filesDir.absolutePath).availableBytes
      if (declaredSize > 0 && declaredSize + 32L * 1024 * 1024 > freeBytes) {
        return@withContext Result.failure(
          IllegalArgumentException("Not enough free device storage to import this video.")
        )
      }

      val id = UUID.randomUUID().toString()
      val ext =
        originalName
          ?.substringAfterLast('.', "")
          ?.lowercase()
          ?.takeIf { it in setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp") }
          ?: when {
            mimeType.contains("webm") -> "webm"
            mimeType.contains("matroska") -> "mkv"
            mimeType.contains("quicktime") -> "mov"
            mimeType.contains("3gpp") -> "3gp"
            else -> "mp4"
          }

      val targetFileName = "vid_$id.$ext"
      val destFile =
        SecurityManager.safeResolveFile(videosDir, targetFileName)
          ?: return@withContext Result.failure(SecurityException("Invalid destination path"))

      var copiedBytes = 0L
      try {
        val stream =
          if (localFile != null && localFile.canRead()) {
            FileInputStream(localFile)
          } else {
            resolver.openInputStream(videoUri)
          }
            ?: return@withContext Result.failure(IllegalStateException("Unable to read selected video"))

        stream.use { input ->
          FileOutputStream(destFile).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
              val read = input.read(buffer)
              if (read == -1) break
              copiedBytes += read
              if (copiedBytes > maxBytes) {
                throw IllegalArgumentException(
                  "Video exceeds configured limit (${maxBytes / (1024 * 1024)} MB)."
                )
              }
              output.write(buffer, 0, read)
              if (declaredSize > 0) {
                onProgress((copiedBytes.toFloat() / declaredSize.toFloat()).coerceIn(0f, 0.92f))
              }
            }
          }
        }

        val durationMs = extractDurationMs(destFile)
        val thumbFileName =
          if (thumbnailUri != null) {
            saveCustomThumbnail(id, thumbnailUri) ?: generateVideoFrameThumbnail(id, destFile)
          } else {
            generateVideoFrameThumbnail(id, destFile)
          }
        val subtitleFileName = subtitleUri?.let { saveSubtitleAsWebVtt(id, it) }

        val normalizedMime =
          when (ext) {
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"
            else -> "video/mp4"
          }

        val entity =
          VideoEntity(
            id = id,
            title = cleanTitle,
            description = cleanDesc,
            category = cleanCategory,
            fileName = targetFileName,
            thumbnailFileName = thumbFileName,
            subtitleFileName = subtitleFileName,
            mimeType = normalizedMime,
            sizeBytes = copiedBytes,
            durationMs = durationMs,
            viewCount = 0L,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
          )
        videoDao.upsert(entity)
        onProgress(1f)
        Result.success(entity)
      } catch (e: Exception) {
        destFile.delete()
        Result.failure(e)
      }
    }

  suspend fun importVideoFromUrl(
    rawUrl: String,
    title: String,
    description: String,
    category: String,
    onProgress: (Float) -> Unit,
  ): Result<VideoEntity> =
    withContext(Dispatchers.IO) {
      val initialValidation = VideoUrlValidator.validatePublicHttpUrl(rawUrl)
      if (initialValidation is VideoUrlValidator.ValidationResult.Rejected) {
        return@withContext Result.failure(IllegalArgumentException(initialValidation.reason))
      }
      var currentUrl = (initialValidation as VideoUrlValidator.ValidationResult.Valid).url

      val cleanDesc = SecurityManager.sanitizeDisplayName(description, 1000)
      val cleanCategory =
        SecurityManager.sanitizeDisplayName(category.ifBlank { "General" }, 40).ifBlank { "General" }
      val maxBytes = securityManager.settingsFlow.first().maxUploadSizeMb * 1024L * 1024L
      val allowedExtensions = setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp")

      var connection: HttpURLConnection? = null
      var destFile: File? = null
      try {
        var redirects = 0
        while (true) {
          if (!VideoUrlValidator.isPublicInetAddressSafe(currentUrl.host)) {
            return@withContext Result.failure(
              IllegalArgumentException("Private or unreachable network hosts cannot be downloaded.")
            )
          }

          val conn =
            (currentUrl.openConnection() as HttpURLConnection).apply {
              instanceFollowRedirects = false
              connectTimeout = 15_000
              readTimeout = 30_000
              requestMethod = "GET"
              setRequestProperty("User-Agent", "StreamBox-OfflineDownloader/1.0")
            }

          val code = conn.responseCode
          if (code in setOf(301, 302, 303, 307, 308)) {
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (location.isNullOrBlank() || redirects >= 5) {
              return@withContext Result.failure(
                IllegalArgumentException("Too many redirects or invalid redirect location.")
              )
            }
            val nextParsed = runCatching { URL(currentUrl, location) }.getOrNull()
              ?: return@withContext Result.failure(IllegalArgumentException("Invalid redirect URL."))
            val nextCheck = VideoUrlValidator.validatePublicHttpUrl(nextParsed.toString())
            if (nextCheck is VideoUrlValidator.ValidationResult.Rejected) {
              return@withContext Result.failure(IllegalArgumentException(nextCheck.reason))
            }
            currentUrl = (nextCheck as VideoUrlValidator.ValidationResult.Valid).url
            redirects++
            continue
          }

          if (code !in 200..299) {
            conn.disconnect()
            return@withContext Result.failure(
              IllegalStateException("Download failed (HTTP $code). Check that the link is public.")
            )
          }

          connection = conn
          break
        }

        val activeConn = connection!!
        val rawContentType = activeConn.contentType?.substringBefore(';')?.trim()?.lowercase() ?: ""
        val urlFileName = currentUrl.path.substringAfterLast('/', "")
        val urlExt = urlFileName.substringAfterLast('.', "").lowercase()
        val hasVideoExt = urlExt in allowedExtensions
        val isVideoMime = rawContentType.startsWith("video/")
        val isOctetWithVideoExt =
          (rawContentType == "application/octet-stream" ||
            rawContentType == "binary/octet-stream" ||
            rawContentType == "application/mp4") && hasVideoExt

        if (!isVideoMime && !isOctetWithVideoExt) {
          return@withContext Result.failure(
            IllegalArgumentException(
              "এই লিংকটি সরাসরি ভিডিও ফাইল নয় ($rawContentType)। সরাসরি .mp4 বা .webm ভিডিও লিংক ব্যবহার করুন।"
            )
          )
        }

        val contentLength =
          if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            activeConn.contentLengthLong
          } else {
            activeConn.contentLength.toLong()
          }

        if (contentLength > 0 && contentLength > maxBytes) {
          return@withContext Result.failure(
            IllegalArgumentException(
              "Video exceeds configured limit (${maxBytes / (1024 * 1024)} MB)."
            )
          )
        }

        val freeBytes = StatFs(context.filesDir.absolutePath).availableBytes
        if (contentLength > 0 && contentLength + 32L * 1024 * 1024 > freeBytes) {
          return@withContext Result.failure(
            IllegalArgumentException("Not enough free device storage to download this video.")
          )
        }

        val ext =
          urlExt.takeIf { it in allowedExtensions }
            ?: when {
              rawContentType.contains("webm") -> "webm"
              rawContentType.contains("matroska") -> "mkv"
              rawContentType.contains("quicktime") -> "mov"
              rawContentType.contains("3gpp") -> "3gp"
              else -> "mp4"
            }

        val fallbackTitle =
          urlFileName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .ifBlank { "Downloaded Video" }
        val cleanTitle =
          SecurityManager.sanitizeDisplayName(title.ifBlank { fallbackTitle }, 120)
            .ifBlank { "Downloaded Video" }

        val id = UUID.randomUUID().toString()
        val targetFileName = "vid_$id.$ext"
        val resolvedDest =
          SecurityManager.safeResolveFile(videosDir, targetFileName)
            ?: return@withContext Result.failure(SecurityException("Invalid destination path"))
        destFile = resolvedDest

        var downloadedBytes = 0L
        activeConn.inputStream.use { input ->
          FileOutputStream(resolvedDest).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
              val read = input.read(buffer)
              if (read == -1) break
              downloadedBytes += read
              if (downloadedBytes > maxBytes) {
                throw IllegalArgumentException(
                  "Video exceeds configured limit (${maxBytes / (1024 * 1024)} MB)."
                )
              }
              output.write(buffer, 0, read)
              if (contentLength > 0) {
                onProgress((downloadedBytes.toFloat() / contentLength.toFloat()).coerceIn(0f, 0.92f))
              }
            }
          }
        }

        if (downloadedBytes == 0L) {
          resolvedDest.delete()
          return@withContext Result.failure(IllegalStateException("Downloaded file is empty."))
        }

        val durationMs = extractDurationMs(resolvedDest)
        val thumbFileName = generateVideoFrameThumbnail(id, resolvedDest)
        val normalizedMime =
          when (ext) {
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"
            else -> "video/mp4"
          }

        val entity =
          VideoEntity(
            id = id,
            title = cleanTitle,
            description = cleanDesc,
            category = cleanCategory,
            fileName = targetFileName,
            thumbnailFileName = thumbFileName,
            subtitleFileName = null,
            mimeType = normalizedMime,
            sizeBytes = downloadedBytes,
            durationMs = durationMs,
            viewCount = 0L,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
          )
        videoDao.upsert(entity)
        onProgress(1f)
        Result.success(entity)
      } catch (e: Exception) {
        destFile?.delete()
        Result.failure(e)
      } finally {
        connection?.disconnect()
      }
    }

  suspend fun updateVideoMetadata(
    id: String,
    title: String,
    description: String,
    category: String,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      val cleanTitle = SecurityManager.sanitizeDisplayName(title, 120)
      if (cleanTitle.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("Video title cannot be empty"))
      }
      val cleanDesc = SecurityManager.sanitizeDisplayName(description, 1000)
      val cleanCategory =
        SecurityManager.sanitizeDisplayName(category.ifBlank { "General" }, 40).ifBlank { "General" }
      videoDao.updateMetadata(id, cleanTitle, cleanDesc, cleanCategory)
      Result.success(Unit)
    }

  suspend fun deleteVideo(video: VideoEntity) =
    withContext(Dispatchers.IO) {
      videoDao.deleteById(video.id)
      getVideoFile(video)?.delete()
      getThumbnailFile(video)?.delete()
      getSubtitleFile(video)?.delete()
    }

  suspend fun deleteSharedFile(file: SharedFileEntity) =
    withContext(Dispatchers.IO) {
      sharedFileDao.deleteById(file.id)
      getSharedFile(file)?.delete()
    }

  suspend fun importSharedFileFromUri(
    uri: Uri,
    title: String,
    categoryOverride: String?,
    displayNameOverride: String? = null,
    mimeTypeOverride: String? = null,
    sizeBytesOverride: Long = -1L,
    onProgress: (Float) -> Unit,
  ): Result<SharedFileEntity> =
    withContext(Dispatchers.IO) {
      val resolver = context.contentResolver
      val localFile = if (uri.scheme == "file") uri.path?.let(::File) else null
      var originalName: String? = displayNameOverride ?: localFile?.name
      var declaredSize = if (sizeBytesOverride > 0) sizeBytesOverride else (localFile?.length() ?: -1L)
      val mimeType =
        mimeTypeOverride
          ?: resolver.getType(uri)
          ?: originalName?.let { URLConnection.guessContentTypeFromName(it) }

      if (originalName.isNullOrBlank() || declaredSize <= 0) {
        runCatching {
          resolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
              if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && originalName.isNullOrBlank()) {
                  originalName = cursor.getString(nameIdx)
                }
                if (sizeIdx >= 0 && declaredSize <= 0) {
                  declaredSize = cursor.getLong(sizeIdx)
                }
              }
            }
        }
      }

      val resolvedName = originalName ?: "file_${System.currentTimeMillis()}"
      if (!SecurityManager.isValidSharedFileFormat(resolvedName, mimeType)) {
        return@withContext Result.failure(
          IllegalArgumentException(
            "Unsupported or blocked file type. Supported: Photos, APKs/ZIPs, PDFs, Audio, Docs."
          )
        )
      }

      val maxBytes = securityManager.settingsFlow.first().maxUploadSizeMb * 1024L * 1024L
      if (declaredSize > 0 && declaredSize > maxBytes) {
        return@withContext Result.failure(
          IllegalArgumentException("File exceeds configured limit (${maxBytes / (1024 * 1024)} MB).")
        )
      }
      val freeBytes = StatFs(context.filesDir.absolutePath).availableBytes
      if (declaredSize > 0 && declaredSize + 16L * 1024 * 1024 > freeBytes) {
        return@withContext Result.failure(
          IllegalArgumentException("Not enough free device storage.")
        )
      }

      val input =
        if (localFile != null && localFile.canRead()) {
          FileInputStream(localFile)
        } else {
          resolver.openInputStream(uri)
        }
          ?: return@withContext Result.failure(IllegalStateException("Unable to read selected file"))
      input.use { stream ->
        importSharedFileFromStream(
          inputStream = stream,
          contentLength = declaredSize,
          originalFileName = resolvedName,
          mimeType = mimeType,
          title = title,
          categoryOverride = categoryOverride,
          onProgress = onProgress,
        )
      }
    }

  private data class SyncCandidate(
    val uri: Uri,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val lastModified: Long,
    val relativePath: String,
    val subfolderName: String?,
  )

  suspend fun syncConfiguredFolder(
    forceRescan: Boolean = false,
    onProgress: (String) -> Unit = {},
  ): Result<FolderSyncSummary> =
    withContext(Dispatchers.IO) {
      folderSyncMutex.withLock {
        val settings = securityManager.settingsFlow.first()
        val treeUriString = settings.syncFolderUri
        val rawPath = settings.syncFolderPath.trim()

        if (treeUriString.isNullOrBlank() && rawPath.isBlank()) {
          return@withLock Result.failure(
            IllegalStateException("No sync folder configured yet.")
          )
        }

        if (forceRescan) {
          securityManager.clearSyncedSignatures()
        }
        val existingSignatures = securityManager.getSyncedSignatures()

        val candidates = mutableListOf<SyncCandidate>()
        var folderLabel = rawPath

        if (!treeUriString.isNullOrBlank()) {
          val treeUri = Uri.parse(treeUriString)
          folderLabel = rawPath.ifBlank {
            runCatching {
              SecurityManager.treeIdToDisplayPath(DocumentsContract.getTreeDocumentId(treeUri))
            }.getOrDefault("Selected Folder")
          }
          onProgress("Scanning folder $folderLabel...")
          val rootDocId =
            runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrElse {
              return@withLock Result.failure(
                IllegalStateException("Folder permission expired. Please pick the folder again.")
              )
            }
          collectSafTreeCandidates(
            treeUri = treeUri,
            parentDocId = rootDocId,
            parentRelPath = "",
            subfolderName = null,
            depth = 0,
            out = candidates,
          )
        } else {
          val dir = File(rawPath)
          if (!dir.exists() || !dir.isDirectory || !dir.canRead()) {
            return@withLock Result.failure(
              IllegalStateException(
                "Cannot read \"$rawPath\" directly on this Android version. Tap 'Set Path / Grant Folder Access' to pick it."
              )
            )
          }
          folderLabel = dir.absolutePath
          onProgress("Scanning $folderLabel...")
          collectDirectFileCandidates(
            dir = dir,
            parentRelPath = "",
            subfolderName = null,
            depth = 0,
            out = candidates,
          )
        }

        var addedVideos = 0
        var addedFiles = 0
        var skippedCount = 0
        var errorCount = 0

        for ((index, item) in candidates.withIndex()) {
          if (item.sizeBytes == 0L) {
            skippedCount++
            continue
          }
          val sig = "${item.relativePath}|${item.sizeBytes}|${item.lastModified}"
          if (!forceRescan && sig in existingSignatures) {
            skippedCount++
            continue
          }

          val isVideo = SecurityManager.isValidVideoFormat(item.mimeType, item.displayName)
          val isShared = SecurityManager.isValidSharedFileFormat(item.displayName, item.mimeType)
          if (!isVideo && !isShared) {
            skippedCount++
            continue
          }

          onProgress("Syncing ${index + 1}/${candidates.size}: ${item.displayName}")
          val cleanTitle =
            item.displayName
              .substringBeforeLast('.')
              .replace('_', ' ')
              .replace('-', ' ')
              .trim()
              .ifBlank { item.displayName }

          val importResult =
            if (isVideo) {
              importVideoFromUri(
                videoUri = item.uri,
                thumbnailUri = null,
                subtitleUri = null,
                title = cleanTitle,
                description = "Auto-synced from $folderLabel",
                category = item.subfolderName ?: "Folder Sync",
                displayNameOverride = item.displayName,
                mimeTypeOverride = item.mimeType,
                sizeBytesOverride = item.sizeBytes,
                onProgress = {},
              )
            } else {
              importSharedFileFromUri(
                uri = item.uri,
                title = cleanTitle,
                categoryOverride = null,
                displayNameOverride = item.displayName,
                mimeTypeOverride = item.mimeType,
                sizeBytesOverride = item.sizeBytes,
                onProgress = {},
              )
            }

          if (importResult.isSuccess) {
            securityManager.addSyncedSignatures(listOf(sig))
            if (isVideo) addedVideos++ else addedFiles++
          } else {
            errorCount++
          }
        }

        Result.success(
          FolderSyncSummary(
            scannedCount = candidates.size,
            addedVideos = addedVideos,
            addedFiles = addedFiles,
            skippedCount = skippedCount,
            errorCount = errorCount,
            folderLabel = folderLabel,
          )
        )
      }
    }

  private fun collectSafTreeCandidates(
    treeUri: Uri,
    parentDocId: String,
    parentRelPath: String,
    subfolderName: String?,
    depth: Int,
    out: MutableList<SyncCandidate>,
  ) {
    if (depth > 4 || out.size >= 500) return
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
      )

    runCatching {
      context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
        val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
        val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

        while (cursor.moveToNext() && out.size < 500) {
          val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
          val name = (if (nameIdx >= 0) cursor.getString(nameIdx) else null) ?: continue
          if (name.startsWith(".")) continue
          val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
          val relPath = if (parentRelPath.isEmpty()) name else "$parentRelPath/$name"

          if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
            collectSafTreeCandidates(
              treeUri = treeUri,
              parentDocId = docId,
              parentRelPath = relPath,
              subfolderName = subfolderName ?: name,
              depth = depth + 1,
              out = out,
            )
          } else {
            val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else -1L
            val mod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            out.add(
              SyncCandidate(
                uri = docUri,
                displayName = name,
                mimeType = mime,
                sizeBytes = size,
                lastModified = mod,
                relativePath = relPath,
                subfolderName = subfolderName,
              )
            )
          }
        }
      }
    }
  }

  private fun collectDirectFileCandidates(
    dir: File,
    parentRelPath: String,
    subfolderName: String?,
    depth: Int,
    out: MutableList<SyncCandidate>,
  ) {
    if (depth > 4 || out.size >= 500) return
    val entries = dir.listFiles() ?: return
    for (entry in entries) {
      if (out.size >= 500) break
      if (entry.name.startsWith(".")) continue
      val relPath = if (parentRelPath.isEmpty()) entry.name else "$parentRelPath/${entry.name}"
      if (entry.isDirectory) {
        if (entry.canRead()) {
          collectDirectFileCandidates(
            dir = entry,
            parentRelPath = relPath,
            subfolderName = subfolderName ?: entry.name,
            depth = depth + 1,
            out = out,
          )
        }
      } else if (entry.isFile && entry.canRead()) {
        out.add(
          SyncCandidate(
            uri = Uri.fromFile(entry),
            displayName = entry.name,
            mimeType = URLConnection.guessContentTypeFromName(entry.name),
            sizeBytes = entry.length(),
            lastModified = entry.lastModified(),
            relativePath = relPath,
            subfolderName = subfolderName,
          )
        )
      }
    }
  }

  suspend fun importSharedFileFromStream(
    inputStream: InputStream,
    contentLength: Long,
    originalFileName: String,
    mimeType: String?,
    title: String,
    categoryOverride: String? = null,
    onProgress: (Float) -> Unit = {},
  ): Result<SharedFileEntity> =
    withContext(Dispatchers.IO) {
      val cleanOrig = SecurityManager.sanitizeDisplayName(originalFileName, 120).ifBlank { "shared_file" }
      if (!SecurityManager.isValidSharedFileFormat(cleanOrig, mimeType)) {
        return@withContext Result.failure(
          IllegalArgumentException("Unsupported or blocked file format: $cleanOrig")
        )
      }
      val maxBytes = securityManager.settingsFlow.first().maxUploadSizeMb * 1024L * 1024L
      if (contentLength > 0 && contentLength > maxBytes) {
        return@withContext Result.failure(
          IllegalArgumentException("File exceeds configured limit (${maxBytes / (1024 * 1024)} MB).")
        )
      }
      val freeBytes = StatFs(context.filesDir.absolutePath).availableBytes
      if (contentLength > 0 && contentLength + 16L * 1024 * 1024 > freeBytes) {
        return@withContext Result.failure(
          IllegalArgumentException("Not enough free device storage.")
        )
      }

      val ext = cleanOrig.substringAfterLast('.', "").lowercase().replace(Regex("[^a-z0-9]"), "")
      val id = UUID.randomUUID().toString()
      val storedName = if (ext.isNotBlank()) "file_$id.$ext" else "file_$id"
      val destFile =
        SecurityManager.safeResolveFile(sharedFilesDir, storedName)
          ?: return@withContext Result.failure(SecurityException("Invalid destination path"))

      var copiedBytes = 0L
      try {
        FileOutputStream(destFile).use { output ->
          val buffer = ByteArray(64 * 1024)
          var remaining = if (contentLength > 0) contentLength else Long.MAX_VALUE
          while (remaining > 0) {
            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
            val read = inputStream.read(buffer, 0, toRead)
            if (read == -1) break
            copiedBytes += read
            if (contentLength > 0) remaining -= read
            if (copiedBytes > maxBytes) {
              throw IllegalArgumentException(
                "File exceeds configured limit (${maxBytes / (1024 * 1024)} MB)."
              )
            }
            output.write(buffer, 0, read)
            if (contentLength > 0) {
              onProgress((copiedBytes.toFloat() / contentLength.toFloat()).coerceIn(0f, 0.95f))
            }
          }
        }
        if (copiedBytes == 0L) {
          destFile.delete()
          return@withContext Result.failure(IllegalArgumentException("Uploaded file is empty"))
        }
        val (autoCategory, safeMime) = SecurityManager.classifySharedFile(cleanOrig, mimeType, categoryOverride)
        val finalCategory =
          categoryOverride?.takeIf { it.isNotBlank() }?.let { SecurityManager.sanitizeDisplayName(it, 32) }
            ?: autoCategory
        val finalTitle =
          SecurityManager.sanitizeDisplayName(
            title.ifBlank { cleanOrig.substringBeforeLast('.').ifBlank { cleanOrig } },
            120,
          ).ifBlank { cleanOrig }

        val entity =
          SharedFileEntity(
            id = id,
            title = finalTitle,
            originalFileName = cleanOrig,
            storedFileName = storedName,
            category = finalCategory,
            mimeType = safeMime,
            sizeBytes = copiedBytes,
            createdAt = System.currentTimeMillis(),
          )
        sharedFileDao.upsert(entity)
        onProgress(1f)
        Result.success(entity)
      } catch (e: Exception) {
        destFile.delete()
        Result.failure(e)
      }
    }

  suspend fun importVideoFromStream(
    inputStream: InputStream,
    contentLength: Long,
    originalFileName: String,
    mimeType: String?,
    title: String,
    description: String,
    category: String,
  ): Result<VideoEntity> =
    withContext(Dispatchers.IO) {
      val cleanOrig = SecurityManager.sanitizeDisplayName(originalFileName, 120)
      if (!SecurityManager.isValidVideoFormat(mimeType, cleanOrig)) {
        return@withContext Result.failure(
          IllegalArgumentException("Unsupported video format. Allowed: MP4, MKV, WebM, MOV, M4V, 3GP.")
        )
      }
      val maxBytes = securityManager.settingsFlow.first().maxUploadSizeMb * 1024L * 1024L
      if (contentLength > 0 && contentLength > maxBytes) {
        return@withContext Result.failure(
          IllegalArgumentException("Video exceeds ${maxBytes / (1024 * 1024)} MB limit.")
        )
      }
      val freeBytes = StatFs(context.filesDir.absolutePath).availableBytes
      if (contentLength > 0 && contentLength + 32L * 1024 * 1024 > freeBytes) {
        return@withContext Result.failure(
          IllegalArgumentException("Not enough free device storage.")
        )
      }

      val ext =
        cleanOrig
          .substringAfterLast('.', "")
          .lowercase()
          .takeIf { it in setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp") } ?: "mp4"
      val id = UUID.randomUUID().toString()
      val targetFileName = "vid_$id.$ext"
      val destFile =
        SecurityManager.safeResolveFile(videosDir, targetFileName)
          ?: return@withContext Result.failure(SecurityException("Invalid destination path"))

      var copiedBytes = 0L
      try {
        FileOutputStream(destFile).use { output ->
          val buffer = ByteArray(64 * 1024)
          var remaining = if (contentLength > 0) contentLength else Long.MAX_VALUE
          while (remaining > 0) {
            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
            val read = inputStream.read(buffer, 0, toRead)
            if (read == -1) break
            copiedBytes += read
            if (contentLength > 0) remaining -= read
            if (copiedBytes > maxBytes) {
              throw IllegalArgumentException("Video exceeds size limit")
            }
            output.write(buffer, 0, read)
          }
        }
        if (copiedBytes == 0L) {
          destFile.delete()
          return@withContext Result.failure(IllegalArgumentException("Uploaded video is empty"))
        }
        val cleanTitle =
          SecurityManager.sanitizeDisplayName(
            title.ifBlank { cleanOrig.substringBeforeLast('.').ifBlank { "Uploaded Video" } },
            120,
          ).ifBlank { "Uploaded Video" }
        val cleanDesc = SecurityManager.sanitizeDisplayName(description, 1000)
        val cleanCat =
          SecurityManager.sanitizeDisplayName(category.ifBlank { "General" }, 40).ifBlank { "General" }
        val durationMs = extractDurationMs(destFile)
        val thumbFileName = generateVideoFrameThumbnail(id, destFile)
        val normalizedMime =
          when (ext) {
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"
            else -> "video/mp4"
          }
        val entity =
          VideoEntity(
            id = id,
            title = cleanTitle,
            description = cleanDesc,
            category = cleanCat,
            fileName = targetFileName,
            thumbnailFileName = thumbFileName,
            subtitleFileName = null,
            mimeType = normalizedMime,
            sizeBytes = copiedBytes,
            durationMs = durationMs,
            viewCount = 0L,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
          )
        videoDao.upsert(entity)
        Result.success(entity)
      } catch (e: Exception) {
        destFile.delete()
        Result.failure(e)
      }
    }

  private fun saveSubtitleAsWebVtt(videoId: String, uri: Uri): String? {
    val resolver = context.contentResolver
    val fileName = "sub_$videoId.vtt"
    val dest = SecurityManager.safeResolveFile(subtitlesDir, fileName) ?: return null
    return try {
      val bytes =
        resolver.openInputStream(uri)?.use { input ->
          val raw = input.readBytes()
          if (raw.size > 2 * 1024 * 1024) return null
          raw
        } ?: return null
      val vttText = SrtToVttConverter.convertToWebVtt(String(bytes, StandardCharsets.UTF_8))
      dest.writeText(vttText, StandardCharsets.UTF_8)
      fileName
    } catch (_: Exception) {
      dest.delete()
      null
    }
  }

  private fun extractDurationMs(videoFile: File): Long {
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(videoFile.absolutePath)
      retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) {
      0L
    } finally {
      runCatching { retriever.release() }
    }
  }

  private fun saveCustomThumbnail(videoId: String, uri: Uri): String? {
    val resolver = context.contentResolver
    val mime = resolver.getType(uri)
    if (!SecurityManager.isValidThumbnailFormat(mime, uri.lastPathSegment)) return null
    val fileName = "thumb_$videoId.jpg"
    val dest = SecurityManager.safeResolveFile(thumbnailsDir, fileName) ?: return null
    return try {
      resolver.openInputStream(uri)?.use { input ->
        FileOutputStream(dest).use { out ->
          val buffer = ByteArray(16 * 1024)
          var total = 0L
          while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > 10L * 1024 * 1024) {
              dest.delete()
              return null
            }
            out.write(buffer, 0, read)
          }
        }
      }
      fileName
    } catch (_: Exception) {
      dest.delete()
      null
    }
  }

  private fun generateVideoFrameThumbnail(videoId: String, videoFile: File): String? {
    val retriever = MediaMetadataRetriever()
    val fileName = "thumb_$videoId.jpg"
    val dest = SecurityManager.safeResolveFile(thumbnailsDir, fileName) ?: return null
    return try {
      retriever.setDataSource(videoFile.absolutePath)
      val durationUs =
        (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
          ?: 0L) * 1000L
      val targetTimeUs = if (durationUs > 2_000_000L) 1_500_000L else 0L
      val frame =
        retriever.getFrameAtTime(targetTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
          ?: retriever.frameAtTime
          ?: return null
      val scaled = scaleBitmapForThumb(frame, 640)
      FileOutputStream(dest).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 82, out) }
      if (scaled !== frame) scaled.recycle()
      frame.recycle()
      fileName
    } catch (_: Exception) {
      dest.delete()
      null
    } finally {
      runCatching { retriever.release() }
    }
  }

  private fun scaleBitmapForThumb(src: Bitmap, maxWidth: Int): Bitmap {
    if (src.width <= maxWidth) return src
    val ratio = maxWidth.toFloat() / src.width.toFloat()
    val targetH = (src.height * ratio).toInt().coerceAtLeast(1)
    return src.scale(maxWidth, targetH)
  }
}
