package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.StreamBoxApplication
import com.example.data.local.GuestRequestEntity
import com.example.data.local.SharedFileEntity
import com.example.data.local.VideoEntity
import com.example.data.repository.FolderSyncSummary
import com.example.data.repository.StorageStats
import com.example.network.NetworkMode
import com.example.network.NetworkUiState
import com.example.network.OfflineServerService
import com.example.security.SecurityManager
import com.example.security.SecuritySettings
import com.example.server.ConnectedDeviceInfo
import com.example.server.ServerTrafficStats
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UploadProgressState(
  val isUploading: Boolean = false,
  val progress: Float = 0f,
  val label: String = "",
  val error: String? = null,
  val successMessage: String? = null,
)

data class AuthUiState(
  val isUnlocked: Boolean = false,
  val authError: String? = null,
  val statusMessage: String? = null,
)

data class FolderSyncUiState(
  val isSyncing: Boolean = false,
  val statusLabel: String = "",
  val lastSummary: FolderSyncSummary? = null,
  val error: String? = null,
)

data class MainUiState(
  val security: SecuritySettings = SecuritySettings(),
  val auth: AuthUiState = AuthUiState(),
  val network: NetworkUiState = NetworkUiState(),
  val allVideos: List<VideoEntity> = emptyList(),
  val filteredVideos: List<VideoEntity> = emptyList(),
  val sharedFiles: List<SharedFileEntity> = emptyList(),
  val categories: List<String> = emptyList(),
  val selectedCategory: String = "All",
  val searchQuery: String = "",
  val storageStats: StorageStats = StorageStats(),
  val connectedDevices: List<ConnectedDeviceInfo> = emptyList(),
  val trafficStats: ServerTrafficStats = ServerTrafficStats(),
  val guestRequests: List<GuestRequestEntity> = emptyList(),
  val upload: UploadProgressState = UploadProgressState(),
  val folderSync: FolderSyncUiState = FolderSyncUiState(),
  val activeWebSessions: Int = 0,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

  private val app = application as StreamBoxApplication
  private val repository = app.videoRepository
  private val securityManager = app.securityManager
  private val networkController = app.networkController
  private val clientTracker = app.clientTracker

  private val searchQuery = MutableStateFlow("")
  private val selectedCategory = MutableStateFlow("All")
  private val uploadState = MutableStateFlow(UploadProgressState())
  private val folderSyncState = MutableStateFlow(FolderSyncUiState())
  private val authState = MutableStateFlow(AuthUiState())
  private val sessionTicker = MutableStateFlow(0)

  init {
    viewModelScope.launch {
      val settings = securityManager.settingsFlow.first()
      if (
        settings.autoSyncFolder &&
          (!settings.syncFolderUri.isNullOrBlank() || settings.syncFolderPath.isNotBlank())
      ) {
        syncFolderNow(forceRescan = false)
      }
    }
  }

  private val libraryFlow =
    combine(
      repository.videosFlow,
      repository.categoriesFlow,
      repository.videoCountFlow,
      repository.totalVideoBytesFlow,
      repository.guestRequestsFlow,
      repository.sharedFilesFlow,
      repository.sharedFilesBytesFlow,
    ) { arr ->
      @Suppress("UNCHECKED_CAST")
      val videos = arr[0] as List<VideoEntity>
      @Suppress("UNCHECKED_CAST")
      val categories = arr[1] as List<String>
      val count = arr[2] as Int
      val videoBytes = arr[3] as Long
      @Suppress("UNCHECKED_CAST")
      val requests = arr[4] as List<GuestRequestEntity>
      @Suppress("UNCHECKED_CAST")
      val files = arr[5] as List<SharedFileEntity>
      val fileBytes = arr[6] as Long
      LibrarySnapshot(videos, categories, count, videoBytes + fileBytes, requests, files)
    }

  private val networkBundleFlow =
    combine(networkController.state, clientTracker.devicesFlow, clientTracker.trafficFlow) {
      net,
      devices,
      traffic ->
      Triple(net, devices, traffic)
    }

  private val filterFlow = combine(searchQuery, selectedCategory) { q, cat -> q to cat }

  val uiState: StateFlow<MainUiState> =
    combine(
        securityManager.settingsFlow,
        authState,
        networkBundleFlow,
        libraryFlow,
        filterFlow,
        uploadState,
        sessionTicker,
        folderSyncState,
      ) { values ->
        val sec = values[0] as SecuritySettings
        val auth = values[1] as AuthUiState
        @Suppress("UNCHECKED_CAST")
        val netTriple =
          values[2] as Triple<NetworkUiState, List<ConnectedDeviceInfo>, ServerTrafficStats>
        val lib = values[3] as LibrarySnapshot
        @Suppress("UNCHECKED_CAST")
        val filter = values[4] as Pair<String, String>
        val upload = values[5] as UploadProgressState
        val folderSync = values[7] as FolderSyncUiState

        val q = filter.first.trim().lowercase()
        val cat = filter.second
        val filtered =
          lib.videos.filter { v ->
            val catOk = cat == "All" || v.category.equals(cat, ignoreCase = true)
            val qOk =
              q.isBlank() ||
                v.title.lowercase().contains(q) ||
                v.description.lowercase().contains(q) ||
                v.category.lowercase().contains(q)
            catOk && qOk
          }

        MainUiState(
          security = sec,
          auth = auth,
          network = netTriple.first,
          allVideos = lib.videos,
          filteredVideos = filtered,
          sharedFiles = lib.sharedFiles,
          categories = listOf("All") + lib.categories,
          selectedCategory = cat,
          searchQuery = filter.first,
          storageStats = repository.getStorageStats(lib.count, lib.usedBytes),
          connectedDevices = netTriple.second,
          trafficStats = netTriple.third,
          guestRequests = lib.requests,
          upload = upload,
          folderSync = folderSync,
          activeWebSessions = securityManager.activeWebSessionCount(),
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState(),
      )

  fun setupAdmin(username: String, password: String) {
    viewModelScope.launch {
      val result = securityManager.setupAdminCredentials(username, password)
      if (result.isSuccess) {
        authState.value = AuthUiState(isUnlocked = true, authError = null)
      } else {
        authState.update {
          it.copy(authError = result.exceptionOrNull()?.message ?: "Setup failed")
        }
      }
    }
  }

  fun unlockAdmin(username: String, password: String) {
    viewModelScope.launch {
      val ok = securityManager.verifyAdminCredentials(username, password)
      if (ok) {
        authState.value = AuthUiState(isUnlocked = true, authError = null)
      } else {
        authState.update { it.copy(authError = "Incorrect username or password") }
      }
    }
  }

  fun lockAdmin() {
    authState.value = AuthUiState(isUnlocked = false, authError = null)
  }

  fun changeAdminPassword(currentPassword: String, newPassword: String) {
    viewModelScope.launch {
      val res = securityManager.changePassword(currentPassword, newPassword)
      if (res.isSuccess) {
        sessionTicker.update { it + 1 }
        authState.update {
          it.copy(authError = null, statusMessage = "Admin password updated & web sessions reset.")
        }
      } else {
        authState.update {
          it.copy(
            authError = res.exceptionOrNull()?.message ?: "Unable to update password",
            statusMessage = null,
          )
        }
      }
    }
  }

  fun setWebAdminEnabled(enabled: Boolean) {
    viewModelScope.launch {
      securityManager.setWebAdminEnabled(enabled)
      sessionTicker.update { it + 1 }
    }
  }

  fun setAllowGuestDownload(allowed: Boolean) {
    viewModelScope.launch { securityManager.setAllowGuestDownload(allowed) }
  }

  fun configureGuestPin(pin: String) {
    viewModelScope.launch {
      val res = securityManager.configureGuestPin(pin)
      if (res.isSuccess) {
        authState.update {
          it.copy(authError = null, statusMessage = "Guest Room PIN enabled for browser viewers.")
        }
      } else {
        authState.update {
          it.copy(authError = res.exceptionOrNull()?.message ?: "Invalid PIN", statusMessage = null)
        }
      }
    }
  }

  fun disableGuestPin() {
    viewModelScope.launch {
      securityManager.disableGuestPin()
      authState.update {
        it.copy(authError = null, statusMessage = "Guest Room PIN disabled (open access).")
      }
    }
  }

  fun setMaxUploadSizeMb(limitMb: Long) {
    viewModelScope.launch { securityManager.setMaxUploadSizeMb(limitMb) }
  }

  fun setCustomHostName(hostName: String) {
    viewModelScope.launch {
      val res = securityManager.setCustomHostName(hostName)
      if (res.isSuccess) {
        val clean = res.getOrNull() ?: "srs"
        networkController.updateCustomHostLabel(clean)
        authState.update {
          it.copy(
            authError = null,
            statusMessage =
              "Custom link updated: http://$clean.srs (mDNS: http://$clean.local:${uiState.value.network.port})",
          )
        }
      } else {
        authState.update {
          it.copy(authError = res.exceptionOrNull()?.message ?: "Invalid host name")
        }
      }
    }
  }

  fun setHotspotSsid(ssid: String) {
    viewModelScope.launch {
      val res = securityManager.setHotspotSsid(ssid)
      if (res.isSuccess) {
        authState.update {
          it.copy(
            authError = null,
            statusMessage = "Wi-Fi Name updated to \"${res.getOrNull()}\" (Open / No Password).",
          )
        }
      } else {
        authState.update {
          it.copy(authError = res.exceptionOrNull()?.message ?: "Invalid Wi-Fi name")
        }
      }
    }
  }

  fun setHotspotOpenNoPassword(open: Boolean) {
    viewModelScope.launch { securityManager.setHotspotOpenNoPassword(open) }
  }

  fun revokeAllWebSessions() {
    securityManager.revokeAllWebSessions()
    sessionTicker.update { it + 1 }
    authState.update { it.copy(statusMessage = "All remote browser admin sessions revoked.") }
  }

  fun toggleClientBlock(ipAddress: String, blocked: Boolean) {
    clientTracker.setBlocked(ipAddress, blocked)
  }

  fun toggleGuestRequestResolved(id: Long, resolved: Boolean) {
    viewModelScope.launch { repository.setGuestRequestResolved(id, resolved) }
  }

  fun deleteGuestRequest(id: Long) {
    viewModelScope.launch { repository.deleteGuestRequest(id) }
  }

  fun selectNetworkMode(mode: NetworkMode) {
    networkController.setPreferredMode(mode)
  }

  fun startNetwork(mode: NetworkMode = uiState.value.network.mode) {
    networkController.setPreferredMode(mode)
    OfflineServerService.start(app, mode, uiState.value.security.serverPort)
  }

  fun stopNetwork() {
    OfflineServerService.stop(app)
  }

  fun setSearchQuery(query: String) {
    searchQuery.value = query
  }

  fun selectCategory(category: String) {
    selectedCategory.value = category
  }

  fun uploadVideo(
    videoUri: Uri,
    thumbnailUri: Uri?,
    subtitleUri: Uri?,
    title: String,
    description: String,
    category: String,
  ) {
    if (uploadState.value.isUploading) return
    uploadState.value = UploadProgressState(isUploading = true, progress = 0.02f, label = title)
    viewModelScope.launch {
      val result =
        repository.importVideoFromUri(
          videoUri = videoUri,
          thumbnailUri = thumbnailUri,
          subtitleUri = subtitleUri,
          title = title,
          description = description,
          category = category,
          onProgress = { p -> uploadState.update { it.copy(progress = p) } },
        )
      uploadState.value =
        if (result.isSuccess) {
          UploadProgressState(
            isUploading = false,
            progress = 1f,
            successMessage = "Video imported to offline library",
          )
        } else {
          UploadProgressState(
            isUploading = false,
            progress = 0f,
            error = result.exceptionOrNull()?.message ?: "Video import failed",
          )
        }
    }
  }

  fun uploadMultipleVideos(uris: List<Uri>, category: String) {
    if (uris.isEmpty() || uploadState.value.isUploading) return
    viewModelScope.launch {
      var importedCount = 0
      var lastError: String? = null
      uris.forEachIndexed { idx, uri ->
        val rawName =
          app.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?.substringBeforeLast('.')
            ?.replace('_', ' ')
            ?.replace('-', ' ')
            ?.takeIf { it.isNotBlank() } ?: "Video ${idx + 1}"

        uploadState.value =
          UploadProgressState(
            isUploading = true,
            progress = idx.toFloat() / uris.size.toFloat(),
            label = "Importing ${idx + 1}/${uris.size}: $rawName",
          )
        val res =
          repository.importVideoFromUri(
            videoUri = uri,
            thumbnailUri = null,
            subtitleUri = null,
            title = rawName,
            description = "",
            category = category,
            onProgress = { p ->
              val overall = (idx + p) / uris.size.toFloat()
              uploadState.update { it.copy(progress = overall) }
            },
          )
        if (res.isSuccess) importedCount++ else lastError = res.exceptionOrNull()?.message
      }
      uploadState.value =
        UploadProgressState(
          isUploading = false,
          progress = 1f,
          successMessage =
            if (importedCount > 0) "Imported $importedCount of ${uris.size} videos" else null,
          error = if (importedCount == 0) (lastError ?: "Batch import failed") else null,
        )
    }
  }

  fun uploadVideoFromUrl(
    url: String,
    title: String,
    description: String,
    category: String,
  ) {
    if (uploadState.value.isUploading) return
    val displayLabel = title.ifBlank { "Downloading video..." }
    uploadState.value = UploadProgressState(isUploading = true, progress = 0.02f, label = displayLabel)
    viewModelScope.launch {
      val result =
        repository.importVideoFromUrl(
          rawUrl = url,
          title = title,
          description = description,
          category = category,
          onProgress = { p -> uploadState.update { it.copy(progress = p) } },
        )
      uploadState.value =
        if (result.isSuccess) {
          UploadProgressState(
            isUploading = false,
            progress = 1f,
            successMessage = "Video downloaded & added to offline library",
          )
        } else {
          UploadProgressState(
            isUploading = false,
            progress = 0f,
            error = result.exceptionOrNull()?.message ?: "Video download failed",
          )
        }
    }
  }

  fun uploadSharedFile(uri: Uri, title: String, categoryOverride: String?) {
    if (uploadState.value.isUploading) return
    uploadState.value =
      UploadProgressState(
        isUploading = true,
        progress = 0.04f,
        label = title.ifBlank { "Uploading file..." },
      )
    viewModelScope.launch {
      val result =
        repository.importSharedFileFromUri(
          uri = uri,
          title = title,
          categoryOverride = categoryOverride,
          onProgress = { p -> uploadState.update { it.copy(progress = p) } },
        )
      uploadState.value =
        if (result.isSuccess) {
          UploadProgressState(
            isUploading = false,
            progress = 1f,
            successMessage = "File added to offline portal",
          )
        } else {
          UploadProgressState(
            isUploading = false,
            progress = 0f,
            error = result.exceptionOrNull()?.message ?: "File import failed",
          )
        }
    }
  }

  fun clearUploadStatus() {
    uploadState.value = UploadProgressState()
  }

  fun connectSafSyncFolder(context: Context, treeUri: Uri) {
    viewModelScope.launch {
      runCatching {
        context.contentResolver.takePersistableUriPermission(
          treeUri,
          Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
      }
      val displayPath =
        runCatching {
          SecurityManager.treeIdToDisplayPath(DocumentsContract.getTreeDocumentId(treeUri))
        }.getOrDefault(treeUri.toString())
      securityManager.setSyncFolder(treeUri.toString(), displayPath)
      syncFolderNow(forceRescan = false)
    }
  }

  fun tryConnectDirectPath(rawPath: String): Boolean {
    val clean = rawPath.trim()
    if (clean.isBlank()) return false
    val dir = File(clean)
    if (dir.exists() && dir.isDirectory && dir.canRead()) {
      viewModelScope.launch {
        securityManager.setSyncFolder(null, dir.absolutePath)
        syncFolderNow(forceRescan = false)
      }
      return true
    }
    return false
  }

  fun syncFolderNow(forceRescan: Boolean = false) {
    if (folderSyncState.value.isSyncing) return
    folderSyncState.value =
      folderSyncState.value.copy(isSyncing = true, statusLabel = "Scanning folder...", error = null)
    viewModelScope.launch {
      val result =
        repository.syncConfiguredFolder(forceRescan = forceRescan) { progressMsg ->
          folderSyncState.update { it.copy(statusLabel = progressMsg) }
        }
      folderSyncState.value =
        if (result.isSuccess) {
          val summary = result.getOrNull()
          FolderSyncUiState(
            isSyncing = false,
            statusLabel =
              if (summary != null) {
                "Added ${summary.addedVideos} videos, ${summary.addedFiles} APK/Audio/Photos (scanned ${summary.scannedCount})"
              } else {
                "Sync completed"
              },
            lastSummary = summary,
            error = null,
          )
        } else {
          folderSyncState.value.copy(
            isSyncing = false,
            statusLabel = "",
            error = result.exceptionOrNull()?.message ?: "Folder sync failed",
          )
        }
    }
  }

  fun setAutoSyncFolder(enabled: Boolean) {
    viewModelScope.launch { securityManager.setAutoSyncFolder(enabled) }
  }

  fun clearSyncFolder() {
    viewModelScope.launch {
      securityManager.clearSyncFolder()
      securityManager.clearSyncedSignatures()
      folderSyncState.value = FolderSyncUiState()
    }
  }

  fun updateVideo(id: String, title: String, description: String, category: String) {
    viewModelScope.launch { repository.updateVideoMetadata(id, title, description, category) }
  }

  fun deleteVideo(video: VideoEntity) {
    viewModelScope.launch { repository.deleteVideo(video) }
  }

  fun deleteSharedFile(file: SharedFileEntity) {
    viewModelScope.launch { repository.deleteSharedFile(file) }
  }

  fun getThumbnailFile(video: VideoEntity) = repository.getThumbnailFile(video)

  fun getVideoFile(video: VideoEntity) = repository.getVideoFile(video)

  fun getSharedFile(file: SharedFileEntity) = repository.getSharedFile(file)

  private data class LibrarySnapshot(
    val videos: List<VideoEntity>,
    val categories: List<String>,
    val count: Int,
    val usedBytes: Long,
    val requests: List<GuestRequestEntity>,
    val sharedFiles: List<SharedFileEntity>,
  )
}
