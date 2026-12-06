package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "videos")
data class VideoEntity(
  @PrimaryKey val id: String,
  val title: String,
  val description: String,
  val category: String,
  val fileName: String,
  val thumbnailFileName: String?,
  val subtitleFileName: String? = null,
  val mimeType: String,
  val sizeBytes: Long,
  val durationMs: Long,
  val viewCount: Long = 0L,
  val createdAt: Long = System.currentTimeMillis(),
  val updatedAt: Long = System.currentTimeMillis(),
)
