package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.repository.VideoRepository
import com.example.network.OfflineNetworkController
import com.example.network.OfflineServerService
import com.example.security.SecurityManager
import com.example.server.ConnectedClientTracker

class StreamBoxApplication : Application() {

  lateinit var database: AppDatabase
    private set

  lateinit var securityManager: SecurityManager
    private set

  lateinit var videoRepository: VideoRepository
    private set

  lateinit var clientTracker: ConnectedClientTracker
    private set

  lateinit var networkController: OfflineNetworkController
    private set

  override fun onCreate() {
    super.onCreate()
    database = AppDatabase.getInstance(this)
    securityManager = SecurityManager(this)
    videoRepository =
      VideoRepository(
        this,
        database.videoDao(),
        database.guestRequestDao(),
        database.sharedFileDao(),
        securityManager,
      )
    clientTracker = ConnectedClientTracker()
    networkController =
      OfflineNetworkController(
        context = this,
        repository = videoRepository,
        securityManager = securityManager,
        clientTracker = clientTracker,
        onNewDeviceAlert = { device, url ->
          OfflineServerService.postNewDeviceNotification(this, device, url)
        },
      )
  }
}
