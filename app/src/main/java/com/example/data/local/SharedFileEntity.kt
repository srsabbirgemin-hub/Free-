package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "shared_files")
data class SharedFileEntity(
  @PrimaryKey val id: String,
  val title: String,
  val originalFileName: String,
  val storedFileName: String,
  val category: String, // Photos, Apps, Documents, Audio
  val mimeType: String,
  val sizeBytes: Long,
  val createdAt: Long = System.currentTimeMillis(),
)
