package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SharedFileDao {
  @Query("SELECT * FROM shared_files ORDER BY createdAt DESC")
  fun observeAll(): Flow<List<SharedFileEntity>>

  @Query("SELECT * FROM shared_files ORDER BY createdAt DESC")
  suspend fun getAll(): List<SharedFileEntity>

  @Query("SELECT * FROM shared_files WHERE id = :id LIMIT 1")
  suspend fun getById(id: String): SharedFileEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(file: SharedFileEntity)

  @Query("DELETE FROM shared_files WHERE id = :id")
  suspend fun deleteById(id: String)

  @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM shared_files")
  fun observeTotalSizeBytes(): Flow<Long>

  @Query("SELECT COUNT(*) FROM shared_files")
  fun observeCount(): Flow<Int>
}
