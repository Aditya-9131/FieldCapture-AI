package com.fieldcapture.app.sync

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [CaptureEntity::class], version = 1, exportSchema = false)
abstract class FieldCaptureDatabase : RoomDatabase() {

    abstract fun captureDao(): CaptureDao

    companion object {
        @Volatile
        private var INSTANCE: FieldCaptureDatabase? = null

        fun getInstance(context: Context): FieldCaptureDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FieldCaptureDatabase::class.java,
                    "fieldcapture_offline.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
