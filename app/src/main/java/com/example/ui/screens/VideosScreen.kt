package com.example.ui.screens

import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.SharedFileEntity
import com.example.data.local.VideoEntity
import com.example.security.SecurityManager
import com.example.ui.MainUiState
import com.example.ui.components.FormatUtils
import java.io.File

private val CATEGORY_PRESETS = listOf("Movies", "Series", "Tutorials", "Music", "Kids", "General")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideosScreen(
  uiState: MainUiState,
  getThumbnailFile: (VideoEntity) -> File?,
  getVideoFile: (VideoEntity) -> File?,
  getSharedFile: (SharedFileEntity) -> File?,
  showUploadDialog: Boolean,
  onDismissUploadDialog: () -> Unit,
  onOpenUploadDialog: () -> Unit,
  onSearchChange: (String) -> Unit,
  onCategorySelect: (String) -> Unit,
  onUploadVideo: (Uri, Uri?, Uri?, String, String, String) -> Unit,
  onUploadMultiple: (List<Uri>, String) -> Unit,
  onUploadFromUrl: (String, String, String, String) -> Unit,
  onUploadSharedFile: (Uri, String, String?) -> Unit,
  onClearUploadStatus: () -> Unit,
  onEditVideo: (String, String, String, String) -> Unit,
  onDeleteVideo: (VideoEntity) -> Unit,
  onDeleteSharedFile: (SharedFileEntity) -> Unit,
  onConnectSafFolder: (Uri) -> Unit,
  onTryConnectDirectPath: (String) -> Boolean,
  onSyncFolderNow: (Boolean) -> Unit,
  onToggleAutoSyncFolder: (Boolean) -> Unit,
  onClearSyncFolder: () -> Unit,
) {
  var librarySection by remember { mutableIntStateOf(0) } // 0 = Videos, 1 = Photos/Apps/Files
  var showSyncFolderDialog by remember { mutableStateOf(false) }
  var playingVideo by remember { mutableStateOf<VideoEntity?>(null) }
  var editingVideo by remember { mutableStateOf<VideoEntity?>(null) }
  var deletingVideo by remember { mutableStateOf<VideoEntity?>(null) }
  var deletingSharedFile by remember { mutableStateOf<SharedFileEntity?>(null) }

  BackHandler(enabled = librarySection == 1) {
    librarySection = 0
  }

  val hasSyncFolder =
    !uiState.security.syncFolderUri.isNullOrBlank() || uiState.security.syncFolderPath.isNotBlank()

  Column(modifier = Modifier.fillMaxSize()) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        FilterChip(
          selected = librarySection == 0,
          onClick = { librarySection = 0 },
          label = { Text("Videos (${uiState.allVideos.size})") },
          modifier = Modifier.testTag("section_chip_videos"),
        )
        FilterChip(
          selected = librarySection == 1,
          onClick = { librarySection = 1 },
          label = { Text("Photos, Apps & Files (${uiState.sharedFiles.size})") },
          modifier = Modifier.testTag("section_chip_files"),
        )
        FilterChip(
          selected = hasSyncFolder,
          onClick = { showSyncFolderDialog = true },
          leadingIcon = {
            Icon(
              Icons.Filled.FolderOpen,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          },
          label = { Text(if (hasSyncFolder) "Folder Sync" else "Set Sync Folder") },
          modifier = Modifier.testTag("sync_folder_chip"),
        )
      }

      if (hasSyncFolder || uiState.folderSync.isSyncing || uiState.folderSync.error != null) {
        Surface(
          onClick = { showSyncFolderDialog = true },
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth().testTag("sync_folder_banner"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              Icons.Filled.Sync,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = uiState.security.syncFolderPath.ifBlank { "Folder Sync Connected" },
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              val sub =
                uiState.folderSync.error
                  ?: uiState.folderSync.statusLabel.ifBlank {
                    if (uiState.security.autoSyncFolder) "Auto-sync active (Videos, APK, Audio, Photos)"
                    else "Auto-sync paused · Tap to sync"
                  }
              Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (uiState.folderSync.error != null) MaterialTheme.colorScheme.error
                  else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            TextButton(
              onClick = { onSyncFolderNow(false) },
              enabled = !uiState.folderSync.isSyncing,
              modifier = Modifier.testTag("banner_sync_now_button"),
            ) {
              Text(if (uiState.folderSync.isSyncing) "..." else "Sync")
            }
          }
        }
      }

      OutlinedTextField(
        value = uiState.searchQuery,
        onValueChange = onSearchChange,
        placeholder = {
          Text(
            if (librarySection == 0) "Search videos by title, category..."
            else "Search photos, apps, files..."
          )
        },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
          if (uiState.searchQuery.isNotEmpty()) {
            IconButton(onClick = { onSearchChange("") }) {
              Icon(Icons.Filled.Clear, contentDescription = "Clear search")
            }
          }
        },
        singleLine = true,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.fillMaxWidth().testTag("video_search_input"),
      )

      if (librarySection == 0) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(uiState.categories) { cat ->
            FilterChip(
              selected = uiState.selectedCategory == cat,
              onClick = { onCategorySelect(cat) },
              label = { Text(cat) },
              modifier = Modifier.testTag("category_chip_${cat.lowercase()}"),
            )
          }
        }
      }
    }

    if (librarySection == 0) {
      if (uiState.filteredVideos.isEmpty()) {
        Box(
          modifier = Modifier.fillMaxSize().padding(24.dp),
          contentAlignment = Alignment.Center,
        ) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(24.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Image(
                painter = painterResource(id = R.drawable.img_empty_videos),
                contentDescription = "No offline videos illustration",
                modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.Crop,
              )
              Text(
                text =
                  if (uiState.allVideos.isEmpty()) "Your Offline Library is Empty"
                  else "No Matching Videos",
                style = MaterialTheme.typography.titleLarge,
              )
              Text(
                text =
                  "Upload videos from your phone, paste direct .mp4 links, or switch tabs to share photos, apps (APK/ZIP), audio, and documents.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Button(
                onClick = onOpenUploadDialog,
                modifier = Modifier.testTag("empty_upload_button"),
              ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Add Content")
              }
            }
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp, top = 4.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          items(uiState.filteredVideos, key = { it.id }) { video ->
            VideoAdminCard(
              video = video,
              thumbFile = getThumbnailFile(video),
              onPlay = { playingVideo = video },
              onEdit = { editingVideo = video },
              onDelete = { deletingVideo = video },
            )
          }
        }
      }
    } else {
      val q = uiState.searchQuery.trim().lowercase()
      val filteredFiles =
        uiState.sharedFiles.filter { f ->
          q.isBlank() ||
            f.title.lowercase().contains(q) ||
            f.originalFileName.lowercase().contains(q) ||
            f.category.lowercase().contains(q)
        }
      if (filteredFiles.isEmpty()) {
        Box(
          modifier = Modifier.fillMaxSize().padding(24.dp),
          contentAlignment = Alignment.Center,
        ) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(24.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                Icons.Filled.AttachFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
              )
              Text("No Photos, Apps or Files Yet", style = MaterialTheme.typography.titleLarge)
              Text(
                text = "Upload photos, APK/ZIP packages, PDFs, or audio so connected devices can download them from the website.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Button(
                onClick = onOpenUploadDialog,
                modifier = Modifier.testTag("empty_upload_file_button"),
              ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Add Photo / App / File")
              }
            }
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp, top = 4.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          items(filteredFiles, key = { it.id }) { fileEntity ->
            SharedFileAdminCard(
              file = fileEntity,
              diskFile = getSharedFile(fileEntity),
              onDelete = { deletingSharedFile = fileEntity },
            )
          }
        }
      }
    }
  }

  playingVideo?.let { video ->
    val file = getVideoFile(video)
    if (file != null && file.exists()) {
      InAppVideoPlayerDialog(
        video = video,
        videoFile = file,
        onDismiss = { playingVideo = null },
      )
    }
  }

  if (showUploadDialog) {
    UploadVideoDialog(
      uiState = uiState,
      initialMode = if (librarySection == 1) 2 else 0,
      onDismiss = {
        onClearUploadStatus()
        onDismissUploadDialog()
      },
      onUpload = onUploadVideo,
      onUploadMultiple = onUploadMultiple,
      onUploadFromUrl = onUploadFromUrl,
      onUploadSharedFile = onUploadSharedFile,
      onClearUploadStatus = onClearUploadStatus,
    )
  }

  if (showSyncFolderDialog) {
    SyncFolderDialog(
      uiState = uiState,
      onDismiss = { showSyncFolderDialog = false },
      onConnectSafFolder = onConnectSafFolder,
      onTryConnectDirectPath = onTryConnectDirectPath,
      onSyncNow = onSyncFolderNow,
      onToggleAutoSync = onToggleAutoSyncFolder,
      onClearSyncFolder = onClearSyncFolder,
    )
  }

  editingVideo?.let { video ->
    EditVideoDialog(
      video = video,
      onDismiss = { editingVideo = null },
      onSave = { title, desc, cat ->
        onEditVideo(video.id, title, desc, cat)
        editingVideo = null
      },
    )
  }

  deletingVideo?.let { video ->
    AlertDialog(
      onDismissRequest = { deletingVideo = null },
      title = { Text("Delete Video?") },
      text = {
        Text("Remove \"${video.title}\" (${FormatUtils.formatBytes(video.sizeBytes)}) from offline storage?")
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteVideo(video)
            deletingVideo = null
          },
          modifier = Modifier.testTag("confirm_delete_video_button"),
        ) {
          Text("Delete")
        }
      },
      dismissButton = {
        TextButton(onClick = { deletingVideo = null }) { Text("Cancel") }
      },
    )
  }

  deletingSharedFile?.let { file ->
    AlertDialog(
      onDismissRequest = { deletingSharedFile = null },
      title = { Text("Delete Shared File?") },
      text = {
        Text("Remove \"${file.title}\" (${FormatUtils.formatBytes(file.sizeBytes)}) from offline storage?")
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteSharedFile(file)
            deletingSharedFile = null
          },
          modifier = Modifier.testTag("confirm_delete_file_button"),
        ) {
          Text("Delete")
        }
      },
      dismissButton = {
        TextButton(onClick = { deletingSharedFile = null }) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun SharedFileAdminCard(
  file: SharedFileEntity,
  diskFile: File?,
  onDelete: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth().testTag("shared_file_card_${file.id}"),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier.width(72.dp)
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
      ) {
        if (SecurityManager.isSafePreviewImageMime(file.mimeType) && diskFile != null && diskFile.exists()) {
          AsyncImage(
            model = diskFile,
            contentDescription = file.title,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
          )
        } else {
          Text(
            text = file.originalFileName.substringAfterLast('.', "FILE").uppercase().take(5),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = file.title,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(999.dp),
          ) {
            Text(
              text = file.category,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
          }
          Text(
            text = FormatUtils.formatBytes(file.sizeBytes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Text(
          text = "${file.originalFileName} · ${FormatUtils.formatDate(file.createdAt)}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      IconButton(
        onClick = onDelete,
        modifier = Modifier.testTag("delete_file_button_${file.id}"),
      ) {
        Icon(
          Icons.Filled.Delete,
          contentDescription = "Delete ${file.title}",
          tint = MaterialTheme.colorScheme.error,
        )
      }
    }
  }
}

@Composable
private fun VideoAdminCard(
  video: VideoEntity,
  thumbFile: File?,
  onPlay: () -> Unit,
  onEdit: () -> Unit,
  onDelete: () -> Unit,
) {
  Card(
    onClick = onPlay,
    modifier = Modifier.fillMaxWidth().testTag("video_card_${video.id}"),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier.width(124.dp)
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
      ) {
        if (thumbFile != null && thumbFile.exists()) {
          AsyncImage(
            model = thumbFile,
            contentDescription = video.title,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
          )
        } else {
          Icon(
            Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.Center).size(32.dp),
          )
        }
        if (video.subtitleFileName != null) {
          Surface(
            color = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
          ) {
            Text(
              text = "CC",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onPrimary,
              modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
            )
          }
        }
        Surface(
          color = Color.Black.copy(alpha = 0.78f),
          shape = RoundedCornerShape(6.dp),
          modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
        ) {
          Text(
            text = FormatUtils.formatDuration(video.durationMs),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
          )
        }
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = video.title,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(999.dp),
          ) {
            Text(
              text = video.category,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
          }
          Text(
            text = FormatUtils.formatBytes(video.sizeBytes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Text(
          text = "${video.viewCount} views · ${FormatUtils.formatDate(video.createdAt)}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Column {
        IconButton(onClick = onEdit, modifier = Modifier.testTag("edit_video_button_${video.id}")) {
          Icon(Icons.Filled.Edit, contentDescription = "Edit ${video.title}")
        }
        IconButton(
          onClick = onDelete,
          modifier = Modifier.testTag("delete_video_button_${video.id}"),
        ) {
          Icon(
            Icons.Filled.Delete,
            contentDescription = "Delete ${video.title}",
            tint = MaterialTheme.colorScheme.error,
          )
        }
      }
    }
  }
}

@Composable
private fun InAppVideoPlayerDialog(
  video: VideoEntity,
  videoFile: File,
  onDismiss: () -> Unit,
) {
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      color = MaterialTheme.colorScheme.background,
      modifier = Modifier.fillMaxSize(),
    ) {
      Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = video.title,
              style = MaterialTheme.typography.titleLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${video.category} · ${FormatUtils.formatBytes(video.sizeBytes)}",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_inapp_player")) {
            Icon(Icons.Filled.Close, contentDescription = "Close player")
          }
        }
        Spacer(Modifier.height(12.dp))
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .weight(1f)
              .clip(RoundedCornerShape(16.dp))
              .background(Color.Black),
          contentAlignment = Alignment.Center,
        ) {
          AndroidView(
            factory = { ctx ->
              VideoView(ctx).apply {
                val controller = MediaController(ctx)
                controller.setAnchorView(this)
                setMediaController(controller)
                setVideoURI(videoFile.toUri())
                setOnPreparedListener { mp ->
                  mp.isLooping = false
                  start()
                }
              }
            },
            modifier = Modifier.fillMaxSize(),
          )
        }
        if (video.description.isNotBlank()) {
          Spacer(Modifier.height(10.dp))
          Text(
            text = video.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun UploadVideoDialog(
  uiState: MainUiState,
  initialMode: Int = 0,
  onDismiss: () -> Unit,
  onUpload: (Uri, Uri?, Uri?, String, String, String) -> Unit,
  onUploadMultiple: (List<Uri>, String) -> Unit,
  onUploadFromUrl: (String, String, String, String) -> Unit,
  onUploadSharedFile: (Uri, String, String?) -> Unit,
  onClearUploadStatus: () -> Unit,
) {
  val context = LocalContext.current
  var selectedMode by remember { mutableIntStateOf(initialMode) } // 0 = Phone Video, 1 = Video URL, 2 = Photo/App/File
  var videoUri by remember { mutableStateOf<Uri?>(null) }
  var videoName by remember { mutableStateOf("") }
  var videoUrl by remember { mutableStateOf("") }
  var sharedUri by remember { mutableStateOf<Uri?>(null) }
  var sharedName by remember { mutableStateOf("") }
  var sharedCategory by remember { mutableStateOf("") }
  var thumbUri by remember { mutableStateOf<Uri?>(null) }
  var subtitleUri by remember { mutableStateOf<Uri?>(null) }
  var subtitleName by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var category by remember { mutableStateOf("Movies") }
  var description by remember { mutableStateOf("") }

  val videoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      uri?.let {
        videoUri = it
        val display =
          context.contentResolver
            .query(it, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Selected video"
        videoName = display
        if (title.isBlank()) {
          title = display.substringBeforeLast('.').replace('_', ' ').replace('-', ' ')
        }
      }
    }

  val multiVideoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      if (uris.isNotEmpty()) {
        onUploadMultiple(uris, category)
      }
    }

  val thumbPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      thumbUri = uri
    }

  val sharedPhotoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      uri?.let {
        sharedUri = it
        val display =
          context.contentResolver
            .query(it, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Photo.jpg"
        sharedName = display
        if (sharedCategory.isBlank()) sharedCategory = "Photos"
        if (title.isBlank()) title = display.substringBeforeLast('.')
      }
    }

  val sharedFilePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      uri?.let {
        sharedUri = it
        val display =
          context.contentResolver
            .query(it, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Shared file"
        sharedName = display
        if (title.isBlank()) title = display.substringBeforeLast('.').replace('_', ' ')
      }
    }

  val subtitlePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      uri?.let {
        subtitleUri = it
        subtitleName =
          context.contentResolver
            .query(it, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Subtitle attached"
      }
    }

  AlertDialog(
    onDismissRequest = { if (!uiState.upload.isUploading) onDismiss() },
    title = { Text("Add Offline Content") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        PrimaryTabRow(selectedTabIndex = selectedMode) {
          Tab(
            selected = selectedMode == 0,
            onClick = {
              if (!uiState.upload.isUploading) {
                selectedMode = 0
                onClearUploadStatus()
              }
            },
            text = { Text("Video") },
            modifier = Modifier.testTag("tab_upload_phone"),
          )
          Tab(
            selected = selectedMode == 1,
            onClick = {
              if (!uiState.upload.isUploading) {
                selectedMode = 1
                onClearUploadStatus()
              }
            },
            text = { Text("URL") },
            modifier = Modifier.testTag("tab_upload_url"),
          )
          Tab(
            selected = selectedMode == 2,
            onClick = {
              if (!uiState.upload.isUploading) {
                selectedMode = 2
                onClearUploadStatus()
              }
            },
            text = { Text("Photo/App") },
            modifier = Modifier.testTag("tab_upload_shared_file"),
          )
        }

        when (selectedMode) {
          0 -> {
            OutlinedButton(
              onClick = { videoPicker.launch(arrayOf("video/*")) },
              enabled = !uiState.upload.isUploading,
              modifier = Modifier.fillMaxWidth().testTag("pick_video_saf_button"),
            ) {
              Icon(Icons.Filled.VideoFile, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text(
                text = if (videoName.isBlank()) "Choose Single Video (SAF)" else videoName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }

            OutlinedButton(
              onClick = { multiVideoPicker.launch(arrayOf("video/*")) },
              enabled = !uiState.upload.isUploading,
              modifier = Modifier.fillMaxWidth().testTag("pick_multi_video_button"),
            ) {
              Icon(Icons.Filled.FolderCopy, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text("Batch Import Multiple Videos")
            }

            OutlinedButton(
              onClick = {
                thumbPicker.launch(
                  PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
              },
              enabled = !uiState.upload.isUploading,
              modifier = Modifier.fillMaxWidth().testTag("pick_thumbnail_button"),
            ) {
              Icon(Icons.Filled.Image, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text(
                if (thumbUri == null) "Optional Custom Thumbnail"
                else "Custom Thumbnail Selected"
              )
            }

            OutlinedButton(
              onClick = {
                subtitlePicker.launch(
                  arrayOf("text/vtt", "application/x-subrip", "text/plain", "*/*")
                )
              },
              enabled = !uiState.upload.isUploading,
              modifier = Modifier.fillMaxWidth().testTag("pick_subtitle_button"),
            ) {
              Icon(Icons.Filled.Subtitles, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text(
                text = if (subtitleName.isBlank()) "Optional Subtitle (.srt / .vtt)" else subtitleName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          1 -> {
            OutlinedTextField(
              value = videoUrl,
              onValueChange = {
                videoUrl = it
                if (uiState.upload.error != null) onClearUploadStatus()
              },
              label = { Text("Direct Video URL (.mp4, .webm, .mkv)") },
              placeholder = { Text("https://example.com/video.mp4") },
              leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
              singleLine = true,
              enabled = !uiState.upload.isUploading,
              modifier = Modifier.fillMaxWidth().testTag("upload_url_input"),
            )
            Surface(
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text =
                  "সরাসরি ভিডিও ফাইল লিংক (.mp4, .webm, .mkv) দিলে ডাউনলোড হয়ে অফলাইন লাইব্রেরিতে যুক্ত হবে। YouTube, Facebook বা TikTok পেজ লিংক Play Store ও প্ল্যাটফর্ম নীতিমালার কারণে সমর্থিত নয়।",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(10.dp),
              )
            }
          }

          else -> {
            OutlinedButton(
              onClick = {
                sharedPhotoPicker.launch(
                  PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
              },
              enabled = !uiState.upload.isUploading,
              modifier = Modifier.fillMaxWidth().testTag("pick_shared_photo_button"),
            ) {
              Icon(Icons.Filled.Image, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text("Pick Photo (Photo Picker)")
            }

            OutlinedButton(
              onClick = {
                sharedFilePicker.launch(arrayOf("*/*"))
              },
              enabled = !uiState.upload.isUploading,
              modifier = Modifier.fillMaxWidth().testTag("pick_shared_any_file_button"),
            ) {
              Icon(Icons.Filled.AttachFile, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text(
                text = if (sharedName.isBlank()) "Pick App (.apk/.zip), PDF or Audio" else sharedName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              listOf("Auto", "Photos", "Apps", "Documents", "Audio").forEach { catOption ->
                val targetVal = if (catOption == "Auto") "" else catOption
                FilterChip(
                  selected = sharedCategory == targetVal,
                  onClick = { sharedCategory = targetVal },
                  label = { Text(catOption) },
                )
              }
            }
          }
        }

        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text(if (selectedMode == 0) "Title" else "Title (optional)") },
          singleLine = true,
          enabled = !uiState.upload.isUploading,
          modifier = Modifier.fillMaxWidth().testTag("upload_title_input"),
        )

        if (selectedMode != 2) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CATEGORY_PRESETS.forEach { preset ->
              FilterChip(
                selected = category == preset,
                onClick = { category = preset },
                label = { Text(preset) },
              )
            }
          }

          OutlinedTextField(
            value = category,
            onValueChange = { category = it },
            label = { Text("Category") },
            singleLine = true,
            enabled = !uiState.upload.isUploading,
            modifier = Modifier.fillMaxWidth().testTag("upload_category_input"),
          )

          OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Description") },
            maxLines = 3,
            enabled = !uiState.upload.isUploading,
            modifier = Modifier.fillMaxWidth().testTag("upload_description_input"),
          )
        }

        if (uiState.upload.isUploading) {
          LinearProgressIndicator(
            progress = { uiState.upload.progress },
            modifier = Modifier.fillMaxWidth(),
          )
          Text(
            text =
              uiState.upload.label.ifBlank {
                "Importing ${(uiState.upload.progress * 100).toInt()}%..."
              },
            style = MaterialTheme.typography.labelMedium,
          )
        }

        uiState.upload.error?.let { err ->
          Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        uiState.upload.successMessage?.let { msg ->
          Text(msg, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        }
      }
    },
    confirmButton = {
      if (uiState.upload.successMessage != null) {
        Button(onClick = onDismiss, modifier = Modifier.testTag("upload_done_button")) {
          Text("Done")
        }
      } else {
        when (selectedMode) {
          0 -> {
            Button(
              onClick = {
                videoUri?.let { uri ->
                  onUpload(uri, thumbUri, subtitleUri, title, description, category)
                }
              },
              enabled = videoUri != null && title.isNotBlank() && !uiState.upload.isUploading,
              modifier = Modifier.testTag("confirm_upload_button"),
            ) {
              Text("Save Video")
            }
          }
          1 -> {
            Button(
              onClick = { onUploadFromUrl(videoUrl, title, description, category) },
              enabled = videoUrl.isNotBlank() && !uiState.upload.isUploading,
              modifier = Modifier.testTag("confirm_url_download_button"),
            ) {
              Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Download & Add")
            }
          }
          else -> {
            Button(
              onClick = {
                sharedUri?.let { uri ->
                  onUploadSharedFile(uri, title, sharedCategory.ifBlank { null })
                }
              },
              enabled = sharedUri != null && !uiState.upload.isUploading,
              modifier = Modifier.testTag("confirm_shared_file_upload_button"),
            ) {
              Text("Save File")
            }
          }
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !uiState.upload.isUploading) {
        Text("Close")
      }
    },
  )
}

@Composable
private fun EditVideoDialog(
  video: VideoEntity,
  onDismiss: () -> Unit,
  onSave: (String, String, String) -> Unit,
) {
  var title by remember(video.id) { mutableStateOf(video.title) }
  var category by remember(video.id) { mutableStateOf(video.category) }
  var description by remember(video.id) { mutableStateOf(video.description) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Edit Video Details") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Title") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("edit_title_input"),
        )
        OutlinedTextField(
          value = category,
          onValueChange = { category = it },
          label = { Text("Category") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("edit_category_input"),
        )
        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Description") },
          maxLines = 3,
          modifier = Modifier.fillMaxWidth().testTag("edit_description_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(title, description, category) },
        enabled = title.isNotBlank(),
        modifier = Modifier.testTag("save_edit_video_button"),
      ) {
        Text("Save")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun SyncFolderDialog(
  uiState: MainUiState,
  onDismiss: () -> Unit,
  onConnectSafFolder: (Uri) -> Unit,
  onTryConnectDirectPath: (String) -> Boolean,
  onSyncNow: (Boolean) -> Unit,
  onToggleAutoSync: (Boolean) -> Unit,
  onClearSyncFolder: () -> Unit,
) {
  var folderPathInput by
    remember(uiState.security.syncFolderPath) {
      mutableStateOf(
        uiState.security.syncFolderPath.ifBlank { "/storage/emulated/0/offline-video/videos/" }
      )
    }

  val folderTreePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      uri?.let { onConnectSafFolder(it) }
    }

  val hasFolder =
    !uiState.security.syncFolderUri.isNullOrBlank() || uiState.security.syncFolderPath.isNotBlank()

  AlertDialog(
    onDismissRequest = { if (!uiState.folderSync.isSyncing) onDismiss() },
    title = { Text("Folder Auto-Sync") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text =
            "Set a phone folder (e.g. /storage/emulated/0/offline-video/videos/) to automatically add all Videos, APKs, Audio, Photos & Documents into your app and website.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
          value = folderPathInput,
          onValueChange = { folderPathInput = it },
          label = { Text("Folder Path") },
          placeholder = { Text("/storage/emulated/0/offline-video/videos/") },
          singleLine = true,
          enabled = !uiState.folderSync.isSyncing,
          modifier = Modifier.fillMaxWidth().testTag("sync_folder_path_input"),
        )

        Button(
          onClick = {
            if (!onTryConnectDirectPath(folderPathInput)) {
              val rel = SecurityManager.extractRelativeStoragePath(folderPathInput)
              val initialUri =
                if (!rel.isNullOrBlank()) {
                  runCatching {
                    DocumentsContract.buildDocumentUri(
                      "com.android.externalstorage.documents",
                      "primary:$rel",
                    )
                  }.getOrNull()
                } else {
                  null
                }
              folderTreePicker.launch(initialUri)
            }
          },
          enabled = !uiState.folderSync.isSyncing,
          modifier = Modifier.fillMaxWidth().testTag("pick_sync_folder_button"),
        ) {
          Icon(Icons.Filled.FolderOpen, contentDescription = null)
          Spacer(Modifier.width(8.dp))
          Text("Set Path / Grant Folder Access")
        }

        if (hasFolder) {
          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = "Connected: ${uiState.security.syncFolderPath.ifBlank { "Selected Folder" }}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text("Auto-sync when app or hotspot starts", style = MaterialTheme.typography.bodySmall)
                Switch(
                  checked = uiState.security.autoSyncFolder,
                  onCheckedChange = onToggleAutoSync,
                  modifier = Modifier.testTag("auto_sync_switch"),
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = { onSyncNow(false) },
              enabled = !uiState.folderSync.isSyncing,
              modifier = Modifier.weight(1f).testTag("sync_now_dialog_button"),
            ) {
              Text("Sync Now")
            }
            OutlinedButton(
              onClick = { onSyncNow(true) },
              enabled = !uiState.folderSync.isSyncing,
              modifier = Modifier.weight(1f).testTag("rescan_all_dialog_button"),
            ) {
              Text("Rescan All")
            }
          }
        }

        if (uiState.folderSync.isSyncing) {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          if (uiState.folderSync.statusLabel.isNotBlank()) {
            Text(
              text = uiState.folderSync.statusLabel,
              style = MaterialTheme.typography.labelSmall,
            )
          }
        } else if (uiState.folderSync.statusLabel.isNotBlank()) {
          Text(
            text = uiState.folderSync.statusLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }

        uiState.folderSync.error?.let { err ->
          Text(
            text = err,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    },
    confirmButton = {
      Button(onClick = onDismiss, enabled = !uiState.folderSync.isSyncing) {
        Text("Done")
      }
    },
    dismissButton = {
      if (hasFolder) {
        TextButton(
          onClick = onClearSyncFolder,
          enabled = !uiState.folderSync.isSyncing,
          modifier = Modifier.testTag("disconnect_sync_folder_button"),
        ) {
          Text("Disconnect")
        }
      }
    },
  )
}

