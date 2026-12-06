package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "guest_requests")
data class GuestRequestEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val senderName: String,
  val message: String,
  val senderIp: String,
  val createdAt: Long = System.currentTimeMillis(),
  val isResolved: Boolean = false,
)
