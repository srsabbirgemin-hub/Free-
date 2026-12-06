package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface GuestRequestDao {
  @Query("SELECT * FROM guest_requests ORDER BY createdAt DESC LIMIT 50")
  fun observeAll(): Flow<List<GuestRequestEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insert(request: GuestRequestEntity)

  @Query("UPDATE guest_requests SET isResolved = :resolved WHERE id = :id")
  suspend fun setResolved(id: Long, resolved: Boolean)

  @Query("DELETE FROM guest_requests WHERE id = :id")
  suspend fun deleteById(id: Long)

  @Query("DELETE FROM guest_requests")
  suspend fun clearAll()
}
