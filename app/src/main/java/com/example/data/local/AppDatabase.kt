package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [VideoEntity::class, GuestRequestEntity::class, SharedFileEntity::class],
  version = 3,
  exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
  abstract fun videoDao(): VideoDao
  abstract fun guestRequestDao(): GuestRequestDao
  abstract fun sharedFileDao(): SharedFileDao

  companion object {
    @Volatile private var instance: AppDatabase? = null

    private val MIGRATION_1_2 =
      object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE videos ADD COLUMN subtitleFileName TEXT")
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `guest_requests` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `senderName` TEXT NOT NULL,
              `message` TEXT NOT NULL,
              `senderIp` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              `isResolved` INTEGER NOT NULL
            )
            """.trimIndent()
          )
        }
      }

    private val MIGRATION_2_3 =
      object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `shared_files` (
              `id` TEXT NOT NULL PRIMARY KEY,
              `title` TEXT NOT NULL,
              `originalFileName` TEXT NOT NULL,
              `storedFileName` TEXT NOT NULL,
              `category` TEXT NOT NULL,
              `mimeType` TEXT NOT NULL,
              `sizeBytes` INTEGER NOT NULL,
              `createdAt` INTEGER NOT NULL
            )
            """.trimIndent()
          )
        }
      }

    fun getInstance(context: Context): AppDatabase =
      instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "streambox_offline.db",
              )
              .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
              .build()
              .also { instance = it }
        }
  }
}
