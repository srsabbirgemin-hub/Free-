package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoDao {
  @Query("SELECT * FROM videos ORDER BY createdAt DESC")
  fun observeAllByRecent(): Flow<List<VideoEntity>>

  @Query("SELECT * FROM videos ORDER BY createdAt DESC")
  suspend fun getAllByRecent(): List<VideoEntity>

  @Query("SELECT * FROM videos ORDER BY viewCount DESC, createdAt DESC")
  suspend fun getAllByPopular(): List<VideoEntity>

  @Query("SELECT * FROM videos WHERE id = :id LIMIT 1")
  suspend fun getById(id: String): VideoEntity?

  @Query("SELECT DISTINCT category FROM videos ORDER BY category ASC")
  fun observeCategories(): Flow<List<String>>

  @Query("SELECT DISTINCT category FROM videos ORDER BY category ASC")
  suspend fun getCategories(): List<String>

  @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM videos")
  fun observeTotalSizeBytes(): Flow<Long>

  @Query("SELECT COUNT(*) FROM videos")
  fun observeVideoCount(): Flow<Int>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(video: VideoEntity)

  @Query(
    "UPDATE videos SET title = :title, description = :description, category = :category, updatedAt = :updatedAt WHERE id = :id"
  )
  suspend fun updateMetadata(
    id: String,
    title: String,
    description: String,
    category: String,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query("UPDATE videos SET viewCount = viewCount + 1 WHERE id = :id")
  suspend fun incrementViewCount(id: String)

  @Query("DELETE FROM videos WHERE id = :id")
  suspend fun deleteById(id: String)
}
