package com.dincer552.instaviewer.data

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseProvider {
    private var INSTANCE: AppDatabase? = null

    fun getDatabase(context: Context): AppDatabase {
        if (INSTANCE != null) return INSTANCE!!
        synchronized(AppDatabase::class) {
            if (INSTANCE != null) return INSTANCE!!

            val migration1To2 = object : Migration(1, 2) {
                override fun migrate(database: SupportSQLiteDatabase) {
                    database.execSQL("ALTER TABLE media_content ADD COLUMN sha256Hash TEXT")
                    database.execSQL("ALTER TABLE media_content ADD COLUMN videoWidth INTEGER")
                    database.execSQL("ALTER TABLE media_content ADD COLUMN videoHeight INTEGER")
                    database.execSQL("ALTER TABLE media_content ADD COLUMN frameRate REAL")
                    database.execSQL("ALTER TABLE media_content ADD COLUMN videoCodec TEXT")
                    database.execSQL("ALTER TABLE media_content ADD COLUMN audioCodec TEXT")
                    database.execSQL("ALTER TABLE media_content ADD COLUMN aspectRatio TEXT")
                    database.execSQL("ALTER TABLE downloads ADD COLUMN platform TEXT NOT NULL DEFAULT 'Direct Media'")
                    database.execSQL("ALTER TABLE downloads ADD COLUMN title TEXT NOT NULL DEFAULT ''")
                    database.execSQL("ALTER TABLE downloads ADD COLUMN durationSeconds INTEGER NOT NULL DEFAULT 0")
                    database.execSQL("ALTER TABLE downloads ADD COLUMN sha256Hash TEXT")
                    database.execSQL("ALTER TABLE downloads ADD COLUMN thumbnailUrl TEXT")
                    database.execSQL("ALTER TABLE downloads ADD COLUMN videoDuration INTEGER NOT NULL DEFAULT 0")
                }
            }

            val migration2To3 = object : Migration(2, 3) {
                override fun migrate(database: SupportSQLiteDatabase) {
                    database.execSQL("""
                        CREATE TABLE IF NOT EXISTS download_history (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            url TEXT NOT NULL,
                            fileName TEXT NOT NULL,
                            filePath TEXT NOT NULL,
                            platform TEXT NOT NULL,
                            title TEXT NOT NULL DEFAULT '',
                            durationSeconds INTEGER NOT NULL DEFAULT 0,
                            fileSize INTEGER NOT NULL DEFAULT 0,
                            sha256Hash TEXT,
                            completedAt INTEGER NOT NULL DEFAULT 0
                        )
                    """.trimIndent())
                }
            }

            INSTANCE = Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "instaviewer.db"
            ).addMigrations(migration1To2, migration2To3)
                .fallbackToDestructiveMigration()
                .build()
            return INSTANCE!!
        }
    }
}